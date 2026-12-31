package net.osmand.plus.mine.navigation

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.util.MapUtils
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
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

	private val store = app.getSharedPreferences("mine_trip", Context.MODE_PRIVATE)
	private var offeredAt = store.getLong(OFFERED_AT, 0L)
	private var shown by mutableStateOf(kept())

	/** Android may end the app before somebody has answered, and nothing else knows where that trip led to. */
	var offer: Offer?
		get() = shown
		set(trip) {
			shown = trip
			offeredAt = System.currentTimeMillis()
			store.edit().putString(OFFER, trip?.let(::written)).putLong(OFFERED_AT, offeredAt).apply()
		}

	/** Nobody wants to go on with yesterday's trip. */
	val isOfferOver: Boolean get() = shown != null && abs(System.currentTimeMillis() - offeredAt) > OFFER_MILLIS

	/** When the trip got on last, or was looked at, by the clock: the app may have been closed since. */
	private var gotOnAt = store.getLong(GOT_ON_AT, 0L)
	private var writtenAt = 0L

	/** The most that was left of the way since it last got on. 0: not known. */
	private var left = 0

	/** The trip was halted when the app was last there. OsmAnd forgets that when the app ends, and went on with it by itself at the next start. */
	val wasHalted: Boolean get() = store.getBoolean(HALTED, false)

	/** That was because the car was switched off: with its screen the trip goes on by itself once it is on again, after a stop for petrol. */
	val wasHaltedByCar: Boolean get() = store.getBoolean(HALTED_BY_CAR, false)

	/** It has begun, or gone on, while the map was away. OsmAnd cannot move the map there until it is back. */
	var isNewToMap = false

	/** The trip that is on is one of those. A clock that was set by some seconds does no harm. */
	val isLongAgo: Boolean
		get() = abs(System.currentTimeMillis() - gotOnAt) > if (app.routingHelper.isPublicTransportMode) RIDE_MILLIS else GOES_ON_MILLIS

	/** The phone has a new place, with the map on the screen or not. */
	fun onFix(location: Location?) {
		val routing = app.routingHelper
		if (!routing.isFollowingMode) {
			left = 0
			if (routing.isPauseNavigation && app.settings.MAP_ACTIVITY_ENABLED) {
				// Halted, but looked at
				getOn()
			}
			return
		}
		val now = if (routing.isPublicTransportMode) awayFrom(routing.finalLocation, location) else routing.leftDistance
		if (app.settings.MAP_ACTIVITY_ENABLED || app.carNavigationSession != null) {
			// Also where there is a new way, or one more stop on it. In a car it is on for as long as that is, also with something else on its screen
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

	/** By one of the phone's own public transport lines there is no route that knows how far it still is: as the crow flies then. */
	private fun awayFrom(end: LatLon?, location: Location?): Int =
		if (end == null || location == null) 0 else MapUtils.getDistance(end, location.latitude, location.longitude).toInt()

	/** The map leaves the screen. Until now it was looked at, also where the phone had no place for a while, or the trip was halted. */
	fun onLeave() {
		if (app.routingHelper.run { isFollowingMode || isPauseNavigation }) {
			writtenAt = 0L
			getOn()
		}
	}

	/** It begins, or goes on after it was halted. Nobody is asked about the one before it any more: this may be in the car, where there is no map to see that. */
	fun begin() {
		store.edit().remove(HALTED).remove(HALTED_BY_CAR).apply()
		if (offer != null) {
			offer = null
		}
		isNewToMap = !app.settings.MAP_ACTIVITY_ENABLED
		getOn()
	}

	/** From now on it goes on only if somebody asks for that. */
	fun halt() = store.edit().putBoolean(HALTED, true).remove(HALTED_BY_CAR).apply()

	/** The car was switched off, and the trip halted for that. */
	fun haltByCar() = store.edit().putBoolean(HALTED_BY_CAR, true).apply()

	/** It has got on, or somebody goes on with it. */
	fun getOn() {
		gotOnAt = System.currentTimeMillis()
		val now = SystemClock.elapsedRealtime()
		if (writtenAt == 0L || now - writtenAt >= WRITE_MILLIS) {
			writtenAt = now
			store.edit().putLong(GOT_ON_AT, gotOnAt).apply()
		}
	}

	private fun written(trip: Offer): String {
		val points = JSONArray()
		trip.points.forEach { points.put(JSONArray().put(it.latitude).put(it.longitude).put(PointDescription.serializeToString(it.originalPointDescription))) }
		return JSONObject().put("to", trip.to).put("mode", trip.mode.stringKey).putOpt("track", trip.track).put("points", points).toString()
	}

	/** The offer that was there when the app ended. */
	private fun kept(): Offer? {
		val text = store.getString(OFFER, null)
		if (text == null || abs(System.currentTimeMillis() - offeredAt) > OFFER_MILLIS) {
			return null
		}
		return try {
			val trip = JSONObject(text)
			val points = trip.getJSONArray("points")
			val mode = ApplicationMode.valueOfStringKey(trip.getString("mode"), null)
			if (mode == null) null else Offer(trip.getString("to"), mode, (0 until points.length()).map { pointOf(points.getJSONArray(it)) },
				if (trip.has("track")) trip.getString("track") else null)
		} catch (e: JSONException) {
			LOG.error("The offer of an old trip cannot be read", e)
			null
		}
	}

	private fun pointOf(written: JSONArray): TargetPoint {
		val at = LatLon(written.getDouble(0), written.getDouble(1))
		return TargetPoint(at, PointDescription.deserializeFromString(written.getString(2), at))
	}

	private companion object {
		val LOG = PlatformUtil.getLog(OldTrip::class.java)
		const val GOT_ON_AT = "got_on_at"
		const val HALTED = "halted"
		const val HALTED_BY_CAR = "halted_by_car"
		const val OFFER = "offer"
		const val OFFERED_AT = "offered_at"
		const val WRITE_MILLIS = 15_000L
		/** A stop for petrol, with a phone that was started anew. */
		const val GOES_ON_MILLIS = 20 * 60_000L
		/** Below ground there is no fix at all. */
		const val RIDE_MILLIS = 60 * 60_000L
		/** Until the next morning, for who sleeps on the way. */
		const val OFFER_MILLIS = 18 * 60 * 60_000L
		/** Four minutes on foot. A phone that lies in a house wanders by less. */
		const val GETS_ON_METRES = 300
	}
}
