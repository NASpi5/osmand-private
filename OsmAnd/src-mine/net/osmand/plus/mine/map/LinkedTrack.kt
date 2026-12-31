package net.osmand.plus.mine.map

import android.net.Uri
import androidx.appcompat.app.AlertDialog
import java.io.File
import net.osmand.IndexConstants
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.utils.AndroidNetworkUtils

/**
 * A link "osmand.net/open-gpx?url=...&name=..." has the app load a track from any address. OsmAnd does so at once, and writes it over a track of that name. Any page can have
 * such a link, also as the words of one that looks like a place, so somebody is asked first, and it gets a name that is free. The question is there again where the screen is made
 * anew before it was answered, as when the phone is turned.
 */
class LinkedTrack(private val app: OsmandApplication) {

	private class Asked(val address: String, val name: String)

	/** What nobody has answered yet. */
	private var asked: Asked? = null
	private var dialog: AlertDialog? = null

	fun ask(activity: MapActivity, address: String, name: String) {
		LOG.info("A link has a track to load: somebody is asked first")
		detach()
		asked = Asked(address, name)
		attach(activity)
	}

	/** The map is on the screen. */
	fun attach(activity: MapActivity) {
		val track = asked ?: return
		if (dialog != null) {
			return
		}
		val file = free(track.name)
		dialog = AlertDialog.Builder(activity)
			.setTitle(R.string.mine_track_linked)
			.setMessage(activity.getString(R.string.mine_track_linked_about, file.name, Uri.parse(track.address).host ?: track.address))
			.setPositiveButton(R.string.mine_track_load) { _, _ -> load(track.address, file) }
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setOnDismissListener {
				asked = null
				dialog = null
			}
			.show()
	}

	/** The screen goes, and the question with it for now. */
	fun detach() {
		dialog?.setOnDismissListener(null)
		dialog?.dismiss()
		dialog = null
	}

	private fun load(address: String, file: File) = AndroidNetworkUtils.downloadFileAsync(address, file) { error ->
		if (error == null) {
			app.showShortToastMessage(R.string.ltr_or_rtl_combine_via_colon, app.getString(R.string.shared_string_download_successful), file.name)
		} else {
			app.showShortToastMessage(R.string.error_occurred_loading_gpx)
		}
		true
	}

	private fun free(name: String): File {
		val folder = app.getAppPath(IndexConstants.GPX_IMPORT_DIR)
		val start = name.removeSuffix(IndexConstants.GPX_FILE_EXT)
		return generateSequence(1) { it + 1 }.map { File(folder, start + (if (it == 1) "" else " ($it)") + IndexConstants.GPX_FILE_EXT) }.first { !it.exists() }
	}

	private companion object {
		val LOG = PlatformUtil.getLog(LinkedTrack::class.java)
	}
}
