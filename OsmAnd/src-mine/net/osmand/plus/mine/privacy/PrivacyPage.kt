package net.osmand.plus.mine.privacy

import android.net.Uri
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.search.OnlineSearch
import net.osmand.plus.mine.search.SearchService
import net.osmand.plus.mine.search.TilePlaces
import net.osmand.plus.mine.tor.TorNews
import net.osmand.plus.mine.traffic.TomTom
import net.osmand.plus.mine.transit.NationalRail
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.AndroidUtils
import java.net.MalformedURLException
import java.net.URL

/** What a service is asked for, each with a switch of its own. Those that want a key have none: without the key they are not asked. */
enum class Purpose(val service: AskedService, @StringRes val title: Int) {
	MAP(AskedService.OPEN_FREE_MAP, R.string.mine_asked_openfreemap_map),
	TILE_PLACES(AskedService.OPEN_FREE_MAP, R.string.mine_asked_openfreemap_places),
	SATELLITE(AskedService.ESRI, R.string.mine_asked_esri_for),
	FAR_PLACES(AskedService.PHOTON, R.string.mine_asked_photon_for),
	PHOTOS(AskedService.WIKIPEDIA, R.string.mine_asked_wikipedia_photos),
	ARTICLES(AskedService.WIKIPEDIA, R.string.mine_asked_wikipedia_titles),
	NAMES(AskedService.OPEN_STREET_MAP, R.string.mine_asked_osm_for),
	POSTCODES(AskedService.POSTCODES, R.string.mine_asked_postcodes_for),
	LONDON(AskedService.TFL, R.string.mine_asked_tfl_for),
	ELSEWHERE(AskedService.TRANSITOUS, R.string.mine_asked_transitous_for),
	ROADS(AskedService.FOSSGIS, R.string.mine_asked_fossgis_for),
	NEWER_MAPS(AskedService.OSMAND, R.string.mine_asked_osmand_for),
	SHORT_LINKS(AskedService.GOOGLE, R.string.mine_asked_google_for);

	companion object {
		fun of(service: AskedService): List<Purpose> = entries.filter { it.service == service }
	}
}

/** What the page on privacy shows. */
class PrivacyState {
	var open by mutableStateOf(false)
	var night by mutableStateOf(false)

	/** How the app goes online. */
	var door by mutableStateOf(Door.OPEN)

	/** What is in the way of that just now, once somebody [hasLooked]. */
	var noWay by mutableStateOf<NoWayOut?>(null)
	var hasLooked by mutableStateOf(false)
	var vpn by mutableStateOf(VpnCover.NONE)

	/** What is asked for. */
	var on by mutableStateOf(emptySet<Purpose>())

	/** The service of which all is told. */
	var unfolded by mutableStateOf<AskedService?>(null)

	/** Who was asked since the app was started, and who else. */
	var asked by mutableStateOf(emptyMap<AskedService, AskedServer>())
	/** When somebody has cleared that; 0 if nobody has. */
	var forgottenAt by mutableLongStateOf(0L)
	var others by mutableStateOf(emptyList<AskedServer>())

	/** Those that do not answer anybody who comes the way that the app does. */
	var turnedAway by mutableStateOf(emptySet<AskedService>())

	/** Null: they are still there, as far as is known. */
	var pieces by mutableStateOf<Pieces?>(null)

	/** What was kept of the map and the photos is to be deleted. */
	enum class Pieces { ASKED, GOING, GONE, FAILED }
}

/**
 * Who gets to know what: every service that the app asks, what for, what goes there and what of it was asked last, each with its switch. And how the app goes online at all ([OnlineDoor]).
 * Nothing is stored here but by the switches, and these are those of the settings page and the layers sheet. The settings page has a row for this one.
 *
 * [onKey]: asks for the key to a service. [onHistory]: leads to what was searched for and looked at. [onClose]: switches may be others now.
 */
class PrivacyPage(private val activity: MapActivity, private val tiles: TilePlaces, private val onKey: (AskedService) -> Unit, private val onHistory: () -> Unit, private val onClose: () -> Unit) {

	val state = PrivacyState()

