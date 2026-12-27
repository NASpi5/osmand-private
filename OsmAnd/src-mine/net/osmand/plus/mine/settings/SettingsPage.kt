package net.osmand.plus.mine.settings

import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.plus.Version
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.search.OnlineSearch
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.shared.settings.enums.MetricsConstants

/** What the settings page shows. */
class SettingsState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	var units by mutableStateOf(MetricsConstants.KILOMETERS_AND_METERS)
	var voice by mutableStateOf(true)
	var engine by mutableStateOf(true)
	var online by mutableStateOf(true)
	/** The server that is asked for places, and whether another is being typed. */
	var onlineServer by mutableStateOf("")
	var editingServer by mutableStateOf(false)
	var version by mutableStateOf("")
}

/**
 * The settings used most on one page of our own, as Google Maps' settings are one list: units, the voice, the
 * map engine, and rows that lead to OsmAnd's screens for the rest. Nothing is stored here: each control sets
 * OsmAnd's own setting.
 */
class SettingsPage(private val activity: MapActivity) {

	val state = SettingsState()

	private val app = activity.getApp()
	private val onlineSearch = OnlineSearch(activity)

	// The page draws in a dialog window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { SettingsPageUi(this@SettingsPage) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	fun open(night: Boolean) {
		val settings = app.settings
		state.night = night
		state.units = settings.METRIC_SYSTEM.get()
		state.voice = !settings.VOICE_MUTE.get()
		state.engine = MapEngine.isOn(activity)
		state.online = onlineSearch.isOn
		state.onlineServer = onlineSearch.server
		state.version = Version.getFullVersion(app)
		state.open = true
	}

	fun close() {
		state.open = false
	}

	/** Distances in these units, for the way of travel that is chosen now. */
	fun setUnits(units: MetricsConstants) {
		app.settings.METRIC_SYSTEM.set(units)
		state.units = units
		activity.refreshMap()
	}

	/** The voice that speaks the turns of a trip. */
	fun setVoice(on: Boolean) {
		app.settings.VOICE_MUTE.set(!on)
		state.voice = on
	}

	fun setEngine(on: Boolean) {
		MapEngine.setOn(activity, on)
		state.engine = MapEngine.isOn(activity)
	}

	/** Places can be searched online too: see [OnlineSearch] for what is sent, when and where. */
	fun setOnline(on: Boolean) {
		onlineSearch.isOn = on
		state.online = on
		PlatformUtil.getLog(SettingsPage::class.java).info("Settings: online search ${if (on) "on" else "off"}")
	}

	fun setOnlineServer(address: String) {
		onlineSearch.server = address
		state.onlineServer = onlineSearch.server
		state.editingServer = false
	}

	/** One of OsmAnd's own settings screens, for the way of travel that is chosen now where it has one. */
	fun openScreen(screen: SettingsScreenType) {
		close()
		BaseSettingsFragment.showInstance(activity, screen, if (screen.profileDependent) app.settings.applicationMode else null)
	}
}
