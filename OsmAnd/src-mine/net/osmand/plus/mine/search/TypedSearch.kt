package net.osmand.plus.mine.search

import android.os.SystemClock
import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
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
 * One search of the page: it asks the maps on the phone and the services online for a text, and shows what they have found
 * so far as one list, which [SearchList] makes of it.
 *
 * The phone looks at once, and shows what it finds as it finds it: places of the name that was typed, or, for a kind of
 * places, the nearest ones, and the places that these are to be near to ("pubs near King's Cross"). A name can have such a
 * place after it as well ("Tesco in Camden"), if the whole of it is none, and an address is looked for around its postcode.
 * With the map in a part of the world that no map on the phone has, the places there come from the tiles of the map. Once
 * the typing has paused, a postcode is asked for online, and so are the well-known places of the world that a name may be
 * the beginning of. Addresses and all other names are asked for only when somebody asks for them ([askForNames]), or when
 * the text was sent off with the search key and nothing else has that name.
 */
internal class TypedSearch(private val page: SearchPage, private val text: String, private val submitted: Boolean) {

	private enum class Service { NAMES, POSTCODES, WORLD }

	private val app = page.app
	private val state = page.state
	private val services = page.services
	private val typed = text.trim()
	private val question = page.questions.read(typed)
	private val around = page.lastFix.let { fix -> fix.get()?.takeIf { question.isNearMe } ?: fix.origin() }
	private val above = state.quick.map { RowAbove(it.text.title, it.result) }
	private val began = SystemClock.elapsedRealtime()

	/** What the phone is asked for: the name without the words around it. The space tells that its last word is complete. */
	private val name = if (question.name.isEmpty() || question.name == typed) text else question.name + if (submitted) " " else ""

	private val finds = Finds()
	private var isAtSpotKnown = !question.isAddress

	/** The place that the nearest of a kind are looked for around. */
	private var nearestTo: SearchResult? = null

