package net.osmand.plus.mine.directions

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.traffic.Load
import net.osmand.plus.mine.traffic.RouteTraffic
import net.osmand.plus.mine.traffic.TomTomException
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.mine.traffic.hoursAround
import net.osmand.plus.mine.transit.TripTime
import net.osmand.plus.routing.RouteCalculationResult
import java.io.IOException
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * How long the ways of a trip take at the time that it is planned for ([asked]): now, or later. TomTom knows how the cars go at each hour of each day, for whoever has a key of their own; for all
 * others a way takes as long then as on empty roads. None of that is written into a route, as what the [traffic] does now is: whoever sets off does so now. Only for the UI thread.
 */
class PlannedTimes(private val app: OsmandApplication, private val traffic: TrafficTimes, private val asked: AskedTime) : AskedTime.Listener, TrafficTimes.Listener {

	/** How long a way takes at one of the hours around the time that was asked for; null while that is not known. */
	class Hour(val at: Date, val seconds: Int?, val isChosen: Boolean)

	/** A question: that way, for who sets off at a time, or is to be there by then. */
	private data class Key(val route: RouteCalculationResult, val at: Long, val isArrival: Boolean)

	/** [time]: null if it could not be told. */
	private class Answer(val time: TrafficTimes.OtherTime?, val at: Long)

	private val answers = mutableStateMapOf<Key, Answer>()

	/** What is asked. One that is taken out before its turn is not sent any more. */
	private val coming: MutableSet<Key> = ConcurrentHashMap.newKeySet()
	private val background by lazy { Executors.newFixedThreadPool(AT_ONCE) { Thread(it, "Planned times") } }

	/** The ways that are looked at, by who shows them. */
	private val looked = HashMap<Any, List<RouteCalculationResult>>()
	private var hours by mutableStateOf(emptyList<Long>())

	/** Called when a way takes another time than before. */
	var onChange: () -> Unit = {}

	init {
		asked.addListener(this)
		traffic.addListener(this)
	}

	/** The time that was asked for, for who goes by car, by bicycle or on foot. Null: now. */
	val time: TripTime? get() = asked.own?.takeIf { !app.routingHelper.isFollowingMode }

	/** [by] shows these from now on. */
	fun look(by: Any, routes: List<RouteCalculationResult>) {
		if (routes.isEmpty()) looked.remove(by) else looked[by] = routes
		askAll()
	}

	/** How long a way takes at the time that the trip is planned for. As on empty roads until it is known better. */
	fun secondsOf(route: RouteCalculationResult): Int {
		val key = keyOf(route) ?: return route.getLeftTime(null)
		return answers[key]?.time?.seconds ?: freeOf(route)
	}

	/** By that the ways are held against each other. */
	fun costOf(route: RouteCalculationResult): Int = if (keyOf(route) == null) traffic.costOf(route) else secondsOf(route)

	/** Nobody gets through there now, and the trip is one for now. */
	fun isClosed(route: RouteCalculationResult): Boolean = keyOf(route) == null && traffic.of(route)?.isClosed == true

	/** What the cars do on it at that time, in words. Null for a way of which nobody tells that. */
	fun wordsFor(route: RouteCalculationResult, context: Context): WayTraffic? {
		val key = keyOf(route) ?: return traffic.wordsFor(route, context)
		if (!traffic.isAsked(route)) {
			return null
		}
		val answer = answers[key] ?: return WayTraffic(null, null)
		val then = answer.time ?: return WayTraffic(null, context.getString(R.string.mine_way_then_unknown))
		// How long the same roads take when they are empty is told with the traffic of now
		val now = traffic.of(route) ?: return WayTraffic(null, null)
		val more = max(0, then.onRoads - (now.seconds - now.delay))
		val load = RouteTraffic.loadOf(then.onRoads, more)
		return WayTraffic(load, when (load) {
			Load.HEAVY -> context.getString(R.string.mine_way_usually_heavy, tripTime(context, more))
			Load.SOME -> context.getString(R.string.mine_way_usually_some, tripTime(context, more))
			Load.LIGHT -> context.getString(R.string.mine_way_usually_light)
		})
	}

