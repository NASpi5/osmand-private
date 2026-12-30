package net.osmand.plus.mine.privacy

import android.os.Handler
import android.os.Looper
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.map.MapScreenState

/**
 * A word on the map when something was wanted from online and nobody was asked: Tor is not running, or no VPN is on, by which the app is to go online. Once each time the app comes
 * to the screen, and once more when another way was chosen. It waits until the map is free for it. [isCovered]: a page lies over the map, and there it is said in its own places.
 */
class DoorNotice(app: OsmandApplication, private val help: DoorHelp, private val state: MapScreenState, private val isCovered: () -> Boolean) {

	private val door = app.onlineDoor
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
		isDue = false
		// It may be there by now
		val why = door.whyShut() ?: return
		help.noticeOf(why, state.night)?.let { notice ->
			told = door.door
			state.notice = notice
		}
	}

	/** The next screen may be there already. */
	fun detach() {
		if (door.onRefused === onRefused) {
			door.onRefused = null
		}
		handler.removeCallbacks(note)
	}
}
