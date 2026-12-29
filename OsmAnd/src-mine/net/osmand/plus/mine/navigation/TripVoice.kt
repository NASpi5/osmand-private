package net.osmand.plus.mine.navigation

import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.preferences.CommonPreference

/** How much is said on a trip: all of it, nothing but warnings, or nothing at all. */
enum class Said { ALL, WARNINGS, NOTHING }

/**
 * The voice of a trip. OsmAnd can turn its voice on and off, for each profile. Between the two there is one that leaves the turns out and still warns of speed cameras, of a limit that is passed and of
 * whatever else OsmAnd is set to warn of, as Google Maps has it.
 */
class TripVoice(private val app: OsmandApplication, private val onlyWarnings: CommonPreference<Boolean>) {

	var said: Said
		get() = when {
			app.routingHelper.voiceRouter.isMute -> Said.NOTHING
			onlyWarnings.get() -> Said.WARNINGS
			else -> Said.ALL
		}
		set(value) {
			onlyWarnings.set(value == Said.WARNINGS)
			app.routingHelper.voiceRouter.isMute = value == Said.NOTHING
		}

	/** Asked before anything but a warning is said. */
	val saysTurns: Boolean get() = !onlyWarnings.get()
}
