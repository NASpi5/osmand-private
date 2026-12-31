package net.osmand.plus.mine.privacy

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.map.MapScreenState
import net.osmand.plus.mine.map.Notice
import net.osmand.plus.utils.AndroidUtils

/**
 * A word on the map when something was wanted from online and nobody was asked: Tor does not get through, or no VPN is on, by which the app is to go online. With a button that helps. Once each time the app
 * comes to the screen, and once more when another way was chosen. It waits until the map is free for it, and until Tor has had the time that it takes.
 *
 * [onPrivacy]: opens the page on privacy, where one sees how Tor is, gives it another try or goes another way. [isCovered]: a page lies over the map, and there it is said in its own places.
 */
class DoorNotice(private val activity: Activity, private val state: MapScreenState, private val onPrivacy: () -> Unit, private val isCovered: () -> Boolean) {

	private val door = (activity.application as OsmandApplication).onlineDoor
	private val handler = Handler(Looper.getMainLooper())

	/** It has been said of this one. */
	private var told: Door? = null

	/** And is to be said. */
	private var isDue = false

	private val note = Runnable {
		isDue = told != door.door
		update()
	}

	/** Called on whatever thread wanted to go online. */
	private val onRefused: (NoWayOut) -> Unit = { handler.post(note) }

	fun attach() {
		door.onRefused = onRefused
	}

	fun onResume() {
		told = null
	}

	/** With each refresh of the map's controls. */
	fun update() {
		if (!isDue || !state.barVisible || state.notice != null || isCovered()) {
			return
		}
		// It may be there by now
		val why = door.whyShut()
		isDue = why == NoWayOut.TOR_STARTS
		why?.let(::noticeOf)?.let { notice ->
			told = door.door
			state.notice = notice
		}
	}

	/** Null where there is nothing to be done: Tor is on its way, or whoever wants the app to stay offline knows that it is. */
	private fun noticeOf(why: NoWayOut): Notice? = when (why) {
		NoWayOut.NO_TOR -> Notice(R.string.mine_door_no_tor, R.string.mine_privacy, onAction = onPrivacy)
		NoWayOut.TOR_STUCK -> Notice(R.string.mine_door_tor_stuck, R.string.mine_privacy, onAction = onPrivacy)
		NoWayOut.NO_VPN -> Notice(R.string.mine_door_no_vpn, R.string.mine_door_vpn_settings) { openVpnSettings(activity) }
		NoWayOut.PART_VPN -> Notice(R.string.mine_door_part_vpn, R.string.mine_door_vpn_settings) { openVpnSettings(activity) }
		NoWayOut.TOR_STARTS, NoWayOut.OFFLINE, NoWayOut.SHUT -> null
	}

	/** The next screen may be there already. */
	fun detach() {
		if (door.onRefused === onRefused) {
			door.onRefused = null
		}
		handler.removeCallbacks(note)
	}
}

/** Those of the phone. */
internal fun openVpnSettings(activity: Activity) {
	AndroidUtils.startActivityIfSafe(activity, Intent(Settings.ACTION_VPN_SETTINGS))
}
