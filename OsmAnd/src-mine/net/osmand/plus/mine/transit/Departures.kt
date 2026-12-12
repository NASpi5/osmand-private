package net.osmand.plus.mine.transit

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.transport.TransportStopType
import java.io.IOException
import java.util.Locale

/** A London station or stop, as the place sheet knows it. */
class BoardPlace(val latLon: LatLon, val name: String, val rail: Boolean, val bus: Boolean)

/** What is due at a place: the stop TfL matched (null if none), its departures, and the lines that call there. */
class Board(val stopName: String?, val indicator: String?, val rows: List<BoardRow>, val lines: List<StopLine>)

/** One line towards one destination, with its next few times in seconds. */
class BoardRow(val lineName: String, val color: Int, val destination: String, val platform: String?,
	val seconds: List<Int>)

/** Live TfL departures on top of the details of a London station or stop, like Google's departure board. */
class Departures {

	private var tfl: Tfl? = null
	private var cachedPlace: LatLon? = null
	private var cachedBoard: Board? = null
	private var cachedAt = 0L
	private var raisedFor: LatLon? = null
	private var raisedAt = 0L

	// One fetch for the sheet's title and its board, which ask at the same time
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
	private var fetching: Deferred<Board>? = null
	private var fetchingFor: LatLon? = null

	/** Called each time the sheet builds its details. Places that are not London stations or stops get nothing. */
	fun show(details: ViewGroup, menu: MapContextMenu, nightMode: Boolean) {
		val place = placeOf(menu) ?: return
		if (tfl == null) {
			tfl = Tfl.forApp(details.context)
		}
		val lifecycle = menu.mapActivity?.lifecycle
		val board = ComposeView(details.context).apply {
			setContent {
				MineTheme(nightMode) {
					DeparturesBoard(this@Departures, place, nightMode, lifecycle, { menu.updateLayout() }) {
						raise(menu, place)
					}
				}
			}
		}
		details.addView(board, 0, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
	}

	/**
	 * Called when the sheet lays out its title. A London station or stop shows its lines there by name, as
	 * Google's sheet does, in place of OsmAnd's grid of route codes: those of the map's own data at once, then
	 * TfL's. False for other places, which keep that grid.
	 */
	fun showLines(container: ViewGroup, menu: MapContextMenu, nightMode: Boolean): Boolean {
		container.findViewWithTag<View>(LINES_TAG)?.let { container.removeView(it) }
		val place = placeOf(menu) ?: return false
		if (tfl == null) {
			tfl = Tfl.forApp(container.context)
		}
		for (i in 0 until container.childCount) {
			container.getChildAt(i).visibility = View.GONE
		}
		val offline = offlineLines(menu)
		val row = ComposeView(container.context).apply {
			tag = LINES_TAG
			setContent {
				MineTheme(nightMode) {
					LinesRow(this@Departures, place, offline) { menu.updateLayout() }
				}
			}
		}
		container.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
		return true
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
					TransportStopType.BUS, TransportStopType.TROLLEYBUS -> BUS
					TransportStopType.TRAM -> "tram"
					TransportStopType.LIGHT_RAIL -> "dlr"
					else -> null
				}
				// TfL's ids, such as hammersmith-city, give the lines their colours
				if (ref.isEmpty() || mode == null) null
				else StopLine(ref.lowercase(Locale.UK).replace(" & ", "-").replace(' ', '-'), ref, mode)
			}
			.distinctBy { it.id }
			.sortedWith(LINE_ORDER)

	/**
	 * A sheet showing only its title rises to half height when departures come in, as Google's does for a
	 * station. Once per opening: not again when the sheet rebuilds after the user has lowered it.
	 */
	private fun raise(menu: MapContextMenu, place: BoardPlace) {
		val now = System.currentTimeMillis()
		if (raisedFor != place.latLon || now - raisedAt > REOPEN_MS) {
			raisedFor = place.latLon
			raisedAt = now
			if (menu.currentMenuState == MenuState.HEADER_ONLY) {
				menu.openMenuHalfScreen()
			}
		}
	}

	/** The board for a place, from TfL unless the sheet fetched it moments ago. */
	@Throws(IOException::class)
	internal suspend fun board(place: BoardPlace): Board {
		val cached = cachedBoard
		if (cached != null && cachedPlace == place.latLon && System.currentTimeMillis() - cachedAt < FRESH_MS) {
			return cached
		}
		val running = fetching?.takeIf { fetchingFor == place.latLon && it.isActive }
		val job = running ?: scope.async(Dispatchers.IO) { fetch(place) }.also {
			fetching = it
			fetchingFor = place.latLon
		}
		val board = job.await()
		cachedPlace = place.latLon
		cachedBoard = board
		cachedAt = System.currentTimeMillis()
		return board
	}

