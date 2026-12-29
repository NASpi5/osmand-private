package net.osmand.plus.mine.transit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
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
import net.osmand.plus.mine.map.Pill

/** The line and where it goes, the stop that one looks from, and beside it those that leave there before and after it. */
@Composable
internal fun RunHead(sheet: TransitSheet, page: RunPage) {
	val line = page.line
	val due = page.departure
	val from = listOfNotNull(line.stop.name, due.platform ?: line.stop.platform).joinToString(", ")
	val isBeside = !isLongName(line.name)
	PageTitle(sheet, stringResource(R.string.mine_transit_from_stop, from), if (isBeside) null else { { LineBadge(line.name, line.color, 12.sp) } }) {
		if (isBeside) {
			LineBadge(line.name, line.color, 16.sp)
			Spacer(Modifier.width(10.dp))
		}
		Text(due.towards ?: line.towards.orEmpty(), Modifier.weight(1f).padding(end = 10.dp), fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1,
			overflow = TextOverflow.Ellipsis)
	}
	val tabs = page.departures.filter { it.isSameAs(due) || it.isHeld || it.at.time > sheet.now }
	if (tabs.size > 1) {
		val chosen = tabs.indexOfFirst { it.isSameAs(due) }
		LazyRow(Modifier.fillMaxWidth(), rememberLazyListState(maxOf(0, chosen - 1)), PaddingValues(horizontal = 8.dp)) {
			items(tabs.size) { index -> DepartureTab(tabs[index], index == chosen, line, sheet.now) { sheet.turnTo(page, tabs[index]) } }
		}
	}
}

/** One of those of the same line: a tap turns to its stops. */
@Composable
private fun DepartureTab(departure: Departure, isChosen: Boolean, line: LineAtStop, now: Long, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.width(92.dp).height(54.dp).selectable(isChosen, role = Role.Tab, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
		Text(clockAt(departure.at, line.zone), Modifier.padding(top = 7.dp), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1,
			color = if (isChosen) colors.primary else colors.onSurface, textDecoration = if (departure.isCancelled) TextDecoration.LineThrough else null)
		val minutes = ((departure.at.time - now) / 60_000).toInt()
		Text(when {
			departure.isCancelled -> stringResource(R.string.mine_transit_state_cancelled)
			departure.isHeld -> stringResource(R.string.mine_transit_state_late)
			departure.at.time < now -> stringResource(R.string.mine_run_gone)
			minutes == 0 -> stringResource(R.string.mine_due)
			minutes < COUNTED -> stringResource(R.string.mine_transit_in_min, minutes)
			else -> standing(departure.at, departure.planned, departure.punctuality)
		}, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1,
			color = if (departure.isCancelled) colorOf(Punctuality.LATE) else if (departure.punctuality == Punctuality.PLANNED) colors.onSurfaceVariant else colorOf(departure.punctuality))
		Spacer(Modifier.weight(1f))
		Box(Modifier.size(68.dp, 3.dp).background(if (isChosen) colors.primary else Color.Transparent, CircleShape))
	}
}

/**
 * All its stops down one line, as it comes by them: those before the one that one looks from are folded, that one is in large, and after it
 * they stand each with its time. A tap on one tells what else leaves there. The bus or the train itself is on the line where it is now.
 */
