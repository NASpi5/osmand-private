package net.osmand.plus.mine.map

import android.net.Uri
import androidx.appcompat.app.AlertDialog
import java.io.File
import net.osmand.IndexConstants
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity

/**
 * A link "osmand.net/open-gpx?url=...&name=..." has the app load a track from any address. OsmAnd does so at once, and writes it over a track of that name. Any page can have
 * such a link, also as the words of one that looks like a place, so somebody is asked first, and it gets a name that is free.
 */
class LinkedTrack(private val activity: MapActivity) {

	/** [load] is told where the track goes. */
	fun ask(address: String, name: String, load: (File) -> Unit) {
		val file = free(name)
		LOG.info("A link has a track to load: somebody is asked first")
		AlertDialog.Builder(activity)
			.setTitle(R.string.mine_track_linked)
			.setMessage(activity.getString(R.string.mine_track_linked_about, file.name, Uri.parse(address).host ?: address))
			.setPositiveButton(R.string.mine_track_load) { _, _ -> load(file) }
			.setNegativeButton(R.string.shared_string_cancel, null)
			.show()
	}

	private fun free(name: String): File {
		val folder = activity.app.getAppPath(IndexConstants.GPX_IMPORT_DIR)
		val start = name.removeSuffix(IndexConstants.GPX_FILE_EXT)
		return generateSequence(1) { it + 1 }.map { File(folder, start + (if (it == 1) "" else " ($it)") + IndexConstants.GPX_FILE_EXT) }.first { !it.exists() }
	}

	private companion object {
		val LOG = PlatformUtil.getLog(LinkedTrack::class.java)
	}
}
