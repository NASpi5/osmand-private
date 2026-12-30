package net.osmand.plus.mine.transit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.Trouble

/** The station or the stop, and the lines that leave there: a tap on one leaves only that one, a tap on another adds it. */
@Composable
internal fun BoardHead(sheet: TransitSheet, page: BoardPage) {
	val board = page.board
	PageTitle(sheet, board?.indicator) {
		Text(page.place.name.ifEmpty { board?.stopName.orEmpty() }, Modifier.weight(1f).padding(end = 10.dp), fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1,
			overflow = TextOverflow.Ellipsis)
	}
	// In an order that stays, whatever leaves first
	val lines = board?.rows.orEmpty().map { it.line }.distinctBy { it.name }.sortedBy { line -> board?.lines.orEmpty().indexOfFirst { it.id == line.lineId } }
	if (lines.size > 1) {
		LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = SIDE - 4.dp)) {
			items(lines.size) { index ->
				val line = lines[index]
				val isChosen = line.name in page.chosen
				Box(Modifier.height(44.dp).toggleable(isChosen, role = Role.Checkbox) { page.toggle(line.name) }.padding(horizontal = 4.dp)
					.alpha(if (page.chosen.isEmpty() || isChosen) 1f else LEFT_OUT), contentAlignment = Alignment.Center) { LineBadge(line.name, line.color, 15.sp) }
			}
		}
	}
}

/** All departures by the clock, each with its line. */
@Composable
internal fun BoardRows(sheet: TransitSheet, page: BoardPage, below: Dp) {
	val board = page.board
	val now = sheet.now
	val chosen = page.chosen
	val due = board?.rows.orEmpty().filter { chosen.isEmpty() || it.line.name in chosen }.flatMap { row -> row.departures.due(now).map { row to it } }.sortedBy { it.second.at }
	LazyColumn(Modifier.fillMaxSize(), page.rows, PaddingValues(top = 4.dp, bottom = below + 12.dp)) {
		val notices = board?.notices.orEmpty()
		items(if (page.isUnfolded) notices.size else minOf(notices.size, 1)) { index -> NoticeCard(notices[index], null) }
		if (notices.size > 1 && !page.isUnfolded) {
			item { MoreRow(stringResource(R.string.mine_more_lines, notices.size - 1)) { page.isUnfolded = true } }
		}
		if (board == null || due.isEmpty()) {
			item {
				val trouble = page.trouble
				when {
					trouble != null -> Trouble(trouble)
					board == null || page.isOld(now) -> Waiting(Modifier.padding(start = SIDE))
					else -> Note(stringResource(R.string.mine_departures_none), SIDE)
				}
			}
		}
		items(due.size) { index ->
			val (row, departure) = due[index]
			DueRow(row, departure, now, row.source.knowsRun(row.line, departure)) { sheet.openRun(row, departure) }
		}
		if (chosen.isNotEmpty()) {
			item { MoreRow(stringResource(R.string.mine_stop_all_lines), page::showAll) }
		}
		item { PageFoot(sheet, page, board?.rows.orEmpty().map { it.source.service }.distinct().ifEmpty { listOf(page.source.service) }) }
	}
}

/** One bus or train: its line, where it goes, how it stands to the timetable, from which platform, and in how many minutes. */
@Composable
private fun DueRow(row: BoardRow, departure: Departure, now: Long, opens: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val line = row.line
	Row(Modifier.fillMaxWidth().clickable(enabled = opens, onClickLabel = stringResource(R.string.mine_run_open), onClick = onClick).heightIn(min = 72.dp)
		.padding(horizontal = SIDE, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
		Column(Modifier.weight(1f)) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Box(Modifier.widthIn(max = 132.dp)) { LineBadge(line.name, line.color) }
				Text(departure.towards ?: line.towards.orEmpty(), Modifier.weight(1f, fill = false).padding(start = 8.dp), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 1,
					overflow = TextOverflow.Ellipsis)
			}
			Standing(departure, departure.planned, Modifier.padding(top = 5.dp), departure.platform)
		}
		val minutes = ((departure.at.time - now) / 60_000).toInt()
		val isCounted = minutes in 1 until COUNTED && !departure.isCancelled && !departure.isHeld
		Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
			val shade = if (departure.isCancelled) colors.onSurfaceVariant else colorOf(departure.punctuality)
			Text(if (isCounted) minutes.toString() else if (minutes < 1 && !departure.isCancelled && !departure.isHeld) stringResource(R.string.mine_due) else clockAt(departure.at, line.zone),
				fontSize = if (isCounted) 22.sp else 16.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, color = shade,
				textDecoration = if (departure.isCancelled) TextDecoration.LineThrough else null)
			if (isCounted) {
				Text(stringResource(R.string.mine_time_unit_min), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, color = colors.onSurfaceVariant)
			}
		}
	}
	HorizontalDivider(Modifier.padding(horizontal = SIDE), color = colors.outlineVariant)
}

/** There is more than what is to be seen. */
@Composable
internal fun MoreRow(text: String, onClick: () -> Unit) {
	Box(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = SIDE), contentAlignment = Alignment.CenterStart) {
		Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
	}
}

/** The lines that are not looked for, while others are. */
private const val LEFT_OUT = 0.35f
