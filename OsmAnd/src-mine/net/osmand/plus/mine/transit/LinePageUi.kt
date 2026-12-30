package net.osmand.plus.mine.transit

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.Trouble
import net.osmand.plus.mine.search.Chip

/** What a line is and between which ends it goes: "Tube · Brixton to Walthamstow Central". */
internal fun aboutLine(context: Context, line: TransitLine): String {
	val mode = when (line.mode) {
		"tube" -> R.string.mine_transit_tube
		"overground" -> R.string.mine_transit_overground
		// The others have it in their names
		else -> null
	}
	val ends = if (line.one == line.other) line.one else context.getString(R.string.mine_transit_text_title, line.one, line.other)
	return listOfNotNull(mode?.let(context::getString), ends).joinToString(" · ")
}

/** Its name in its colour with the word that belongs to it: "Victoria" and "line", "Bus" and "24". */
@Composable
internal fun LineTitle(line: TransitLine, size: TextUnit, modifier: Modifier = Modifier) {
	val title = line.title
	val at = title.indexOf(line.name)
	Row(modifier.clearAndSetSemantics { contentDescription = title }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		title.take(at).trim().takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = size, lineHeight = size * 1.25f, maxLines = 1) }
		LineBadge(line.name, TflColors.of(line.id, line.mode), size)
		title.drop(at + line.name.length).trim().takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = size, lineHeight = size * 1.25f, maxLines = 1) }
	}
}

/** The line, and its stations near here: a tap on one turns to what leaves there. */
@Composable
internal fun LineHead(sheet: TransitSheet, page: LinePage) {
	PageTitle(sheet, aboutLine(LocalContext.current, page.line)) { LineTitle(page.line, 20.sp, Modifier.weight(1f).padding(end = 10.dp)) }
	val near = page.near
	if (near.isNotEmpty()) {
		LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = SIDE - 14.dp)) {
			items(near.size) { index -> StationTab(near[index].name, near[index] === page.station, page.asked.color) { sheet.turnTo(page, near[index]) } }
		}
	}
}

@Composable
private fun StationTab(name: String, isChosen: Boolean, color: Int, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.width(IntrinsicSize.Max).height(46.dp).selectable(isChosen, role = Role.Tab, onClick = onClick)) {
		Box(Modifier.weight(1f).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
			Text(name, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, color = if (isChosen) colors.onSurface else colors.onSurfaceVariant)
		}
		Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(3.dp).background(if (isChosen) seen(color) else Color.Transparent, CircleShape))
	}
}

/** The black of the Northern line is not to be seen on the dark sheet. */
@Composable
private fun seen(color: Int): Color {
	val colors = MaterialTheme.colorScheme
	return Color(color).let { if (colors.surface.luminance() < 0.5f && it.luminance() < 0.02f) colors.outline else it }
}

/**
 * How the line runs, what leaves the station next in each direction, and then all that it comes by. Where it has more than one way to go,
 * as the Northern line has, each of them has a chip.
 */
@Composable
internal fun LineRows(sheet: TransitSheet, page: LinePage, below: Dp) {
	val now = sheet.now
	val ways = page.ways
	val way = page.way
	val station = page.station
	val due = page.due
	val rows = due.orEmpty().filter { it.departures.due(now).isNotEmpty() }.take(MOST_ROWS)
	LazyColumn(Modifier.fillMaxSize(), page.rows, PaddingValues(top = 4.dp, bottom = below + 12.dp)) {
		page.notices?.let { notices ->
			if (notices.isEmpty()) {
				item { GoodService() }
			}
			items(if (page.isUnfolded) notices.size else minOf(notices.size, 1)) { index -> NoticeCard(notices[index], null) }
			if (notices.size > 1 && !page.isUnfolded) {
				item { MoreRow(stringResource(R.string.mine_more_lines, notices.size - 1)) { page.isUnfolded = true } }
			}
		}
		val trouble = page.trouble
		if (trouble != null) {
			item { Trouble(trouble) }
		} else if (rows.isEmpty()) {
			item { if (due == null || page.isOld(now)) Waiting(Modifier.padding(start = SIDE)) else Note(stringResource(R.string.mine_departures_none), SIDE) }
		}
		items(rows.size) { index -> NextRow(sheet, rows[index], now) }
		if (station != null && rows.isNotEmpty() && !page.line.isBus) {
			item { MoreRow(stringResource(R.string.mine_line_more)) { sheet.openStop(page, station.stops.first()) } }
		}
		if (ways != null && way != null) {
			item { WaysRow(sheet, page, ways, way) }
			val rail = Rail(page.asked.color)
			items(way.stops.size) { index ->
				val stop = way.stops[index]
				val isEnd = index == 0 || index == way.stops.lastIndex
				RailStop(stop, page.asked.color, rail.takeIf { index > 0 }, rail.takeIf { index < way.stops.lastIndex },
					isEnd || station != null && ways.isAt(stop, station), { sheet.openStop(page, stop) })
			}
		}
		item { PageFoot(sheet, page, listOf(page.source.service)) }
	}
}

@Composable
private fun GoodService() {
	Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(R.drawable.mine_ic_check), null, Modifier.size(20.dp), tint = colorOf(Punctuality.ON_TIME))
		Text(stringResource(R.string.mine_line_good), Modifier.padding(start = 10.dp), fontSize = 16.sp, lineHeight = 22.sp, color = colorOf(Punctuality.ON_TIME))
	}
}

