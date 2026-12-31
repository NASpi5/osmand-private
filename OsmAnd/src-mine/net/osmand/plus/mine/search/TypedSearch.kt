package net.osmand.plus.mine.search

import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.data.Street
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.LocationParser
import net.osmand.util.MapUtils
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import kotlin.concurrent.thread

/**
 * One search of the page: it asks the maps on the phone and the services online for a text, and shows what they have found
 * so far as one list, which [SearchList] makes of it. All it knows of the app is its [host].
 *
 * The phone looks at once, and shows what it finds as it finds it: places of the name that was typed, or, for a kind of
 * places, the nearest ones, and the places that these are to be near to ("pubs near King's Cross"). A name can have such a
 * place after it as well ("Tesco in Camden"), if the whole of it is none, and an address is looked for around its postcode.
 * With the map in a part of the world that no map on the phone has, the places there come from the tiles of the map. Once
 * the typing has paused, a postcode is asked for online, and so are the well-known places of the world that a name may be
 * the beginning of. What none of these knows, an address or a hotel in the mountains, is looked for in all of the world: see
 * [askFar]. OpenStreetMap's own search, which knows the most, is asked only when somebody asks for that ([askForNames]), or
 * when the text was sent off with the search key and nothing else has that name.
 *
 * A text may also ask for a way: "King's Cross to Heathrow". Then it is looked for where that begins, and after that this is a
 * search for where it ends: see [Ways].
 *
 * What nothing goes by is taken for a misspelling, unless somebody has said that it [isAsTyped]. If that helps no more, it may be what one
 * gets in shops: "cargo pants" are to be had where clothes are sold. See [Questions.guess].
 */
