package net.osmand.plus.mine.traffic

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.router.GeneralRouter
import java.io.IOException
import java.util.Collections
import java.util.Date
import java.util.WeakHashMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * How long a route by car takes with the traffic as it is now. The phone works its routes out by itself and knows nothing of that: TomTom is told where such a route goes, and says
 * how long it takes and where the cars are held up. From then on the route itself has those times, so all of the app tells them: the directions, the panels of a trip, the voice,
 * OsmAnd's own screens. When nothing new has come for a while the route has its own times back.
 *
 * Only for the UI thread, but for what is known of a route ([of]) and the questions.
 */
class TrafficTimes(private val app: OsmandApplication, private val tomtom: TomTom) {

	/** Hears of a route that has other times than before, or that no news came of after all. */
	fun interface Listener {
		fun trafficChanged(route: RouteCalculationResult)
	}

	/** Where somebody is on a route. [next]: which of its points comes next. */
	class Here(val next: Int, val at: LatLon)

	/** How long a route takes at another time than now. [onRoads]: how much of that one drives, without the walks at its ends. */
	class OtherTime(val seconds: Int, val onRoads: Int)

	/** What is known of a route. It does not hold the route itself, whose going takes this with it. */
	private class Known(route: RouteCalculationResult) {
		private val places = route.immutableAllLocations
		/** At which of its points each of its directions begins. */
		private val turns = IntArray(route.immutableAllDirections.size) { i -> route.immutableAllDirections[i].routePointOffset }
		/** How long each of them takes on empty roads. One without a length can have no speed either, and takes no time. */
		val own = FloatArray(route.immutableAllDirections.size) { i -> route.immutableAllDirections[i].let { it.distance / it.averageSpeed }.takeIf { it.isFinite() } ?: 0f }
		/** A long route has tens of thousands of points: first needed for a question, which is not put together on the UI thread. */
		val way by lazy { MeasuredWay(places.map { LatLon(it.latitude, it.longitude) }) }
		/** How far along the way each of its directions begins. */
		val begins by lazy { DoubleArray(turns.size) { way.metres[turns[it].coerceIn(0, way.metres.size - 1)] } }
		/** Where it comes to a road, and where it leaves the last one: before and after that one walks. */
		val first = places.indexOfFirst { !isDoor(it.provider) }
		val last = places.indexOfLast { !isDoor(it.provider) }
		@Volatile
		var traffic: RouteTraffic? = null
		@Volatile
		var isComing = false
		var askedAt = 0L
		/** When a faster way was asked for as well. */
		var comparedAt = 0L

		private fun isDoor(provider: String?) = provider == RouteCalculationResult.FIRST_LAST_LOCATION_PROVIDER
	}

	private val main = Handler(Looper.getMainLooper())
	private val background by lazy { Executors.newFixedThreadPool(AT_ONCE) { Thread(it, "Traffic times") } }
	private val all: MutableMap<RouteCalculationResult, Known> = Collections.synchronizedMap(WeakHashMap())
	private val listeners = ArrayList<Listener>()
	private var watched = emptyList<RouteCalculationResult>()
	private val again = Runnable { look() }

	/** The trip that is planned is one for now. If not, where the cars stand at this moment does not matter to it. */
	@Volatile
	var isForNow = true

	fun addListener(listener: Listener) {
		if (listener !in listeners) {
			listeners += listener
		}
	}

	fun removeListener(listener: Listener) {
		listeners -= listener
	}

	/** What the cars do on that route. Null: nobody knows. */
	fun of(route: RouteCalculationResult): RouteTraffic? = all[route]?.traffic

	/** The same for the map, where the jams are marked on the route. */
	fun onMap(route: RouteCalculationResult): RouteTraffic? = if (isForNow) of(route) else null

	/** What a route costs in seconds. One that nobody gets through on costs far more than any other. */
	fun costOf(route: RouteCalculationResult): Int = route.getLeftTime(null) + if (of(route)?.isClosed == true) CLOSED_SECONDS else 0

	/** It is asked about, and there is no answer yet. */
	fun isComing(route: RouteCalculationResult): Boolean = all[route]?.let { it.isComing && it.traffic == null } == true

	/** Whether a faster way than that route was asked for a moment ago. */
	fun isCompared(route: RouteCalculationResult): Boolean = all[route]?.let { it.comparedAt > 0 && SystemClock.elapsedRealtime() - it.comparedAt < restOf(route) } == true

