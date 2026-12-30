package net.osmand.plus.mine.navigation

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.OtherRoutes
import net.osmand.plus.mine.directions.PhoneRoutes
import net.osmand.plus.mine.directions.RouteWay
import net.osmand.plus.mine.directions.timeAndDay
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.timeToAct
import net.osmand.plus.mine.traffic.ToldWay
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.router.RouteCalculationProgress
import net.osmand.util.MapUtils
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * The traffic ahead while a route is followed by car. It is asked about again and again from where the phone is, so the time of arrival stays true. If another way is a good deal faster
 * by now, or a road ahead is closed, that way is offered, as in Google Maps: it is taken with a tap, and nothing changes without one. Each new place of the phone is the clock for all of
 * this. Only for the UI thread.
 */
class TripTraffic(private val app: OsmandApplication, private val traffic: TrafficTimes, private val routes: OtherRoutes) : OsmAndLocationListener {

	/** Another way than the one that is followed, which it leaves at that one's point [parting]. [madeAt]: when it was made, by the phone's own clock, and how long it [lasts]. */
	class Offer(val way: RouteWay, val parting: Int, val title: String, val about: String, val madeAt: Long, val lasts: Long)

	/** What is offered just now. */
	var offer by mutableStateOf<Offer?>(null)
		private set

	/** The way that was left for another a moment ago: one can go back to it. */
	var before by mutableStateOf<RouteCalculationResult?>(null)
		private set

	private val phone = PhoneRoutes(app)
	private val worker by lazy { Executors.newSingleThreadExecutor { Thread(it, "Traffic ahead") } }
	private val handler = Handler(Looper.getMainLooper())
	/** Nobody turns down what was not to be seen. */
	private val refused = Runnable { if (seenBy > 0 && app.settings.MAP_ACTIVITY_ENABLED) refuse() else putAway() }
	private val settled = Runnable { before = null }

	private var followed: RouteCalculationResult? = null
	private var matching: RouteCalculationProgress? = null
	private var dueAt = 0L

	/** What the last offer would have saved that was not taken, and until when a similar one is of no interest. */
	private var refusedSeconds = 0
	private var refusedUntil = 0L
	private var offeredSeconds = 0
	private var takenSeconds = 0

	/** So many cards are there that tell of an offer: as a rule one, and none while the edge that it stands on is away. */
	var seenBy = 0

	fun attach() {
		app.locationProvider.addLocationListener(this)
		routes.onTakeOffered = ::take
	}

	fun detach() {
		app.locationProvider.removeLocationListener(this)
		leave()
	}

	override fun updateLocation(location: Location?) {
		val routing = app.routingHelper
		val route = routing.route
		if (!routing.isFollowingMode || !route.isCalculated || !TrafficTimes.isByCar(route)) {
			leave()
			return
		}
		if (location == null) {
			return
		}
		val now = SystemClock.elapsedRealtime()
		if (route !== followed) {
			putAway()
			followed = route
			// After a missed turn one new route can follow another
			dueAt = now + if (traffic.isCompared(route)) traffic.restOf(route) else SOON_MS
		}
		if (offer?.let { isLate(route, it.parting, location) } == true) {
			LOG.info("Trip: it is too late for the other way")
			putAway()
		}
		if (now >= dueAt && !routing.isRouteBeingCalculated && !routing.isDeviatedFromRoute) {
			dueAt = now + traffic.restOf(route)
			// With stops on the way or along a track no other way is known to have them
			val canLeave = routing.intermediatePoints.isNullOrEmpty() && routing.currentGPXRoute == null
			traffic.ask(route, TrafficTimes.Here(route.currentRoute, LatLon(location.latitude, location.longitude)), if (canLeave) SHARED_SECONDS else null) { told ->
				if (told != null) {
					match(route, told, location)
				}
			}
		}
	}

	/** Another way was told: is it on the phone's maps? */
	private fun match(route: RouteCalculationResult, told: ToldWay, from: Location) {
		val end = app.routingHelper.finalLocation
		if (route !== followed || end == null) {
			return
		}
		val progress = RouteCalculationProgress()
		matching = progress
		val language = app.settings.MAP_PREFERRED_LOCALE.get()
		val latin = app.settings.MAP_TRANSLITERATE_NAMES.get()
		worker.execute {
			val other = phone.along(told.points, from, end, route.appMode, progress)
			val way = other?.let { RouteWay.tellApart(listOf(route, it), language, latin).last() }
			val parting = other?.let { phone.partingOf(route, it) }?.let { indexOf(it, route) }
			app.runInUIThread {
				if (route === followed && !progress.isCancelled && way != null && parting != null && traffic.lay(way.route, told) != null) {
					consider(route, way, parting)
				}
			}
		}
	}

	/** Which of the route's points a place is that lies on it. */
	private fun indexOf(place: LatLon, route: RouteCalculationResult): Int? {
		val points = route.immutableAllLocations
		return (route.currentRoute.coerceAtLeast(0) until points.size).firstOrNull { MapUtils.getDistance(place, points[it].latitude, points[it].longitude) < SAME_METRES }
	}

