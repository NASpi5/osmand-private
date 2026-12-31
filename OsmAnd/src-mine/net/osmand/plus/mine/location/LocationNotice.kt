package net.osmand.plus.mine.location

import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.provider.Settings
import net.osmand.plus.OsmAndLocationProvider
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.map.Notice
import net.osmand.plus.utils.AndroidUtils

/**
 * What stands in the way of a current and exact location, for whoever taps the button that goes there. GPS does not reach
 * into most buildings. There a phone finds itself by the Wi-Fi around it, and on some that is off until it is asked for:
 * GrapheneOS has it as "Network location".
 */
class LocationNotice(private val activity: MapActivity) {

	private val app = activity.getApp()

	/** Null: nothing does, or the app has not been allowed to know, and OsmAnd asks for that itself. */
	fun find(): Notice? {
		val provider = app.locationProvider
		val fix = provider.lastKnownLocation
		if (fix != null && fix.accuracy <= WIDE_METRES || !OsmAndLocationProvider.isLocationPermissionAvailable(app)) {
			return null
		}
		return when {
			provider.isNetworkEnabled -> if (fix == null) Notice(R.string.mine_location_looking) else null
			!provider.isGPSEnabled -> Notice(R.string.mine_location_off, R.string.shared_string_settings, onAction = ::openSettings)
			hasNetwork() -> Notice(R.string.mine_location_gps_only, R.string.shared_string_settings, onAction = ::openSettings)
			fix == null -> Notice(R.string.mine_location_looking)
			else -> null
		}
	}

	/** Whether the phone can find itself without GPS at all, once that is turned on. */
	private fun hasNetwork(): Boolean =
		LocationManager.NETWORK_PROVIDER in (app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).allProviders

	private fun openSettings() {
		AndroidUtils.startActivityIfSafe(activity, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
	}

	private companion object {
		/** A fix by Wi-Fi is some twenty metres wide. */
		const val WIDE_METRES = 60f
	}
}
