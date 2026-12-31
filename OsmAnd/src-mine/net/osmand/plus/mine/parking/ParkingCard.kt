package net.osmand.plus.mine.parking

import android.text.format.DateUtils.MINUTE_IN_MILLIS
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.utils.AndroidUtils

/** What the sheet of the parked car, the open [menu], has under its buttons: until when it may stand there, and what one has noted down. */
internal class ParkingCard(private val spot: ParkingSpot, private val menu: MapContextMenu) {

	/** 0 without a limit. */
	var until by mutableLongStateOf(spot.until)
		private set
	var note by mutableStateOf(spot.note)
		private set

	/** What is asked for. */
	enum class Asked { TIME, NOTE }

	var asked by mutableStateOf<Asked?>(null)
		private set

	/** What somebody has typed or turned there so far. It is kept here, since the sheet can be built anew meanwhile, as when a map has been downloaded. */
	var typed by mutableStateOf(TextFieldValue())
	var minutes by mutableIntStateOf(USUAL_MINUTES)

	/** Begins with what there is. */
	fun ask(what: Asked) {
		val left = ((until - System.currentTimeMillis()) / MINUTE_IN_MILLIS).toInt() / STEP * STEP
		minutes = if (left > 0) left.coerceAtMost(DAYS * DAY - STEP) else USUAL_MINUTES
		typed = TextFieldValue(note, TextRange(note.length))
		asked = what
	}

	fun leave() {
		asked = null
	}

	/** It may stand there for so long from now on; null for as long as one likes. */
	fun limit(minutes: Int?) {
		asked = null
		spot.limit(if (minutes == null) 0 else System.currentTimeMillis() + minutes * MINUTE_IN_MILLIS)
		until = spot.until
		if (until > 0) {
			// Without that nobody is told
			menu.mapActivity?.let { AndroidUtils.requestNotificationPermissionIfNeeded(it) }
		}
		// Its head tells the time as well
		menu.updateMenuUI()
	}

	fun write(text: String) {
		asked = null
		spot.write(text.trim())
		note = spot.note
	}

	companion object {
		/** With no more than that left one has to go. */
		const val FEW_MINUTES = 15
		const val HOUR = 60
		const val DAY = 24 * HOUR
		/** Longer than that nobody parks by the clock. */
		const val DAYS = 8
		const val STEP = 5
		/** What the wheels show at first. */
		private const val USUAL_MINUTES = 2 * HOUR
	}
}
