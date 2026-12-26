package net.osmand.plus.mine.map

import android.content.Intent
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.measurementtool.StartPlanRouteBottomSheet
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.monitoring.OsmandMonitoringPlugin

/** What the menu card shows. */
class MenuState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var recording by mutableStateOf(false)
	var mapUpdates by mutableIntStateOf(0)
	/** The new map engine draws the map: parts of its map can be saved. */
	var engine by mutableStateOf(false)
}

/**
 * The account button's card, like Google Maps' account menu: the screens used most, with OsmAnd's whole
 * menu one row away.
 */
class MenuCard(
	private val activity: MapActivity,
	private val openAreas: () -> Unit,
	private val openSavedPage: () -> Unit,
	private val openSettingsPage: () -> Unit,
	private val openDrawer: () -> Unit
) {

	val state = MenuState()

	private val app = activity.getApp()

	// The card draws in a dialog window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { MenuCardUi(this@MenuCard) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	fun open(night: Boolean) {
		state.recording = monitoring() != null
		state.mapUpdates = mapUpdates()
		state.engine = MapEngine.isOn(activity)
		state.night = night
		state.open = true
	}

	fun close() {
		state.open = false
	}

	/** The saved places on our own page; OsmAnd's screen of them is a row of that page. */
	fun openSaved() {
		close()
		openSavedPage()
	}

	fun openTracks() = openMyPlaces(R.string.shared_string_tracks)

	fun recordTrip() {
		close()
		MapActivity.clearPrevActivityIntent()
		monitoring()?.askShowTripRecordingDialog(activity)
	}

	fun planRoute() {
		close()
		StartPlanRouteBottomSheet.showInstance(activity.supportFragmentManager)
	}

	fun openOfflineMaps() {
		close()
		activity.startActivity(Intent(activity, app.appCustomization.downloadActivity)
			.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
	}

	/** The parts of the new engine's map that are kept for use without a connection. */
	fun saveArea() {
		close()
		openAreas()
	}

	/** The settings used most on our own page; OsmAnd's settings are rows of that page. */
	fun openSettings() {
		close()
		openSettingsPage()
	}

	fun openAllTools() {
		close()
		openDrawer()
	}

	/** My places opens on the tab chosen last, so choose it first, as OsmAnd's menu does. */
	private fun openMyPlaces(@StringRes tab: Int) {
		close()
		app.settings.FAVORITES_TAB.set(tab)
		activity.startActivity(Intent(activity, app.appCustomization.myPlacesActivity)
			.setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
	}

	private fun monitoring(): OsmandMonitoringPlugin? =
		PluginsHelper.getActivePlugin(OsmandMonitoringPlugin::class.java)

	/** Downloaded maps with a newer version out, once the list of maps has come in. */
	private fun mapUpdates(): Int {
		val indexes = app.downloadThread.indexes
		return if (indexes.isDownloadedFromInternet) indexes.outdatedItems.activated().size else 0
	}
}
