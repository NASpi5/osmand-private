package net.osmand.plus.mine.search

import android.content.Context
import android.os.SystemClock
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication

/**
 * Where the phone is, or was when it last knew: what a search is near to. OsmAnd forgets a location two minutes
 * old, and the last one it had after twenty; a phone indoors may not find itself for longer than that. So the
 * last fix is kept here, and written down for the next start of the app. It stays on the phone.
 */
internal class LastFix(private val app: OsmandApplication) : OsmAndLocationListener {

	private val store = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)

	@Volatile
	private var last: LatLon? = read()
	private var savedAt = 0L

	fun attach() = app.locationProvider.addLocationListener(this)

	fun detach() = app.locationProvider.removeLocationListener(this)

	/** The location now, else the last there was. Null on a phone that never had one. */
	fun get(): LatLon? {
		val provider = app.locationProvider
		val known = provider.lastKnownLocation ?: provider.lastStaleKnownLocation
		return if (known != null && !isPlayed()) LatLon(known.latitude, known.longitude) else last
	}

	override fun updateLocation(location: Location?) {
		if (location == null || isPlayed()) {
			return
		}
		last = LatLon(location.latitude, location.longitude)
		val now = SystemClock.elapsedRealtime()
		if (savedAt == 0L || now - savedAt >= SAVE_MILLIS) {
			savedAt = now
			store.edit()
				.putLong(LATITUDE, location.latitude.toRawBits())
				.putLong(LONGITUDE, location.longitude.toRawBits())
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
		const val SAVE_MILLIS = 60_000L
	}
}