	private fun consider(route: RouteCalculationResult, way: RouteWay, parting: Int) {
		val ahead = traffic.of(route) ?: return
		val other = traffic.of(way.route) ?: return
		val now = SystemClock.elapsedRealtime()
		// Both from where the phone was when that was asked
		val saved = ahead.seconds - other.seconds
		val isClosed = ahead.isClosed && !other.isClosed
		val worth = if (isClosed) CLOSED_SECONDS else saved
		LOG.info("Trip: another way takes $saved s less${if (isClosed) ", and a road ahead is closed" else ""}")
		val location = app.locationProvider.lastKnownLocation
		if (worth < max(LEAST_SAVED_S, ahead.seconds * LEAST_SAVED) || now < refusedUntil && worth < refusedSeconds + LEAST_SAVED_S
			|| location == null || isLate(route, parting, location)) {
			return
		}
		val less = tripTime(app, saved)
		val arrival = timeAndDay(app, Date(System.currentTimeMillis() + other.seconds * 1000L))
		offeredSeconds = worth
		offer = Offer(way, parting, app.getString(if (isClosed) R.string.mine_trip_closed else R.string.mine_trip_faster, less),
			listOfNotNull(way.via?.let { app.getString(R.string.mine_way_via, it) }, app.getString(R.string.mine_way_arrive, arrival)).joinToString(" · "), now, timeToAct(app, OFFER_MS))
		routes.offer(way, if (saved > 0) app.getString(R.string.mine_way_less, less) else tripTime(app, other.seconds))
		handler.removeCallbacks(refused)
		handler.postDelayed(refused, timeToAct(app, OFFER_MS))
	}

	/** The phone is past the place where the other way begins, or nearly. */
	private fun isLate(route: RouteCalculationResult, parting: Int, location: Location): Boolean {
		val points = route.immutableAllLocations
		var next = route.currentRoute.coerceIn(0, points.lastIndex)
		if (next > parting) {
			return true
		}
		val enough = max(LEAST_AHEAD_METRES, location.speed * LEAST_AHEAD_SECONDS)
		var ahead = location.distanceTo(points[next])
		while (next < parting && ahead < enough) {
			ahead += points[next].distanceTo(points[next + 1])
			next++
		}
		return ahead < enough
	}

	/** The way that is offered is the route from now on. It stays on offer until that is so. */
	fun take() {
		val offer = offer ?: return
		val route = followed
		val seconds = offeredSeconds
		handler.removeCallbacks(refused)
		LOG.info("Trip: the other way is taken")
		change(offer.way.route) { isChanged ->
			if (isChanged) {
				putAway()
				before = route
				takenSeconds = seconds
				handler.removeCallbacks(settled)
				handler.postDelayed(settled, timeToAct(app, UNDO_MS))
			} else if (offer === this.offer) {
				handler.postDelayed(refused, offer.lasts)
			}
		}
	}

	/** The way before is, after all, and the other one is not offered again soon. */
	fun goBack() {
		val route = before ?: return
		handler.removeCallbacks(settled)
		LOG.info("Trip: back to the way before")
		change(route) { isChanged ->
			if (isChanged) {
				before = null
				refusedSeconds = takenSeconds
				refusedUntil = SystemClock.elapsedRealtime() + REFUSED_MS
			} else {
				handler.postDelayed(settled, timeToAct(app, UNDO_MS))
			}
		}
	}

	/** Not by OsmAnd's own means, which would look for the phone among the next few points of the route only. If it cannot be done just now, that is said. */
	private fun change(route: RouteCalculationResult, onDone: (Boolean) -> Unit) {
		// In a tunnel there is no other than the last one
		val location = app.locationProvider.lastStaleKnownLocation
		val way = traffic.of(route)?.way
		if (location == null || way == null) {
			app.showShortToastMessage(R.string.mine_trip_not_now)
			onDone(false)
			return
		}
		worker.execute {
			val at = way.along(LatLon(location.latitude, location.longitude), way.metres[route.currentRoute.coerceIn(way.metres.indices)], REACH_METRES)
			if (at != null) {
				route.updateCurrentRoute(way.next(at))
			}
			val isChanged = at != null && app.routingHelper.changeRoute(route)
			LOG.info("Trip: ${if (isChanged) "the route is another now" else "the route stays"}")
			app.runInUIThread {
				if (!isChanged) {
					app.showShortToastMessage(R.string.mine_trip_not_now)
				}
				onDone(isChanged)
			}
		}
	}

	/** Not that way, nor soon again one that is not much better. */
	fun refuse() {
		if (offer != null) {
			LOG.info("Trip: the other way is not taken")
			refusedSeconds = offeredSeconds
			refusedUntil = SystemClock.elapsedRealtime() + REFUSED_MS
			putAway()
		}
	}

	private fun putAway() {
		matching?.isCancelled = true
		handler.removeCallbacks(refused)
		if (offer != null) {
			offer = null
			routes.offer(null, "")
		}
	}

	private fun leave() {
		if (followed != null) {
			putAway()
			handler.removeCallbacks(settled)
			before = null
			followed = null
			refusedUntil = 0L
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TripTraffic::class.java)
		private const val SOON_MS = 3000L
		/** How long an offer stands. */
		private const val OFFER_MS = 25_000L
		private const val UNDO_MS = 10_000L
		private const val REFUSED_MS = 10 * 60_000L
		/** What the driver is about to do stays: another way begins no sooner than that. */
		private const val SHARED_SECONDS = 60
		private const val LEAST_SAVED_S = 120.0
		private const val LEAST_SAVED = 0.05
		private const val CLOSED_SECONDS = 86_400
		private const val LEAST_AHEAD_METRES = 80f
		private const val LEAST_AHEAD_SECONDS = 6f
		private const val SAME_METRES = 1.0
		private const val REACH_METRES = 4000.0
	}
}