	private fun placeOf(menu: MapContextMenu): BoardPlace? {
		val latLon = menu.latLon ?: return null
		if (!Tfl.covers(latLon)) {
			return null
		}
		val place = menu.`object`
		val amenity = place as? Amenity ?: (place as? BaseDetailsObject)?.syntheticAmenity
		val subType = amenity?.subType.orEmpty()
		// Routes of the stop itself; the list also has those of stops nearby
		val own = menu.transportStopRoutes.orEmpty().filter { it.distance <= SAME_STOP_M }.mapNotNull { it.type }
		val rail = subType in RAIL_SUBTYPES || own.any { it in RAIL_TYPES }
		val bus = subType.contains("bus") || own.any { it == TransportStopType.BUS || it == TransportStopType.TROLLEYBUS }
		return if (rail || bus) BoardPlace(latLon, menu.titleStr.orEmpty(), rail, bus) else null
	}

	@Throws(IOException::class)
	private fun fetch(place: BoardPlace): Board {
		val tfl = tfl ?: return Board(null, null, emptyList(), emptyList())
		val stops = stopsFor(tfl, place)
		if (stops.isEmpty()) {
			return Board(null, null, emptyList(), emptyList())
		}
		var failure: IOException? = null
		val arrivals = stops.flatMap { stop ->
			try {
				tfl.arrivals(stop.id)
			} catch (e: IOException) {
				failure = e
				emptyList<Arrival>()
			}
		}
		if (arrivals.isEmpty()) {
			failure?.let { throw it }
		}
		val first = stops.first()
		return Board(first.name, if (place.rail) null else first.indicator, rows(arrivals),
			stops.flatMap { it.lines }.distinctBy { it.id }.sortedWith(LINE_ORDER))
	}

	/** The stations named like the place (an interchange has one per network), or the bus stop at it. */
	private fun stopsFor(tfl: Tfl, place: BoardPlace): List<StopPoint> {
		if (place.rail) {
			val stations = tfl.stopsNear(place.latLon, Tfl.STATIONS, STATION_RADIUS_M)
			val wanted = words(place.name)
			val named = stations.filter { station -> words(station.name).any { it in wanted } }
			if (named.isNotEmpty()) {
				return named.take(MAX_STATIONS)
			}
			stations.firstOrNull { it.distance <= NEAREST_M }?.let { return listOf(it) }
		}
		if (place.bus) {
			tfl.stopsNear(place.latLon, Tfl.BUS_STOPS, BUS_STOP_RADIUS_M).firstOrNull()?.let { return listOf(it) }
		}
		return emptyList()
	}

	private fun rows(arrivals: List<Arrival>): List<BoardRow> =
		arrivals.groupBy { it.lineName to it.heading }
			.map { (_, due) ->
				val first = due.first()
				BoardRow(first.lineName, TflColors.of(first.lineId, first.mode), first.heading,
					first.platform.takeIf { first.mode != BUS },
					due.map { it.seconds }.sorted().distinct().take(TIMES))
			}
			.sortedBy { it.seconds.first() }
			.take(MAX_ROWS)

