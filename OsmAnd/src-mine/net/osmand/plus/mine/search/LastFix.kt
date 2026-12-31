package net.osmand.plus.mine.search

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils

/**
 * Where the phone is, or was when it last knew: what a search is near to, and where the dot on the map stands. A phone indoors
 * may not find itself for a long time. So the last fix is written down for the next start of the app, which begins with it
 * (OsmAndLocationProvider). It stays on the phone.
 */
class LastFix(private val app: OsmandApplication) : OsmAndLocationListener {

	private val store = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)

	@Volatile
	private var last: LatLon? = read()
	private var savedAt = 0L

	private val handler = Handler(Looper.getMainLooper())

	/** The dot turns grey with a drawing of the map, and a map at rest is not drawn. */
	private val turnGrey = Runnable { app.osmandMap.refreshMap() }

	fun attach() = app.locationProvider.addLocationListener(this)

	fun detach() {
		app.locationProvider.removeLocationListener(this)
		handler.removeCallbacks(turnGrey)
	}

	/** The location now, else the last there was. Null on a phone that never had one. */
	fun get(): LatLon? {
		val provider = app.locationProvider
		val known = provider.lastKnownLocation ?: provider.lastStaleKnownLocation
		return if (known != null && !isPlayed()) LatLon(known.latitude, known.longitude) else last
	}

	/** The last fix that was written down, with its time. */
	val kept: Location?
		get() = read()?.let {
			Location(KEPT, it.latitude, it.longitude).apply {
				time = store.getLong(TIME, 0L)
				if (store.contains(ACCURACY)) {
					accuracy = store.getFloat(ACCURACY, 0f)
				}
			}
		}

	/** When that was, by the clock of the phone. 0 if it is not known. */
	val seenAt: Long get() = store.getLong(SEEN_AT, 0L)

	/** The newest fix that Android has, whichever app asked for it. */
	@get:SuppressLint("MissingPermission")
	val known: Location?
		get() {
			val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
			val newest = manager.getProviders(true).mapNotNull {
				try {
					manager.getLastKnownLocation(it)
				} catch (e: SecurityException) {
					null
				}
			}.maxByOrNull { it.time }
			return OsmAndLocationProvider.convertLocation(newest, app)
		}

	/**
	 * What a search is near to, and looks around first: where the phone is, or last was, as long as the map shows
	 * that part of the country. With the map moved to another part, the middle of the map: what is typed there is
	 * looked for there. As in Google Maps. OsmAnd's own page goes by the middle of the map alone.
	 */
	fun origin(): LatLon {
		val map = app.osmandMap.mapView
		val centre = LatLon(map.latitude, map.longitude)
		val here = get() ?: return centre
		return if (map.currentRotatedTileBox.containsLatLon(here) || isNear(here, centre)) here else centre
	}

	/** Where the phone is, for how far it is from there to that spot. Null in another part of the country: nobody walks there. */
	fun near(spot: LatLon): LatLon? = get()?.takeIf { isNear(it, spot) }

	private fun isNear(here: LatLon, spot: LatLon): Boolean = MapUtils.getDistance(here, spot) <= NEAR_HERE_M

	override fun updateLocation(location: Location?) {
		if (location == null || isPlayed()) {
			return
		}
		handler.removeCallbacks(turnGrey)
		handler.postDelayed(turnGrey, GREY_MILLIS)
		last = LatLon(location.latitude, location.longitude)
		val now = SystemClock.elapsedRealtime()
		if (savedAt == 0L || now - savedAt >= SAVE_MILLIS) {
			savedAt = now
			store.edit()
				.putLong(LATITUDE, location.latitude.toRawBits())
				.putLong(LONGITUDE, location.longitude.toRawBits())
				.putLong(TIME, location.time)
				.putLong(SEEN_AT, System.currentTimeMillis())
				.putFloat(ACCURACY, location.accuracy)
				.apply()
		}
	}

	/** A route that OsmAnd drives by itself (its simulation, the engine's trial drive) is not where the phone is. */
	private fun isPlayed(): Boolean = app.locationProvider.locationSimulation.isRouteAnimating

	private fun read(): LatLon? {
		if (!store.contains(LATITUDE) || !store.contains(LONGITUDE)) {
			return null
		}
		val latitude = Double.fromBits(store.getLong(LATITUDE, 0L))
		val longitude = Double.fromBits(store.getLong(LONGITUDE, 0L))
		return if (latitude in -90.0..90.0 && longitude in -180.0..180.0) LatLon(latitude, longitude) else null
	}

	private companion object {
		const val FILE = "mine_last_fix"
		const val LATITUDE = "latitude"
		const val LONGITUDE = "longitude"
		const val TIME = "time"
		const val SEEN_AT = "seen_at"
		const val ACCURACY = "accuracy"
		/** Who found the phone then does not matter any more. */
		const val KEPT = "kept"
		const val SAVE_MILLIS = 15_000L
		/** OsmAnd's two minutes, after which a fix is where the phone was, and a moment more. */
		const val GREY_MILLIS = 120_500L
		// The map is "where the phone is" up to here from it
		const val NEAR_HERE_M = 50_000.0
	}
}