	/** For how long what was told of a route is good enough. The answer for a long one is large, and there is more time for it. */
	fun restOf(route: RouteCalculationResult): Long = LOOK_MS + route.wholeDistance * MS_PER_METRE

	/** These are looked at from now on, instead of those before, for a trip that is planned: each of them is asked about, and again as long as that goes on. */
	fun watch(routes: List<RouteCalculationResult>) {
		watched = routes
		main.removeCallbacks(again)
		if (routes.isNotEmpty()) {
			look()
		}
	}

	private fun look() {
		// Nobody looks at them while the app is not on the screen, nor once the trip has begun
		if (app.settings.MAP_ACTIVITY_ENABLED && !app.routingHelper.isFollowingMode) {
			watched.forEach { ask(it) }
		}
		main.postDelayed(again, LOOK_MS)
	}

	/** Whether it is of any use to ask about this one. */
	fun isAsked(route: RouteCalculationResult): Boolean {
		return isByCar(route) && !route.isInitialCalculation && route.wholeDistance in LEAST_METRES..MOST_METRES && tomtom.canTell
	}

	/**
	 * Asks about a route, unless that was done a moment ago. [here]: how far along it somebody is on a trip: only what is ahead counts then. [fasterAfter]: a way that is faster is
	 * wanted too, one that leaves the route only after so many seconds, for what the driver is about to do to stay; that is asked in any case. [onAnswer]: gets it, or null for none.
	 * False if nothing is asked.
	 */
	internal fun ask(route: RouteCalculationResult, here: Here? = null, fasterAfter: Int? = null, onAnswer: (ToldWay?) -> Unit = { }): Boolean {
		if (!isAsked(route)) {
			forget(route)
			return false
		}
		val known = knownOf(route)
		val now = SystemClock.elapsedRealtime()
		// A little less than that: whoever asks again after it is not to come too soon
		if (known.isComing || fasterAfter == null && known.askedAt > 0 && now - known.askedAt < restOf(route) - EARLY_MS) {
			return false
		}
		if (known.first < 0 || known.last <= known.first) {
			return false
		}
		known.isComing = true
		known.askedAt = now
		if (fasterAfter != null) {
			known.comparedAt = now
		}
		val avoided = if (fasterAfter != null) app.settings.avoidedBy(route.appMode) else emptySet()
		background.execute {
			var told = emptyList<ToldWay>()
			var traffic: RouteTraffic? = null
			var failure = ""
			try {
				val way = known.way
				val from = maxOf(way.metres[known.first], here?.let { way.before(it.next, it.at) } ?: 0.0)
				val to = way.metres[known.last]
				if (to - from >= LEAST_METRES) {
					told = tomtom.ways(TrafficQuestion(way.outline(from, to), fasterAfter != null, fasterAfter ?: 0, avoided))
					traffic = told.firstOrNull()?.let { RouteTraffic.of(it, way, from, to, SystemClock.elapsedRealtime()) }
					if (traffic == null) {
						failure = "another way was told"
					}
				}
			} catch (e: IOException) {
				// Its message can have the address in it, and that the places
				failure = (e as? TomTomException)?.message ?: e.javaClass.simpleName
			} catch (e: RuntimeException) {
				LOG.error("The traffic of a route", e)
				failure = "not understood"
			}
			val took = SystemClock.elapsedRealtime() - now
			app.runInUIThread {
				known.isComing = false
				if (traffic != null) {
					LOG.info("Traffic: the way takes ${traffic.seconds} s, ${traffic.delay} s of them for the traffic, ${traffic.jams.size} jams, ${told.size - 1} faster, told in $took ms")
				} else {
					LOG.info("Traffic: not known, $failure, after $took ms")
				}
				if (traffic != null) {
					put(route, known, traffic)
				} else if (isOld(known)) {
					put(route, known, null)
				} else {
					tell(route)
				}
				onAnswer(told.getOrNull(1).takeIf { traffic != null })
			}
		}
		return true
	}

	private fun knownOf(route: RouteCalculationResult): Known = synchronized(all) { all.getOrPut(route) { Known(route) } }

