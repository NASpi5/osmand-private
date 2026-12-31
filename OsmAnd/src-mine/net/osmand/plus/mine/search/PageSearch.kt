package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.plus.mine.engine.EngineReport
import net.osmand.plus.mine.isSurelyOnline
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** The searches of the page: on the maps of the phone, around where that is, with their results in the page's list. */
internal class PageSearch(private val page: SearchPage) : SearchHost {

	private val app = page.app
	private val state = page.state

	override val kinds: PlaceKinds get() = page.kinds
	override val questions: Questions get() = page.questions
	override val ways: Ways get() = page.ways
	override val words: SearchWords get() = page.quickRows
	override val services: OnlineSearch get() = page.services
	override val world: WorldPlaces get() = page.world
	override val photon: Photon get() = page.photon
	override val above: List<RowAbove> get() = state.quick.map { RowAbove(it.text.title, it.result, it.number) }
	override val isChoosing: Boolean get() = page.isChoosing
	override val mayTell: Boolean get() = isToBeTold(state.text.text)
	override var online: Online
		get() = state.online
		set(online) {
			state.online = online
			waitFor(online)
		}
	override var isSearching: Boolean by state::searching
	override val isOnline: Boolean get() = isSurelyOnline(app)

	/** The text that the list is for. */
	private var shown = ""

	override fun onTrouble(trouble: Online?) {
		state.trouble = trouble
		waitFor(trouble)
	}

	/** What could not be asked for is once there is a connection. */
	private fun waitFor(outcome: Online?) {
		if (outcome == Online.NO_CONNECTION) {
			page.backOnline.follow(true)
		}
	}

	override fun onNothingHere() {
		if (shown != state.text.text.trim()) {
			state.results = emptyList()
			state.onlineAt = 0
			state.chain = null
			state.corrected = null
		}
	}

	override fun around(isNearMe: Boolean): LatLon = page.lastFix.let { fix -> fix.get()?.takeIf { isNearMe } ?: page.spot ?: fix.origin() }

	override val middle: LatLon get() = app.osmandMap.mapView.let { LatLon(it.latitude, it.longitude) }

	override fun language(): String = page.language()

	override fun isCurrent(search: TypedSearch): Boolean = page.isCurrent(search)

	override fun post(block: () -> Unit) {
		app.runInUIThread { block() }
	}

	override fun ask(pause: Long, question: () -> Unit) {
		page.asker.schedule(Runnable { question() }, pause, TimeUnit.MILLISECONDS)
	}

	override fun known(name: String, around: LatLon): List<KnownPlace> = page.known.places.named(name, around)

	/** On a trip those along its route are meant. */
	override fun knownOf(kind: PlaceKind, around: LatLon, within: Double?): List<KnownPlace> = page.known.places.let { known ->
		if (within == null && page.isAlongRoute) emptyList() else known.ofKind(kind, around, within) }

	override fun chain(name: String): String? = page.known.places.chain(name)

	override fun isLate(search: TypedSearch) = page.isLate(search)

	override fun find(name: String, around: LatLon, typing: Boolean, corrects: Boolean, onFound: (Found) -> Unit) =
		page.finder.find(name, around, typing, corrects, onFound)

	override fun findNearest(kind: PlaceKind, wishes: Set<Wish>, spot: LatLon?, isNearMe: Boolean,
		onFound: (places: List<Amenity>, isOnWay: Boolean) -> Unit) {
		val now = Calendar.getInstance()
		fun has(place: Amenity) = wishes.isEmpty() || page.foundPlaces.has(place, wishes, now)
		if (spot == null && page.isAlongRoute && !isNearMe) {
			page.routeSearch.ofKind(kind) { places ->
				page.onWay = places.associateBy { it.place }
				onFound(places.map { it.place }.filter(::has), true)
			}
		} else {
			page.nearby.find(kind, spot ?: around(isNearMe), if (wishes.isEmpty()) null else ::has) { places -> onFound(places.filter(::has), false) }
		}
	}

	override fun findInTiles(name: String, at: LatLon, isCancelled: () -> Boolean): List<Amenity>? =
		if (page.tiles.isFor(at)) page.tiles.named(name, at, isCancelled) else null

	override fun toResult(place: Amenity): SearchResult =
		SearchResult(SearchPhrase.emptyPhrase(app.searchUICore.core.searchSettings)).apply {
			objectType = ObjectType.POI
			`object` = place
			localeName = shownName(app, place)
			location = place.location
			preferredZoom = PLACE_ZOOM
		}

	override fun ownPlace(name: String): SearchResult? = page.ownPlace(name)

	override fun show(list: SearchList, corrected: String?, isFirst: Boolean) {
		shown = state.text.text.trim()
		state.results = list.rows
		state.isOld = false
		state.onlineAt = list.onlineAt
		state.chain = list.chain
		state.chainAt = list.chainAt
		state.corrected = corrected
		if (isFirst && !page.isTakenUp) {
			state.listVersion++
		}
	}

	override fun carryOut(choice: Choice, wishes: Set<Wish>) {
		when {
			// A point of a route is taken by its full name, home and work only by a tap
			page.isChoosing -> if (!page.isOwnChosen && choice is Choice.Open) page.open(choice.result) else page.hideKeyboard()
			choice is Choice.Open -> page.open(choice.result)
			// Its rows tell in which part of the town each High Street is, and pins do not
			choice is Choice.ShowAll && choice.isToTell -> page.hideKeyboard()
			choice is Choice.ShowAll -> page.showOnMap(choice.title, choice.results, choice.name, wishes)
			else -> page.hideKeyboard()
		}
	}

	override fun again(text: String, submitted: Boolean, began: Long) = page.again(text, submitted, began)

	override fun report(told: String, parts: String) {
		LOG.info("Search page: $told")
		LOG.info("Search page: parts $parts")
		EngineReport.onSearch(told)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PageSearch::class.java)
		const val PLACE_ZOOM = 16
	}
}