	private val app = activity.getApp()
	private val door = app.onlineDoor
	private val habits = OnlineHabits(activity)
	private val search = OnlineSearch(activity)
	private val plugin get() = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)
	private val sources get() = plugin?.transitSources

	// The page draws in a dialog window of its own, so this view only hosts it
	private val view = ComposeView(activity).apply {
		setContent { PrivacyPageUi(this@PrivacyPage) }
	}

	fun attach(parent: ViewGroup) {
		parent.addView(view, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
	}

	/** [service]: the one that somebody wants to know all of. */
	fun open(night: Boolean, service: AskedService? = null) {
		state.night = night
		state.door = door.door
		state.hasLooked = false
		state.unfolded = service
		state.pieces = null
		readSwitches()
		state.open = true
	}

	fun close() {
		state.open = false
		onClose()
	}

	/** What changes by itself while the page is there. */
	suspend fun look() {
		val chosen = door.door
		val seen = withContext(Dispatchers.IO) { Seen(door.whyShut(), door.vpnCover, door.sent.servers()) }
		if (chosen == state.door) {
			state.noWay = seen.noWay
			state.hasLooked = true
		}
		state.vpn = seen.vpn
		val own = mapOf(AskedService.OPEN_STREET_MAP to search.server, AskedService.NATIONAL_RAIL to sources?.rail?.address)
			.mapValues { (_, address) -> address?.let(::nameOf) }
		fun serviceOf(server: AskedServer): AskedService? = AskedService.entries.find { it.has(server.name) || own[it] == server.name }
		val byService = seen.servers.groupBy(::serviceOf)
		state.forgottenAt = door.sent.forgottenAt
		state.asked = byService.mapNotNull { (service, servers) -> service?.let { it to together(servers) } }.toMap()
		state.others = byService[null].orEmpty().sortedByDescending { it.lastAt }
		state.turnedAway = setOfNotNull(AskedService.TFL.takeIf { sources?.run { asksTfl && isTurnedAway } == true },
			AskedService.NATIONAL_RAIL.takeIf { sources?.rail?.state == NationalRail.State.TURNED_AWAY })
	}

	private class Seen(val noWay: NoWayOut?, val vpn: VpnCover, val servers: List<AskedServer>)

	/** Wikipedia's words and its pictures come from several servers. */
	private fun together(servers: List<AskedServer>): AskedServer = servers.singleOrNull() ?: AskedServer(servers.first().name, servers.sumOf { it.times }, servers.maxOf { it.lastAt },
		servers.flatMap { it.questions }.sortedByDescending { it.at }.take(MOST_QUESTIONS))

	private fun nameOf(address: String): String? = try {
		URL(address).let { SentLately.nameOf(it.host, it.port) }
	} catch (e: MalformedURLException) {
		null
	}

	fun setDoor(way: Door) {
		state.hasLooked = false
		state.door = way
		door.door = way
	}

	/** How Tor is. */
	val tor: TorNews get() = door.torNews

	/** Other addresses for the services to see, or another try. */
	fun renewTor() = door.renewTor()

	fun openTorPage() = AndroidUtils.openUrl(activity, Uri.parse(TOR_PAGE), state.night)

	fun openVpnSettings() = openVpnSettings(activity)

	/** A service that wants a key has one, and is asked. */
	fun hasKey(service: AskedService): Boolean = when (service) {
		AskedService.NATIONAL_RAIL -> (sources?.rail?.state ?: NationalRail.State.OFF) != NationalRail.State.OFF
		AskedService.TOMTOM -> (plugin?.tomtom?.state ?: TomTom.State.OFF) != TomTom.State.OFF
		else -> false
	}

	fun askKey(service: AskedService) = onKey(service)

	fun openPolicy(service: AskedService) = AndroidUtils.openUrl(activity, Uri.parse(service.policy), state.night)

	fun set(purposes: List<Purpose>, on: Boolean) {
		for (purpose in purposes) {
			set(purpose, on)
			LOG.info("Privacy: ${purpose.name.lowercase()} ${if (on) "on" else "off"}")
		}
		readSwitches()
	}

	private fun readSwitches() {
		state.on = Purpose.entries.filter(::isOn).toSet()
	}

	private fun isOn(purpose: Purpose): Boolean = when (purpose) {
		Purpose.MAP -> MapEngine.isFetching(activity)
		Purpose.TILE_PLACES -> search.asks(SearchService.TILES)
		Purpose.SATELLITE -> MapEngine.isSatellite(activity)
		Purpose.FAR_PLACES -> search.asks(SearchService.FAR)
		Purpose.PHOTOS -> plugin?.wikipedia?.isOn == true
		Purpose.ARTICLES -> search.asks(SearchService.ARTICLES)
		Purpose.NAMES -> search.asks(SearchService.NAMES)
		Purpose.POSTCODES -> search.asks(SearchService.POSTCODES)
		Purpose.LONDON -> sources?.asksTfl == true
		Purpose.ELSEWHERE -> sources?.transitous?.isOn == true
		Purpose.ROADS -> plugin?.onlineWays?.isOn == true
		Purpose.NEWER_MAPS -> habits.looksForMaps
		Purpose.SHORT_LINKS -> habits.followsShortLinks
	}

	private fun set(purpose: Purpose, on: Boolean) {
		when (purpose) {
			Purpose.MAP -> MapEngine.setFetching(activity, on)
			Purpose.TILE_PLACES -> search.setAsks(SearchService.TILES, on)
			Purpose.SATELLITE -> MapEngine.setSatellite(activity, on)
			Purpose.FAR_PLACES -> search.setAsks(SearchService.FAR, on)
			Purpose.PHOTOS -> plugin?.wikipedia?.isOn = on
			Purpose.ARTICLES -> search.setAsks(SearchService.ARTICLES, on)
			Purpose.NAMES -> search.setAsks(SearchService.NAMES, on)
			Purpose.POSTCODES -> search.setAsks(SearchService.POSTCODES, on)
			Purpose.LONDON -> sources?.asksTfl = on
			Purpose.ELSEWHERE -> sources?.transitous?.isOn = on
			Purpose.ROADS -> plugin?.onlineWays?.isOn = on
			Purpose.NEWER_MAPS -> habits.looksForMaps = on
			Purpose.SHORT_LINKS -> habits.followsShortLinks = on
		}
	}

	fun openHistory() {
		close()
		onHistory()
	}

	fun forgetPieces() {
		val wikipedia = plugin?.wikipedia ?: return
		state.pieces = PrivacyState.Pieces.GOING
		KeptPieces(app, wikipedia, tiles).forget { isGone ->
			state.pieces = if (isGone) PrivacyState.Pieces.GONE else PrivacyState.Pieces.FAILED
			LOG.info("Privacy: what was kept of the map and the photos is ${if (isGone) "deleted" else "still there in part"}")
		}
	}

	fun forgetQuestions() {
		door.sent.forget()
		state.forgottenAt = door.sent.forgottenAt
		state.asked = emptyMap()
		state.others = emptyList()
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PrivacyPage::class.java)
		const val MOST_QUESTIONS = 40
		const val TOR_PAGE = "https://www.torproject.org/"
	}
}
