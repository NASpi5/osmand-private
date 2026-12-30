package net.osmand.plus.mine.privacy

import android.os.Handler
import android.os.Looper
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.map.MapScreenState

/**
 * A word on the map when something was wanted from online and nobody was asked: Tor is not running, or no VPN is on, by which the app is to go online. Once each time the app comes
 * to the screen, and once more when another way was chosen. [isCovered]: a page lies over the map, and there it is said in its own places.
 */
class DoorNotice(app: OsmandApplication, private val help: DoorHelp, private val state: MapScreenState, private val isCovered: () -> Boolean) {

	private val door = app.onlineDoor
	private val handler = Handler(Looper.getMainLooper())

	/** It has been said of this one. */
	private var told: Door? = null

	private val tell = Runnable {
		val chosen = door.door
		if (told != chosen && state.barVisible && state.notice == null && !isCovered()) {
			// It may be there by now
			door.whyShut()?.let { why -> help.noticeOf(why, state.night) }?.let { notice ->
				told = chosen
				state.notice = notice
			}
		}
	}

	/** Called on whatever thread wanted to go online. */
	private val onRefused: (NoWayOut) -> Unit = { handler.post(tell) }

	fun attach() {
		door.onRefused = onRefused
	}

	fun onResume() {
		told = null
	}

	/** The next screen may be there already. */
	fun detach() {
		if (door.onRefused === onRefused) {
			door.onRefused = null
		}
		handler.removeCallbacks(tell)
	}
}
