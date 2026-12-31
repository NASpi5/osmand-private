package net.osmand.plus.mine.directions

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.BackOnline
import net.osmand.plus.mine.distanceText
import net.osmand.plus.mine.map.keptComposeView
import net.osmand.plus.mine.privacy.noConnectionText
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.transit.TripTime
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.routepreparationmenu.AddPointBottomSheetDialog
import net.osmand.plus.routepreparationmenu.ChooseRouteFragment
import net.osmand.plus.routepreparationmenu.RequiredMapsController
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.router.MissingMapsCalculationResult
import java.util.Date
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * A way to go, in words. [hours]: when one is there, and when one leaves if that is not now. [aside]: the one of them that is not given.
 * [rank]: how it does among the others, and what speaks for it beside them, null without any; [via]: the road that tells it from them.
 * [isRoute]: it is the one that is chosen. [traffic]: null where nobody tells of it. [roads]: what they are like by bicycle.
 */
class RouteLine(val way: RouteWay, val isRoute: Boolean, val seconds: Int, val distance: String, val hours: String, val aside: String,
	val rank: String?, val via: String?, val traffic: WayTraffic?, val roads: String?) {

	/** The same way, once it is the chosen one or no longer. */
	fun asRoute(isRoute: Boolean) = RouteLine(way, isRoute, seconds, distance, hours, aside, rank, via, traffic, roads)

	/** How many lines it has in the list. */
	val height: Int get() = if (isRoute) 0 else 1 + (if (rank == null && via == null) 0 else 1) + (if (roads == null) 0 else 1) + if (traffic?.about == null) 0 else 1
}

/**
 * Why there is no way to list, and what can be done about it: one thing first, and perhaps something [instead]. [note]: what one has to know of that before. It stands
 * under the buttons in small print: they are to be in view as the sheet comes up, however much there is to say. [isWayMissing]: it was looked for, and there might be one
 * if less was to be avoided.
 */
class RouteTrouble(val title: String, val about: String, val action: String, @DrawableRes val icon: Int = R.drawable.mine_ic_directions, val instead: Instead? = null,
	val note: String = "", val isWayMissing: Boolean = false, val act: () -> Unit) {

	class Instead(val action: String, @DrawableRes val icon: Int, val act: () -> Unit)

	/** It says the same, and offers the same. */
	fun isAs(other: RouteTrouble): Boolean = title == other.title && about == other.about && action == other.action && note == other.note && instead?.action == other.instead?.action
}

/** What the list of ways shows. */
class RouteListState {
	var lines by mutableStateOf(emptyList<RouteLine>())
	/** The route is being worked out. The lines are those of the one before it, by another mode perhaps, or none. */
	var finding by mutableStateOf(false)
	/** It takes long enough for that to be shown. Most routes are there before anybody would notice. */
	var isLate by mutableStateOf(false)
	var trouble by mutableStateOf<RouteTrouble?>(null)
	var climb by mutableStateOf<RouteClimb?>(null)
	/** What one rides on, by bicycle. Null for all others. */
	var roads by mutableStateOf<WayRoads?>(null)
	var steps by mutableStateOf(emptyList<RouteStep>())
	/** All the steps are listed, however many. */
	var allSteps by mutableStateOf(false)
	/** The sheet is down: nothing of the list is to be seen. */
	var isLow by mutableStateOf(false)
	/** The times are without the traffic, and would not be with a key for it. */
	var lacksTraffic by mutableStateOf(false)
	/** The way is from a server, see [OnlineWays], and so many maps are missing for the phone to find it itself. */
	var isTold by mutableStateOf(false)
	var lacking by mutableStateOf("")
	/** Somebody tells how the traffic will be at another time. */
	var knowsLater by mutableStateOf(false)
	/** And what the chosen way takes at the hours around the time that the trip is planned for. */
	var hasHours by mutableStateOf(false)
	var night by mutableStateOf(false)
}

