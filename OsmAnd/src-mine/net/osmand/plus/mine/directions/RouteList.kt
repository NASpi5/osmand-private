package net.osmand.plus.mine.directions

import android.content.Context
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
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
import kotlin.math.cos
import kotlin.math.roundToInt

/** A way to go as a line of the list. */
class RouteLine(val way: RouteWay, val isRoute: Boolean, val time: String, val distance: String, val about: String,
	val arrival: String)

/** The hills on the way: in a word, up and down in all, and the heights along it from 0 (lowest) to 1. */
class RouteClimb(@StringRes val about: Int, val up: String, val down: String, val heights: List<Float>)

/** What the list of ways shows. */
class RouteListState {
	var lines by mutableStateOf(emptyList<RouteLine>())
	/** The route is being worked out. The lines are those of the one before it, by another mode perhaps, or none. */
	var finding by mutableStateOf(false)
	var climb by mutableStateOf<RouteClimb?>(null)
	var steps by mutableStateOf(emptyList<RouteStep>())
	/** All the steps are listed, however many. */
	var allSteps by mutableStateOf(false)
	var night by mutableStateOf(false)
}

/**
 * The ways to go in OsmAnd's directions sheet, as Google Maps lists them: the time first, the other ways under the
 * route, a tap takes one of them; then what the hills are like, for a bicycle and on foot, and the steps. OsmAnd's
 * card shows one route, its distance first, with a chart of its heights for cars as well.
 */
class RouteList(private val activity: MapActivity, private val routes: OtherRoutes) {

	val state = RouteListState()

	private val app = activity.getApp()
	private val routing: RoutingHelper get() = app.routingHelper
	private val steps = RouteSteps(app)
	private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "Route list") }
	private var card: RouteListCard? = null
	private var shown: ComposeView? = null

	/** The route whose hills and steps are in the list, or on their way into it. */
	private var told: RouteCalculationResult? = null

	/** Where the trip in the list ends. */
	private var end: LatLon? = null

	/** The step that the map is about to show. */
	private var step: RouteStep? = null

	/** A card for the sheet. Null on a trip along a track, of which OsmAnd's own card knows more. */
	fun card(night: Boolean): BaseCard? {
		if (routing.currentGPXRoute != null) {
			return null
		}
		state.night = night
		refresh()
		return RouteListCard(activity, this).also { card = it }
	}

	/** Lists the ways as they are now. */
	fun refresh() {
		if (end != routing.finalLocation) {
			// Another trip, or none: the last one says nothing about it
			end = routing.finalLocation
			told = null
			state.lines = emptyList()
			state.steps = emptyList()
			state.climb = null
		}
		val route = routing.route
		state.finding = !route.isCalculated
		if (state.finding) {
			return
		}
		val ways = routes.ways.takeIf { ways -> ways.any { it.route === route } } ?: listOf(RouteWay.of(route))
		val fastest = ways.minOf { it.seconds }
		val before = state.lines.size
		state.lines = ways.map { line(it, it.route === route, ways.size > 1, fastest) }
		if (told !== route) {
			told = route
			tell(route)
		} else if (state.lines.size != before) {
			fitSheet()
			if (before == 1) {
				// The other ways are there: the map shows them all
				fitMap()
			}
		}
	}

	/** OsmAnd's sheet measures its cards when it is told to: after ours has become higher or lower. */
	private fun fitSheet() {
		card?.setLayoutNeeded()
	}

	private fun fitMap() {
		activity.mapRouteInfoMenu.findMenuFragment()?.get()?.takeIf { it.isVisible }?.fitRouteToMap()
	}

	/** What the sheet is to fit into the map above it, where OsmAnd would fit the route: all the ways, or the step. */
	fun rect(route: QuadRect): QuadRect {
		step?.let {
			val north = STEP_METRES / METRES_A_DEGREE
			val east = north / cos(Math.toRadians(it.place.latitude))
			return QuadRect(it.place.longitude - east, it.place.latitude + north, it.place.longitude + east,
				it.place.latitude - north)
		}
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
		val about = ArrayList<String>()
		if (amongOthers) {
			val slower = ((way.seconds - fastest) / 60f).roundToInt()
			about.add(when {
				way.seconds == fastest -> app.getString(R.string.mine_way_fastest)
				slower == 0 -> app.getString(R.string.mine_way_as_fast)
				else -> app.getString(R.string.mine_way_slower, OsmAndFormatter.getFormattedDuration(slower * 60L, app))
			})
		}
		way.via?.let { about.add(app.getString(R.string.mine_way_via, it)) }
		val arrival = DateFormat.getTimeFormat(activity).format(Date(System.currentTimeMillis() + seconds * 1000L))
		return RouteLine(way, isRoute, OsmAndFormatter.getFormattedDuration(seconds.toLong(), app),
			OsmAndFormatter.getFormattedDistance(metres.toFloat(), app), about.joinToString(" · "), arrival)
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
			state.lines = state.lines.map {
				RouteLine(it.way, it === line, it.time, it.distance, it.about, it.arrival)
			}
			routes.choose(line.way.route)
		}
	}

	fun showSteps() = activity.mapRouteInfoMenu.openMenuFullScreen()

	fun showAllSteps() {
		state.allSteps = true
	}

	/** Called by the list once all the steps it is to show are written: they come a few at a time. */
	fun stepsWritten() = fitSheet()

	fun addStop() {
		AddPointBottomSheetDialog.showInstance(activity, PointType.INTERMEDIATE)
	}

	/** OsmAnd's own page about the route: kinds of roads and surfaces, heights, saving it as a track, printing. */
	fun openDetails() {
		activity.mapRouteInfoMenu.hide()
		ChooseRouteFragment.showInstance(activity.supportFragmentManager, 0, MenuState.FULL_SCREEN)
	}

	/** Shows where a step is: the sheet goes down, and the map goes there. When the sheet next moves it is the ways again. */
	fun show(step: RouteStep) {
		this.step = step
		activity.mapRouteInfoMenu.openMenuHeaderOnly()
		// Also where the sheet was down before, or lies beside the map
		fitMap()
		this.step = null
	}

	fun detach() = worker.shutdownNow()

	/**
	 * The view of the list. OsmAnd takes the cards off the sheet and makes new ones whenever anything about it
	 * changes; the list stays the same view as long as the sheet is open, so nothing blinks.
	 */
	internal fun view(context: Context): View {
		val view = shown ?: ComposeView(context).apply {
			setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
			setContent { RouteListUi(this@RouteList) }
			addOnAttachStateChangeListener(ForgetWithSheet(this))
			shown = this
		}
		(view.parent as? ViewGroup)?.removeView(view)
		return view
	}

	/** The view belongs to one sheet: when that goes, and not only changes its cards, the next one needs its own. */
	private inner class ForgetWithSheet(private val view: ComposeView) : View.OnAttachStateChangeListener {

		override fun onViewAttachedToWindow(v: View) = Unit

		override fun onViewDetachedFromWindow(v: View) {
			app.runInUIThread {
				if (shown === view && !view.isAttachedToWindow) {
					shown = null
				}
			}
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(RouteList::class.java)
		/** So much of the map around a step is shown, to each side. */
		const val STEP_METRES = 90.0
		const val METRES_A_DEGREE = 111_320.0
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

	override fun inflate(ctx: Context): View = list.view(ctx)

	override fun updateContent() = Unit
}
