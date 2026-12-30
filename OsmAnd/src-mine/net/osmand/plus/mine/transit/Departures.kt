package net.osmand.plus.mine.transit

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.transport.TransportStopType
import java.io.IOException
import java.util.Locale

/** What is known of what leaves one place next: the lines under its name and the board further down are asked for once. */
internal class PlaceBoard(val place: BoardPlace, source: StopSource?) {

	/** Who is asked; null as long as nobody may be. */
	var source by mutableStateOf(source)

	/** Null until something is known. */
	var board by mutableStateOf<Board?>(null)

	/** The last question came to nothing. */
	var hasFailed by mutableStateOf(false)

	/** Trains leave there, and nobody may be asked yet where they are. */
	var lacksTrains by mutableStateOf(false)

	/** What the clock says: how many minutes are left is counted from it. */
	var now by mutableLongStateOf(System.currentTimeMillis())

	var question: Job? = null
	var askedAt = 0L
	var toldAt = 0L

	fun hear(told: Board) {
		board = told
		hasFailed = false
		toldAt = System.currentTimeMillis()
		now = toldAt
	}
}

/**
 * What leaves a station or a stop next, on top of its details, as Google Maps has it. A tap on a line shows the next bus or train with
 * all its stops, and those after it ([TransitSheet]).
 */
class Departures {

