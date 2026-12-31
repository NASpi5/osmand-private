package net.osmand.plus.mine.navigation

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.plus.OsmandApplication
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.settings.backend.ApplicationMode
import kotlin.math.abs

/**
 * A trip that nobody has ended: the bicycle was locked before the pin, or Android closed the app in the middle of a drive. OsmAnd is on such a trip for good, and goes on
 * with it when the app is started again days later: the map went after the location then, with the arrow of a trip on it in place of the dot.
 *
 * Here a trip that has not got on for [GOES_ON_MILLIS] while nobody looked at it is put away when the map comes back (RestoreNavigationHelper), and its [offer] stands on
 * the map until it is taken, declined, or another way is asked for.
 */
class OldTrip(private val app: OsmandApplication) {

	/** What there is to go on with. [to]: the name of where it led, which may be empty. [track]: the file of the track that it went along. */
	class Offer(val to: String, val mode: ApplicationMode, val points: List<TargetPoint>, val track: String?)

	var offer by mutableStateOf<Offer?>(null)

	private val store = app.getSharedPreferences("mine_trip", Context.MODE_PRIVATE)

	/** When the trip got on last, or was looked at, by the clock: the app may have been closed since. */
	private var gotOnAt = store.getLong(GOT_ON_AT, 0L)
	private var writtenAt = 0L

	/** The most that was left of the way since it last got on. 0: not known. */
	private var left = 0

	/** The trip that is on is one of those. A clock that was set by some seconds does no harm. */
	val isLongAgo: Boolean get() = abs(System.currentTimeMillis() - gotOnAt) > GOES_ON_MILLIS

	/** The phone has a new place, with the map on the screen or not. */
	fun onFix() {
		val routing = app.routingHelper
		if (!routing.isFollowingMode) {
			left = 0
			return
		}
		val now = routing.leftDistance
		if (app.settings.MAP_ACTIVITY_ENABLED) {
			// Also where there is a new way, or one more stop on it
			left = now
			getOn()
		} else if (now > left) {
			// Somebody walks home from there, or has to go round
			left = now
		} else if (now > 0 && now <= left - GETS_ON_METRES) {
			left = now
			getOn()
		}
	}

	/** The map leaves the screen. Until now it was looked at, also where the phone had no place for a while. */
	fun onLeave() {
		if (app.routingHelper.isFollowingMode) {
			writtenAt = 0L
			getOn()
		}
	}

	/** Somebody goes on with it. */
	fun getOn() {
		gotOnAt = System.currentTimeMillis()
		val now = SystemClock.elapsedRealtime()
		if (writtenAt == 0L || now - writtenAt >= WRITE_MILLIS) {
			writtenAt = now
			store.edit().putLong(GOT_ON_AT, gotOnAt).apply()
		}
	}

	private companion object {
		const val GOT_ON_AT = "got_on_at"
		const val WRITE_MILLIS = 15_000L
		/** A stop for petrol, with a phone that was started anew. */
		const val GOES_ON_MILLIS = 20 * 60_000L
		/** Four minutes on foot. A phone that lies in a house wanders by less. */
		const val GETS_ON_METRES = 300
	}
}
