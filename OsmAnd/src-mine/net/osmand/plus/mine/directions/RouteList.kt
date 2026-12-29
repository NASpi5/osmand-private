package net.osmand.plus.mine.directions

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.map.keptComposeView
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routepreparationmenu.AddPointBottomSheetDialog
import net.osmand.plus.routepreparationmenu.ChooseRouteFragment
import net.osmand.plus.routepreparationmenu.cards.BaseCard
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.track.helpers.GpxUiHelper
import net.osmand.plus.utils.OsmAndFormatter
import java.util.Date
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A way to go, in words. [rank]: how it does among the others, null without any; [via]: the road that tells it from them.
 * [isRoute]: it is the one that is chosen. [traffic]: null where nobody tells of it.
 */
class RouteLine(val way: RouteWay, val isRoute: Boolean, val seconds: Int, val distance: String, val arrival: String,
	val rank: String?, val via: String?, val traffic: WayTraffic?) {

	/** The same way, once it is the chosen one or no longer. */
	fun asRoute(isRoute: Boolean) = RouteLine(way, isRoute, seconds, distance, arrival, rank, via, traffic)
}

/** The hills on the way: in a word, up and down in all, and the heights along it from 0 (lowest) to 1. */
class RouteClimb(@StringRes val about: Int, val up: String, val down: String, val heights: List<Float>)

/** Why there is no way to list, and what can be done about it. */
class RouteTrouble(val title: String, val about: String, val action: String, @DrawableRes val icon: Int = R.drawable.ic_action_gdirections_dark,
	val act: () -> Unit)

/** What the list of ways shows. */
class RouteListState {
	var lines by mutableStateOf(emptyList<RouteLine>())
	/** The route is being worked out. The lines are those of the one before it, by another mode perhaps, or none. */
	var finding by mutableStateOf(false)
	/** It takes long enough for that to be shown. Most routes are there before anybody would notice. */
	var isLate by mutableStateOf(false)
	var trouble by mutableStateOf<RouteTrouble?>(null)
	var climb by mutableStateOf<RouteClimb?>(null)
	var steps by mutableStateOf(emptyList<RouteStep>())
	/** All the steps are listed, however many. */
	var allSteps by mutableStateOf(false)
	/** The sheet is down: nothing of the list is to be seen. */
	var isLow by mutableStateOf(false)
	/** The times are without the traffic, and would not be with a key for it. */
	var lacksTraffic by mutableStateOf(false)
	var night by mutableStateOf(false)
}

/**
 * The ways to go in OsmAnd's directions sheet, as Google Maps has them: the one that is chosen in short on the sheet itself
 * ([DirectionsSheet]), the others under it, where a tap takes one of them; then what the hills are like, for a bicycle and on
 * foot, and the steps. OsmAnd's card shows one route, its distance first, with a chart of its heights for cars as well.
 *
 * [chooseStart]: where the trip begins is asked for. [askTrafficKey]: and the key that TomTom tells of the traffic for.
 */