/** Where it goes from there, and in how many minutes the next two leave. A tap on one of these shows its stops. */
@Composable
private fun NextRow(sheet: TransitSheet, row: BoardRow, now: Long) {
	val colors = MaterialTheme.colorScheme
	val due = row.departures.due(now).take(2)
	val first = due.first()
	Row(Modifier.fillMaxWidth().clickable(enabled = row.source.knowsRun(row.line, first), onClickLabel = stringResource(R.string.mine_run_open)) { sheet.openRun(row, first) }
		.heightIn(min = 68.dp).padding(start = SIDE, end = SIDE - 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Column(Modifier.weight(1f).padding(end = 8.dp)) {
			Text(first.towards ?: row.line.towards.orEmpty(), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
			(first.platform ?: row.line.stop.platform)?.let {
				Text(it, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			}
		}
		due.forEachIndexed { index, departure ->
			if (index > 0) {
				Box(Modifier.size(1.dp, 32.dp).background(colors.outlineVariant))
			}
			Soon(row, departure, now, Modifier.clickable(enabled = row.source.knowsRun(row.line, departure), onClickLabel = stringResource(R.string.mine_run_open)) { sheet.openRun(row, departure) })
		}
	}
	HorizontalDivider(Modifier.padding(horizontal = SIDE), color = colors.outlineVariant)
}

@Composable
private fun Soon(row: BoardRow, departure: Departure, now: Long, modifier: Modifier) {
	val minutes = ((departure.at.time - now) / 60_000).toInt()
	val isOff = departure.isCancelled || departure.isHeld
	val isCounted = minutes in 1 until COUNTED && !isOff
	Column(modifier.width(62.dp).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		Text(when {
			departure.isCancelled -> stringResource(R.string.mine_transit_state_cancelled)
			departure.isHeld -> stringResource(R.string.mine_transit_state_late)
			isCounted -> minutes.toString()
			minutes < 1 -> stringResource(R.string.mine_due)
			else -> clockAt(departure.at, row.line.zone)
		}, fontSize = if (isCounted) 22.sp else if (isOff) 12.sp else 16.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1,
			color = colorOf(if (isOff) Punctuality.LATE else departure.punctuality))
		if (isCounted) {
			Text(stringResource(R.string.mine_time_unit_min), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** Over the stops: which way it is that has them. */
@Composable
private fun WaysRow(sheet: TransitSheet, page: LinePage, ways: LineWays, way: LineWay) {
	Column(Modifier.padding(top = 14.dp, bottom = 6.dp)) {
		Text(stringResource(if (page.line.isBus) R.string.mine_line_stops else R.string.mine_line_stations), Modifier.padding(horizontal = SIDE).semantics { heading() },
			fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
		if (ways.all.size > 1) {
			LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				items(ways.all.size) { index -> ways.all[index].let { Chip(nameOf(it, page.line), it === way) { sheet.turnTo(page, it) } } }
			}
		}
	}
}

/** "To Pimlico" for a bus, which has other stops on its way back; "Edgware – Morden via Bank" for trains. */
@Composable
private fun nameOf(way: LineWay, line: TransitLine): String {
	val last = way.stops.last().name
	return if (line.isBus) stringResource(R.string.mine_line_to, last)
		else "${way.stops.first().name} – $last" + way.via?.let { " " + stringResource(R.string.mine_line_via, it) }.orEmpty()
}

@Composable
internal fun StatesHead(sheet: TransitSheet) = PageTitle(sheet, null) {
	Text(stringResource(R.string.mine_lines_state), Modifier.weight(1f).padding(end = 10.dp), fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The Northern line goes to more places than that from Camden Town, but not many at any time. */
private const val MOST_ROWS = 6

/** One row for each line with a word on how it runs. A tap leads to its page. */
@Composable
internal fun StatesRows(sheet: TransitSheet, page: StatesPage, below: Dp) {
	val lines = page.lines
	val trouble = page.trouble
	LazyColumn(Modifier.fillMaxSize(), page.rows, PaddingValues(top = 4.dp, bottom = below + 12.dp)) {
		if (lines == null) {
			item { if (trouble != null) Trouble(trouble) else Waiting(Modifier.padding(start = SIDE)) }
		}
		items(lines.orEmpty().size) { index -> lines?.getOrNull(index)?.let { StateRow(it) { sheet.openLine(it.id, page.around) } } }
		item { PageFoot(sheet, page, listOf(page.source.service)) }
	}
}

@Composable
private fun StateRow(line: LineState, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val worst = line.notices.maxByOrNull { it.weight }
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = SIDE, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.width(158.dp)) { LineBadge(line.name, TflColors.of(line.id, line.mode)) }
		Text(if (worst == null) stringResource(R.string.mine_line_good) else worst.title?.substringAfter(": ") ?: worst.text, Modifier.weight(1f).padding(end = 6.dp), fontSize = 14.sp,
			lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (worst == null) null else FontWeight.Medium,
			color = when (worst?.weight) {
				null -> colorOf(Punctuality.ON_TIME)
				Notice.Weight.SEVERE -> colorOf(Punctuality.LATE)
				Notice.Weight.WARNING -> colorOf(Punctuality.EARLY)
				Notice.Weight.WORD -> colors.onSurfaceVariant
			})
		Forward()
	}
	HorizontalDivider(Modifier.padding(horizontal = SIDE), color = colors.outlineVariant)
}