/**
 * The ways to go in OsmAnd's directions sheet, as Google Maps has them: the one that is chosen in short on the sheet itself
 * ([DirectionsSheet]), the others under it, where a tap takes one of them; then what the hills are like, for a bicycle and on
 * foot, and the steps. OsmAnd's card shows one route, its distance first, with a chart of its heights for cars as well.
 *
 * [chooseStart]: where the trip begins is asked for. [askTrafficKey]: and the key that TomTom tells of the traffic for.
 */
class RouteList(private val activity: MapActivity, private val routes: OtherRoutes, private val online: OnlineWays, private val tomtom: TomTom, private val planned: PlannedTimes,
	val asked: AskedTime, val options: WayOptions, private val mapFit: MapFit, private val chooseStart: () -> Unit, private val askTrafficKey: () -> Unit) {

	val state = RouteListState()

	/** The map is to show the ways as they are now: they are new. For the sheet to do once it knows how high it is. */
	var wantsFit = false

	private val app = activity.getApp()
	private val routing: RoutingHelper get() = app.routingHelper
	private val steps = RouteSteps(app)
	private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "Route list") }
	private val main = Handler(Looper.getMainLooper())
	private val card = RouteListCard(activity, this)
	private val view = lazy { keptComposeView(activity) { RouteListUi(this) } }

	/** The route whose hills and steps are in the list, or on their way into it, and what is known of it once they are there. */
	private var told: RouteCalculationResult? = null
	private var toldEnd = ""
	private var facts: WayFacts? = null

	/** The maps that it would take to find that route on the phone, for OsmAnd's page of them. */
	private var maps: MissingMapsCalculationResult? = null

	/** Where the trip in the list ends, and where it begins. */
	private var end: LatLon? = null
	private var start: Location? = null

	/** A route was being worked out since the list was last without trouble: what went wrong was that one. */
	private var began = false

	/** The way of travelling that there was none for. */
	private var troubleMode: ApplicationMode? = null

	/** A server was to be asked for the way and could not be. */
	private val backOnline = BackOnline(app, activity.lifecycle, ::findMissed)
	private val again = Runnable { if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) findMissed() else findMissedLater() }

	private val late = Runnable { state.isLate = state.finding }
	private val giveUp = Runnable { giveUp() }

	/** The card for the sheet. Null on a trip along a track, of which OsmAnd's own card knows more. */
	fun card(night: Boolean): BaseCard? {
		state.night = night
		refresh()
		return if (routing.currentGPXRoute == null) card else null
	}

	/** Lists the ways as they are now. */
	fun refresh() {
		// Without a destination the directions are being left: what they say stays on their sheet while that goes
		val to = routing.finalLocation ?: return
		val from = routing.lastFixedLocation
		if (end != to || isElsewhere(from)) {
			// Another trip: the last one says nothing about it
			end = to
			began = false
			forget()
			state.trouble = null
		}
		start = from
		val route = routing.route
		if (!route.isCalculated) {
			find()
			return
		}
		found()
		val ways = routes.ways.takeIf { ways -> ways.any { it.route === route } } ?: listOf(RouteWay.of(route))
		val fastest = ways.minOf { planned.costOf(it.route) }
		val before = state.lines.size
		val high = state.lines.sumOf { it.height }
		state.lines = ways.map { line(it, it.route === route, ways.size > 1, fastest) }
		val isByCar = TrafficTimes.isByCar(route)
		val lacksTraffic = !tomtom.hasKey && isByCar
		val hasHours = planned.hasHours(route)
		state.knowsLater = isByCar && tomtom.canTell
		state.isTold = online.hasTold(route)
		if (state.lacksTraffic != lacksTraffic || state.hasHours != hasHours || state.lines.sumOf { it.height } != high) {
			state.lacksTraffic = lacksTraffic
			state.hasHours = hasHours
			fitSheet()
		}
		if (told !== route) {
			// Also one of the ways that the map shows already: it stays as it is then, see MapFit
			wantsFit = true
			told = route
			facts = null
			tell(route)
		} else {
			if (state.lines.size != before) {
				fitSheet()
				wantsFit = true
			}
			if (endName != toldEnd) {
				tell(route)
			}
		}
	}

	/** What the place is called that the way leads to. Empty while that is looked up. */
	private val endName: String get() = app.targetPointsHelper.pointToNavigate?.let { if (it.isSearchingAddress(app)) "" else it.onlyName }.orEmpty()

	/** Nothing is listed any more. */
	private fun forget() {
		told = null
		facts = null
		state.lines = emptyList()
		state.steps = emptyList()
		state.climb = null
		state.roads = null
	}

	private fun isElsewhere(from: Location?): Boolean {
		val before = start ?: return false
		return from != null && before.distanceTo(from) > MOVED_METRES
	}

	/** There is no route now: one is being worked out, is about to be, or was not found. */
	private fun find() {
		main.removeCallbacks(giveUp)
		val isUnderWay = routing.isRouteBeingCalculated
		if (isUnderWay) {
			began = true
			if (troubleMode != routing.appMode) {
				// OsmAnd tries again by itself now and then: what was wrong stays there until something else is known
				state.trouble = null
			}
		} else if (state.trouble != null && !began) {
			// It is said already why there is none, and nothing more is on its way
			return
		}
		if (!state.finding) {
			state.finding = true
			main.postDelayed(late, LATE_MILLIS)
		}
		if (isUnderWay) {
			return
		}
		if (routing.route.hasMissingMaps()) {
			// Not while OsmAnd puts its cards on the sheet: it does that anew then
			main.post(giveUp)
		} else if (began && routing.lastRouteCalcErrorShort != null) {
			giveUp()
		} else {
			// Between two attempts, or nothing is being done at all
			main.postDelayed(giveUp, IDLE_MILLIS)
		}
	}

	private fun found() {
		main.removeCallbacks(late)
		main.removeCallbacks(giveUp)
		began = false
		state.finding = false
		state.isLate = false
		state.trouble = null
		backOnline.follow(false)
		main.removeCallbacks(again)
	}

	/** Says why there is no way, in place of the list. */
	private fun giveUp() {
		if (routing.route.isCalculated || routing.isRouteBeingCalculated || routing.finalLocation == null || !routing.isRoutePlanningMode) {
			return
		}
		main.removeCallbacks(late)
		began = false
		state.finding = false
		state.isLate = false
		forget()
		val before = state.trouble
		val trouble = if (routing.lastFixedLocation != null) noWay() else RouteTrouble(app.getString(R.string.mine_way_no_start), app.getString(R.string.mine_way_no_start_about),
			app.getString(R.string.mine_choose_start), act = chooseStart)
		state.trouble = trouble
		troubleMode = routing.appMode
		val isMissed = failure == OnlineWays.Failure.NO_CONNECTION || failure == OnlineWays.Failure.NO_ANSWER
		backOnline.follow(isMissed)
		if (isMissed) findMissedLater() else main.removeCallbacks(again)
		if (before == null || !before.isAs(trouble)) {
			// The sheet makes room for it
			activity.mapRouteInfoMenu.updateMenu()
		}
	}

	/** Why a server has no way either, if one was asked. */
	private val failure: OnlineWays.Failure?
		get() = if (online.isOn) routing.finalLocation?.let { online.failureOf(routing.appMode, it) } else null

	private fun tryAgain() = routing.onSettingsChanged(true)

	private fun findMissed() {
		if (!routing.isRoutePlanningMode) {
			// The directions were left meanwhile
			backOnline.follow(false)
		} else if (state.trouble != null && !routing.isPublicTransportMode && !routing.isRouteBeingCalculated) {
			LOG.info("Directions: the way is asked for again")
			tryAgain()
		}
	}

	/** The server had too much to do, or was not to be reached though the phone is online: nobody should have to tap until it answers. */
	private fun findMissedLater() {
		main.removeCallbacks(again)
		if (routing.isRoutePlanningMode) {
			main.postDelayed(again, AGAIN_MILLIS)
		}
	}

	/**
	 * The phone has found no way, most often because the trip leads over parts of the world that it has no map of, or an old one: OsmAnd's page has them to download. A server has found
	 * none either, or was not asked because somebody has switched that off: it can be with one tap.
	 */
	private fun noWay(): RouteTrouble {
		val mode = routing.appMode
		val missing = routing.route.missingMapsCalculationResult?.takeIf { it.hasMissingMaps() }
		val lacking = missing?.getMissingMaps().orEmpty()
		val names = inWords(namesOf(missing))
		val failure = failure
		LOG.info("Directions: the phone finds no way, ${lacking.size} maps are missing; online: ${if (!online.isOn) "off" else failure ?: "not asked"}")
		val download = missing?.let { RouteTrouble.Instead(app.getString(R.string.mine_way_get_maps), R.drawable.mine_ic_download, ::getMaps) }
		val again = RouteTrouble.Instead(app.getString(R.string.mine_way_try_again), R.drawable.mine_ic_refresh, ::tryAgain)
		// The door that the app goes online by may be what keeps the question in
		val shut = failure?.takeIf { it == OnlineWays.Failure.NO_CONNECTION }?.title?.let { usual -> noConnectionText(app, usual).takeIf { it != usual } }
		val title = app.getString(when {
			shut != null -> shut
			failure != null -> failure.title
			missing == null -> R.string.mine_way_not_found
			lacking.isEmpty() -> R.string.mine_way_old_maps
			else -> R.string.mine_way_no_maps
		})
		val needed = when {
			missing == null -> if (failure == null) routing.lastRouteCalcErrorShort.orEmpty() else ""
			names.isEmpty() -> app.getString(R.string.route_calculation_missing_maps_desc)
			else -> app.getString(if (failure == null) R.string.mine_way_no_maps_about else R.string.mine_ways_maps_about, names)
		}
		val isOffered = !online.isOn && online.canFind(mode)
		val about = listOf(failure?.let { app.getString(it.about, distanceText(app, online.mostMetres(mode))) }.orEmpty(), if (shut != null) app.getString(R.string.mine_door_about) else "", needed)
			.filter { it.isNotEmpty() }.joinToString("\n\n")
		val ask = if (isOffered) RouteTrouble.Instead(app.getString(R.string.mine_ways_find), R.drawable.mine_ic_globe, ::askOnline) else null
		// The first one that can help goes first. A server that has said no says so again
		val all = if (failure != null && !failure.isPassing) listOf(download ?: again) else listOfNotNull(ask, if (failure != null || download == null) again else null, download)
		return RouteTrouble(title, about, all[0].action, all[0].icon, all.getOrNull(1), if (isOffered) app.getString(R.string.mine_ways_offer) else "", isWayMissing = shut == null, act = all[0].act)
	}

	private fun namesOf(missing: MissingMapsCalculationResult?): List<String> =
		(missing?.getMissingMaps().orEmpty() + missing?.getMapsToUpdate().orEmpty()).map { it.localeName }.distinct()

	/** "East Midlands, North East England". A way through half of Europe needs a dozen maps: OsmAnd's page lists them all. */
	private fun inWords(names: List<String>): String =
		if (names.size <= MOST_NAMES) names.joinToString(", ") else app.getString(R.string.mine_names_and_more, names.take(MOST_NAMES - 1).joinToString(", "), names.size - MOST_NAMES + 1)

	private fun askOnline() {
		LOG.info("Directions: ways are looked for online from now on")
		online.isOn = true
		tryAgain()
	}

	/** OsmAnd's page with the maps for the trip. */
	private fun getMaps() {
		app.settings.setStopOnMissingMaps(true)
		RequiredMapsController.showDialog(activity)
	}

	/** The maps for a way that a server has found: with them the phone finds the next one itself. */
	fun getMapsForWay() {
		maps?.let { routing.route.setMissingMapsCalculationResult(it) } ?: return
		getMaps()
	}

	/** The phone has other maps than before: perhaps it finds the way itself now. */
	fun mapsCame() {
		if (routing.finalLocation == null || routing.isPublicTransportMode) {
			return
		}
		if (!routing.isFollowingMode || !routing.route.isCalculated) {
			if (!routing.route.isCalculated || online.hasTold(routing.route)) {
				LOG.info("Directions: the maps are others now, the way is looked for anew")
				tryAgain()
			}
		} else if (state.lacking.isNotEmpty()) {
			// The way that is followed stays. The next one is the phone's, if it knows the roads by now
			maps = null
			state.lacking = ""
			fitSheet()
		}
	}

	/** OsmAnd's sheet measures its cards when it is told to: after ours has become higher or lower. */
	private fun fitSheet() = card.setLayoutNeeded()

	/** What the sheet is to fit into the map above it, where OsmAnd would fit the route: all the ways. */
	fun rect(route: QuadRect): QuadRect {
		val ways = routes.ways
		if (ways.size < 2) {
			return route
		}
		return QuadRect(route).also { part -> ways.forEach { it.widen(part) } }
	}

	private fun line(way: RouteWay, isRoute: Boolean, amongOthers: Boolean, fastest: Int): RouteLine {
		// On the way, what is left of it
		val following = routing.isFollowingMode && isRoute
		val seconds = if (following) routing.leftTime else planned.secondsOf(way.route)
		val metres = if (following) routing.leftDistance else way.metres
		val cost = planned.costOf(way.route)
		val slower = ((cost - fastest) / 60f).roundToInt()
		val now = System.currentTimeMillis()
		val time = planned.time
		val given = time?.at?.time ?: now
		val leaves = if (time?.arriving == true) given - seconds * 1000L else given
		// What should have begun by now begins now
		val isOver = leaves < now - OVER_MILLIS
		val rank = when {
			isOver && time?.arriving == true -> app.getString(R.string.mine_way_too_late, timeAndDay(activity, Date(given)))
			// Of one that is closed there is nothing else to say
			!amongOthers || planned.isClosed(way.route) -> null
			cost == fastest -> app.getString(R.string.mine_way_fastest)
			slower == 0 -> app.getString(R.string.mine_way_as_fast)
			else -> app.getString(R.string.mine_way_slower, tripTime(app, slower * 60))
		}
		val start = Date(if (isOver) now else leaves)
		val end = Date(start.time + seconds * 1000L)
		val arrives = timeBeside(activity, end, start)
		val isLater = time != null && !isOver
		val roads = (way.facts ?: facts.takeIf { told === way.route })?.roads
		val isByBicycle = isByBicycle(way.route.appMode)
		return RouteLine(way, isRoute, seconds, distanceText(app, metres),
			if (isLater) "${timeAndDay(activity, start)} – $arrives" else app.getString(R.string.mine_way_arrive, arrives),
			if (isLater && time?.arriving == true) app.getString(R.string.mine_way_leave, timeBeside(activity, start, end)) else arrives,
			inOne(rank, way.mark?.let { app.getString(it.title) }),
			inOne(way.via?.let { app.getString(R.string.mine_way_via, it) }, if (way.hasTolls) app.getString(R.string.mine_way_tolls) else null,
				if (way.hasFerry) app.getString(R.string.mine_way_ferry) else null, if (roads == null || isByBicycle) null else roughParts(roads)),
			planned.wordsFor(way.route, app), if (roads == null || !isByBicycle) null else byBicycle(roads))
	}

	private fun inOne(vararg parts: String?): String? = parts.filterNotNull().joinToString(" · ").ifEmpty { null }

	/** What a car or a walker has to know of the roads beforehand. */
	private fun roughParts(roads: WayRoads): String? = inOne(if (roads.stairs > 0) app.getString(R.string.mine_way_stairs) else null,
		if (roads.unpaved >= LEAST_UNPAVED_METRES) app.getString(R.string.mine_way_unpaved, distanceText(app, roads.unpaved.toInt())) else null)

	/** "Stairs · 45% cycle lanes · 0.6 mi main roads": the stairs first, since the line may be cut where it ends. */
	private fun byBicycle(roads: WayRoads): String {
		val lanes = percent(roads.share(Ride.LANE))
		val both = percent(roads.shareOnLanesOrPaths)
		return listOfNotNull(if (roads.stairs > 0) app.getString(R.string.mine_way_stairs) else null, when {
			both == 0 -> app.getString(R.string.mine_way_no_lanes)
			lanes == 0 || both - lanes >= MANY_PATHS -> app.getString(R.string.mine_way_lanes_paths, both)
			else -> app.getString(R.string.mine_way_lanes, lanes)
		}, roads.metres(Ride.MAIN_ROAD).takeIf { it >= LEAST_MAIN_ROAD_METRES }?.let { app.getString(R.string.mine_way_main_roads, distanceText(app, it.toInt())) }).joinToString(" · ")
	}

	/** Under the bar of the roads: what slows a bicycle down. */
	fun hurdles(roads: WayRoads): String? = inOne(
		if (roads.pushed >= LEAST_PUSHED_METRES) app.getString(R.string.mine_way_push, distanceText(app, roads.pushed.toInt())) else null,
		if (roads.stairs > 0) app.resources.getQuantityString(R.plurals.mine_way_flights, roads.stairs, roads.stairs) else null,
		if (roads.unpaved >= LEAST_PUSHED_METRES) app.getString(R.string.mine_way_unpaved, distanceText(app, roads.unpaved.toInt())) else null)

	/** The map knows the way's roads, or will in a moment: by bicycle there is a line on them, which keeps its room until then. */
	val hasRoads: Boolean get() = isByBicycle(routing.appMode) && !online.hasTold(routing.route)

	/** How long the chosen way takes at other hours, once those were asked about. */
	val hours: List<PlannedTimes.Hour> get() = state.lines.firstOrNull { it.isRoute }?.let { planned.hoursOf(it.way.route) }.orEmpty()

	/** Somebody looks at those. */
	fun askHours() {
		state.lines.firstOrNull { it.isRoute }?.let { planned.askHours(it.way.route) }
	}

	/** At one of them, then. */
	fun take(hour: PlannedTimes.Hour) = asked.ask(TripTime(hour.at, asked.time.arriving))

	/**
	 * The hills and the steps take a moment longer on a long route: they come after it, and those of the route
	 * before it stay until then, so that the sheet does not shrink and grow.
	 */
	private fun tell(route: RouteCalculationResult) {
		val isByBicycle = isByBicycle(routing.appMode)
		val destination = endName
		toldEnd = destination
		worker.execute {
			var facts: WayFacts? = null
			var all = emptyList<RouteStep>()
			var maps: MissingMapsCalculationResult? = null
			try {
				facts = routes.factsOf(route)
				all = steps.of(route, destination)
				maps = online.mapsFor(route)
			} catch (e: RuntimeException) {
				LOG.error("No steps for the route", e)
			}
			app.runInUIThread {
				if (told === route) {
					this.facts = facts
					state.climb = facts?.climb
					state.roads = facts?.roads?.takeIf { isByBicycle }
					state.steps = all
					state.allSteps = false
					this.maps = maps
					state.lacking = inWords(namesOf(maps))
					fitSheet()
					// With what its roads are like
					refresh()
				}
			}
		}
	}

	fun take(line: RouteLine) {
		if (!line.isRoute && !state.finding) {
			// The mark goes over at once, the route a moment later
			state.lines = state.lines.map { it.asRoute(it === line) }
			mapFit.release()
			routes.choose(line.way.route)
		}
	}

	fun showSteps() = activity.mapRouteInfoMenu.openMenuFullScreen()

	fun showAllSteps() {
		state.allSteps = true
	}

	/** Called by the list once all the steps it is to show are written: they come a few at a time. */
	fun stepsWritten() {
		fitSheet()
		// They stand there already, and nothing else would have the sheet measured again
		view.value.requestLayout()
	}

	fun askForTraffic() = askTrafficKey()

	fun addStop() {
		AddPointBottomSheetDialog.showInstance(activity, PointType.INTERMEDIATE)
	}

	/** OsmAnd's own page about the route: kinds of roads and surfaces, heights, saving it as a track, printing. */
	fun openDetails() {
		activity.mapRouteInfoMenu.hide()
		ChooseRouteFragment.showInstance(activity.supportFragmentManager, 0, MenuState.FULL_SCREEN)
	}

	/** One of the steps is to be seen on the map: [StepPage]. */
	var onStep: (Int) -> Unit = {}

	fun show(step: RouteStep) = onStep(state.steps.indexOf(step))

	/** All of them one by one, from the first on. */
	fun preview() = onStep(0)

	/** The way that is chosen, in words for whoever is to go it. Its steps are written for that: those in the list are of the way before it for a moment after a change. */
	fun share() {
		val line = state.lines.firstOrNull { it.isRoute } ?: return
		val way = plannedWay(app) ?: return
		val destination = endName
		val avoided = options.avoided.filter { it.isHeeded }
		val isLater = asked.own != null
		val words = WayText(app)
		worker.execute {
			val all = try {
				steps.of(line.way.route, destination)
			} catch (e: RuntimeException) {
				LOG.error("No steps to hand on", e)
				emptyList()
			}
			val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, words.title(way))
				.putExtra(Intent.EXTRA_TEXT, words.write(way, line, all, avoided, isLater))
			app.runInUIThread {
				LOG.info("Directions: the way is handed on in words, ${all.size} steps")
				AndroidUtils.startActivityIfSafe(activity, Intent.createChooser(send, app.getString(R.string.mine_share)))
			}
		}
	}

	fun detach() {
		backOnline.follow(false)
		main.removeCallbacks(again)
		main.removeCallbacks(late)
		main.removeCallbacks(giveUp)
		worker.shutdownNow()
	}

	/** The view of the list: one for all the sheets that open, and for all the times that OsmAnd puts its cards on one anew. */
	internal fun view(): View = view.value.also { (it.parent as? ViewGroup)?.removeView(it) }

	private companion object {
		val LOG = PlatformUtil.getLog(RouteList::class.java)
		/** A trip that begins so far from the last one to the same place is another. */
		const val MOVED_METRES = 500f
		const val LATE_MILLIS = 400L
		const val MOST_NAMES = 4
		const val OVER_MILLIS = 60_000L
		const val IDLE_MILLIS = 700L
		const val AGAIN_MILLIS = 60_000L
		/** Percent of a way on paths that are shared with walkers, from which they are named beside its cycle lanes. */
		const val MANY_PATHS = 10
		const val LEAST_MAIN_ROAD_METRES = 300.0
		const val LEAST_UNPAVED_METRES = 500.0
		/** Less than that is a crossing, or the last steps to a door. */
		const val LEAST_PUSHED_METRES = 100.0
	}
}

/** Of a part from 0 to 1, in steps of five: how long a lane is, is not known better than that. */
internal fun percent(part: Double): Int = (part * 20).roundToInt() * 5

/** The card OsmAnd's directions sheet adds: our list, drawn by Compose. */
class RouteListCard(mapActivity: MapActivity, private val list: RouteList) : MapBaseCard(mapActivity) {

	override fun getCardLayoutId(): Int = 0

	override fun inflate(ctx: Context): View = list.view()

	override fun updateContent() = Unit
}