@Composable
internal fun RunRows(sheet: TransitSheet, page: RunPage, below: Dp) {
	val run = page.run
	val line = page.line
	val ahead = Rail(line.color)
	val behind = Rail(line.color, isPale = true)
	LazyColumn(Modifier.fillMaxSize(), page.rows, PaddingValues(top = 4.dp, bottom = below + 12.dp)) {
		if (run == null) {
			val trouble = page.trouble
			item { OwnStop(sheet, page, null, null, if (trouble == null && !page.isUnknown) ahead else null) }
			item {
				when {
					trouble != null -> Trouble(trouble)
					page.isUnknown -> Note(stringResource(R.string.mine_run_unknown), SIDE)
					else -> Beside(ahead) { Waiting() }
				}
			}
			item { PageFoot(sheet, page, listOf(page.source.service)) }
			return@LazyColumn
		}
		val off = page.off
		if (run.own > 0) {
			item { Earlier(sheet, page, run, behind) }
			if (page.isUnfolded) {
				items(run.own) { index -> RunStop(sheet, page, run, index, behind.takeIf { index > 0 }, behind, isStrong = index == 0) }
			}
		}
		item { OwnStop(sheet, page, run, behind.takeIf { run.own > 0 }, ahead.takeIf { run.own < run.stops.lastIndex || !run.isWhole }) }
		items(run.notices.size) { index -> NoticeCard(run.notices[index], ahead.takeIf { run.own < run.stops.lastIndex }) }
		items(run.parts.size) { index -> NoticeCard(parting(run.parts[index]), ahead) }
		items(run.stops.size - run.own - 1) { more ->
			val index = run.own + 1 + more
			val isLast = index == run.stops.lastIndex && run.isWhole
			// In a journey, what lies behind the stop where one gets off is not what one looks for
			RunStop(sheet, page, run, index, if (off != null && index > off) behind else ahead, if (isLast) null else if (off != null && index >= off) behind else ahead,
				isStrong = isLast || index == off)
		}
		if (!run.isWhole) {
			item { Beside(ahead) { Note(stringResource(R.string.mine_run_goes_on), 0.dp) } }
		}
		item { AboutRun(run) }
		item { PageFoot(sheet, page, listOf(page.source.service)) }
	}
}

/** Where it comes from. Folded: how far it has still to go until it is here. */
@Composable
private fun Earlier(sheet: TransitSheet, page: RunPage, run: Run, behind: Rail) {
	val colors = MaterialTheme.colorScheme
	val rail = behind.takeIf { !page.isUnfolded }
	val away = run.away
	Box(Modifier.fillMaxWidth().clickable { page.isUnfolded = !page.isUnfolded }.rail(rail, rail, 0.dp).heightIn(min = EARLIER)) {
		Row(Modifier.fillMaxWidth().heightIn(min = EARLIER).padding(start = WORDS_X, end = SIDE, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f)) {
				Text(when {
					run.hasLeft -> stringResource(R.string.mine_run_left)
					away == null -> pluralStringResource(R.plurals.mine_run_earlier, run.own, run.own)
					away == 0 -> stringResource(R.string.mine_run_next)
					else -> pluralStringResource(R.plurals.mine_run_away, away, away)
				}, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (away == null) null else FontWeight.Medium, color = if (away == null) colors.onSurfaceVariant else colors.onSurface)
				run.whereabouts?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant) }
			}
			Icon(painterResource(R.drawable.ic_action_arrow_drop_down), null, Modifier.size(24.dp).rotate(if (page.isUnfolded) 180f else 0f), tint = colors.onSurfaceVariant)
		}
		if (!page.isUnfolded && away != null && away > 0) {
			Vehicle(page.line, EARLIER / 2)
		}
	}
}

