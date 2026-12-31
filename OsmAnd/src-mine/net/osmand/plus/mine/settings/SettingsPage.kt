package net.osmand.plus.mine.settings

import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import net.osmand.PlatformUtil
import net.osmand.plus.Version
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.engine.Traffic
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.privacy.AskedService
import net.osmand.plus.mine.privacy.Door
import net.osmand.plus.mine.privacy.PrivacyPage
import net.osmand.plus.mine.search.OnlineSearch
import net.osmand.plus.mine.search.TilePlaces
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.mine.transit.NationalRail
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.plus.utils.AndroidUtils
import net.osmand.router.GeneralRouter
import net.osmand.shared.settings.enums.MetricsConstants

/** What the settings page shows. */
class SettingsState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)
	/** OsmAnd's number for it: as the phone is, light or dark. */
	var theme by mutableIntStateOf(OsmandSettings.SYSTEM_DEFAULT_THEME)
	var units by mutableStateOf(MetricsConstants.KILOMETERS_AND_METERS)
	/** The scale is on the map all the time, not only while that is zoomed. */
	var scale by mutableStateOf(false)
	/** What routes by car keep away from, by the names of OsmAnd's routing parameters. */
	var avoided by mutableStateOf(emptySet<String>())
	var voice by mutableStateOf(true)
	var engine by mutableStateOf(true)
	var online by mutableStateOf(true)
	var photos by mutableStateOf(true)
	/** Public transport outside London. */
	var transitous by mutableStateOf(false)
	var onlineWays by mutableStateOf(false)
	/** The key for National Rail is being typed. */
	var editingRailKey by mutableStateOf(false)
	/** That for TomTom, and whether driving times go by the traffic. */
	var editingTrafficKey by mutableStateOf(false)
	var trafficTimes by mutableStateOf(true)
	/** How the app goes online, as the page on privacy has it. */
	var door by mutableStateOf(Door.OPEN)
	/** The server that is asked for places, and whether another is being typed. */
	var onlineServer by mutableStateOf("")
	var editingServer by mutableStateOf(false)
	var version by mutableStateOf("")
}

/**
 * The settings used most on one page of our own, as Google Maps' settings are one list: the theme, units, what
 * routes avoid, the voice, the map engine, and rows that lead to the page on privacy and to OsmAnd's screens for
 * the rest. Nothing is stored here: each control sets OsmAnd's own setting.
 */
class SettingsPage(private val activity: MapActivity, tiles: TilePlaces) {

	val state = SettingsState()