	private companion object {
		const val BUS = "bus"
		const val LINES_TAG = "mine_lines"
		val MODE_ORDER = listOf("tube", "elizabeth-line", "overground", "dlr", "tram", "national-rail", "river-bus",
			"cable-car", BUS, "coach")

		/** Trains before buses, as on Google's sheet; buses by number, night buses after the others. */
		val LINE_ORDER = compareBy<StopLine>(
			{ MODE_ORDER.indexOf(it.mode).let { i -> if (i < 0) MODE_ORDER.size else i } },
			{ if (it.name.length > 1 && it.name[0] == 'N' && it.name.drop(1).all(Char::isDigit)) 1 else 0 },
			{ it.name.filter(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE },
			{ it.name })
		const val SAME_STOP_M = 30
		const val STATION_RADIUS_M = 300
		const val NEAREST_M = 120.0
		const val BUS_STOP_RADIUS_M = 60
		const val MAX_STATIONS = 3
		const val MAX_ROWS = 8
		const val TIMES = 3
		const val FRESH_MS = 20_000L
		/** Longer than a sheet rebuild takes, shorter than closing and opening the place again. */
		const val REOPEN_MS = 90_000L

		val RAIL_SUBTYPES = setOf("railway_station", "subway_station", "subway_entrance", "public_transport_station",
			"tram_stop", "railway_halt", "light_rail_station", "station", "halt")
		val RAIL_TYPES = setOf(TransportStopType.SUBWAY, TransportStopType.TRAIN, TransportStopType.RAILWAY,
			TransportStopType.LIGHT_RAIL, TransportStopType.TRAM, TransportStopType.MONORAIL, TransportStopType.FUNICULAR)
		val COMMON_WORDS = setOf("station", "underground", "rail", "railway", "dlr", "overground", "line", "elizabeth",
			"london", "the", "and", "st", "tube", "stn", "international", "tram", "stop", "road", "street", "lane")
		val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")

		fun words(name: String): Set<String> =
			name.lowercase(Locale.UK).split(NOT_LETTERS).filter { it.length > 1 && it !in COMMON_WORDS }.toSet()
	}
}

/** The lines of a station or stop, in badges of their colours, under its name. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinesRow(departures: Departures, place: BoardPlace, offline: List<StopLine>, resized: () -> Unit) {
	var lines by remember { mutableStateOf(offline) }
	LaunchedEffect(place) {
		try {
			val found = departures.board(place).lines
			if (found.isNotEmpty()) {
				lines = found
			}
		} catch (e: IOException) {
			// The map's own routes stay
		}
	}
	// The sheet measures its title once; tell it when the row changes
	LaunchedEffect(lines) {
		if (lines !== offline) {
			resized()
		}
	}
	if (lines.isEmpty()) {
		return
	}
	FlowRow(
		Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalArrangement = Arrangement.spacedBy(6.dp)
	) {
		lines.take(MAX_LINES).forEach { LineBadge(it.shortName, TflColors.of(it.id, it.mode)) }
		if (lines.size > MAX_LINES) {
			Text(stringResource(R.string.mine_more_lines, lines.size - MAX_LINES),
				Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelLarge,
				color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** The board itself: refreshed every half minute while the sheet is open and the app is on screen. */
@Composable
private fun DeparturesBoard(departures: Departures, place: BoardPlace, night: Boolean, lifecycle: Lifecycle?,
	resized: () -> Unit, arrived: () -> Unit) {
	var board by remember { mutableStateOf<Board?>(null) }
	var failed by remember { mutableStateOf(false) }
	LaunchedEffect(place) {
		while (true) {
			if (lifecycle == null || lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
				try {
					board = departures.board(place)
					failed = false
				} catch (e: IOException) {
					failed = true
				}
			}
			delay(REFRESH_MS)
		}
	}
	val current = board
	// The sheet measures its details once; tell it when the board grows or shrinks
	val shape = if (current == null) (if (failed) -2 else -1) else current.rows.size
	LaunchedEffect(shape) {
		if (shape != -1) {
			resized()
		}
	}
	// Once, when the first departures come in; not when a refresh changes their number
	LaunchedEffect(Unit) {
		snapshotFlow { board?.rows?.size ?: 0 }.first { it > 0 }
		// After the sheet has measured the board, so that half height shows it
		delay(RAISE_DELAY_MS)
		arrived()
	}
	if (current != null && current.stopName == null) {
		return
	}
	val colors = MaterialTheme.colorScheme
	Surface(color = colors.surface, contentColor = colors.onSurface) {
		Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
			Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_departures), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
					fontWeight = FontWeight.SemiBold)
				current?.indicator?.let {
					Text(it, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
				}
			}
			when {
				current == null && !failed -> Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
					verticalAlignment = Alignment.CenterVertically) {
					CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
					Spacer(Modifier.width(12.dp))
					Text(stringResource(R.string.mine_departures_loading), style = MaterialTheme.typography.bodyMedium)
				}
				current == null -> Note(stringResource(R.string.mine_departures_failed))
				current.rows.isEmpty() -> Note(stringResource(R.string.mine_departures_none))
				else -> {
					val live = colorResource(if (night) R.color.mine_eta_dark else R.color.mine_eta_light)
					current.rows.forEach { DepartureRow(it, live) }
				}
			}
			Text(stringResource(R.string.mine_transit_attribution), style = MaterialTheme.typography.labelSmall,
				color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 12.dp))
			HorizontalDivider(color = colors.outlineVariant)
		}
	}
}

@Composable
private fun Note(text: String) {
	Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
		color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The line, where it goes and from which platform, then the next times: live green, like Google's board. */
@Composable
private fun DepartureRow(row: BoardRow, live: Color) {
	val colors = MaterialTheme.colorScheme
	Row(
		Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(12.dp)
	) {
		Row(Modifier.widthIn(max = BADGE_MAX_DP.dp)) {
			LineBadge(row.lineName, row.color)
		}
		Column(Modifier.weight(1f)) {
			Text(row.destination, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			row.platform?.let {
				Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
					overflow = TextOverflow.Ellipsis)
			}
		}
		Column(horizontalAlignment = Alignment.End) {
			val next = row.seconds.first()
			Text(
				if (next < 60) stringResource(R.string.mine_due)
				else stringResource(R.string.mine_transit_minutes, next / 60),
				style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = live)
			if (row.seconds.size > 1) {
				Text(stringResource(R.string.mine_departures_later, row.seconds.drop(1).joinToString(", ") { (it / 60).toString() }),
					style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
			}
		}
	}
}

private const val REFRESH_MS = 30_000L
private const val RAISE_DELAY_MS = 250L
private const val BADGE_MAX_DP = 132
/** Three rows or so: a big bus stop has more, which the departures name anyway. */
private const val MAX_LINES = 18