/** The stop that one looks from, and in large when it leaves there. */
@Composable
private fun OwnStop(sheet: TransitSheet, page: RunPage, run: Run?, above: Rail?, below: Rail?) {
	val line = page.line
	val due = page.departure
	val stop = if (run == null) line.stop else run.stops[run.own]
	Box(Modifier.fillMaxWidth().clickable(enabled = (stop.place ?: line.stop.place) != null, onClickLabel = stringResource(R.string.mine_run_stop_open)) {
		sheet.openStop(page, if (stop.place == null) line.stop else stop)
	}.rail(above, below, OWN_KNOT)) {
		EndDot(line.color, OWN_KNOT)
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 13.dp, bottom = 13.dp)) {
			Column(Modifier.weight(1f)) {
				Text(stop.name.ifEmpty { line.stop.name }, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
				(due.platform ?: line.stop.platform)?.let { Text(it, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
				Standing(due, due.planned, Modifier.padding(top = 4.dp))
			}
			Leaving(due, due.planned, line.zone, sheet.now, Modifier.padding(start = 12.dp))
		}
		if (run != null) {
			VehicleBefore(sheet, page, run, run.own, OWN_KNOT)
		}
	}
}

/** Another stop of it, with the time if anybody knows one. [isStrong]: the first or the last one, or the one where one gets off. */
@Composable
private fun RunStop(sheet: TransitSheet, page: RunPage, run: Run, index: Int, above: Rail?, below: Rail?, isStrong: Boolean) {
	val colors = MaterialTheme.colorScheme
	val line = page.line
	val stop = run.stops[index]
	val isPale = (above ?: below)?.isPale == true
	Box(Modifier.fillMaxWidth().heightIn(min = STOP).clickable(enabled = stop.place != null, onClickLabel = stringResource(R.string.mine_run_stop_open)) { sheet.openStop(page, stop) }
		.rail(above, below, STOP / 2)) {
		if (isStrong) {
			EndDot(line.color, STOP / 2)
		} else {
			Box(Modifier.offset(RAIL_X - 4.dp, STOP / 2 - 4.dp).size(8.dp).background(Color.White.copy(alpha = 0.8f), CircleShape))
		}
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 9.dp, bottom = 9.dp)) {
			Text(stop.name, Modifier.weight(1f), fontSize = if (isStrong) 16.sp else 15.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
				fontWeight = if (isStrong && !isPale) FontWeight.Medium else null, color = if (isPale) colors.onSurfaceVariant else colors.onSurface,
				textDecoration = if (stop.isCancelled) TextDecoration.LineThrough else null)
			stop.at?.let {
				Text(clockAt(it, line.zone), Modifier.padding(start = 12.dp), fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1,
					color = if (stop.isLive && !isPale) colorOf(stop.punctuality) else colors.onSurfaceVariant)
			}
		}
		VehicleBefore(sheet, page, run, index, STOP / 2)
	}
}

/** The bus or the train, if the stop at [index] is the next one that it comes to: as far above the [knot] of that as it has still to go. */
@Composable
private fun VehicleBefore(sheet: TransitSheet, page: RunPage, run: Run, index: Int, knot: Dp) {
	if (run.next == index) {
		val left = 1 - (run.progress(sheet.now) ?: 1f)
		// Folded, the row above this one stands for all that it has come by
		Vehicle(page.line, knot - STOP * left)
	}
}

@Composable
private fun Vehicle(line: LineAtStop, at: Dp) {
	Box(Modifier.offset(RAIL_X - VEHICLE / 2, at - VEHICLE / 2).size(VEHICLE).background(Color(line.color), CircleShape).border(2.dp, Color.White, CircleShape),
		contentAlignment = Alignment.Center) {
		Icon(painterResource(modeIcon(line.mode)), null, Modifier.size(16.dp), tint = Color(TflColors.textOn(line.color)))
	}
}

/** Whoever sits in the wrong coach ends up elsewhere. */
@Composable
private fun parting(part: RunPart) = Notice(stringResource(R.string.mine_run_parts),
	if (part.at == null) stringResource(R.string.mine_run_part, part.to) else stringResource(R.string.mine_run_part_at, part.at, part.to), Notice.Weight.WORD)

/** Who runs it, and what the colours of its times say. */
@Composable
private fun AboutRun(run: Run) {
	val ahead = run.stops.drop(run.own)
	val isMixed = ahead.any { it.isLive } && ahead.any { !it.isLive && it.at != null }
	Column(Modifier.padding(start = SIDE, end = SIDE, top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		if (isMixed) {
			Text(stringResource(R.string.mine_run_planned), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		run.company?.let { Text(stringResource(R.string.mine_transit_run_by, it), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
		if (run.coaches > 0) {
			Text(pluralStringResource(R.plurals.mine_run_coaches, run.coaches, run.coaches), fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** The journey goes by this one from now on. */
@Composable
internal fun TakeFoot(sheet: TransitSheet, page: RunPage) {
	Row(Modifier.fillMaxWidth().height(TAKE_FOOT).padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically) {
		Pill(R.drawable.ic_action_done, stringResource(R.string.mine_run_take), filled = true, isBusy = sheet.isTaking) { sheet.take(page) }
	}
}

internal val TAKE_FOOT = 60.dp
private val VEHICLE = 26.dp
/** A stop with a name of one line, from one dot to the next. */
private val STOP = 40.dp
private val EARLIER = 48.dp
/** Where on the row of the own stop its dot is. */
private val OWN_KNOT = 24.dp
