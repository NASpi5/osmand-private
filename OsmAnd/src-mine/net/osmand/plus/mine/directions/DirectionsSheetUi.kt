package net.osmand.plus.mine.directions

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.SheetButton
import net.osmand.plus.mine.transit.JourneyFoot
import net.osmand.plus.mine.transit.Lines

/** The headline with the round buttons, and the tabs. */
@Composable
fun DirectionsHead(sheet: DirectionsSheet) {
	val state = sheet.state
	val opened = sheet.transit.state.selected?.journey
	MineTheme(state.night) {
		if (state.isPage && opened != null) {
			Column(Modifier.fillMaxWidth()) {
				Row(Modifier.fillMaxWidth().height(44.dp).padding(start = PAGE_START, end = SIDE - ROUND_ROOM), verticalAlignment = Alignment.CenterVertically) {
					Row(
						Modifier.weight(1f).pointerInput(sheet) { detectTapGestures { sheet.onHeadTapped() } }.horizontalScroll(rememberScrollState()).padding(end = 8.dp),
						verticalAlignment = Alignment.CenterVertically
					) { Lines(opened) }
					SheetButton(R.drawable.mine_ic_close, stringResource(R.string.mine_transit_all_journeys), sheet.transit::closePage)
				}
				HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
			}
			return@MineTheme
		}
		Column(Modifier.fillMaxWidth()) {
			if (state.isUpright) {
				Row(Modifier.fillMaxWidth().height(40.dp).padding(start = SIDE, end = SIDE - ROUND_ROOM), verticalAlignment = Alignment.CenterVertically) {
					Text(state.title, Modifier.weight(1f), fontSize = 22.sp, lineHeight = 28.sp, maxLines = 1,
						overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
					RoundButtons(sheet)
				}
				Tabs(sheet.tabs, Modifier.fillMaxWidth().height(57.dp), top = 3.dp)
			} else {
				Row(Modifier.fillMaxWidth().height(48.dp).padding(end = SIDE - ROUND_ROOM), verticalAlignment = Alignment.CenterVertically) {
					Tabs(sheet.tabs, Modifier.weight(1f).fillMaxHeight(), top = 0.dp)
					RoundButtons(sheet)
				}
			}
			Box(Modifier.fillMaxWidth().height(1.dp)) {
				HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
				if (sheet.list.state.isLate && !state.isTransit) {
					LinearProgressIndicator(Modifier.fillMaxWidth().requiredHeight(3.dp), trackColor = Color.Transparent)
				}
			}
		}
	}
}

@Composable
private fun RoundButtons(sheet: DirectionsSheet) {
	SheetButton(R.drawable.mine_ic_options, stringResource(R.string.mine_way_options), sheet::openOptions,
		if (sheet.state.isTransit) sheet.tabs.isTransitWished else sheet.options.avoided.isNotEmpty())
	if (sheet.state.isUpright) {
		// Beside the tabs there is no room for it: the menu of the trip has it as well
		SheetButton(R.drawable.mine_ic_share, stringResource(R.string.mine_trip_share_way), sheet::share, isPossible = sheet.canShare)
	}
	SheetButton(R.drawable.mine_ic_close, stringResource(R.string.mine_close), sheet::close)
}

/** How large the times are written, and how far the tabs are apart. */
private class TabSize(val text: TextUnit, val apart: Dp)

/** The first that all the tabs fit into the row with. If none does, the row can be pulled along. */
private val TAB_SIZES = listOf(TabSize(14.sp, 36.dp), TabSize(14.sp, 28.dp), TabSize(14.sp, 22.dp), TabSize(14.sp, 16.dp), TabSize(13.sp, 12.dp))

/**
 * The ways to travel, each with its time beside its sign, and a line under the chosen one. All have to be seen at once, however
 * long the times are: one that is off the screen is not there for most people.
 */
@Composable
private fun Tabs(tabs: ModeTabs, modifier: Modifier, top: Dp) {
	val colors = MaterialTheme.colorScheme
	val times = tabs.tabs.map { tab -> tabs.timeBy(tab.mode) ?: if (tabs.hasNone(tab.mode)) NO_TIME else null }
	val noWay = stringResource(R.string.mine_way_not_found)
	// A time that is on its way has its room already: nothing moves when it comes
	val rooms = tabs.tabs.mapIndexed { index, tab -> times[index] ?: if (tabs.isTimeComing(tab.mode)) USUAL_TIME else null }
	val measurer = rememberTextMeasurer()
	val density = LocalDensity.current
	val style = MaterialTheme.typography.labelLarge
	fun widthsAt(size: TabSize): List<Dp> = rooms.map { room ->
		if (room == null) TAB_ICON else TAB_ICON + TAB_GAP + with(density) { measurer.measure(room, style.sized(size.text), maxLines = 1).size.width.toDp() }
	}
	BoxWithConstraints(modifier) {
		var size = TAB_SIZES.first()
		var widths = widthsAt(size)
		for (next in TAB_SIZES.drop(1)) {
			if (TABS_START * 2 + widths.sum() + size.apart * (widths.size - 1) <= maxWidth) {
				break
			}
			size = next
			widths = widthsAt(next)
		}
		val scroll = rememberScrollState()
		val chosen = tabs.tabs.indexOfFirst { it.mode == tabs.chosen }
		val before = maxOf(chosen, 0)
		val start = TABS_START + widths.take(before).sum() + size.apart * before
		val width = widths.getOrElse(chosen) { 0.dp }
		LaunchedEffect(chosen, start, width, maxWidth) {
			// All of the chosen one is on the screen
			val from = with(density) { (start - size.apart).roundToPx() }
			val to = with(density) { (start + width + size.apart - maxWidth).roundToPx() }
			if (scroll.value > from || scroll.value < to) {
				scroll.animateScrollTo(if (scroll.value > from) from else to)
			}
		}
		Box(Modifier.fillMaxHeight().horizontalScroll(scroll)) {
			Row(Modifier.fillMaxHeight().padding(start = TABS_START - size.apart / 2, end = TABS_START - size.apart / 2)) {
				tabs.tabs.forEachIndexed { index, tab ->
					val isChosen = index == chosen
					val colour = if (isChosen) colors.primary else colors.onSurfaceVariant
					Row(
						Modifier
							.width(widths[index] + size.apart)
							.fillMaxHeight()
							.selectable(selected = isChosen, role = Role.Tab) { tabs.choose(tab.mode) }
							.semantics { contentDescription = tab.name }
							.padding(start = size.apart / 2, top = top),
						verticalAlignment = Alignment.CenterVertically
					) {
						Icon(painterResource(tab.icon), null, Modifier.size(TAB_ICON), tint = colour)
						times[index]?.let {
							Spacer(Modifier.width(TAB_GAP))
							Text(it, if (it == NO_TIME) Modifier.semantics { contentDescription = noWay } else Modifier, style = style.sized(size.text), color = colour, maxLines = 1,
								softWrap = false, overflow = TextOverflow.Visible)
						}
					}
				}
			}
			if (chosen >= 0) {
				val lineStart by animateDpAsState(start, tween(LINE_MILLIS), label = "line")
				val lineWidth by animateDpAsState(width, tween(LINE_MILLIS), label = "line width")
				Box(Modifier.align(Alignment.BottomStart).offset(x = lineStart).size(lineWidth, 3.dp)
					.background(colors.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
			}
		}
	}
}

private fun List<Dp>.sum(): Dp = fold(0.dp) { sum, width -> sum + width }

private fun TextStyle.sized(size: TextUnit) = copy(fontSize = size)

/** The way that is chosen, under what it keeps away from. */
@Composable
fun DirectionsSummary(sheet: DirectionsSheet) {
	MineTheme(sheet.state.night) {
		Column(Modifier.fillMaxSize()) {
			if (sheet.options.avoided.isNotEmpty()) {
				AvoidedChips(sheet.options, Modifier.fillMaxWidth().height((DirectionsSheet.CHIPS_DP * maxOf(1f, LocalDensity.current.fontScale)).dp).padding(top = 4.dp))
			}
			Way(sheet)
		}
	}
}

/** How long the way takes in large, when one is there, how far it is, and what there is to know of it. */
@Composable
private fun Way(sheet: DirectionsSheet) {
	val state = sheet.state
	val list = sheet.list.state
	val colors = MaterialTheme.colorScheme
	val line = list.lines.firstOrNull { it.isRoute } ?: list.lines.firstOrNull()
	if (line == null) {
		if (list.isLate) {
			Finding()
		}
		return
	}
	val time = bigTime(LocalContext.current, line.seconds)
	// As in Google Maps, for a car: from green to red by the traffic. Neither while that is asked for
	val traffic = line.traffic
	val colour = if (!state.isByCar || traffic != null && traffic.load == null) colors.onSurface else colorResource(timeColor(traffic?.load, state.night))
	Row(Modifier.fillMaxSize().padding(horizontal = SIDE).alpha(if (list.isLate) FAINT else 1f)) {
		Column(Modifier.padding(top = 12.dp).widthIn(min = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
			Text(time.number, fontSize = 27.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, maxLines = 1, color = colour)
			Text(time.rest, fontSize = 16.sp, lineHeight = 18.sp, maxLines = 1, color = colour)
		}
		Column(Modifier.padding(start = 16.dp, top = 15.dp)) {
			About(line.hours, listOf(line.rank))
			About(line.distance, listOf(traffic?.about, line.via, list.climb?.let { stringResource(it.about) }))
			line.roads?.let { Text(it, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant) }
		}
	}
}

/** One line: the number that counts, and in grey what goes with it. */
@Composable
private fun About(first: String, more: List<String?>) {
	val colors = MaterialTheme.colorScheme
	Text(buildAnnotatedString {
		withStyle(SpanStyle(color = colors.onSurface, fontWeight = FontWeight.Medium)) { append(first) }
		more.filterNotNull().forEach { append(" · $it") }
	}, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
}

/** While the first route of a trip is worked out, once that takes a while. */
@Composable
private fun Finding() {
	val grey = MaterialTheme.colorScheme.surfaceVariant
	val label = stringResource(R.string.mine_rerouting)
	Row(Modifier.fillMaxSize().padding(horizontal = SIDE).semantics { contentDescription = label }) {
		Box(Modifier.padding(top = 14.dp).size(32.dp, 40.dp).background(grey, RoundedCornerShape(6.dp)))
		Column(Modifier.padding(start = 16.dp, top = 17.dp)) {
			Box(Modifier.size(210.dp, 14.dp).background(grey, RoundedCornerShape(4.dp)))
			Spacer(Modifier.height(6.dp))
			Box(Modifier.size(140.dp, 14.dp).background(grey, RoundedCornerShape(4.dp)))
		}
	}
}

/** What to do with the way that is chosen. */
@Composable
fun DirectionsFoot(sheet: DirectionsSheet) {
	val state = sheet.state
	val list = sheet.list
	MineTheme(state.night) {
		if (state.isPage) {
			JourneyFoot(sheet.transit)
			return@MineTheme
		}
		Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			val canStart = state.isOnTrip || state.isFromHere
			if (canStart) {
				Pill(R.drawable.mine_ic_start,
					stringResource(if (state.isOnTrip) R.string.shared_string_resume else R.string.shared_string_control_start), filled = true, onClick = sheet::start)
			}
			// The hour that the times are for, where it is seen at once
			val isLater = list.asked.own != null && !state.isOnTrip
			if (isLater) {
				Pill(R.drawable.mine_ic_clock, askedText(LocalContext.current, list.asked.time), onClick = sheet::askTime)
			}
			if (!canStart) {
				// From somewhere else than here there is nothing to set off on, but the way can be looked at
				Pill(R.drawable.mine_ic_route, stringResource(R.string.mine_way_preview), filled = true, onClick = list::preview)
			}
			Pill(R.drawable.mine_ic_list, stringResource(R.string.mine_way_steps), onClick = list::showSteps)
			if (state.isOnTrip) {
				Pill(R.drawable.mine_ic_close, stringResource(R.string.shared_string_control_stop), onClick = sheet::stop)
			} else {
				Pill(R.drawable.mine_ic_plus, stringResource(R.string.mine_way_add_stops), onClick = list::addStop)
				if (!isLater && list.state.knowsLater) {
					Pill(R.drawable.mine_ic_clock, stringResource(R.string.mine_way_leave_later), onClick = sheet::askTime)
				}
			}
		}
	}
}

private val SIDE = 20.dp
/** Where the lines of a journey begin over its page. */
private val PAGE_START = 24.dp
/** What a round button of 32 dp takes more than that, for the finger. */
private val ROUND_ROOM = 8.dp
private val TABS_START = 18.dp
private val TAB_ICON = 18.dp
private val TAB_GAP = 8.dp
private const val USUAL_TIME = "00 min"
/** In the place of a time where there is no way. */
private const val NO_TIME = "\u2013"
private const val LINE_MILLIS = 200
/** The way of before, while another is worked out, once that takes a while. */
private const val FAINT = 0.4f