	/**
	 * How long a route takes for who sets off then ([leaves]), or for who is to be there then ([arrives]). The route itself does not hear of it. Null if TomTom knows another way there.
	 * Not for the UI thread.
	 */
	@Throws(IOException::class)
	fun then(route: RouteCalculationResult, leaves: Date?, arrives: Date?): OtherTime? {
		val known = knownOf(route)
		if (known.first < 0 || known.last <= known.first) {
			return null
		}
		val way = known.way
		val from = way.metres[known.first]
		val to = way.metres[known.last]
		if (to - from < LEAST_METRES) {
			return null
		}
		val told = tomtom.ways(TrafficQuestion(way.outline(from, to), leaves = leaves, arrives = arrives)).firstOrNull() ?: return null
		val traffic = RouteTraffic.of(told, way, from, to, SystemClock.elapsedRealtime()) ?: return null
		return OtherTime(traffic.times(known.begins, way.length, known.own).sum().roundToInt(), told.seconds)
	}

	/** A route that was found along a way which has been [told]: no question is needed for this one. */
	internal fun lay(route: RouteCalculationResult, told: ToldWay): RouteTraffic? {
		val known = Known(route)
		if (known.first < 0 || known.last <= known.first) {
			return null
		}
		val traffic = RouteTraffic.of(told, known.way, known.way.metres[known.first], known.way.metres[known.last], SystemClock.elapsedRealtime()) ?: return null
		known.askedAt = traffic.at
		all[route] = known
		put(route, known, traffic)
		return traffic
	}

	/** There is a key now, or none any more, or it is not to be used for this. Or the app is on the screen again, after who knows how long. */
	fun refresh() {
		// Copied: who hears of a route may ask about another
		val routes = synchronized(all) { all.keys.toList() }
		routes.forEach { forget(it) }
		watch(watched)
	}

	/** Without the traffic, where that is turned off or too old. */
	private fun forget(route: RouteCalculationResult) {
		val known = all[route] ?: return
		if (known.traffic != null && (isOld(known) || !tomtom.hasKey || !tomtom.givesTimes)) {
			put(route, known, null)
		}
	}

	private fun isOld(known: Known): Boolean = known.traffic?.let { SystemClock.elapsedRealtime() - it.at > OLD_MS + it.way.length * MS_PER_METRE } == true

	private fun put(route: RouteCalculationResult, known: Known, traffic: RouteTraffic?) {
		known.traffic = traffic
		val directions = route.immutableAllDirections
		val seconds = traffic?.times(known.begins, known.way.length, known.own) ?: known.own
		var left = 0f
		for (i in directions.indices.reversed()) {
			val direction = directions[i]
			left += seconds[i]
			if (direction.distance > 0 && seconds[i] > 0) {
				direction.averageSpeed = direction.distance / seconds[i]
			}
			direction.afterLeftTime = left.roundToInt()
		}
		route.timesChanged()
		tell(route)
	}

	private fun tell(route: RouteCalculationResult) {
		ArrayList(listeners).forEach { it.trafficChanged(route) }
		// Its line has the colours of the traffic
		app.osmandMap.refreshMap()
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TrafficTimes::class.java)
		private const val AT_ONCE = 2
		private const val LOOK_MS = 120_000L
		private const val EARLY_MS = 20_000L
		/** Another second for each kilometre. */
		private const val MS_PER_METRE = 1L
		/** Until then the last news is better than none. */
		private const val OLD_MS = 12 * 60_000L
		private const val CLOSED_SECONDS = 86_400
		private const val LEAST_METRES = 150
		/** Nobody drives further in one go, and the traffic there is another by then. */
		private const val MOST_METRES = 1_500_000

		/** A route of the phone's own that a car takes. TomTom counts a truck by rules of its own, which nobody has told it. */
		fun isByCar(route: RouteCalculationResult): Boolean {
			val mode = route.appMode ?: return false
			return route.isCalculated && route.routeService == RouteService.OSMAND && mode.isDerivedRoutingFrom(ApplicationMode.CAR) && !mode.isDerivedRoutingFrom(ApplicationMode.TRUCK)
		}
	}
}

/** What the phone's own routes keep away from by the profile of a mode. A way from somewhere else has to as well. */
internal fun OsmandSettings.avoidedBy(mode: ApplicationMode): Set<Avoided> = mapOf(GeneralRouter.AVOID_MOTORWAY to Avoided.MOTORWAYS, GeneralRouter.AVOID_TOLL to Avoided.TOLLS,
	GeneralRouter.AVOID_FERRIES to Avoided.FERRIES, GeneralRouter.AVOID_UNPAVED to Avoided.UNPAVED)
	.filterKeys { getCustomRoutingBooleanProperty(it, false).getModeValue(mode) }.values.toSet()