class RouteList(private val activity: MapActivity, private val routes: OtherRoutes, private val tomtom: TomTom, private val traffic: TrafficTimes, private val mapFit: MapFit,
	private val chooseStart: () -> Unit, private val askTrafficKey: () -> Unit) {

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

	/** The route whose hills and steps are in the list, or on their way into it. */
	private var told: RouteCalculationResult? = null

	/** Where the trip in the list ends, and where it begins. */
	private var end: LatLon? = null
	private var start: Location? = null

	/** A route was being worked out since the list was last without trouble: what went wrong was that one. */
	private var began = false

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
			told = null
			began = false
			state.lines = emptyList()
			state.steps = emptyList()
			state.climb = null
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
		val fastest = ways.minOf { traffic.costOf(it.route) }
		val before = state.lines.size
		state.lines = ways.map { line(it, it.route === route, ways.size > 1, fastest) }
		val lacksTraffic = !tomtom.hasKey && TrafficTimes.isByCar(route)
		if (state.lacksTraffic != lacksTraffic) {
			state.lacksTraffic = lacksTraffic
			fitSheet()
		}
		if (told !== route) {
			// Also one of the ways that the map shows already: it stays as it is then, see MapFit
			wantsFit = true
			told = route
			tell(route)
		} else if (state.lines.size != before) {
			fitSheet()
			wantsFit = true
		}
	}

	private fun isElsewhere(from: Location?): Boolean {
		val before = start ?: return false
		return from != null && before.distanceTo(from) > MOVED_METRES
	}

	/** There is no route now: one is being worked out, is about to be, or was not found. */
	private fun find() {
		if (!state.finding) {
			state.finding = true
			main.postDelayed(late, LATE_MILLIS)
		}
		main.removeCallbacks(giveUp)
		if (routing.isRouteBeingCalculated) {
			began = true
			state.trouble = null
		} else if (began && routing.lastRouteCalcErrorShort != null) {
			giveUp()
		} else if (state.trouble == null) {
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
		state.lines = emptyList()
		state.steps = emptyList()
		state.climb = null
		told = null
		state.trouble = if (routing.lastFixedLocation == null) {
			RouteTrouble(app.getString(R.string.mine_way_no_start), app.getString(R.string.mine_way_no_start_about),
				app.getString(R.string.mine_choose_start), act = chooseStart)
		} else {
			RouteTrouble(app.getString(R.string.mine_way_not_found), routing.lastRouteCalcErrorShort.orEmpty(),
				app.getString(R.string.mine_way_try_again)) { routing.onSettingsChanged(true) }
		}
		// The sheet makes room for it
		activity.mapRouteInfoMenu.updateMenu()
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
		val seconds = if (following) routing.leftTime else way.seconds
		val metres = if (following) routing.leftDistance else way.metres
		val cost = traffic.costOf(way.route)
		val slower = ((cost - fastest) / 60f).roundToInt()
		val rank = when {
			// Of one that is closed there is nothing else to say
			!amongOthers || traffic.of(way.route)?.isClosed == true -> null
			cost == fastest -> app.getString(R.string.mine_way_fastest)
			slower == 0 -> app.getString(R.string.mine_way_as_fast)
			else -> app.getString(R.string.mine_way_slower, tripTime(app, slower * 60))
		}
		val arrival = DateFormat.getTimeFormat(activity).format(Date(System.currentTimeMillis() + seconds * 1000L))
		return RouteLine(way, isRoute, seconds, OsmAndFormatter.getFormattedDistance(metres.toFloat(), app), arrival, rank,
			way.via?.let { app.getString(R.string.mine_way_via, it) }, traffic.wordsFor(way.route, app))
	}

	/**
	 * The hills and the steps take a moment longer on a long route: they come after it, and those of the route
	 * before it stay until then, so that the sheet does not shrink and grow.
	 */
	private fun tell(route: RouteCalculationResult) {
		val mode = routing.appMode
		val hills = mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) || mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN)
		val destination = app.targetPointsHelper.pointToNavigate?.onlyName.orEmpty()
		worker.execute {
			var climb: RouteClimb? = null
			var all = emptyList<RouteStep>()
			try {
				climb = if (hills) climbOf(route) else null
				all = steps.of(route, destination)
			} catch (e: RuntimeException) {
				LOG.error("No steps for the route", e)
			}
			app.runInUIThread {
				if (told === route) {
					state.climb = climb
					state.steps = all
					state.allSteps = false
					fitSheet()
				}
			}
		}
	}

	/** As OsmAnd counts what goes up and down; null where its maps know no heights. */
	private fun climbOf(route: RouteCalculationResult): RouteClimb? {
		val track = GpxUiHelper.makeGpxFromRoute(route, app)
		val analysis = track.getAnalysis(0)
		val points = track.tracks.firstOrNull()?.segments?.firstOrNull()?.points
		if (!analysis.hasElevationData() || points == null || route.wholeDistance < LEAST_METRES) {
			return null
		}
		val known = points.filter { !it.ele.isNaN() }
		if (known.size < 2) {
			return null
		}
		val lowest = known.minOf { it.ele }
		// A street that rises by a step is not to look like a mountain
		val range = maxOf(known.maxOf { it.ele } - lowest, LEAST_RANGE_METRES)
		val every = maxOf(1, known.size / CHART_POINTS)
		val heights = known.filterIndexed { index, _ -> index % every == 0 || index == known.lastIndex }
			.map { ((it.ele - lowest) / range).toFloat() }
		val upPerKm = analysis.diffElevationUp / (route.wholeDistance / 1000.0)
		val downPerKm = abs(analysis.diffElevationDown) / (route.wholeDistance / 1000.0)
		val steepness = maxOf(upPerKm, downPerKm)
		val about = when {
			steepness < FLAT_PER_KM -> R.string.mine_way_flat
			steepness < HILLY_PER_KM -> R.string.mine_way_some_hills
			else -> R.string.mine_way_hilly
		}
		return RouteClimb(about, OsmAndFormatter.getFormattedAlt(analysis.diffElevationUp, app),
			OsmAndFormatter.getFormattedAlt(analysis.diffElevationDown, app), heights)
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
	fun stepsWritten() = fitSheet()

	fun askForTraffic() = askTrafficKey()

	fun addStop() {
		AddPointBottomSheetDialog.showInstance(activity, PointType.INTERMEDIATE)
	}

	/** OsmAnd's own page about the route: kinds of roads and surfaces, heights, saving it as a track, printing. */
	fun openDetails() {
		activity.mapRouteInfoMenu.hide()
		ChooseRouteFragment.showInstance(activity.supportFragmentManager, 0, MenuState.FULL_SCREEN)
	}

	/** Shows where a step is: the sheet goes down, and the map goes there. */
	fun show(step: RouteStep) = mapFit.look(step.place, STEP_METRES, isLow = true)

	fun detach() {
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
		const val IDLE_MILLIS = 700L
		/** So much of the map around a step is shown, to each side. */
		const val STEP_METRES = 90.0
		const val CHART_POINTS = 80
		const val LEAST_METRES = 200
		const val LEAST_RANGE_METRES = 20.0
		/** Metres up (or down) for each kilometre, on the whole way: one in a hundred is still flat to most. */
		const val FLAT_PER_KM = 8.0
		const val HILLY_PER_KM = 18.0
	}
}

/** The card OsmAnd's directions sheet adds: our list, drawn by Compose. */
class RouteListCard(mapActivity: MapActivity, private val list: RouteList) : MapBaseCard(mapActivity) {

	override fun getCardLayoutId(): Int = 0

	override fun inflate(ctx: Context): View = list.view()

	override fun updateContent() = Unit
}