	/** How many questions are out. */
	private var asking = 0
	private var isSearched = false
	private var firstMillis = -1L
	private var listed = false
	private var isDone = false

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
		if (services.isOn && page.world.takes(name)) {
			ask(if (submitted) 0 else WORLD_PAUSE_MILLIS, Service.WORLD) { askWorld(inLongWords(name)) }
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
			finds.found = news
			show()
			if (news.finished) {
				if (news.corrected && finds.tiled.isEmpty() && services.isOn) {
					findInTiles(news.searched.trim())
				}
				// "Pizza Soho" is no name: then it is pizza in Soho. "10 Downing Street, London" is none either, but all of it was found
				val isAnswered = news.beginning > 0 || question.isByComma && question.what.any { it.isDigit() }
					&& news.best.any(NameRanking(news.searched)::answers)
				if (question.where.length >= LEAST_SPOT && finds.spots == null && !isAnswered) findSpots() else end()
			}
		}
	}

	private fun findSpots() {
		if (question.isByComma && finds.world.any { NameRanking(question.name).fits(it) }) {
			// "Paris, France"
			end()
			return
		}
		if (question.what.isNotEmpty() && (question.isByComma || !submitted)) {
			askForWorld(question.where)
		}
		// Soho of "Soho, London"
		page.finder.find(question.where.substringBefore(',') + if (submitted) " " else "", around, typing = !submitted) { news ->
			finds.spots = news
			show()
			if (news.finished) {
				if (finds.found == null && list().spotPlaces.isEmpty()) {
					findNames()
				} else {
					findAtSpot()
					end()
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
		if (question.kind != null && !page.isChoosing) {
			if (place !== nearestTo) {
				nearestTo = place
				findNearest(question.kind, place.location)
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
			finds.atSpot = places.filter { result -> page.isPlace(result)
				// "10 Downing Street London": the town is no part of the name, and is not what is meant
				&& (if (question.isAddress) result.`object` !is City && (ranking.fits(result) || ranking.answers(result)) else ranking.fits(result))
				&& (reach == null || MapUtils.getDistance(result.location, at) <= reach) }
				.sortedBy { MapUtils.getDistance(it.location, from) }.take(MOST_AT_SPOT)
			if (finished && finds.atSpot.isEmpty() && index < question.lines.lastIndex) {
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
				if (isCurrent() && finds.spot === place) {
					if (places != null) {
						tell(places.map(::toResult), line, true)
					} else {
						page.finder.find("$line ", from) { tell(it.best, it.searched, it.finished) }
					}
				}
			}
		}
	}

	/** Google Maps lists the next cafés under "Coffee", and so does this: they are there before the names are. */
	private fun findNearest(kind: PlaceKind, spot: LatLon? = null) {
		fun tell(places: List<Amenity>, most: Int) {
			val now = Calendar.getInstance()
			finds.nearest = places.asSequence().filter { !question.isOpenNow || page.foundPlaces.isOpen(it, now) == true }
				.take(most).map(::toResult).toList()
			show()
		}
		if (spot == null && page.isAlongRoute && !question.isNearMe) {
			page.routeSearch.ofKind(kind) { places ->
				if (isCurrent()) {
					page.onWay = places.associate { it.place to whereOnWay(app, it) }
					tell(places.map { it.place }, MOST_ON_WAY)
				}
			}
		} else {
			page.nearby.find(kind, spot ?: around) { places ->
				if (isCurrent()) {
					tell(places, MOST_NEAREST)
				}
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
					if (places.isNotEmpty() && (finds.tiled.isEmpty() || name == question.name)) {
						val results = places.sortedBy { MapUtils.getDistance(it.location, around) }.map(::toResult)
						finds.tiled = NameRanking(name).rank(results).results
						finds.tiledName = name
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
		finds.known = finds.known + places.filter { page.cover.has(it.location) }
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
			finds.world = finds.world + places.map(::toResult)
			findAtSpot()
		} else {
			finds.online = finds.online + places.map(::toResult)
		}
		if (service == Service.NAMES) {
			state.online = if (outcome == Online.ANSWERED && places.isEmpty()) Online.NOTHING else outcome
		}
		if (service == Service.POSTCODES && question.isAddress) {
			finds.spot = finds.online.firstOrNull()
			findLine(0)
		}
		show()
		finish()
	}

	private fun list() = SearchList(question, around, finds, page.kinds, page.quickRows, above, page.isChoosing)

	private fun show() {
		val list = list()
		val rows = list.rows
		// The old list stays until there is something to put in its place
		if (rows.isEmpty() && !isSearched && finds.found?.finished != true) {
			return
		}
		state.results = rows
		state.onlineAt = list.onlineAt
		state.chain = list.chain
		state.corrected = list.searched.takeIf { list.isCorrected && rows.isNotEmpty() }
		if (!listed) {
			listed = true
			state.listVersion++
		}
		if (firstMillis < 0 && rows.isNotEmpty()) {
			firstMillis = SystemClock.elapsedRealtime() - began
		}
	}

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
		val all = listOfNotNull(finds.spots, finds.found)
		// Never the text itself: the log may be handed on
		val told = "${typed.length} letters searched in ${SystemClock.elapsedRealtime() - began} ms, " +
			"${all.sumOf { it.likely } + if (question.isAddress) finds.atSpot.size else 0} found" +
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
		val choice = if (submitted && !isDone) list().choose(state.online) else Choice.None
		if (choice is Choice.AskOnline) {
			askForNames()
			return
		}
		state.searching = false
		if (!submitted || isDone) {
			return
		}
		isDone = true
		when {
			// A point of a route is taken by its full name, home and work only by a tap
			page.isChoosing -> if (state.routePoint != null && choice is Choice.Open) page.open(choice.result) else page.hideKeyboard()
			choice is Choice.Open -> page.open(choice.result)
			choice is Choice.ShowAll -> page.showOnMap(choice.title, choice.results, choice.name, question.isOpenNow)
			else -> page.hideKeyboard()
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(SearchPage::class.java)
		/** A postcode is asked for online when no key has followed for this long, and the places of the world. */
		const val POSTCODE_PAUSE_MILLIS = 300L
		const val WORLD_PAUSE_MILLIS = 250L
		/** Two letters are the beginning of anything. */
		const val LEAST_IN_TILES = 3
		const val LEAST_SPOT = 3
		const val PLACE_ZOOM = 16
		const val MOST_AT_SPOT = 50
		/** How far from the middle of a postcode a place of it is, in the country at most, and from that of a town. */
		const val POSTCODE_METRES = 1500.0
		const val TOWN_METRES = 12_000.0
		const val MOST_NEAREST = 6
		const val MOST_ON_WAY = 30
	}
}
