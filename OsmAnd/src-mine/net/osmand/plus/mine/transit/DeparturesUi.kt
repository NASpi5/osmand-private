package net.osmand.plus.mine.transit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import net.osmand.plus.R
import java.util.TimeZone

/** The lines of a station or stop, in badges of their colours, under its name. [opens]: what a tap on one does, null if that is nothing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LinesRow(lines: List<StopLine>, opens: (StopLine) -> (() -> Unit)?, resized: () -> Unit) {
	Box(Modifier.fillMaxWidth().onResize(resized)) {
		if (lines.isNotEmpty()) {
			FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
				verticalArrangement = Arrangement.spacedBy(6.dp)) {
				lines.take(MAX_LINES).forEach { line ->
					val open = opens(line)
					Box(if (open == null) Modifier else Modifier.clickable(onClickLabel = stringResource(R.string.mine_line_open), onClick = open)) { LineBadge(line.shortName, line.color) }
				}
				if (lines.size > MAX_LINES) {
					Text(stringResource(R.string.mine_more_lines, lines.size - MAX_LINES), Modifier.align(Alignment.CenterVertically),
						style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
	}
}

/** What leaves there next. It is asked for again and again as long as it is to be seen, and the minutes go down meanwhile. */
@Composable
internal fun DeparturesBoard(departures: Departures, state: PlaceBoard, night: Boolean, isSeen: () -> Boolean, resized: () -> Unit, arrived: () -> Unit) {
	val source = state.source
	LaunchedEffect(state, source) {
		while (source != null) {
			if (isSeen()) {
				state.now = System.currentTimeMillis()
				if (state.now - state.askedAt >= source.restMillis) {
					departures.ask(state, source)
				}
				delay(TICK_MS)
			} else {
				delay(UNSEEN_MS)
			}
		}
	}
	val hasTrains = departures.hasTrains
	LaunchedEffect(state, hasTrains) { departures.lookForTrains(state) }
	// Once, when the first departures come in; not when a refresh changes their number
	LaunchedEffect(state) {
		snapshotFlow { state.board?.rows?.size ?: 0 }.first { it > 0 }
		// After the sheet has measured the board, so that half height shows it
		delay(RAISE_DELAY_MS)
		arrived()
	}
	val board = state.board
	val colors = MaterialTheme.colorScheme
	Box(Modifier.fillMaxWidth().onResize(resized)) {
		// No word of a stop that the service does not know
		if (source == null || board == null || board.stopName != null) {
			Surface(color = colors.surface, contentColor = colors.onSurface) {
				Column(Modifier.fillMaxWidth()) {
					if (source == null) {
						TransitousOffer(stringResource(R.string.mine_transitous_offer_stops), SHEET_SIDE) { departures.turnOnTransitous(state) }
					} else {
						Told(departures, state, source, night)
					}
					if (state.lacksTrains) {
						HorizontalDivider(Modifier.padding(horizontal = SHEET_SIDE), color = colors.outlineVariant)
						RailOffer(SHEET_SIDE, departures::askRailKey)
					}
					HorizontalDivider(color = colors.outlineVariant)
				}
			}
		}
	}
}

@Composable
private fun Told(departures: Departures, state: PlaceBoard, source: StopSource, night: Boolean) {
	val colors = MaterialTheme.colorScheme
	val board = state.board
	Row(Modifier.padding(start = SHEET_SIDE, end = SHEET_SIDE, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(stringResource(R.string.mine_departures), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
		board?.indicator?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant) }
	}
	board?.notices?.firstOrNull { it.weight != Notice.Weight.WORD }?.let { notice ->
		NoticeLine(notice, Modifier.fillMaxWidth().clickable { departures.openAll(state, night) }.padding(horizontal = SHEET_SIDE, vertical = 8.dp))
	}
	val rows = board?.rows.orEmpty().map { it to it.departures.due(state.now) }.filter { it.second.isNotEmpty() }.sortedBy { it.second.first().at }
	// What was told has left meanwhile
	val isUnknown = board == null || rows.isEmpty() && state.now - state.toldAt > source.restMillis * 2
	when {
		isUnknown && !state.hasFailed -> Row(Modifier.padding(horizontal = SHEET_SIDE, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
			CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
			Spacer(Modifier.width(12.dp))
			Text(stringResource(R.string.mine_departures_loading), style = MaterialTheme.typography.bodyMedium)
		}
		isUnknown -> Note(stringResource(R.string.mine_departures_failed), SHEET_SIDE)
		rows.isEmpty() -> Note(stringResource(R.string.mine_departures_none), SHEET_SIDE)
		else -> {
			rows.take(MAX_ROWS).forEach { (row, due) ->
				DepartureRow(row, due.filter { !it.isCancelled }.ifEmpty { due }, state.now) { next -> departures.open(state, row, next, night) }
			}
			Row(Modifier.fillMaxWidth().clickable { departures.openAll(state, night) }.height(48.dp).padding(horizontal = SHEET_SIDE), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_departures_all), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.primary)
				Forward()
			}
		}
	}
	Credit(rows.map { it.first.source.service }.distinct().ifEmpty { listOf(source.service) }, SHEET_SIDE)
}

