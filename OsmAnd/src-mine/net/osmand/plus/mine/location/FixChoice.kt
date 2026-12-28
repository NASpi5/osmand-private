package net.osmand.plus.mine.location

import android.location.LocationManager
import android.os.SystemClock
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Which fix to go by: GPS outdoors, and where it has none or only a wide one, the phone's network location (by Wi-Fi and cell
 * towers), indoors above all. OsmAnd took every fix of GPS, and none of the network's in the twelve seconds after it: indoors a
 * fix of GPS that was a hundred metres wide shut out the better one by Wi-Fi again and again.
 *
 * Android's "fused" provider chooses in much the same way. But it changes over to whichever fix is the more accurate, and the
 * dot leaps to and fro between two places where the two are about as good.
 */
class FixChoice(private val app: OsmandApplication) {

	/** What the app goes by, and since when. */
	private var last: Location? = null
	private var lastAt = 0L

	/** So many fixes of GPS in a row were good ones. */
	private var goodInRow = 0

	/** How far off the place may be after the last fixes by network, squared: see [calmed]. */
	private var spread = 0.0

	/** Where the phone is, now that this fix has come. Null to stay with what the app goes by already. */
	fun take(fix: Location): Location? {
		val isGps = isByGps(fix)
		if (app.routingHelper.isFollowingMode && !isGoodForTrip(fix, isGps)) {
			return null
		}
		if (isGps) {
			goodInRow = if (fix.accuracy <= GOOD_METRES) goodInRow + 1 else 0
		}
		val now = SystemClock.elapsedRealtime()
		val before = last
		val silence = now - lastAt
		val place = when {
			before == null -> begun(fix)
			isGps == isByGps(before) -> if (isGps) fix else calmed(fix, before, silence)
			silence >= SILENT_MILLIS -> begun(fix)
			isGps -> if (goodInRow >= GOOD_IN_ROW || isMuchBetter(fix, before)) begun(fix) else return null
			else -> if (isBetterThanGps(fix, before)) begun(fix) else return null
		}
		last = place
		lastAt = now
		return place
	}

	/** On a trip a wide fix leads off the route, and one by the Wi-Fi of a train or a car to where that was seen before. */
	private fun isGoodForTrip(fix: Location, isGps: Boolean): Boolean = fix.accuracy <= OsmAndLocationProvider.ACCURACY_FOR_GPX_AND_ROUTING
		&& (isGps || app.routingHelper.appMode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN))

	private fun isMuchBetter(fix: Location, before: Location): Boolean = max(fix.accuracy, LEAST_METRES) < before.accuracy * MUCH_BETTER

	/** Not while the phone moves faster than on foot: a fix by Wi-Fi is some seconds old when it comes. */
	private fun isBetterThanGps(fix: Location, before: Location): Boolean = before.accuracy > GOOD_METRES && before.speed < FAST_METRES
		&& System.currentTimeMillis() - fix.time < SILENT_MILLIS && isMuchBetter(fix, before)

	private fun begun(fix: Location): Location {
		val from = last
		if (from == null || from.provider != fix.provider) {
			LOG.info("Location: by ${fix.provider} now, ${fix.accuracy.roundToInt()} m wide")
		}
		val wide = max(fix.accuracy, LEAST_METRES).toDouble()
		spread = wide * wide
		return fix
	}

	/**
	 * A fix by Wi-Fi is off by some ten metres, and by another ten the next time, also for a phone that lies on a table. So each
	 * moves the place only as far as it counts beside those before it (a Kalman filter for somebody who may be walking).
	 */
	private fun calmed(fix: Location, before: Location, millis: Long): Location {
		val wide = max(fix.accuracy, LEAST_METRES).toDouble()
		val walked = WALK_METRES * millis / 1000
		val known = spread + walked * walked
		val apart = MapUtils.getDistance(before.latitude, before.longitude, fix.latitude, fix.longitude)
		if (apart > ELSEWHERE * (sqrt(known) + wide) || abs(fix.longitude - before.longitude) > 180) {
			return begun(fix)
		}
		val weight = known / (known + wide * wide)
		spread = (1 - weight) * known
		return Location(fix).apply {
			latitude = before.latitude + (fix.latitude - before.latitude) * weight
			longitude = before.longitude + (fix.longitude - before.longitude) * weight
		}
	}

	/** For a report on this phone: what the app goes by, never where that is. */
	fun describe(): String {
		val fix = last ?: return "no fix yet"
		return "by ${fix.provider}, ${fix.accuracy.roundToInt()} m wide, ${(SystemClock.elapsedRealtime() - lastAt) / 1000} s ago"
	}

	private fun isByGps(fix: Location): Boolean = fix.provider == LocationManager.GPS_PROVIDER

	private companion object {
		val LOG = PlatformUtil.getLog(FixChoice::class.java)
		/** One that has told nothing for so long does not hold the other up. As long as in Android's own choice. */
		const val SILENT_MILLIS = 11_000L
		/** GPS as good as this is gone by whatever the network says. */
		const val GOOD_METRES = 25f
		const val GOOD_IN_ROW = 3
		/** What a fix by Wi-Fi says of itself can be too good to be true. */
		const val LEAST_METRES = 12f
		const val MUCH_BETTER = 0.6f
		const val FAST_METRES = 3f
		const val WALK_METRES = 1.4
		/** So many times farther away than both can be off: the phone has been taken somewhere else. */
		const val ELSEWHERE = 2.0
	}
}
