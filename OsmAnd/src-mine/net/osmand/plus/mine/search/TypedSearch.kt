package net.osmand.plus.mine.search

import android.os.SystemClock
import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.mine.engine.EngineReport
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.Calendar
import kotlin.concurrent.thread

/**
 * One search of the page: what the maps on the phone and the services online have found for a text so far, as one list
 * with the best first.
 *
 * The phone looks at once, and shows what it finds as it finds it: places of the name that was typed, or, for a kind of
 * places, the nearest ones, and the places that these are to be near to ("pubs near King's Cross"). A name can have such a
 * place after it as well ("Tesco in Camden"), if the whole of it is none, and an address is looked for around its postcode.
 * With the map in a part of the world that no map on the phone has, the places there come from the tiles of the map. Once
 * the typing has paused, a postcode is asked for online, and so are the well-known places of the world that a name may be
 * the beginning of. Addresses and all other names are asked for only when somebody asks for them ([askForNames]), or when
 * the text was sent off with the search key and nothing else has that name. A search [forMap] is one of what is around there.
 */
internal class TypedSearch(private val page: SearchPage, private val text: String, private val submitted: Boolean,
	private val forMap: Boolean) {

	private enum class Service { NAMES, POSTCODES, WORLD }

	private val app = page.app
	private val state = page.state
	private val services = page.services
	private val typed = text.trim()
	private val question = page.questions.read(typed)
	private val around = page.lastFix.let { fix -> fix.get()?.takeIf { question.isNearMe } ?: fix.origin() }
	private val began = SystemClock.elapsedRealtime()

	/** What the phone is asked for: the name without the words around it. The space tells that its last word is complete. */
	private val name = if (question.name.isEmpty() || question.name == typed) text else question.name + if (submitted) " " else ""

	/** What has that name, and what the places of a kind are to be near to. */
	private var found: Found? = null
	private var spots: Found? = null
	private var nearest = emptyList<SearchResult>()

	/** What has that name around there, where no map on the phone knows it: the name as it was typed, or corrected. */
	private var tiled = emptyList<SearchResult>()
	private var tiledName = ""

	/** The place that a name was typed with, and what has the name around it: Camden, and each Tesco there. */
	private var spot: SearchResult? = null
	private var atSpot = emptyList<SearchResult>()
	private var isAtSpotKnown = !question.isAddress
	private var online = emptyList<SearchResult>()
	private var world = emptyList<SearchResult>()

	/** The places of [world] that the maps on the phone would have if they were what was typed. */
	private var known = emptySet<Any>()

	/** How many questions are out. */
	private var asking = 0
	private var isSearched = false
	private var firstMillis = -1L
	private var listed = false
	private var isDone = false

	/** What the phone has found, unless that is for another spelling while the one that was typed has places around there. */
	private val own: Found? get() = found?.takeUnless { it.corrected && tiled.isNotEmpty() && it.searched.trim() != tiledName }

	private val searched: String get() = (own?.searched ?: name).trim()

	fun start() {
		state.searching = true
		state.online = page.offerOnline(text)
		if (question.isAddress) {
			if (services.isOn) {
				ask(if (submitted) 0 else POSTCODE_PAUSE_MILLIS, Service.POSTCODES) { services.postcode(question.where) }
			} else {
				findLine(0)
			}
			return
		}
		if (question.where.isNotEmpty() && !question.isMaybeName) findSpots() else findNames()
		if (question.where.isEmpty() && question.kind != null) {
			findNearest(question.kind)
		}
		if (!services.isOn) {
			return
		}
		if (services.isPostcode(typed)) {
			ask(if (submitted) 0 else POSTCODE_PAUSE_MILLIS, Service.POSTCODES) { services.postcode(typed) }
			return
		}
		if (question.kind == null && question.name.length >= LEAST_IN_TILES) {
			findInTiles(question.name)
		}
		// "Eiffel", or "Paris" of the restaurants in Paris. But "pizza exp" is on its way to a name, and so may "inn in the pa" be
		when {
			question.where.isEmpty() || question.isByComma -> askForWorld(question.name)
			submitted || !question.isMaybeName -> askForWorld(question.where)
		}
	}

	private fun askForWorld(name: String) {
		if (services.isOn && !forMap && page.world.takes(name)) {
			ask(if (submitted) 0 else WORLD_PAUSE_MILLIS, Service.WORLD) { askWorld(name) }
		}
	}

	fun askForNames() {
		if (services.isOn && state.online != Online.ASKING) {
			state.online = Online.ASKING
			state.searching = true
			ask(0, Service.NAMES) { services.places(name.trim(), around, page.language()) }
		}
	}

	private fun findNames() {
		page.finder.find(name, around, typing = !submitted) { news ->
			found = news
			show()
			if (news.finished) {
				if (news.corrected && tiled.isEmpty() && services.isOn) {
					findInTiles(news.searched.trim())
				}
				// "Pizza Soho" is no name: then it is pizza in Soho. "10 Downing Street, London" is none either, but all of it was found
				val isAnswered = news.beginning > 0 || question.isByComma && question.what.any { it.isDigit() }
					&& news.results.any(NameRanking(news.searched)::answers)
				if (question.where.length >= LEAST_SPOT && spots == null && !isAnswered) findSpots() else end()
			}
		}
	}

	private fun findSpots() {
		if (question.isByComma && world.any(NameRanking(question.name)::fits)) {
			// "Paris, France"
			end()
			return
		}
		if (question.what.isNotEmpty() && (question.isByComma || !submitted)) {
			askForWorld(question.where)
		}
		// Soho of "Soho, London"
		page.finder.find(question.where.substringBefore(',') + if (submitted) " " else "", around, typing = !submitted) { news ->
			spots = news
			show()
			if (news.finished) {
				if (found == null && spotPlaces().isEmpty()) {
					findNames()
				} else {
					findAtSpot()
					end()
				}
			}
		}
	}

	/** "Tesco in Camden": once it is known where Camden is, what has the name around there. */
	private fun findAtSpot() {
		if (question.what.isEmpty() || spots?.finished != true) {
			return
		}
		spot = spotPlaces().firstOrNull()?.takeIf { it !== spot } ?: return
		isAtSpotKnown = false
		findLine(0)
	}

	/**
	 * What has the name around the [spot], or, of an address, what has the first of its lines for its name or its address:
	 * "The Shard", "32 London Bridge Street". Without a spot (nobody could tell where the postcode is) that is around here.
	 */
	private fun findLine(index: Int) {
		val line = question.lines[index]
		val place = spot
		val at = place?.location ?: around
		// Of a line that stands before an address, only what is there is meant
		val reach = if (place == null) null else if (question.isAddress) POSTCODE_METRES else if (question.lines.size > 1) TOWN_METRES else null
		// The next one in London, from where somebody is in London
		val from = if ((place?.`object` as? City)?.type == CityType.CITY && MapUtils.getDistance(at, around) <= TOWN_METRES) around else at
		fun tell(places: List<SearchResult>, name: String, finished: Boolean) {
			val ranking = NameRanking(name)
			atSpot = places.filter { result -> page.isPlace(result)
				// "10 Downing Street London": the town is no part of the name, and is not what is meant
				&& (if (question.isAddress) result.`object` !is City && (ranking.fits(result) || ranking.answers(result)) else ranking.fits(result))
				&& (reach == null || MapUtils.getDistance(result.location, at) <= reach) }
				.sortedBy { MapUtils.getDistance(it.location, from) }.take(MOST_AT_SPOT)
			if (finished && atSpot.isEmpty() && index < question.lines.lastIndex) {
				findLine(index + 1)
				return
			}
			isAtSpotKnown = finished
			if (question.isAddress && finished) {
				end()
			} else {
				show()
				finish()
			}
		}
		thread(name = "Tile places") {
			val places = try {
				if (page.tiles.isFor(at)) page.tiles.named(line, at) { !isCurrent() } else null
			} catch (e: IOException) {
				emptyList()
			}
			app.runInUIThread {
				// The answer from online may have told of a better one meanwhile
				if (isCurrent() && spot === place) {
					if (places != null) {
						tell(places.map(::toResult), line, true)
					} else {
						page.finder.find("$line ", from) { tell(it.results, it.searched, it.finished) }
					}
				}
			}
		}
	}

	/** Google Maps lists the next cafés under "Coffee", and so does this: they are there before the names are. */
	private fun findNearest(kind: PlaceKind) {
		if (page.isAlongRoute) {
			page.routeSearch.ofKind(kind) { places ->
				if (isCurrent()) {
					page.onWay = places.associate { it.place to whereOnWay(app, it) }
					nearest = places.take(MOST_ON_WAY).map { toResult(it.place) }
					show()
				}
			}
			return
		}
		page.nearby.find(kind, around) { places ->
			if (isCurrent()) {
				val now = Calendar.getInstance()
				nearest = places.asSequence()
					.filter { !question.isOpenNow || page.foundPlaces.isOpen(it, now) == true }
					.take(MOST_NEAREST).map(::toResult).toList()
				show()
			}
		}
	}

	/** The places of the name around there, if no map on the phone has that part of the world. */
	private fun findInTiles(name: String) {
		asking++
		thread(name = "Tile places") {
			val places = try {
				if (page.tiles.isFor(around)) page.tiles.named(name, around) { !isCurrent() } else emptyList()
			} catch (e: IOException) {
				emptyList()
			}
			app.runInUIThread {
				asking--
				if (isCurrent()) {
					// What was typed goes before its correction
					if (places.isNotEmpty() && (tiled.isEmpty() || name == question.name)) {
						val results = places.sortedBy { MapUtils.getDistance(it.location, around) }.map(::toResult)
						tiled = NameRanking(name).rank(results).results
						tiledName = name
						show()
					}
					finish()
				}
			}
		}
	}

	@WorkerThread
	private fun askWorld(name: String): List<OnlinePlace> {
		val places = page.world.begunBy(name, page.language())
		known = known + places.filter { page.cover.has(it.location) }
		return places
	}

	private fun isCurrent(): Boolean = page.isCurrent(this)

	/** Asks on a thread of its own. A question whose text has changed by then does not go out. */
	private fun ask(pause: Long, service: Service, question: () -> List<OnlinePlace>) {
		asking++
		page.asker.execute {
			var places = emptyList<OnlinePlace>()
			var outcome = Online.ANSWERED
			val from = SystemClock.elapsedRealtime()
			try {
				if (isCurrent() && pause > 0) {
					Thread.sleep(pause)
				}
				if (!isCurrent()) {
					return@execute
				}
				places = question()
			} catch (e: UnknownHostException) {
				outcome = Online.NO_CONNECTION
			} catch (e: ConnectException) {
				outcome = Online.NO_CONNECTION
			} catch (e: IOException) {
				// Not the message, which can hold the address, and with it the text
				LOG.info("Search page: online search, ${(e as? RefusedException)?.message ?: e.javaClass.simpleName}")
				outcome = Online.NO_ANSWER
			} catch (e: InterruptedException) {
				return@execute
			}
			val millis = SystemClock.elapsedRealtime() - from
			app.runInUIThread {
				if (isCurrent()) {
					// Never the text itself: the log may be handed on
					LOG.info((if (service == Service.WORLD) "Search page: world places" else "Search page: online search") +
						", ${places.size} found in $millis ms" + (if (service == Service.POSTCODES) ", a postcode" else "") +
						if (outcome == Online.ANSWERED) "" else ", $outcome")
					onAnswer(places, service, outcome)
				}
			}
		}
	}

	private fun onAnswer(places: List<OnlinePlace>, service: Service, outcome: Online) {
		asking--
		if (service == Service.WORLD) {
			// "Paris, France": both were asked for, the whole of it and the last of it
			world = world + places.map(::toResult)
			findAtSpot()
		} else {
			online = online + places.map(::toResult)
		}
		if (service == Service.NAMES) {
			state.online = if (outcome == Online.ANSWERED && places.isEmpty()) Online.NOTHING else outcome
		}
		if (service == Service.POSTCODES && question.isAddress) {
			spot = online.firstOrNull()
			findLine(0)
		}
		show()
		finish()
	}

	/**
	 * All of it in one list, each place once. A postcode goes first, after what is at an address with one; then the kind of
	 * places that was meant, near to what was said; then a town or a sight of the world that goes by the very name; the nearest
	 * of the kind; what has the name around there, and what the phone found by it, which has all that OsmAnd's maps know of a
	 * place; what else there is in the world and online. What the phone found without the name is only for a list that would be
	 * empty.
	 */
	private fun show() {
		val news = own
		val ranking = NameRanking(searched)
		val fitting = tiled + news?.results.orEmpty().take(news?.fitting ?: 0).filter(::isWanted)
		val rest = news?.results.orEmpty().drop(news?.fitting ?: 0).filter(::isWanted)
		val (codes, places) = online.partition { (it.`object` as OnlinePlace).isPostcode }
		val lead = lead(fitting, ranking)
		val rows = Rows()
		if (question.isAddress) {
			atSpot.take(MOST_AT_ADDRESS).forEach(rows::add)
		}
		codes.forEach(rows::add)
		if (!page.isChoosing) {
			guessedKind()?.let { rows.add(kindRow(it)) }
			spotRows().forEach(rows::add)
		}
		lead?.let(rows::add)
		nearest.forEach(rows::add)
		if (!question.isAddress) {
			atSpot.forEach(rows::add)
		}
		fitting.forEach(rows::add)
		if (question.where.isEmpty() || question.isByComma) {
			world.filter { it !== lead && !(it.`object` in known && fitting.isNotEmpty()) && (!question.isByComma || ranking.fits(it)) }
				.take(MOST_OF_WORLD).forEach(rows::add)
		}
		places.forEach(rows::add)
		val named = rows.all.size
		// What the engine took each word for something in ("cafes in camden"), and anything rather than nothing
		if (named == 0 && state.quick.isEmpty()) {
			rest.take(MOST_OTHERS).forEach(rows::add)
		} else if (question.kind == null) {
			rest.filter(ranking::answers).take(MOST_OTHERS).forEach(rows::add)
		}
		// The old list stays until there is something to put in its place
		if (rows.all.isEmpty() && !isSearched && news?.finished != true) {
			return
		}
		state.results = rows.all
		state.onlineAt = named
		state.chain = if (page.isChoosing || question.kind != null || question.isByComma && lead != null) null
			else chainAtSpot() ?: chain(fitting, ranking)
		state.corrected = searched.takeIf { news?.corrected == true && rows.all.isNotEmpty() }
		if (!listed) {
			listed = true
			state.listVersion++
		}
		if (firstMillis < 0 && rows.all.isNotEmpty()) {
			firstMillis = SystemClock.elapsedRealtime() - began
		}
	}

	private fun isWanted(result: SearchResult): Boolean = !page.isChoosing || page.isPlaceOrSuggestion(result)

	/** The rows of the list, each place and each kind of places once, also where a row above the list has it. */
	private inner class Rows {
		val all = ArrayList<SearchResult>()
		private val things = HashSet<Any>()

		fun add(result: SearchResult) {
			val type = (result.`object` as? AbstractPoiType)
				?.takeIf { result.objectType == ObjectType.POI_TYPE && result.spatialResult?.referenceObject == null }
			val row = type?.let { page.kinds.of(it.keyName) }?.let(::kindRow) ?: result
			val thing = (row.`object` as? KindSearch)?.title ?: row.`object` ?: row
			if (thing in things || isQuick(row)) {
				return
			}
			things.add(thing)
			val same = all.indexOfFirst { isSame(it, row) }
			if (same < 0) {
				all.add(row)
			} else if (isFromWikipedia(all[same]) && row.`object` is OnlinePlace && !isFromWikipedia(row)) {
				// OpenStreetMap knows the address and the hours of a place, Wikipedia only what it is
				all[same] = row
			}
		}

		private fun isFromWikipedia(row: SearchResult): Boolean = (row.`object` as? OnlinePlace)?.isFromWikipedia == true

		private fun isQuick(row: SearchResult): Boolean {
			val kind = row.`object` as? KindSearch
			return state.quick.any { quick ->
				if (kind != null) (quick.result.`object` as? KindSearch)?.title == kind.title
				else isNear(quick.result, row, SAME_PLACE_METRES) && quick.text.title.equals(titleOf(row), ignoreCase = true)
			}
		}

		/**
		 * The phone can have a place as a house and as what is in it, and a place from online may have another name first;
		 * a town has its middle where each of them thinks it is.
		 */
		private fun isSame(known: SearchResult, row: SearchResult): Boolean {
			val place = row.`object` as? OnlinePlace
			if (place != null) {
				val isTown = place.zoom < PLACE_ZOOM && (known.`object` is City || known.`object` is OnlinePlace)
				return isNear(known, row, if (isTown) SAME_TOWN_METRES else SAME_PLACE_METRES)
					&& (listOf(place.name) + place.otherNames).any { NameRanking(it).isNamed(known) }
			}
			// The tiles have the Eiffel Tower too, by all of its names
			val named = known.`object` as? OnlinePlace
			if (named != null && row.`object` is Amenity) {
				return isNear(known, row, SAME_PLACE_METRES) && (listOf(named.name) + named.otherNames).any { NameRanking(it).isNamed(row) }
			}
			return row.objectType == ObjectType.HOUSE && known.`object` is Amenity && isNear(known, row, SAME_PLACE_METRES)
				&& titleOf(known).equals(titleOf(row), ignoreCase = true)
		}
	}

	private fun titleOf(result: SearchResult): String = page.texts.describe(result).title

	private fun kindRow(kind: PlaceKind): SearchResult =
		page.quickRows.result(page.quickRows.search(kind, question.isNearMe, question.isOpenNow))

	private fun isNear(a: SearchResult, b: SearchResult, metres: Double): Boolean {
		val here = a.location ?: return false
		return MapUtils.getDistance(here, b.location ?: return false) <= metres
	}

	/**
	 * A place of the world that is meant before any around here: "paris" is the city, not the hairdresser, and "eiffel"
	 * the tower. Unless the phone knows of one that is as well known: "victoria" is the station, not a state of Australia.
	 */
	private fun lead(fitting: List<SearchResult>, ranking: NameRanking): SearchResult? {
		if (question.where.isNotEmpty() && !question.isByComma) {
			return null
		}
		val best = world.firstOrNull { ranking.begins(it) && it.`object` !in known } ?: return null
		val isNamed = ranking.isNamed(best)
		val length = (best.`object` as OnlinePlace).articleLength
		if (length < (if (isNamed) TOWN_LENGTH else FAMOUS_LENGTH)) {
			return null
		}
		return best.takeIf { fitting.none { isWellKnown(it) && (!isNamed || ranking.isNamed(it)) } }
	}

	private fun isWellKnown(result: SearchResult): Boolean = when (val place = result.`object`) {
		is City -> true
		is Amenity -> !place.wikidata.isNullOrEmpty() || place.subType.orEmpty().let { "station" in it }
		else -> false
	}

	/** The kind of places that a misspelt text was for, once nothing goes by it as a name: "resturants". */
	private fun guessedKind(): PlaceKind? {
		val news = own ?: return null
		if (question.kind != null || tiled.isNotEmpty()) {
			return null
		}
		if (news.corrected) {
			page.kinds.named(searched)?.let { return it }
		}
		return if (news.finished && news.beginning == 0) page.kinds.misspelt(question.name) else null
	}

	/** "Pubs near King's Cross": a row for each place that this may be. */
	private fun spotRows(): List<SearchResult> {
		val kind = question.kind ?: return emptyList()
		return spotPlaces().map { page.quickRows.result(page.quickRows.search(kind, false, question.isOpenNow, it, question.isInside)) }
	}

	/**
	 * The places that may be meant with where the others are to be. The station and the bus stop are one. A town or a sight of
	 * the world by that name goes first where the phone knows of nothing as well known: "restaurants in Paris".
	 */
	private fun spotPlaces(): List<SearchResult> {
		val news = spots
		val ranking = NameRanking(news?.searched?.trim() ?: question.where)
		val candidates = news?.results.orEmpty().filter { page.isPlace(it) && ranking.fits(it) }
		val (close, other) = candidates.partition(::isWellKnown)
		val far = world.filter { it.`object` !in known && ranking.begins(it)
			&& (it.`object` as OnlinePlace).articleLength >= if (ranking.isNamed(it)) TOWN_LENGTH else FAMOUS_LENGTH }
		val (named, begun) = far.partition(ranking::isNamed)
		val taken = ArrayList<SearchResult>()
		for (place in (if (close.any(ranking::isNamed)) close + named else named + close) + begun + other) {
			if (taken.size < MOST_SPOTS && taken.none { isNear(it, place, SAME_SPOT_METRES) }) {
				taken.add(place)
			}
		}
		return taken
	}

	/** The name of a chain that was typed, or its beginning: a row of its own shows all of them on the map. */
	private fun chain(fitting: List<SearchResult>, ranking: NameRanking): Chain? =
		commonName(fitting.asSequence().take(MOST_OF_CHAIN).filter(ranking::begins), LEAST_CHAIN)?.let(::Chain)

	/** The same for the places of a name around another place. */
	private fun chainAtSpot(): Chain? {
		val place = spot ?: return null
		if (atSpot.size < 2 || question.isAddress || question.lines.size > 1) {
			return null
		}
		val name = commonName(atSpot.asSequence(), 2) ?: question.what.replaceFirstChar { it.titlecase() }
		return Chain(question.what, page.quickRows.titleAt(name, place, question.isInside), atSpot)
	}

	/** What most of the places are called, if that many are. */
	private fun commonName(places: Sequence<SearchResult>, least: Int): String? =
		places.mapNotNull { (it.`object` as? Amenity)?.name?.trim() }.groupBy { it.lowercase() }
			.values.maxByOrNull { it.size }?.takeIf { it.size >= least }?.first()

	private fun toResult(place: OnlinePlace): SearchResult = SearchResult().apply {
		objectType = ObjectType.LOCATION
		`object` = place
		localeName = place.name
		otherNames = place.otherNames
		location = place.location
		preferredZoom = place.zoom
	}

	private fun toResult(place: Amenity): SearchResult =
		SearchResult(SearchPhrase.emptyPhrase(app.searchUICore.core.searchSettings)).apply {
			objectType = ObjectType.POI
			`object` = place
			localeName = shownName(app, place)
			location = place.location
			preferredZoom = PLACE_ZOOM
		}

	/** The phone has had its say. */
	private fun end() {
		isSearched = true
		val all = listOfNotNull(spots, found)
		// Never the text itself: the log may be handed on
		val told = "${typed.length} letters searched in ${SystemClock.elapsedRealtime() - began} ms, " +
			"${all.sumOf { it.results.size } + if (question.isAddress) atSpot.size else 0} found" +
			(if (all.any { it.corrected }) ", spelling corrected" else "") +
			// What the wait felt like: when the list first had something in it
			if (firstMillis >= 0) ", the first after $firstMillis ms" else ""
		LOG.info("Search page: $told")
		LOG.info("Search page: parts ${all.joinToString(" || ") { it.parts }}")
		EngineReport.onSearch(told)
		show()
		finish()
	}

	/** Once the phone and the services have both had their say. The search key goes on from there. */
	private fun finish() {
		// With another text in the field by now, there is nothing to go on with
		if (asking > 0 || !isAtSpotKnown || !isSearched || !isCurrent()) {
			return
		}
		val ranking = NameRanking(searched)
		// With the map in another part of the world, those there are meant, and not those at home
		val all = tiled.ifEmpty { found?.results.orEmpty() }
		val fitting = if (tiled.isEmpty()) all.take(found?.fitting ?: 0) else all
		// The search key takes a text that is almost a kind for it: "cof"
		val kind = state.results.firstOrNull { it.`object` is KindSearch }
			?: page.kinds.nearly(question.name).takeIf { !page.isChoosing && question.where.isEmpty() }?.let(::kindRow)
		val lead = lead(fitting, ranking) ?: world.firstOrNull { ranking.isNamed(it) }
		if (submitted && !forMap && state.online == Online.OFFERED && online.isEmpty() && kind == null && lead == null
			&& atSpot.isEmpty() && all.none(ranking::answers)) {
			askForNames()
			return
		}
		state.searching = false
		if (!submitted || isDone) {
			return
		}
		isDone = true
		val postcode = online.firstOrNull { (it.`object` as OnlinePlace).isPostcode }
		val atAddress = atSpot.firstOrNull().takeIf { question.isAddress }
		val byName = atAddress ?: postcode ?: ranking.onlyMatch(all + online) ?: lead
		when {
			// The search key takes the place that was typed by its full name; of several, one is tapped
			page.isChoosing -> if (state.routePoint != null && byName != null) page.open(byName) else page.hideKeyboard()
			atAddress != null -> page.open(atAddress)
			// "Paris, France"
			question.isByComma && lead != null && fitting.none(ranking::isNamed) -> page.open(lead)
			atSpot.isNotEmpty() && fitting.none(ranking::isNamed) -> {
				// "The Shard, London" is one place, "Tesco in Camden" is several
				val place = NameRanking(question.what).onlyMatch(atSpot) ?: atSpot.first().takeIf { question.lines.size > 1 }
				if (place != null) page.open(place)
				else page.showOnMap(chainAtSpot()?.title ?: typed, atSpot, question.what, question.isOpenNow)
			}
			forMap -> page.showOnMap(searched, all)
			postcode != null -> page.open(postcode)
			// Of the kind that was meant rather than what has all of its letters somewhere
			kind != null && fitting.none(ranking::isNamed) -> page.open(kind)
			lead != null && fitting.none(ranking::isNamed) -> page.open(lead)
			!state.online.isAsked && all.isNotEmpty() -> page.showOnMap(searched, all, isOpenNow = question.isOpenNow)
			// The phone had no answer: what it found all the same is not for the map
			else -> (byName ?: online.singleOrNull())?.let { page.open(it) } ?: page.hideKeyboard()
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SearchPage::class.java)
		/** A postcode is asked for online when no key has followed for this long, and the places of the world. */
		const val POSTCODE_PAUSE_MILLIS = 300L
		const val WORLD_PAUSE_MILLIS = 250L
		/** Two letters are the beginning of anything. */
		const val LEAST_IN_TILES = 3
		/** A place from online this near a place of the same name on the phone is that place. */
		const val SAME_PLACE_METRES = 300.0
		const val SAME_TOWN_METRES = 8000.0
		const val SAME_SPOT_METRES = 1000.0
		const val PLACE_ZOOM = 16
		const val LEAST_SPOT = 3
		const val MOST_SPOTS = 4
		const val MOST_AT_SPOT = 50
		const val MOST_AT_ADDRESS = 5
		/** How far from the middle of a postcode a place of it is, in the country at most, and from that of a town. */
		const val POSTCODE_METRES = 1500.0
		const val TOWN_METRES = 12_000.0
		const val MOST_NEAREST = 6
		const val MOST_ON_WAY = 30
		const val MOST_OF_WORLD = 3
		const val MOST_OTHERS = 5
		const val LEAST_CHAIN = 3
		const val MOST_OF_CHAIN = 50
		/** The length of Wikipedia's article on a place that goes before those nearby: by its full name, by its beginning. */
		const val TOWN_LENGTH = 20_000
		const val FAMOUS_LENGTH = 60_000
	}
}
