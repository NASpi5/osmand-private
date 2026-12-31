package net.osmand.plus.mine.privacy

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import net.osmand.plus.R
import net.osmand.plus.mine.map.Notice
import net.osmand.plus.utils.AndroidUtils

/** What helps when Tor or the VPN is not there, by which the app is to go online: the app or the settings that bring it back. */
class DoorHelp(private val activity: Activity) {

	/** The app that brings Tor along. */
	val hasOrbot: Boolean get() = try {
		activity.packageManager.getPackageInfo(ORBOT, 0)
		true
	} catch (e: PackageManager.NameNotFoundException) {
		false
	}

	/** The word on the map, with a button. Null where there is nothing to be done: whoever wants the app to stay offline knows that it is. */
	fun noticeOf(why: NoWayOut, isNight: Boolean): Notice? = when (why) {
		NoWayOut.NO_TOR -> Notice(R.string.mine_door_no_tor, if (hasOrbot) R.string.mine_door_open_orbot else R.string.mine_door_get_orbot) { openOrbot(isNight) }
		NoWayOut.NO_VPN -> Notice(R.string.mine_door_no_vpn, R.string.mine_door_vpn_settings, onAction = ::openVpnSettings)
		NoWayOut.PART_VPN -> Notice(R.string.mine_door_part_vpn, R.string.mine_door_vpn_settings, onAction = ::openVpnSettings)
		NoWayOut.SHUT -> null
	}

	/** Its own page on the web, if it is not on the phone. */
	fun openOrbot(isNight: Boolean) {
		val app = activity.packageManager.getLaunchIntentForPackage(ORBOT)
		if (app != null) AndroidUtils.startActivityIfSafe(activity, app) else AndroidUtils.openUrl(activity, Uri.parse(ORBOT_PAGE), isNight)
	}

	fun openVpnSettings() {
		AndroidUtils.startActivityIfSafe(activity, Intent(Settings.ACTION_VPN_SETTINGS))
	}

	private companion object {
		/** The manifest names it too: else Android would say that there is no such app. */
		const val ORBOT = "org.torproject.android"
		const val ORBOT_PAGE = "https://orbot.app/en/download/"
	}
}
