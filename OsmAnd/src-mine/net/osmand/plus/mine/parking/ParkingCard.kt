package net.osmand.plus.mine.parking

import android.text.format.DateUtils.MINUTE_IN_MILLIS
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.utils.AndroidUtils

/** What the sheet of the parked car has under its buttons: until when it may stand there, and what one has noted down. [onChange]: the sheet has a line to tell anew. */
internal class ParkingCard(private val activity: MapActivity, private val spot: ParkingSpot, private val onChange: () -> Unit) {

	/** 0 without a limit. */
	var until by mutableLongStateOf(spot.until)
		private set
	var note by mutableStateOf(spot.note)
		private set

	/** What is asked for. */
	enum class Asked { TIME, NOTE }

	var asked by mutableStateOf<Asked?>(null)

	/** It may stand there for so long from now on; null for as long as one likes. */
	fun limit(minutes: Int?) {
		asked = null
		spot.limit(if (minutes == null) 0 else System.currentTimeMillis() + minutes * MINUTE_IN_MILLIS)
		until = spot.until
		if (until > 0) {
			// Without that nobody is told
			AndroidUtils.requestNotificationPermissionIfNeeded(activity)
		}
		onChange()
	}

	fun write(text: String) {
		asked = null
		spot.write(text.trim())
		note = spot.note
	}

	companion object {
		/** With no more than that left one has to go. */
		const val FEW_MINUTES = 15
	}
}
