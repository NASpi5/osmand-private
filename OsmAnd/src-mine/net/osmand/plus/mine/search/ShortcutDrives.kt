package net.osmand.plus.mine.search

import android.content.SharedPreferences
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
import net.osmand.plus.settings.backend.OsmandSettings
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

	/** What was worked out by the [settings] of then, see [waySettings]. A long route is large: it is kept elsewhere for as long as it is of use. */
	private class Way(val from: Location, val to: LatLon, val mode: ApplicationMode, private val settings: Int, route: RouteCalculationResult?) {
		private val route = WeakReference(route)
		private val at = SystemClock.elapsedRealtime()
		private val age: Long get() = SystemClock.elapsedRealtime() - at

		fun isBy(route: RouteCalculationResult) = this.route.get() === route

		private fun isTo(place: LatLon?, mode: ApplicationMode?): Boolean = to == place && this.mode == mode

		/** Whether it is still the way there from [here], and the traffic much the same. Not as long as the phone does not know where it is: it may be far away from then. */
		fun isFor(place: LatLon?, here: Location?, mode: ApplicationMode?, settings: Int): Boolean = isTo(place, mode) && this.settings == settings
			&& age < KEPT_MILLIS && here != null && from.distanceTo(here) < MOVED_METRES

		/** Whether its time is good enough for the moment that a new one takes: from a minute ago also for who is on the move. */
		fun isAbout(place: LatLon?, here: Location?, mode: ApplicationMode?): Boolean = isTo(place, mode)
			&& (age < KEPT_MILLIS || age < ABOUT_MILLIS && (here == null || from.distanceTo(here) < ABOUT_METRES))
	}

	private val routing: RoutingHelper get() = app.routingHelper
	private val handler = Handler(Looper.getMainLooper())
	private val ways = HashMap<SpecialPointType, Way>()
	private var places = emptyMap<SpecialPointType, LatLon>()

	/** Those of [places] that have no way yet, or one that is too old. Its time stays until the new one is there, also where that is given up. */
	private var wanted = emptySet<SpecialPointType>()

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
		val settings = by?.let { waySettings(app, it) } ?: 0
		// No time stays where none will follow it
		ways.entries.removeAll { (type, way) -> !way.isAbout(places[type], here, by) || here != null && !isUseful(LatLon(here.latitude, here.longitude), way.to, by) }
		all.keys.filter { it !in ways }.forEach { all.remove(it) }
		wanted = places.filter { (type, to) -> ways[type]?.isFor(to, here, by, settings) != true }.keys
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
		val by = mode() ?: return
		if (by.routeService != RouteService.OSMAND) {
			return
		}
		val from = app.locationProvider.lastKnownLocation
		if (from == null) {
			app.locationProvider.addLocationListener(firstFix)
			return
		}
		val (type, to) = places.entries.firstOrNull { it.key in wanted && isUseful(LatLon(from.latitude, from.longitude), it.value, by) } ?: return
		val settings = waySettings(app, by)
		val params = RouteCalculationParams()
		params.ctx = app
		params.mode = by
		params.start = from
		params.end = to
		RoutingHelper.applyApplicationSettings(params, app.settings, by)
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
					if (givenUp) {
						handler.removeCallbacks(begin)
						handler.postDelayed(begin, WAIT_MILLIS)
					} else {
						// The place may have been moved meanwhile, or somebody goes there another way now
						if (places[type] == to && mode() == by) {
							val found = route?.takeIf { it.isCalculated }
							LOG.info("The ${if (by.isDerivedRoutingFrom(ApplicationMode.CAR)) "drive" else "way"} to ${type.name.lowercase()}: ${found?.getLeftTime(null)} s, found in $took ms")
							keep(type, Way(from, to, by, settings, found), found)
						}
						next()
					}
				}
			}
			true
		}
	}

	private fun keep(type: SpecialPointType, way: Way, route: RouteCalculationResult?) {
		wanted = wanted - type
		ways[type] = way
		if (route == null) {
			all.remove(type)
			return
		}
		traffic.ask(route)
		// A time that is told already stays until the traffic is known: that of empty roads would come between the two
		if (type !in all || !traffic.isComing(route)) {
			tell(type, route)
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
		/** The phone may have moved so far with the time still good. */
		private const val MOVED_METRES = 150f
		private const val ABOUT_METRES = 1_500f
		private const val LEAST_METRES = 250.0
		private const val MOST_METRES = 150_000.0
		private const val MOST_METRES_BY_BICYCLE = 40_000.0
		private const val MOST_METRES_ON_FOOT = 10_000.0
	}
}

/** What routes by [mode] keep to, in one number: the roads that are to be avoided, how hilly it may be, closed roads. Another number, another way. */
internal fun waySettings(app: OsmandApplication, mode: ApplicationMode): Int {
	val settings = app.settings
	return (settings.getProfilePreferences(mode) as? SharedPreferences)?.all.orEmpty()
		.filterKeys { it.startsWith(OsmandSettings.ROUTING_PREFERENCE_PREFIX) || it == settings.FAST_ROUTE_MODE.id }.hashCode() * 31 + settings.impassableRoadsLastModifiedTime.hashCode()
}