internal class TypedSearch(private val host: SearchHost, private val text: String, private val submitted: Boolean,
	private var began: Long = SystemClock.elapsedRealtime(), private val isAsTyped: Boolean = false) {

	private enum class Service(val told: String) {
		NAMES("online search"), POSTCODES("online search"), WORLD("world places"), WORLD_SPOTS("world places"), FAR("places far away"), FAR_SPOTS("places far away")
	}

	private val services = host.services

	/** What somebody pasted, or another app has handed over, may be none of a service's business. */
	private val mayTell = host.mayTell
	private val typed = text.trim()
	private var question = if (host.isChoosing) host.questions.read(typed) else host.ways.read(typed)
	private var around = host.around(question.isNearMe)
	private val above = host.above

	/** What the phone is asked for: the name without the words around it. The space tells that its last word is complete. */
	private val name = if (question.name.isEmpty() || question.asked == typed) text else question.asked + if (submitted) " " else ""

	/** What a service online is asked for: of a way where it ends. */
	private val asked = if (question.isRoute) question.name else typed

	/** More words than the phone can look for at once, if they are not all of one name: its search joins each with each. */
	private val isLong = question.where.isNotEmpty() && question.isMaybeName && question.name.count { it == ' ' } >= MOST_WORDS

	/** It has a place after what is looked for, and that is looked up first: "pubs near King's Cross". */
	private val isSpotFirst = question.where.isNotEmpty() && (!question.isMaybeName || isLong)

	private val finds = Finds(::knownBy,
		{ name -> host.chain(name)?.takeIf { isNameAsked || NameRanking(name).isNamed(it) } })

	private fun knownBy(name: String): List<KnownPlace> {
		val asked = NameRanking(name)
		return host.known(name, around).filter { (isNameAsked || asked.isNamed(it)) && (!isAsTyped || asked.fits(it)) }
	}

	/** With "coffee" typed, what is only known by a longer name is not meant. */
	private val isNameAsked: Boolean get() = question.kind == null || question.where.isNotEmpty()
	private var isAtSpotKnown = !question.isAddress

	/** What the list had with the last key: see [foresee]. */
	private var foreseen: Found? = null
	private var rowsWithKey = 0
	private var isStarted = false

	/** The place that the nearest of a kind are looked for around. */
	private var nearestTo: SearchResult? = null

	/**
	 * What the text is taken for until the maps have told what goes by all of it: "soho restau" is on its way to the restaurants in Soho, and
	 * where that is everybody knows. See [foreseeSpot].
	 */
	private var atKnown: Question? = null
	private var knownSpots: Found? = null

	/** What the world was asked for last to be near to: a late answer for something else is of no use. */
	private var spotName = ""

	/** How many questions are out. */
	private var asking = 0

	/** What of the text all of the world was asked for: see [askFar]. */
	private val farAsked = HashSet<Service>()

	/** A kind of places is the best guess, once nobody online knows better: see [guess]. */
	private var isGuessDue = false

	/** A service could not be reached: then nobody waits for another one. */
	private var isCutOff = false
	private var isSearched = false
	private var firstMillis = -1L
	private var listed = false
	private var isDone = false

	/** Goes to the maps, and online. [from]: when the wait for that began. */
	fun start(from: Long = began) {
		began = from
		isStarted = true
		host.isSearching = true
		host.online = if (mayTell) services.offers(asked) else Online.OFF
		when {
			isForPlaces -> findPlaces()
			question.isRoute || host.ways.isNoName(question) -> findStart()
			else -> findWhole()
		}
	}

	private fun asks(service: SearchService): Boolean = mayTell && services.asks(service)

	/** It is no way whose beginning is still to be found: where that begins has a place, or nobody knows of any. */
	private val isForPlaces: Boolean get() = question.from.isEmpty() || host.isChoosing
		|| question.to.isNotEmpty() && host.ways.isStartKnown(question, submitted) && (question.isRoute || host.ways.startOf(question) == null)

	/**
	 * What there is before the maps are asked: what many people look for by that name, and of what the search for the letters [before] has
	 * found that which still has it. So the list goes with the typing, in the order that it will have. False if there is nothing of that.
	 * It may be asked for once more when that search has found more.
	 */
	fun foresee(before: TypedSearch?): Boolean {
		val text = spelledOut(if (isSpotFirst) question.where.substringBefore(',').trim() else question.name)
		if (text.isBlank() || question.isAddress || !isForPlaces) {
			return false
		}
		val ranking = NameRanking(text)
		val last = before?.finds?.run { if (before.isSpotFirst) spots else found }?.takeIf { !it.corrected }?.results.orEmpty()
			.filter { it.objectType != ObjectType.SUGGESTION && ranking.fits(it) }
		val news = withMore(Found(last, false, text, false, 0), finds.known(text))
		foreseen = news
		if (isSpotFirst) finds.spots = news else finds.found = news
		if (asks(SearchService.ARTICLES) && host.world.takes(text)) {
			keep(host.world.remembered(text, host.language()).places, if (isSpotFirst) Service.WORLD_SPOTS else Service.WORLD)
		}
		if (asks(SearchService.FAR)) {
			finds.far = remembered(Service.FAR)
			finds.farSpots = remembered(Service.FAR_SPOTS)
		}
		foreseeSpot()
		takeNearest(before)
		rowsWithKey = show()
		return listed
	}

	/**
	 * Where the kind of places is wanted, if that is a well-known place around here: with "soho restau" and "pizza soho" the list has what it
	 * will have, and those that are nearest to there are looked for at once. Not if one place may be called all of that, as the Soho Theatre is.
	 */
	private fun foreseeSpot() {
		atKnown = null
		knownSpots = null
		nearestTo = null
		val kind = question.kind ?: question.calledKind
		if (kind == null || host.isChoosing || question.isByComma) {
			return
		}
		if (isSpotFirst) {
			nearestTo = list().spotPlaces.firstOrNull()?.takeIf(::isNotable)
			return
		}
		val isKindFirst = question.kind != null
		val name = if (isKindFirst) question.where else list().nameAlone.orEmpty()
		val isMany = if (isKindFirst) question.isManyFirst else question.isMany
		if (name.length < LEAST_SPOT || question.isManyAsOne || !kind.isSold && !isMany || isKindFirst && (finds.found?.beginning ?: 0) > 0) {
			return
		}
		val there = if (isKindFirst) question else question.asKindAt(name)
		val text = spelledOut(name)
		val spots = withMore(Found(emptyList(), false, text, false, 0), finds.known(text))
		val ranking = NameRanking(text)
		val spot = list(there, finds.at(spots)).spotPlaces.firstOrNull()?.takeIf { place ->
			(ranking.isNamed(place) && isNotable(place) || ranking.leads(place) && isTown(place)) && (place.`object` as? Amenity)?.let(kind::accepts) != true
				&& MapUtils.getDistance(place.location, around) <= AROUND_METRES
		} ?: return
		if (isKindFirst || list(question, finds.at(spots)).isToBeAt(spot)) {
			atKnown = there
			knownSpots = spots
			nearestTo = spot
		}
	}

	/** The nearest of the kind are the same as with the last key, if they are to be where they were to be then. */
	private fun takeNearest(before: TypedSearch?) {
		val now = atKnown ?: question
		val last = before?.run { atKnown ?: question }
		val isSame = now.kind != null && last?.kind == now.kind && last?.wishes == now.wishes && last?.isNearMe == now.isNearMe
		val isThere = if (now.where.isEmpty()) last?.where?.isEmpty() == true else isAtSame(nearestTo, before?.nearestTo)
		finds.nearest = if (isSame && isThere) before?.finds?.nearest.orEmpty() else bestKnown(now)
	}

	/** With some kinds of places people mean the best known, around here or in all of a town, if they say no more: see [PlaceKind.isByFame]. */
	private fun bestKnown(question: Question): List<KnownPlace> {
		val kind = question.kind?.takeIf { it.isByFame && question.wishes.isEmpty() && !question.isNearMe } ?: return emptyList()
		if (question.where.isEmpty()) {
			return host.knownOf(kind, around, null)
		}
		val town = nearestTo ?: return emptyList()
		return reachOf(town)?.let { host.knownOf(kind, town.location, it) }.orEmpty()
	}

	/** It turned out that something goes by all of the text, or that nothing of the kind is wanted there. */
	private fun forgetSpot() {
		if (atKnown != null) {
			atKnown = null
			if (finds.spots == null || list().spotPlaces.isEmpty()) {
				finds.nearest = emptyList()
				nearestTo = null
			}
		}
	}

	private fun isAtSame(place: SearchResult?, other: SearchResult?): Boolean =
		place != null && other != null && MapUtils.getDistance(place.location, other.location) <= SAME_SPOT_METRES

	/** With those of the [places] that are not there yet. */
	private fun withMore(news: Found, places: List<SearchResult>): Found {
		val there = news.results.flatMapTo(HashSet()) { listOfNotNull(it.`object`, it.spatialResult?.unitedObject?.syntheticAmenity) }
		val more = places.filter { place -> place.`object` !in there && (place !is KnownPlace || news.results.none(place::isAlso)) }
		if (more.isEmpty()) {
			return news
		}
		val ranked = NameRanking(news.searched).rank(news.results + more)
		return Found(ranked.results, news.finished, news.searched, news.corrected, news.millis, news.parts, ranked.fitting, ranked.beginning,
			ranked.likely, news.asTyped)
	}

	/**
	 * Until the maps have told all, the list keeps what it had with the last key: see [foresee]. And what is known by the name stays, as they
	 * have no more to say on a town far away.
	 */
	private fun withKnown(news: Found, isForeseen: Boolean): Found {
		val all = withMore(news, finds.known(news.searched))
		return foreseen?.takeIf { isForeseen && !news.finished && !news.corrected }?.let { withMore(all, it.results) } ?: all
	}

	/** A text with a "to" in it is a way, unless something goes by all of it: "Farm to Fork". Not a path from Richmond to Hampton Court. */
	private fun findWhole() = host.find(name, around, !submitted, corrects = false) { news ->
		// Nor is it one for being nearly spelled like one
		val isName = news.results.take(news.fitting).any { it.objectType != ObjectType.SUGGESTION && (it.`object` as? Amenity)?.isRouteTrack != true }
		if (news.finished && !isName) {
			host.ways.keepNoName(question)
		}
		when {
			// Of use for the text that is there by now, but no answer to it
			!isCurrent() -> Unit
			isName -> findPlaces()
			news.finished -> if (question.to.isEmpty() || host.ways.startOf(question) != null) host.again(text, submitted, began) else findStart()
		}
	}

	/** Then the text is searched anew: for the place where the way ends, or as a name, if nobody knows where it would begin. */
	private fun findStart() {
		val way = question
		// Nobody online is asked for the "talk" of "talk to the hand"
		StartSearch(host, way, submitted && (way.isRoute || way.from.any { it.isDigit() }), ::isCurrent) { place ->
			host.ways.keepStart(way, place, submitted)
			host.again(text, submitted, began)
		}.start()
	}

	private fun findPlaces() {
		if (question.isAddress) {
			if (asks(SearchService.POSTCODES)) {
				ask(if (submitted) 0 else POSTCODE_PAUSE_MILLIS, Service.POSTCODES) { services.postcode(question.where) }
			} else {
				findLine(0)
			}
			return
		}
		val now = atKnown ?: question
		now.kind?.takeIf { now.where.isEmpty() || nearestTo != null }?.let { findNearest(it, nearestTo) }
		if (isSpotFirst) findSpots() else findNames()
		if (!mayTell || !services.isOn) {
			return
		}
		if (services.isPostcode(asked)) {
			ask(if (submitted) 0 else POSTCODE_PAUSE_MILLIS, Service.POSTCODES) { services.postcode(asked) }
			return
		}
		if (question.kind == null || question.isMaybeName) {
			// "Eiffel". And there is a "Café de Flore" and a "Park Güell", though a kind of places is in the name
			if (question.name.length >= LEAST_IN_TILES) {
				findInTiles(question.name)
			}
			askForWorld(question.name, Service.WORLD)
		} else if (question.where.isNotEmpty()) {
			// "Paris" of the restaurants in Paris
			askForWorld(question.where, Service.WORLD_SPOTS)
		}
	}

	/** What was said to the first letters is there with what the phone finds, and a question goes out for what that leaves open. */
	private fun askForWorld(name: String, service: Service) {
		// A text with a number in it may be somebody's address, and then Wikipedia is not told of the town either
		if (!asks(SearchService.ARTICLES) || !host.world.takes(name) || asked.any(Char::isDigit)) {
			return
		}
		val known = host.world.remembered(name, host.language())
		if (service == Service.WORLD_SPOTS) {
			spotName = name
		}
		keep(known.places, service)
		if (!known.isAll && host.asksWorld) {
			ask(if (submitted) 0 else host.world.pauseMillis, service, { service != Service.WORLD_SPOTS || spotName == name }) {
				host.world.begunBy(name, host.language())
			}
		}
	}

	private fun keep(places: List<OnlinePlace>, service: Service) {
		val results = places.map(::toResult)
		when (service) {
			Service.WORLD -> finds.world = results
			Service.WORLD_SPOTS -> finds.worldSpots = results
			Service.FAR -> finds.far = remembered(service)
			Service.FAR_SPOTS -> finds.farSpots = remembered(service)
			else -> finds.online = finds.online + results
		}
	}

	fun askForNames() {
		if (asks(SearchService.NAMES) && host.online != Online.ASKING) {
			host.online = Online.ASKING
			host.isSearching = true
			val middle = host.middle
			ask(0, Service.NAMES) { services.places(name.trim(), middle, host.language()) }
		}
	}

	/**
	 * What nobody here knows may be anywhere in the world: an address, or a hotel in the mountains. So [Photon] is asked, which has all of the map: for all of the text,
	 * and then for the place that a kind is to be near to. False if there is nothing left to ask it.
	 */
	private fun askFar(): Boolean {
		if (isCutOff || !mayTell || !host.asksFar || host.online == Online.ASKING || host.online == Online.ANSWERED || !submitted && question.from.isNotEmpty() && !question.isRoute) {
			return false
		}
		val list = list()
		val name = NameRanking(question.name)
		val service = when {
			// What was opened before or is saved has a row, and is most likely meant
			!submitted && above.any { it.result.location != null && name.fits(it.title) } -> return false
			Service.FAR !in farAsked && (list.isUnknown || list.isMaybeCalled) && !list.isSpotMeant -> Service.FAR
			Service.FAR_SPOTS !in farAsked && list.isSpotUnknown -> Service.FAR_SPOTS
			else -> return false
		}
		farAsked.add(service)
		val whole = wholeOf(service)
		if (!host.photon.takes(whole.text)) {
			return askFar()
		}
		val middle = host.middle
		if (host.photon.remembered(whole, middle, host.language()).isAll) {
			// Nobody has to be asked twice
			asking++
			host.post {
				if (isCurrent()) {
					onAnswer(emptyList(), service, Online.ANSWERED, true)
				}
			}
			return true
		}
		// It may have had enough for now. Who types waits for it, as nobody else knows, and the search key goes on to somebody else
		val rest = host.photon.restMillis
		if (rest > if (submitted) LONGEST_REST_WITH_KEY else LONGEST_REST) {
			host.onTrouble(Online.NO_ANSWER)
			return false
		}
		val pause = if (submitted) 0 else (host.photon.pauseMillis - (SystemClock.elapsedRealtime() - began)).coerceAtLeast(0)
		ask(maxOf(rest, pause), service) { host.photon.find(whole, middle, host.language(), ::isCurrent).map { it.place } }
		return true
	}

	/** What is known by now of places anywhere in the world that go by the text. */
	private fun remembered(service: Service): List<FarResult> = wholeOf(service).let { whole -> if (!host.photon.takes(whole.text)) emptyList()
		else host.photon.remembered(whole, host.middle, host.language()).places.map { FarResult(toResult(it.place), it.match) } }

	/** All of the text, or all that says where a kind of places is to be. */
	private fun wholeOf(service: Service): WholeText {
		val asked = if (service == Service.FAR) question.typed.ifEmpty { question.name } else question.where.ifEmpty { question.calledPlainly }
		// "Via Toledo" of "Via Toledo restaurants"
		val isComplete = submitted || text.endsWith(' ') || service == Service.FAR_SPOTS && !question.name.endsWith(asked)
		return WholeText(toBeFound(asked), isComplete, wordsOf(asked).mapNotNull { word ->
			(host.kinds.named(word) ?: host.kinds.inOtherWords(word))?.takeIf { it.soldAt.isEmpty() }?.let { word to it } }.toMap())
	}

	private fun findNames() {
		// "District line status" is no misspelling
		host.find(name, around, !submitted, !isAsTyped && above.none { isLineMeant(it.result) }) { news ->
			finds.found = withKnown(news, !isSpotFirst)
			if (!isCurrent()) {
				return@find host.isLate(this)
			}
			val alone = if (news.finished && finds.called == null) list().nameAlone else null
			// What goes by both words is not all of it
			if (alone == null) {
				if (news.finished && question.kind == null) {
					forgetSpot()
				}
				show()
			}
			if (news.finished) {
				if (news.corrected && finds.tiled.isEmpty() && services.isOn) {
					findInTiles(news.searched.trim())
				}
				if (alone != null) findCalled(alone, news) else goOn(news)
			}
		}
	}

	/** Once the phone has told what goes by the name. */
	private fun goOn(news: Found) {
		val list = list()
		// "Pizza Soho" is no name: then it is pizza in Soho. "10 Downing Street, London" is none either, but all of it was found
		val isAnswered = news.beginning > 0 || list.isSurelyName || list.isCalledSo || isCodeFound(news) || question.isByComma && question.what.any { it.isDigit() }
			&& news.best.any(NameRanking(news.searched)::answers)
		val here = host.around(true)
		if (!isAnswered) {
			question = splitBy(news) ?: question
		}
		when {
			isAnswered -> end()
			question.where.length >= LEAST_SPOT && finds.spots == null -> findSpots()
			// Nothing where the map is: then around the phone, if that is in another part of the world
			news.fitting == 0 && MapUtils.getDistance(here, around) > ELSEWHERE_METRES -> {
				around = here
				finds.called = null
				findNames()
			}
			!guess() -> end()
		}
	}

	/** A Plus Code tells the spot by itself, wherever that is: "QM36+36 St Albans". */
	private fun isCodeFound(news: Found): Boolean = news.results.any { it.objectType == ObjectType.LOCATION && it.`object` is LatLon }
		&& LocationParser.parseOpenLocationCode(name) != null

	/**
	 * With nothing of the name anywhere, it may be what one gets in some kind of places, and these are looked for. False if nobody can tell of
	 * which, or if it is only about to turn out that something has the name, or where that stands before the kind: the shoe shops of "oxford street
	 * shoe shops" are there, and not anywhere. True as well if that has to wait for what they say online: see [isGuessDue].
	 */
	private fun guess(): Boolean {
		val isNameless = finds.found?.fitting == 0 && finds.tiled.isEmpty() && finds.atSpot.isEmpty() && !list().isCalledSo
			&& finds.world.none(NameRanking(question.name)::isNamed) && !list().isFarSure
		if (!isNameless || isSpotAsked || isAtPlace || question.isRoute || host.isChoosing || question.isGuess && question.where.isEmpty()) {
			return false
		}
		val next = host.questions.guess(question) ?: return false
		if (next.isUnsure && (asking > 0 || askFar())) {
			// "Hotel Miramonti Corvara" is one, and nobody wants any hotel around here
			isGuessDue = true
			return true
		}
		question = next
		if (question.where.isEmpty()) {
			findNearest(question.kind!!, null)
			end()
		} else if (finds.spots == null) {
			findSpots()
		} else {
			findAtSpot()
			end()
		}
		return true
	}

	/** Nobody knows of the place that the kind is to be near to: "meat feast" is in no Feast. */
	private val isNowhere: Boolean get() = question.kind != null && question.where.isNotEmpty() && asking == 0 && finds.spots?.finished == true
		&& finds.found?.finished == true && list().spotPlaces.isEmpty()

	/** A kind of places near to a place that is known is an answer: the car parks of "parking covent garden", though that may also be a garden called so. */
	private val isAtPlace: Boolean get() = question.kind != null && question.where.isNotEmpty() && list().spotPlaces.isNotEmpty()

	/** Somebody online may still tell where the place is that stands before the kind. */
	private val isSpotAsked: Boolean get() = question.calledKind != null && asking > 0

	/** What stands before a kind of places alone: see [SearchList.nameAlone]. */
	private fun findCalled(name: String, before: Found) {
		host.find("$name ", around, false) { news ->
			if (!isCurrent()) {
				return@find
			}
			finds.called = news
			if (news.finished) {
				if (!host.isChoosing && !list().isChainCalled) {
					// Paris of "Paris hotels". As it was typed: for "eiffel" London's maps have the Riffel Road
					askForWorld(question.calledPlainly, Service.WORLD_SPOTS)
				}
				if (readAsSpot()) {
					findAtSpot()
					end()
				} else {
					show()
					goOn(before)
				}
			}
		}
	}

	/** "Soho restaurants" are restaurants in Soho. True once that is what the question says. */
	private fun readAsSpot(): Boolean {
		val news = finds.called
		val name = list().nameAlone
		if (news?.finished != true || name == null || host.isChoosing) {
			return false
		}
		val there = question.asKindAt(name)
		val spot = list(there, finds.at(news)).spotPlaces.firstOrNull()
		if (spot == null || !list().isToBeAt(spot)) {
			return false
		}
		finds.spots = news
		question = there
		return true
	}

	/**
	 * "Starbucks Soho" is no name. If the phone took the first words for a place and the others for the part of town it is in, for its
	 * street or for a station by it, that is what the text says. As many words as can be are the name of the place. If something has all
	 * of the words somewhere in its name, as the Greggs "@ Primark Oxford St" has, it has to be called just that: a Primark.
	 */
	private fun splitBy(news: Found): Question? {
		if (question.where.isNotEmpty() || question.kind != null) {
			return null
		}
		val words = question.name.split(' ')
		return (words.size - 1 downTo 1).firstNotNullOfOrNull { at ->
			val (what, where) = listOf(words.take(at), words.drop(at)).map { NameRanking(it.joinToString(" ")) }
			val isSo = words.drop(at).joinToString(" ").length >= LEAST_SPOT && (isBrandAt(news, what, where) || news.best.any { result ->
				result.`object` is Amenity && (if (news.fitting == 0) what.fits(result) else what.isNamed(result)) && result.spatialResult?.objects.orEmpty().any { other ->
					other !== result.`object` && (other is Street || isTown(other) || isStation(other)) && where.fits(other.name.orEmpty())
				}
			})
			if (isSo) question.split(at) else null
		}
	}

	/** "McDonald's Athens": the first words are a brand, and the others a town that people know, however far away that is. */
	private fun isBrandAt(news: Found, what: NameRanking, where: NameRanking): Boolean = news.best.any { isBrandRow(it) && what.isNamed(it) }
		&& news.best.any { isTown(it) && isNotable(it) && (where.isNamed(it) || where.leads(it)) }

	private fun findSpots() {
		val whole = NameRanking(question.name)
		if (question.isByComma && finds.world.any { whole.isNamed(it) || whole.fits(it) && (it.`object` as? OnlinePlace)?.isOnPhone == false }) {
			// "Paris, France"
			end()
			return
		}
		if (question.isMaybeName || question.isGuess) {
			askForWorld(question.where, Service.WORLD_SPOTS)
		}
		// Soho of "Soho, London"
		host.find(question.where.substringBefore(',') + if (submitted) " " else "", around, !submitted, !isAsTyped) { news ->
			finds.spots = withKnown(news, isSpotFirst)
			if (!isCurrent()) {
				return@find host.isLate(this)
			}
			show()
			if (news.finished) {
				when {
					isNowhere && guess() -> Unit
					finds.found != null || list().spotPlaces.isNotEmpty() -> {
						findAtSpot()
						end()
					}
					// Nobody here knows where that is: then what stands before it is looked for around here
					isLong && question.what.isNotEmpty() -> {
						isAtSpotKnown = false
						findLine(0)
						end()
					}
					else -> findNames()
				}
			}
		}
	}

	/** "Tesco in Camden": once it is known where Camden is, what has the name around there, or is of the kind. */
	private fun findAtSpot() {
		val list = list()
		// The world may know of a better place by that name than the phone does
		if (finds.spots?.finished != true || asking > 0 && !list.isSpotKnown) {
			return
		}
		val place = list.spotPlaces.firstOrNull() ?: return
		val kind = question.kind
		if (kind != null && !host.isChoosing) {
			if (!isAtSame(place, nearestTo)) {
				// Those that are there by now are near to something else
				finds.nearest = emptyList()
				findNearest(kind, place)
			}
		} else if (question.what.isNotEmpty() && place !== finds.spot) {
			finds.spot = place
			isAtSpotKnown = false
			findLine(0)
		}
	}

	/**
	 * What has the name around the place, or, of an address, what has the first of its lines for its name or its address:
	 * "The Shard", "32 London Bridge Street". Without a place (nobody could tell where the postcode is) that is around here.
	 */
	private fun findLine(index: Int) {
		val line = question.lines[index]
		val place = finds.spot
		val at = place?.location ?: around
		// Of a line that stands before an address, only what is there is meant
		val reach = if (place == null) null else if (question.isAddress) POSTCODE_METRES else if (question.lines.size > 1) TOWN_METRES else null
		// The next one in London, from where somebody is in London
		val from = if ((place?.`object` as? City)?.type == CityType.CITY && MapUtils.getDistance(at, around) <= TOWN_METRES) around else at
		fun tell(places: List<SearchResult>, name: String, finished: Boolean) {
			val ranking = NameRanking(name)
			val there = places.filter { result -> result.location != null && result.objectType?.hasLocation() == true
				&& (reach == null || MapUtils.getDistance(result.location, at) <= reach) }
			// "SW1A 1AA London": the town that the postcode is in is nothing to look for there
			val isTown = question.isAddress && places.any { it.`object` is City && it.location != null && ranking.isNamed(it)
				&& MapUtils.getDistance(it.location, at) <= TOWN_METRES }
			finds.atSpot = if (isTown) emptyList() else there.filter { result ->
				// "10 Downing Street London": the town is no part of the name, and is not what is meant
				if (question.isAddress) result.`object` !is City && (ranking.fits(result) || ranking.answers(result)) else ranking.fits(result)
			// What is called just that before what is nearer to the middle of the postcode: the British Museum, and no other British
			// museum. Of "Soho, London" that is the part of town, and not the first café by that name
			}.sortedWith(compareBy({ !ranking.isNamed(it) || question.lines.size == 1 && !isNotable(it) }, { !ranking.fits(it) },
				{ isNamedAfter(it) }, { MapUtils.getDistance(it.location, from) })).take(MOST_AT_SPOT)
			// With nobody knowing the town, the next line may be no more than the street of the first: "washington" is a pub around here
			val isNext = index < question.lines.lastIndex && (place != null || question.isAddress || question.lines[0].endsWith(question.lines[index + 1]))
			if (finished && finds.atSpot.isEmpty() && isNext) {
				findLine(index + 1)
				return
			}
			isAtSpotKnown = finished
			if (question.isAddress && finished) {
				end()
			} else if (!(finished && guess())) {
				update()
			}
		}
		thread(name = "Tile places") {
			val places = try {
				host.findInTiles(line, at) { !isCurrent() }
			} catch (e: IOException) {
				emptyList()
			}
			host.post {
				// The answer from online may have told of a better one meanwhile
				if (isCurrent() && finds.spot === place) {
					if (places != null) {
						tell(places.map(host::toResult), line, true)
					} else {
						host.find("$line ", from, false) { if (isCurrent()) tell(it.best, it.searched, it.finished) }
					}
				}
			}
		}
	}

	/**
	 * Google Maps lists the next cafés under "Coffee", and the British Museum under "Museums", and so does this: they are there before the names
	 * are. [place]: what they are to be near to.
	 */
	private fun findNearest(kind: PlaceKind, place: SearchResult?) {
		nearestTo = place
		host.findNearest(kind, question.wishes, place?.location, question.isNearMe) { places, isOnWay ->
			// Something else may be meant by now
			if (isCurrent() && nearestTo === place) {
				val best = if (isOnWay) emptyList() else bestKnown(atKnown ?: question)
				val next = places.take(if (isOnWay) MOST_ON_WAY else MOST_NEAREST + best.size).map(host::toResult).filter { row -> best.none { it.isAlso(row) } }
				finds.nearest = (best + next).take(if (isOnWay) MOST_ON_WAY else MOST_NEAREST)
				show()
			}
		}
	}

	/** The places of the name around there, if no map on the phone has that part of the world. */
	private fun findInTiles(name: String) {
		asking++
		thread(name = "Tile places") {
			val places = try {
				host.findInTiles(name, around) { !isCurrent() }.orEmpty()
			} catch (e: IOException) {
				emptyList()
			}
			host.post {
				asking--
				if (isCurrent()) {
					// What was typed goes before its correction
					if (places.isNotEmpty() && (finds.tiled.isEmpty() || name == question.name)) {
						val results = places.sortedBy { MapUtils.getDistance(it.location, around) }.map(host::toResult)
						finds.tiled = NameRanking(name).rank(results).results
						finds.tiledName = name
					}
					if (!isGuessing()) {
						update()
					}
				}
			}
		}
	}

	private fun isCurrent(): Boolean = host.isCurrent(this)

	/** Asks on a thread of its own, after a [pause]. A question whose text has changed by then does not go out. [isWanted]: whether the answer is of use still. */
	private fun ask(pause: Long, service: Service, isWanted: () -> Boolean = { true }, question: () -> List<OnlinePlace>) {
		asking++
		host.ask(pause, fun() {
			if (!isCurrent()) {
				return
			}
			var places = emptyList<OnlinePlace>()
			var outcome = Online.ANSWERED
			var isRefused = false
			val from = SystemClock.elapsedRealtime()
			try {
				places = question()
			} catch (e: UnknownHostException) {
				outcome = Online.NO_CONNECTION
			} catch (e: ConnectException) {
				isRefused = host.isOnline
				outcome = if (isRefused) Online.NO_ANSWER else Online.NO_CONNECTION
			} catch (e: IOException) {
				// Not the message, which can hold the address, and with it the text
				LOG.info("Search page: ${service.told}, ${(e as? RefusedException)?.message ?: e.javaClass.simpleName}")
				outcome = Online.NO_ANSWER
				isRefused = e is RefusedException
			} catch (e: InterruptedException) {
				return
			}
			val millis = SystemClock.elapsedRealtime() - from
			host.post {
				if (isCurrent()) {
					// Never the text itself: the log may be handed on
					LOG.info("Search page: ${service.told}, ${places.size} found in $millis ms" + (if (service == Service.POSTCODES) ", a postcode" else "") +
						if (outcome == Online.ANSWERED) "" else ", $outcome")
					isCutOff = isCutOff || outcome != Online.ANSWERED && !isRefused
					if (outcome == Online.ANSWERED) {
						// Where one who knows all of the map has answered nobody else is missed
						if (service == Service.NAMES || service == Service.FAR || service == Service.FAR_SPOTS) host.onTrouble(null)
					} else if (service != Service.NAMES) {
						// What became of the search by name has a word of its own: see [SearchHost.online]
						host.onTrouble(outcome)
					}
					onAnswer(places, service, outcome, isWanted())
				}
			}
		})
	}

	private fun onAnswer(places: List<OnlinePlace>, service: Service, outcome: Online, isWanted: Boolean) {
		asking--
		if (outcome == Online.ANSWERED && isWanted) {
			keep(places, service)
		}
		if (service == Service.NAMES) {
			host.online = if (outcome == Online.ANSWERED && places.isEmpty()) Online.NOTHING else outcome
		}
		if (service == Service.WORLD_SPOTS) {
			readAsSpot()
		}
		if (service == Service.FAR_SPOTS && question.where.isEmpty() && finds.farSpots.isNotEmpty()) {
			// "Via Toledo restaurants"
			finds.spots = finds.called ?: finds.found
			question = question.asKindAt(question.calledPlainly)
		}
		if (isGuessing()) {
			return
		}
		if ((isNowhere || isSearched && asking == 0 && question.calledKind != null) && guess()) {
			return
		}
		if (service == Service.WORLD_SPOTS || service == Service.FAR_SPOTS) {
			findAtSpot()
		}
		if (service == Service.POSTCODES && question.isAddress) {
			finds.spot = finds.online.firstOrNull()
			findLine(0)
		}
		update()
	}

	/** Whether a guess waits for what they say online. It is made once the last answer is there, if that is none. */
	private fun isGuessing(): Boolean {
		if (!isGuessDue) {
			return false
		}
		if (asking == 0) {
			isGuessDue = false
			if (!guess()) {
				findAtSpot()
				end()
			}
		}
		return true
	}

	private fun list(question: Question = this.question, finds: Finds = this.finds) =
		SearchList(question, around, finds, host.kinds, host.words, above, host.isChoosing)

	/** How many places the list has now. */
	private fun show(): Int {
		if (!isCurrent()) {
			return 0
		}
		val there = atKnown?.takeIf { finds.spots == null && !isSearched }
		val list = knownSpots?.let { spots -> there?.let { list(it, finds.at(spots)) } } ?: list()
		val rows = list.rows
		// The old list stays until there is something to put in its place, or nothing more is to come
		if (rows.isEmpty() && asking > 0 || (rows.isEmpty() || list.isJustBegun) && !isSearched && finds.found?.finished != true) {
			if (isSearched) {
				host.onNothingHere()
			}
			return 0
		}
		host.show(list, list.searched.takeIf { list.isCorrected && rows.isNotEmpty() }, !listed)
		listed = true
		if (isStarted && firstMillis < 0 && rows.isNotEmpty()) {
			firstMillis = SystemClock.elapsedRealtime() - began
		}
		return rows.size
	}

	private fun toResult(place: OnlinePlace): SearchResult = SearchResult().apply {
		objectType = ObjectType.LOCATION
		`object` = place
		localeName = place.name
		otherNames = place.otherNames
		location = place.location
		preferredZoom = place.zoom
	}

	/** The phone has had its say. */
	private fun end() {
		isSearched = true
		forgetSpot()
		val all = listOfNotNull(finds.spots, finds.called.takeIf { it !== finds.spots }, finds.found)
		// Never the text itself: the log may be handed on
		val told = "${typed.length} letters searched in ${SystemClock.elapsedRealtime() - began} ms, " +
			"${all.sumOf { it.likely } + if (question.isAddress) finds.atSpot.size else 0} found" +
			(if (all.any { it.corrected }) ", spelling corrected" else "") +
			(if (all.any { news -> news.results.any { MissingHouse.isAbout(it) } }) ", a house by those next to it" else "") +
			(if (rowsWithKey > 0) ", $rowsWithKey in the list with the key" else "") +
			// What the wait felt like: when the list first had something in it
			if (firstMillis >= 0) ", the first after $firstMillis ms" else ""
		host.report(told, all.joinToString(" || ") { it.parts })
		update()
	}

	/** The part of the world that is on the map has a place of just that name, and no map on the phone knows of it: nobody waits for these. */
	private val isInTiles: Boolean get() = submitted && finds.tiled.isNotEmpty() && finds.tiled.any(NameRanking(question.name)::isNamed)

	/** Shows what there is, and goes on from there. What is left to ask is asked first: the list keeps what it had until the answer is there. */
	private fun update() {
		isMoreToCome()
		show()
		finish()
	}

	/** Once the phone and the services have all had their say, the rest of the world is asked, if there is a need for that. With another text in the field by now, there is nothing to go on with. */
	private fun isMoreToCome(): Boolean = asking > 0 || isGuessDue || !isAtSpotKnown || !(isSearched || isInTiles) || !isCurrent() || askFar()

	/** Once all have had their say. The search key goes on from there. */
	private fun finish() {
		if (isMoreToCome()) {
			return
		}
		val choice = if (submitted && !isDone) list().choose(host.online) else Choice.None
		if (choice is Choice.AskOnline) {
			askForNames()
			return
		}
		host.isSearching = false
		if (submitted && !isDone) {
			isDone = true
			host.carryOut(choice, question.wishes)
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TypedSearch::class.java)
		/** A postcode is asked for online when no key has followed for this long. */
		const val POSTCODE_PAUSE_MILLIS = 300L
		/** Two letters are the beginning of anything. */
		const val LEAST_IN_TILES = 3
		const val LEAST_SPOT = 3
		const val MOST_WORDS = 5
		/** The map is elsewhere from here on. */
		const val ELSEWHERE_METRES = 50_000.0
		/** As far as a town and its suburbs go. */
		const val AROUND_METRES = 40_000.0
		const val SAME_SPOT_METRES = 200.0
		const val MOST_AT_SPOT = 50
		/** How far from the middle of a postcode a place of it is, in the country at most, and from that of a town. */
		const val POSTCODE_METRES = 1500.0
		const val TOWN_METRES = 12_000.0
		const val MOST_NEAREST = 6
		/** How long a question waits for a service that has had enough for now. */
		const val LONGEST_REST = 60_000L
		const val LONGEST_REST_WITH_KEY = 2000L
		const val MOST_ON_WAY = 30
	}
}