	/** Whether somebody tells how long that way takes at other hours. */
	fun hasHours(route: RouteCalculationResult): Boolean = keyOf(route) != null && traffic.isAsked(route)

	/** The hours that were asked about by [askHours]. */
	fun hoursOf(route: RouteCalculationResult): List<Hour> {
		val key = keyOf(route) ?: return emptyList()
		return hours.map { at -> Hour(Date(at), answers[key.copy(at = at)]?.time?.seconds, at == key.at) }
	}

	/** Asks how long that way takes at the hours before and after the time that was asked for. */
	fun askHours(route: RouteCalculationResult) {
		val key = keyOf(route)?.takeIf { traffic.isAsked(route) } ?: return
		val earliest = System.currentTimeMillis() + if (key.isArrival) freeOf(route) * 1000L else 0L
		if (key.at !in hours || hours.first() < earliest) {
			hours = hoursAround(key.at, earliest)
		}
		hours.forEach { ask(key.copy(at = it)) }
	}

	override fun timeChanged(isAsked: Boolean) {
		traffic.isForNow = asked.own == null
		coming.clear()
		if (asked.own == null) {
			answers.clear()
			hours = emptyList()
		}
		askAll()
		onChange()
	}

	/** There is a key now, or none any more: what could not be told may be by now. */
	fun refresh() {
		answers.filterValues { it.time == null }.keys.toList().forEach { answers.remove(it) }
		askAll()
	}

	override fun trafficChanged(route: RouteCalculationResult) {
		if (time != null && looked.values.any { route in it }) {
			askAll()
			onChange()
		}
	}

	private fun askAll() {
		if (time != null) {
			looked.values.flatten().distinct().forEach { route -> keyOf(route)?.let(::ask) }
		}
	}

	/** Null: that way is one for now. So is one for who should have left by now to be there in time. */
	private fun keyOf(route: RouteCalculationResult): Key? {
		val time = time ?: return null
		val at = time.at?.time ?: return null
		val leaves = if (time.arriving) at - freeOf(route) * 1000L else at
		return if (leaves < System.currentTimeMillis() + SOON_MS) null else Key(route, at, time.arriving)
	}

	/** As if nobody else were on the roads. */
	private fun freeOf(route: RouteCalculationResult): Int = route.getLeftTime(null) - (traffic.of(route)?.delay ?: 0)

	private fun ask(key: Key) {
		val before = answers[key]
		if (!traffic.isAsked(key.route) || before != null && (before.time != null || SystemClock.elapsedRealtime() - before.at < AGAIN_MS) || !coming.add(key)) {
			return
		}
		val began = SystemClock.elapsedRealtime()
		background.execute {
			if (key !in coming) {
				return@execute
			}
			var time: TrafficTimes.OtherTime? = null
			var failure = "another way was told"
			try {
				val at = Date(key.at)
				time = traffic.then(key.route, at.takeIf { !key.isArrival }, at.takeIf { key.isArrival })
			} catch (e: IOException) {
				// Its message can have the address in it, and that the places
				failure = (e as? TomTomException)?.message ?: e.javaClass.simpleName
			} catch (e: RuntimeException) {
				LOG.error("A way at another time", e)
				failure = "not understood"
			}
			app.runInUIThread {
				if (coming.remove(key)) {
					val now = SystemClock.elapsedRealtime()
					LOG.info("Traffic then: " + (time?.let { "the way takes ${it.seconds} s" } ?: "not known, $failure") + ", told in ${now - began} ms")
					answers[key] = Answer(time, now)
					onChange()
				}
			}
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PlannedTimes::class.java)
		const val AT_ONCE = 2
		/** What sets off so soon does so now. */
		const val SOON_MS = 60_000L
		const val AGAIN_MS = 60_000L
	}
}