	private val main = Handler(Looper.getMainLooper())
	private val scope = MainScope()
	private val plugin: MapScreenPlugin? get() = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)
	private var known: PlaceBoard? = null
	private var raisedFor: LatLon? = null
	private var raisedAt = 0L

	/** Called each time the sheet builds its details. What is no station and no stop gets nothing. */
	fun show(details: ViewGroup, menu: MapContextMenu, nightMode: Boolean) {
		val state = stateOf(menu) ?: return
		val lifecycle = menu.mapActivity?.lifecycle
		val view = ComposeView(details.context)
		var isResized = false
		// Not while the page of a bus lies over the sheet: nobody sees it then, and the sheet does not measure itself
		val isSeen = {
			val isShown = view.isShown && lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != false
			if (isShown && isResized) {
				isResized = false
				menu.updateLayout()
			}
			isShown
		}
		view.setContent {
			MineTheme(nightMode) {
				DeparturesBoard(this, state, nightMode, isSeen, { if (view.isShown) menu.updateLayout() else isResized = true }) { raise(state.place) }
			}
		}
		details.addView(view, 0, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
	}

	/**
	 * Called when the sheet lays out its title. A London station or stop shows its lines there by name, as
	 * Google's sheet does, in place of OsmAnd's grid of route codes: those of the map's own data at once, then
	 * TfL's. False for other places, which keep that grid.
	 */
	fun showLines(container: ViewGroup, menu: MapContextMenu, nightMode: Boolean): Boolean {
		container.findViewWithTag<View>(LINES_TAG)?.let { container.removeView(it) }
		val state = stateOf(menu)?.takeIf { Tfl.covers(it.place.latLon) } ?: return false
		for (i in 0 until container.childCount) {
			container.getChildAt(i).visibility = View.GONE
		}
		val offline = offlineLines(menu)
		val row = ComposeView(container.context).apply {
			tag = LINES_TAG
			setContent {
				MineTheme(nightMode) {
					LinesRow(state.board?.lines.orEmpty().ifEmpty { offline }, { opens(state, it, nightMode) }) { if (isShown) menu.updateLayout() }
				}
			}
		}
		container.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		return true
	}

	/** The same as before for the same place: its sheet is built anew now and then. */
	private fun stateOf(menu: MapContextMenu): PlaceBoard? {
		val place = placeOf(menu) ?: return null
		val source = (plugin ?: return null).transitSources.at(place)
		return known?.takeIf { it.place == place && it.source === source } ?: PlaceBoard(place, source).also { known = it }
	}

	/**
	 * The stop's own routes in the map's data, until TfL answers or when it cannot be reached. Not trains: OSM
	 * names their services by codes, where TfL and Google name the companies.
	 */
	private fun offlineLines(menu: MapContextMenu): List<StopLine> =
		menu.localTransportStopRoutes.orEmpty()
			.mapNotNull { stop ->
				val ref = stop.route?.ref?.trim().orEmpty()
				val mode = when (stop.type) {
					TransportStopType.SUBWAY -> "tube"
					TransportStopType.BUS, TransportStopType.TROLLEYBUS -> Leg.BUS
					TransportStopType.TRAM -> "tram"
					TransportStopType.LIGHT_RAIL -> "dlr"
					else -> null
				}
				// TfL's ids, such as hammersmith-city, give the lines their colours
				if (ref.isEmpty() || mode == null) null
				else StopLine(ref.lowercase(Locale.UK).replace(" & ", "-").replace(' ', '-'), ref, mode)
			}
			.distinctBy { it.id }
			.sortedWith(TflStops.LINE_ORDER)

	/**
	 * A sheet showing only its title rises to half height when departures come in, as Google's does for a
	 * station. Once per opening: not again when the sheet rebuilds after the user has lowered it.
	 */
	private fun raise(place: BoardPlace) {
		val now = System.currentTimeMillis()
		if (raisedFor != place.latLon || now - raisedAt > REOPEN_MS) {
			raisedFor = place.latLon
			raisedAt = now
			plugin?.raiseSheet()
		}
	}

	/**
	 * Asks the service, unless it is being asked already: the sheet builds its views more than once as it opens, and the question of
	 * the first of them goes on for the others. What is there stays until the answer has come.
	 */
	internal suspend fun ask(state: PlaceBoard, source: StopSource) =
		(state.question?.takeIf { it.isActive } ?: scope.launch { read(state, source) }.also { state.question = it }).join()

	/** There is a key for National Rail. */
	internal val hasTrains: Boolean get() = plugin?.transitSources?.rail?.let { it.state != NationalRail.State.OFF } == true

	/** Whether trains leave there of which National Rail would know. The key for it can have come while the sheet was there. */
	internal suspend fun lookForTrains(state: PlaceBoard) {
		val sources = plugin?.transitSources ?: return
		val isStation = withContext(Dispatchers.IO) { sources.hasTrains(state.place) }
		state.lacksTrains = isStation && !sources.rail.isOn
		turnTo(state, sources.at(state.place))
	}

	/** The question for the key. */
	internal fun askRailKey() {
		plugin?.askRailKey()
	}

	private fun turnTo(state: PlaceBoard, source: StopSource?) {
		if (state.source !== source) {
			state.question?.cancel()
			state.askedAt = 0L
			state.source = source
		}
	}

	private suspend fun read(state: PlaceBoard, source: StopSource) {
		try {
			withContext(Dispatchers.IO) {
				source.board(state.place) { told -> main.post { state.hear(told) } }
			}
		} catch (e: IOException) {
			state.hasFailed = true
		}
		state.askedAt = System.currentTimeMillis()
		// TfL can have turned the app away: somebody else knows the stop as well
		plugin?.transitSources?.let { turnTo(state, withContext(Dispatchers.IO) { it.at(state.place) }) }
	}

	/** The next one of that line with all its stops, or if nobody tells those, all of the line that leave there. */
	internal fun open(state: PlaceBoard, row: BoardRow, next: Departure, night: Boolean) {
		plugin?.openTransit(if (row.source.knowsRun(row.line, next)) RunPage(row.source, row.line, next, row.departures) else boardPage(state, state.source ?: row.source, row.line.name), night)
	}

	/** What a tap on one of the lines of that place leads to: all of it, or where there is no page of it what it has next there. Null if there is neither. */
	private fun opens(state: PlaceBoard, line: StopLine, night: Boolean): (() -> Unit)? {
		val plugin = plugin ?: return null
		val hasPage = line.mode in TflLines.MODES && plugin.transitSources.hasTfl
		val source = state.source?.takeIf { state.board?.rows.orEmpty().any { it.line.name == line.shortName } }
		return if (!hasPage && source == null) null else {
			{
				if (!(hasPage && plugin.openLine(line.id, state.place.latLon, night)) && source != null) {
					plugin.openTransit(boardPage(state, source, line.shortName), night)
				}
			}
		}
	}

	/** All that leaves there. */
	internal fun openAll(state: PlaceBoard, night: Boolean) {
		plugin?.openTransit(boardPage(state, state.source ?: return, null), night)
	}

	private fun boardPage(state: PlaceBoard, source: StopSource, line: String?) = BoardPage(source, state.place, line, state.board, state.toldAt)

	/** What the user was told that Transitous gets, it may have. */
	internal fun turnOnTransitous(state: PlaceBoard) {
		val sources = plugin?.transitSources ?: return
		sources.transitous.isOn = true
		LOG.info("Departures: Transitous is on")
		turnTo(state, sources.at(state.place))
	}

	private fun placeOf(menu: MapContextMenu): BoardPlace? {
		val latLon = menu.latLon ?: return null
		val place = menu.`object`
		val amenity = place as? Amenity ?: (place as? BaseDetailsObject)?.syntheticAmenity
		// It can be several things at once. Of a place from online that OsmAnd has no word for a sentence stands there: "Central business district in ..."
		val kinds = amenity?.subType.orEmpty().split(';').map { it.trim() }
		val isBusStop = kinds.any { it in BUS_SUBTYPES }
		// Its own routes; the list also has those of the stops nearby, and a bus stop can be next to a station
		val routes = menu.transportStopRoutes.orEmpty().filter { it.distance <= SAME_STOP_M }
		val nearest = routes.minOfOrNull { it.distance } ?: 0
		val own = routes.filter { it.distance <= nearest + SAME_SPOT_M }.mapNotNull { it.type }
		val isRail = when {
			kinds.any { it in RAIL_SUBTYPES } -> true
			isBusStop -> false
			// There are stations of nothing but buses
			STATION in kinds -> own.isEmpty() || own.any { it in RAIL_TYPES }
			else -> own.any { it in RAIL_TYPES }
		}
		val isBus = isBusStop || own.any { it == TransportStopType.BUS || it == TransportStopType.TROLLEYBUS }
		val isPier = !isRail && !isBus && Tfl.covers(latLon) && (PIER in kinds || own.any { it == TransportStopType.FERRY })
		if (!isRail && !isBus && !isPier) {
			return null
		}
		val title = menu.titleStr.orEmpty()
		// "Trafalgar Square / Charing Cross Station (48121)": the number is on the post, and TfL knows the stop by it
		val code = CODE.find(title)?.takeIf { isBus && Tfl.covers(latLon) }
		return BoardPlace(latLon, if (code == null) title else title.removeRange(code.range).trim(), isRail, isBus, code = code?.groupValues?.get(1), isPier = isPier)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(Departures::class.java)
		const val LINES_TAG = "mine_lines"
		const val SAME_STOP_M = 30
		const val SAME_SPOT_M = 2
		/** Longer than a sheet rebuild takes, shorter than closing and opening the place again. */
		const val REOPEN_MS = 90_000L

		const val STATION = "public_transport_station"
		const val PIER = "ferry_terminal"
		val BUS_SUBTYPES = setOf("bus_stop", "bus_station")
		val RAIL_SUBTYPES = setOf("railway_station", "subway_station", "subway_entrance", "tram_stop", "railway_halt", "light_rail_station", "station",
			"halt")
		val RAIL_TYPES = setOf(TransportStopType.SUBWAY, TransportStopType.TRAIN, TransportStopType.RAILWAY,
			TransportStopType.LIGHT_RAIL, TransportStopType.TRAM, TransportStopType.MONORAIL, TransportStopType.FUNICULAR)
		val CODE = Regex("\\s*\\((\\d{5})\\)\\s*$")
	}
}
