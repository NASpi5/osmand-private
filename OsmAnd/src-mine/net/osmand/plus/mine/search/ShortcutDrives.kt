package net.osmand.plus.mine.search

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.traffic.Load
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.util.MapUtils
import java.lang.ref.WeakReference

/** A way from where the phone is. [load]: how much of the drive goes to the other cars, null where nobody tells. */
class Drive(val seconds: Int, val load: Load?)

/**
 * How long it takes by car from here to home and to work, for their cards on the search page to say it, as Google Maps' do. The phone's
 * router works it out a moment after the page has opened, one after the other, and gives it up once something is typed: the search comes
 * first. With the [traffic], once that is known. The directions find such a way ready, see KnownRoutes. Only for the UI thread.
 *
 * [mode]: how somebody goes there if not by car, for the chip over the map, see [OwnWay].
 */
class ShortcutDrives(private val app: OsmandApplication, private val traffic: TrafficTimes, private val mode: () -> ApplicationMode? = { carOf(app) }) {

	/** The drives that are known, by where they lead. */
	val all = mutableStateMapOf<SpecialPointType, Drive>()

	/** What was worked out. A long route is large: it is kept elsewhere for as long as it is of use. */
	private class Way(val from: Location, val to: LatLon, val mode: ApplicationMode, route: RouteCalculationResult?) {
		private val route = WeakReference(route)
		private val at = SystemClock.elapsedRealtime()

		fun isBy(route: RouteCalculationResult) = this.route.get() === route

		/** Whether it is still the way there from [here], and the traffic much the same. */
		fun isFor(place: LatLon?, here: Location?, mode: ApplicationMode?): Boolean = isNear(place, here, mode, KEPT_MILLIS, MOVED_METRES)

		/** Whether its time is good enough for the moment that a new one takes. */
		fun isAbout(place: LatLon?, here: Location?, mode: ApplicationMode?): Boolean = isNear(place, here, mode, ABOUT_MILLIS, ABOUT_METRES)

		private fun isNear(place: LatLon?, here: Location?, mode: ApplicationMode?, millis: Long, metres: Float): Boolean = to == place && this.mode == mode
			&& SystemClock.elapsedRealtime() - at < millis && (here == null || from.distanceTo(here) < metres)
	}

	private val routing: RoutingHelper get() = app.routingHelper
	private val handler = Handler(Looper.getMainLooper())
	private val ways = HashMap<SpecialPointType, Way>()
	private var places = emptyMap<SpecialPointType, LatLon>()

	/** The cards are to be seen. */
	private var isShown = false
	private var underWay = false

	/** Counts what was asked for: an answer that was given up says nothing about the next. */
	private var round = 0
	private val begin = Runnable { next() }

	/** The page can be there before the phone knows where it is. */
	private val firstFix = object : OsmAndLocationListener {
		override fun updateLocation(location: Location?) {
			if (location != null) {
				app.locationProvider.removeLocationListener(this)
				app.runInUIThread { next() }
			}
		}
	}

	/** The cards of these are to be seen, and nothing is typed. */
	fun show(shortcuts: List<Shortcut>) {
		isShown = true
		places = shortcuts.mapNotNull { it.point?.let { point -> it.type to LatLon(point.latitude, point.longitude) } }.toMap()
		val here = app.locationProvider.lastKnownLocation
		val by = mode()
		val about = ways.filter { (type, way) -> way.isAbout(places[type], here, by) }.keys
		ways.entries.removeAll { (type, way) -> !way.isFor(places[type], here, by) }
		all.keys.filter { it !in about }.forEach { all.remove(it) }
		handler.removeCallbacks(begin)
		handler.postDelayed(begin, WAIT_MILLIS)
	}

	/** They are not any more, or the search has more use for the phone. */
	fun stop() {
		val isUnderWay = underWay
		leave()
		if (isUnderWay) {
			routing.stopAsides()
		}
	}

	/** One of the cards was tapped. What is worked out now may be the very way that the directions want. */
	fun leave() {
		isShown = false
		handler.removeCallbacks(begin)
		app.locationProvider.removeLocationListener(firstFix)
		if (underWay) {
			underWay = false
			round++
		}
	}

	private fun next() {
		// Not beside a route that somebody waits for
		if (!isShown || underWay || routing.isFollowingMode || routing.isRoutePlanningMode || routing.isRouteBeingCalculated) {
			return
		}
		val mode = mode() ?: return
		if (mode.routeService != RouteService.OSMAND) {
			return
		}
		val from = app.locationProvider.lastKnownLocation
		if (from == null) {
			app.locationProvider.addLocationListener(firstFix)
			return
		}
		val (type, to) = places.entries.firstOrNull { it.key !in ways && isUseful(LatLon(from.latitude, from.longitude), it.value, mode) } ?: return
		val params = RouteCalculationParams()
		params.ctx = app
		params.mode = mode
		params.start = from
		params.end = to
		RoutingHelper.applyApplicationSettings(params, app.settings, mode)
		underWay = true
		val asking = ++round
		val began = SystemClock.elapsedRealtime()
		routing.calculateAside(params, false) { route: RouteCalculationResult? ->
			val took = SystemClock.elapsedRealtime() - began
			// Given up for a route that somebody waits for
			val givenUp = params.calculationProgress.isCancelled
			app.runInUIThread {
				if (asking == round) {
					underWay = false
					if (!givenUp) {
						val found = route?.takeIf { it.isCalculated }
						LOG.info("The ${if (mode.isDerivedRoutingFrom(ApplicationMode.CAR)) "drive" else "way"} to ${type.name.lowercase()}: ${found?.getLeftTime(null)} s, found in $took ms")
						ways[type] = Way(from, to, mode, found)
						if (found != null) {
							tell(type, found)
							traffic.ask(found)
						} else {
							all.remove(type)
						}
						next()
					}
				}
			}
			true
		}
	}

	private fun tell(type: SpecialPointType, route: RouteCalculationResult) {
		all[type] = Drive(route.getLeftTime(null), traffic.of(route)?.load)
	}

	/** One of the ways takes another time than before. */
	fun trafficChanged(route: RouteCalculationResult) {
		ways.entries.firstOrNull { it.value.isBy(route) }?.let { tell(it.key, route) }
	}

	companion object {
		private val LOG = PlatformUtil.getLog(ShortcutDrives::class.java)

		/** Not from around the corner, and not to where nobody goes from here on a day like any other. */
		fun isUseful(from: LatLon, to: LatLon, mode: ApplicationMode?): Boolean {
			val most = when {
				mode?.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) == true -> MOST_METRES_ON_FOOT
				mode?.isDerivedRoutingFrom(ApplicationMode.BICYCLE) == true -> MOST_METRES_BY_BICYCLE
				else -> MOST_METRES
			}
			return MapUtils.getDistance(from, to) in LEAST_METRES..most
		}

		private fun carOf(app: OsmandApplication): ApplicationMode? =
			ApplicationMode.getModesForRouting(app).firstOrNull { it.isDerivedRoutingFrom(ApplicationMode.CAR) }

		/** Who types at once has no use for it. */
		private const val WAIT_MILLIS = 500L
		private const val KEPT_MILLIS = 5 * 60_000L
		private const val ABOUT_MILLIS = 20 * 60_000L
		/** The phone may move so far with the time still good. */
		private const val MOVED_METRES = 150f
		private const val ABOUT_METRES = 1_500f
		private const val LEAST_METRES = 250.0
		private const val MOST_METRES = 150_000.0
		private const val MOST_METRES_BY_BICYCLE = 40_000.0
		private const val MOST_METRES_ON_FOOT = 10_000.0
	}
}