	private val app = activity.getApp()
	private val onlineSearch = OnlineSearch(activity)
	private val plugin get() = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)
	private val transitous get() = plugin?.transitSources?.transitous
	private val onlineWays get() = plugin?.onlineWays
	private val wikipedia get() = plugin?.wikipedia

	/** Who tells where the trains of Great Britain are, with a key. */
	val rail: NationalRail? get() = plugin?.transitSources?.rail

	/** Who tells how fast the cars go, with a key as well. */
	val tomtom: TomTom? get() = plugin?.tomtom

	/** Its switches are these ones and more. */
	val privacy = PrivacyPage(activity, tiles, { if (it == AskedService.TOMTOM) state.editingTrafficKey = true else state.editingRailKey = true },
		{ openScreen(SettingsScreenType.HISTORY_SETTINGS) }, ::read)

	// The page draws in a dialog window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { SettingsPageUi(this@SettingsPage) }
	}

	fun attach(parent: ViewGroup) {
		// The questions for a key come over both pages
		privacy.attach(parent)
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	fun open(night: Boolean) {
		state.night = night
		read()
		state.open = true
	}

	/** Who gets to know what, from the row of its own or from that of [service], or from the map without this page. */
	fun openPrivacy(service: AskedService? = null, night: Boolean = state.night) {
		state.night = night
		privacy.open(night, service)
	}

	private fun read() {
		val settings = app.settings
		state.theme = settings.OSMAND_THEME.get()
		state.units = settings.METRIC_SYSTEM.get()
		state.scale = plugin?.scaleWish?.isAlways == true
		state.avoided = AVOIDABLE.filter { avoiding(it).getModeValue(ApplicationMode.CAR) }.toSet()
		state.voice = !settings.VOICE_MUTE.get()
		state.engine = MapEngine.isOn(activity)
		state.online = onlineSearch.isOn
		state.onlineServer = onlineSearch.server
		state.photos = wikipedia?.isOn == true
		state.transitous = transitous?.isOn == true
		state.onlineWays = onlineWays?.isOn == true
		state.trafficTimes = tomtom?.givesTimes == true
		state.door = app.onlineDoor.door
		state.version = Version.getFullVersion(app)
	}

	/** Only the question for the key of National Rail, over the sheet of a station: that is there again once the key is good. */
	fun openRailKey(night: Boolean) {
		state.night = night
		state.editingRailKey = true
	}

	/** That question goes. [isTakenBack]: what was typed last is not to stay, as when it was refused. */
	fun closeRailKey(isTakenBack: Boolean) {
		if (isTakenBack) {
			rail?.takeBack()
		}
		state.editingRailKey = false
	}

	/** Only the question for the key to TomTom, over the directions: their times go by the traffic once the key is good. */
	fun openTrafficKey(night: Boolean) {
		state.night = night
		state.editingTrafficKey = true
	}

	/** That question goes, as the one above. */
	fun closeTrafficKey(isTakenBack: Boolean) {
		if (isTakenBack) {
			tomtom?.takeBack()
		}
		state.editingTrafficKey = false
	}

	/** The traffic leaves the map and the driving times with it. */
	fun removeTrafficKey() {
		Traffic.setOn(activity, false)
		tomtom?.removeKey()
		state.editingTrafficKey = false
	}

	/** Driving times go by the traffic: see [TomTom] for what is sent. */
	fun setTrafficTimes(on: Boolean) {
		tomtom?.givesTimes = on
		state.trafficTimes = tomtom?.givesTimes == true
		LOG.info("Settings: driving times ${if (on) "with" else "without"} traffic")
	}

	fun close() {
		state.open = false
	}

	/** With the page that lies over it. */
	fun closeAll() {
		if (privacy.state.open) privacy.close()
		close()
	}

	/**
	 * Light, dark or as the phone is, for the map, our screens and OsmAnd's, whatever the way of travel. A map
	 * that OsmAnd's menu had made light or dark by itself goes with the rest again.
	 */
	fun setTheme(theme: Int) {
		val settings = app.settings
		for (mode in ApplicationMode.allPossibleValues()) {
			settings.OSMAND_THEME.setModeValue(mode, theme)
			settings.DAYNIGHT_MODE.resetModeToDefault(mode)
		}
		state.theme = theme
		state.night = app.daynightHelper.isNightMode(settings.applicationMode, ThemeUsageContext.MAP)
		// As after a change on OsmAnd's own screens; it repaints the map and the menus
		activity.updateApplicationModeSettings(false)
		activity.updateStatusBarColor()
		LOG.info("Settings: theme $theme, ${if (state.night) "dark" else "light"} now")
	}

	/** Routes by car keep away from it from now on, or no longer do. [what]: one of [AVOIDABLE]. */
	fun setAvoided(what: String, avoided: Boolean) {
		avoiding(what).setModeValue(ApplicationMode.CAR, avoided)
		state.avoided = if (avoided) state.avoided + what else state.avoided - what
		app.routingHelper.onSettingsChanged(ApplicationMode.CAR)
	}

	private fun avoiding(what: String) = app.settings.getCustomRoutingBooleanProperty(what, false)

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
		LOG.info("Settings: online search ${if (on) "on" else "off"}")
	}

	fun setScale(isAlways: Boolean) {
		plugin?.scaleWish?.isAlways = isAlways
		state.scale = isAlways
		activity.refreshMap()
	}

	/** Photos and a few words on a place, from Wikipedia: see [net.osmand.plus.mine.place.Wikipedia]. */
	fun setPhotos(on: Boolean) {
		wikipedia?.isOn = on
		state.photos = wikipedia?.isOn == true
		LOG.info("Settings: photos of places ${if (on) "on" else "off"}")
	}

	/** Journeys by public transport outside London: see [net.osmand.plus.mine.transit.Transitous] for what is sent, and to whom. */
	fun setTransitous(on: Boolean) {
		transitous?.isOn = on
		state.transitous = transitous?.isOn == true
		LOG.info("Settings: Transitous ${if (on) "on" else "off"}")
	}

	/** Ways by road where the phone has no map: see [net.osmand.plus.mine.ways.OnlineWays] for what is sent, and to whom. */
	fun setOnlineWays(on: Boolean) {
		onlineWays?.isOn = on
		state.onlineWays = onlineWays?.isOn == true
		LOG.info("Settings: ways online ${if (on) "on" else "off"}")
	}

	/** Live trains of Great Britain: see [NationalRail] for what is sent, and to whom. Nothing [typed]: the key that is there stays. */
	fun setRailKey(typed: String, address: String) {
		rail?.set(typed, address)
		LOG.info("Settings: National Rail ${if (rail?.isOn == true) "on" else "off"}")
	}

	fun removeRailKey() {
		rail?.removeKey()
		state.editingRailKey = false
		LOG.info("Settings: National Rail off")
	}

	/** Where National Rail gives a key to anyone who signs up. */
	fun openRailSite() = AndroidUtils.openUrl(activity, Uri.parse(NationalRail.KEYS), state.night)

	fun setOnlineServer(address: String) {
		onlineSearch.server = address
		state.onlineServer = onlineSearch.server
		state.editingServer = false
	}

	/** The maps on the phone, which search and routes need, and those to download. */
	fun openOfflineMaps() {
		close()
		activity.startActivity(Intent(activity, app.appCustomization.downloadActivity)
			.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
	}

	/** One of OsmAnd's own settings screens, for the way of travel that is chosen now where it has one. */
	fun openScreen(screen: SettingsScreenType) {
		close()
		BaseSettingsFragment.showInstance(activity, screen, if (screen.profileDependent) app.settings.applicationMode else null)
	}

	companion object {
		private val LOG = PlatformUtil.getLog(SettingsPage::class.java)

		/** What Google Maps lets a driver avoid. */
		val AVOIDABLE = listOf(GeneralRouter.AVOID_MOTORWAY, GeneralRouter.AVOID_TOLL, GeneralRouter.AVOID_FERRIES)
	}
}