/** The line, where it goes and from which platform, then the next times. */
@Composable
private fun DepartureRow(row: BoardRow, due: List<Departure>, now: Long, open: (Departure) -> Unit) {
	val colors = MaterialTheme.colorScheme
	val line = row.line
	val next = due.first()
	Row(Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.mine_run_open)) { open(next) }.padding(horizontal = SHEET_SIDE, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		Row(Modifier.widthIn(max = BADGE_WIDTH)) { LineBadge(line.name, line.color) }
		Column(Modifier.weight(1f)) {
			Text(line.towards.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			next.platform?.let {
				Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		Column(horizontalAlignment = Alignment.End) {
			val shade = colorOf(if (next.isCancelled) Punctuality.LATE else next.punctuality)
			Row(verticalAlignment = Alignment.CenterVertically) {
				if (next.punctuality != Punctuality.PLANNED && !next.isCancelled) {
					LiveSign(shade, Modifier.padding(end = 4.dp))
				}
				Text(if (next.isCancelled) stringResource(R.string.mine_transit_state_cancelled) else untilThen(next, now, line.zone),
					style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = shade)
			}
			val later = due.drop(1).filter { !it.isHeld }.take(LATER)
			if (later.isNotEmpty() && !next.isCancelled) {
				Text(if (later.all { it.at.time - now < COUNTED * 60_000L }) stringResource(R.string.mine_departures_later, later.joinToString(", ") { "${(it.at.time - now) / 60_000}" })
					else later.map { clockAt(it.at, line.zone) }.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
			}
		}
	}
}

/** What has not left yet; for a moment also what just has. */
internal fun List<Departure>.due(now: Long): List<Departure> = filter { it.isHeld || it.at.time > now - JUST_LEFT_MS }

/** "Due", "7 min", and of what leaves later than in an hour the time of day. */
@Composable
internal fun untilThen(departure: Departure, now: Long, zone: TimeZone): String {
	val minutes = ((departure.at.time - now) / 60_000).toInt()
	return when {
		departure.isHeld -> stringResource(R.string.mine_transit_state_late)
		minutes >= COUNTED -> clockAt(departure.at, zone)
		minutes < 1 -> stringResource(R.string.mine_due)
		else -> stringResource(R.string.mine_time_min, minutes)
	}
}

/** The most serious of what is the matter, in one line. */
@Composable
internal fun NoticeLine(notice: Notice, modifier: Modifier = Modifier) {
	val shade = colorOf(if (notice.weight == Notice.Weight.SEVERE) Punctuality.LATE else Punctuality.EARLY)
	Row(modifier, verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(R.drawable.mine_ic_alert), null, Modifier.size(16.dp), tint = shade)
		Text(notice.title ?: notice.text, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium, color = shade, maxLines = 1,
			overflow = TextOverflow.Ellipsis)
	}
}

@Composable
internal fun Note(text: String, side: Dp) {
	Text(text, Modifier.padding(horizontal = side, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Tells of each other height than the first. The sheet measures what is on it once, and has to hear of that. */
@Composable
private fun Modifier.onResize(resized: () -> Unit): Modifier {
	val before = remember { intArrayOf(-1) }
	return onSizeChanged {
		if (before[0] >= 0 && before[0] != it.height) {
			resized()
		}
		before[0] = it.height
	}
}

/** The sheet of a place has its words so far from its edge. */
private val SHEET_SIDE = 16.dp
private val BADGE_WIDTH = 132.dp
/** So often the minutes are counted anew. */
private const val TICK_MS = 5_000L
private const val UNSEEN_MS = 1_000L
private const val RAISE_DELAY_MS = 250L
private const val JUST_LEFT_MS = 30_000L
private const val MAX_ROWS = 8
/** Behind the next one of a line. */
private const val LATER = 2
/** Three rows or so: a big bus stop has more, which the departures name anyway. */
private const val MAX_LINES = 18
