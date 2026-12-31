package net.osmand.plus.mine.directions

import android.net.Uri
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.navigation.TurnArrow
import net.osmand.plus.mine.ways.OnlineWays
import net.osmand.plus.utils.AndroidUtils

/** What there is to read when the sheet is pulled up: the other ways to go, the hills, the steps. */
@Composable
fun RouteListUi(list: RouteList) {
	val state = list.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Surface(color = colors.surface, contentColor = colors.onSurface) {
			Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
				state.trouble?.let {
					Trouble(it, isBusy = state.isLate)
					if (it.isWayMissing && list.options.avoided.isNotEmpty()) {
						Text(stringResource(R.string.mine_options_why), Modifier.padding(horizontal = SIDE), style = MaterialTheme.typography.bodyMedium)
						AvoidedChips(list.options, Modifier.padding(bottom = 8.dp))
					}
				}
				if (state.lines.isNotEmpty()) {
					Column(Modifier.alpha(if (state.isLate) FAINT else 1f)) {
						val unheeded = list.options.avoided.filter { !it.isHeeded }
						if (unheeded.isNotEmpty()) {
							Text(stringResource(R.string.mine_options_unheeded, unheeded.joinToString(", ") { it.title }), Modifier.padding(horizontal = SIDE, vertical = 8.dp),
								style = MaterialTheme.typography.bodyMedium)
						}
						state.lines.filter { !it.isRoute }.forEach { line -> WayRow(line) { list.take(line) } }
						if (state.hasHours) {
							Hours(list)
						}
						state.climb?.let { Climb(it) }
						state.roads?.let { Roads(it, list.hurdles(it)) }
						if (state.isTold && state.lacking.isNotEmpty()) {
							// Before the steps, of which there are many on so long a way: without a connection the phone finds no other
							More(R.drawable.mine_ic_download, stringResource(R.string.mine_ways_get_maps), stringResource(R.string.mine_ways_get_maps_about, state.lacking)) {
								list.getMapsForWay()
							}
						}
						if (state.steps.isNotEmpty()) {
							Steps(list)
						}
						More(R.drawable.mine_ic_info, stringResource(R.string.mine_way_all_details)) { list.openDetails() }
						if (state.isTold) {
							Teller()
						}
						if (state.lacksTraffic) {
							More(R.drawable.mine_ic_traffic, stringResource(R.string.mine_way_no_traffic), stringResource(R.string.mine_way_no_traffic_about)) { list.askForTraffic() }
						} else if (state.lines.any { it.traffic?.load != null }) {
							Text(stringResource(R.string.mine_way_traffic_by), Modifier.padding(start = SIDE, end = SIDE, top = 4.dp), style = MaterialTheme.typography.bodySmall,
								color = colors.onSurfaceVariant)
						}
					}
				}
			}
		}
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Trouble(trouble: RouteTrouble, isBusy: Boolean = false) {
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 16.dp).semantics { isTraversalGroup = true }) {
		Text(trouble.title, style = MaterialTheme.typography.titleMedium)
		if (trouble.about.isNotEmpty()) {
			Text(trouble.about, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Spacer(Modifier.height(16.dp))
		// Read out, the note comes before the buttons that it is about
		FlowRow(Modifier.semantics { isTraversalGroup = true; traversalIndex = 1f }, horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp)) {
			Pill(trouble.icon, trouble.action, filled = true, isBusy = isBusy, onClick = trouble.act)
			trouble.instead?.let { Pill(it.icon, it.action, onClick = it.act) }
		}
		if (trouble.note.isNotEmpty()) {
			Text(trouble.note, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** Whose server has found the way. */
@Composable
private fun Teller() {
	val colors = MaterialTheme.colorScheme
	val context = LocalContext.current
	val isDark = colors.surface.luminance() < 0.5f
	Text(stringResource(R.string.mine_ways_by), Modifier.fillMaxWidth().clickable { AndroidUtils.openUrl(context, Uri.parse(OnlineWays.ABOUT), isDark) }
		.padding(horizontal = SIDE, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

/** Another way to go than the one that is chosen, with what it takes. */
@Composable
private fun WayRow(line: RouteLine, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val load = line.traffic?.load
	val isDark = colors.surface.luminance() < 0.5f
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = SIDE, vertical = 10.dp),
		verticalAlignment = Alignment.CenterVertically) {
		Column(Modifier.weight(1f)) {
			Row {
				Text(tripTime(LocalContext.current, line.seconds), Modifier.alignByBaseline(), fontSize = 18.sp, lineHeight = 24.sp,
					fontWeight = FontWeight.Medium, maxLines = 1, color = if (load == null) colors.onSurface else colorResource(timeColor(load, isDark)))
				Text("(${line.distance})", Modifier.alignByBaseline().padding(start = 6.dp), fontSize = 16.sp,
					lineHeight = 24.sp, maxLines = 1, color = colors.onSurfaceVariant)
			}
			listOf(listOfNotNull(line.rank, line.via).joinToString(" · "), line.roads, line.traffic?.about).forEach { about ->
				if (!about.isNullOrEmpty()) {
					Text(about, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
				}
			}
		}
		Text(line.aside, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
			color = colors.onSurfaceVariant)
	}
}

/**
 * How long the chosen way takes at the hours before and after the time that the trip is planned for, as Google Maps has them: a bar for each, which can be tapped. They are asked for only when
 * they are to be seen.
 */
@Composable
private fun Hours(list: RouteList) {
	val state = list.state
	val colors = MaterialTheme.colorScheme
	val context = LocalContext.current
	val chosen = state.lines.firstOrNull { it.isRoute }?.way?.route
	LaunchedEffect(state.isLow, chosen, list.asked.time) {
		if (!state.isLow) {
			list.askHours()
		}
	}
	val hours = list.hours
	val most = hours.maxOfOrNull { it.seconds ?: 0 } ?: 0
	Text(stringResource(if (list.asked.time.arriving) R.string.mine_way_hours_arriving else R.string.mine_way_hours), Modifier.padding(start = SIDE, end = SIDE, top = 12.dp),
		style = MaterialTheme.typography.titleMedium)
	val clocks = hours.map { clockHour(context, it.at) }
	// "10:45 PM" is wider than a bar has room for
	val isStacked = clocks.any { it.length > SHORT_CLOCK }
	val words = with(LocalDensity.current) { (BAR_LINE * if (isStacked) 3 else 2).toDp() }
	Row(Modifier.fillMaxWidth().height(BARS_DP.dp + words + 8.dp).padding(horizontal = SIDE - 2.dp)) {
		hours.forEachIndexed { index, hour ->
			val at = clocks[index]
			val time = hour.seconds?.let { tripTime(context, it) }
			Column(Modifier.weight(1f).fillMaxHeight().clickable(enabled = !hour.isChosen) { list.take(hour) }
				.clearAndSetSemantics { contentDescription = listOfNotNull(at, time).joinToString(", ") },
				verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
				val ink = if (hour.isChosen) colors.onSurface else colors.onSurfaceVariant
				val weight = if (hour.isChosen) FontWeight.Medium else FontWeight.Normal
				Text(hour.seconds?.let { barTime(it) }.orEmpty(), fontSize = 12.sp, lineHeight = BAR_LINE, maxLines = 1, softWrap = false, fontWeight = weight, color = ink)
				// Until the answer is there a line at the foot keeps its place
				val high = if (hour.seconds == null || most == 0) 2.dp else (BARS_DP * hour.seconds / most).coerceAtLeast(2).dp
				Box(Modifier.padding(horizontal = 2.dp).width(24.dp).height(high)
					.background(if (hour.seconds == null) colors.outlineVariant else if (hour.isChosen) colors.primary else colors.primary.copy(alpha = BAR_ALPHA),
						RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
				Text(if (isStacked) stacked(at) else at, Modifier.padding(top = 4.dp), fontSize = 12.sp, lineHeight = BAR_LINE, maxLines = 2, softWrap = false,
					textAlign = TextAlign.Center, fontWeight = weight, color = ink)
			}
		}
	}
}

/** "38" minutes, "1:05" hours: there is no room for a word over a bar. */
private fun barTime(seconds: Int): String {
	val minutes = maxOf(1, seconds / 60)
	return if (minutes < 60) minutes.toString() else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"
}

/** "10:45 PM" in two lines. */
private fun stacked(clock: String): String = clock.indexOfFirst { it.isWhitespace() }.let { if (it < 0) clock else clock.replaceRange(it, it + 1, "\n") }

/** The heights along the way as a small hill, with what goes up and down in all. */
@Composable
private fun Climb(climb: RouteClimb) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 8.dp)) {
		Text(stringResource(climb.about) + " · " + stringResource(R.string.mine_way_climb, climb.up, climb.down),
			style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
		ClimbChart(climb, Modifier.padding(top = 6.dp))
	}
}

/** The heights along a way. [at]: a place on it that is marked, as a part of the way from 0 to 1; null for none. */
@Composable
internal fun ClimbChart(climb: RouteClimb, modifier: Modifier = Modifier, at: () -> Float? = { null }) {
	val colors = MaterialTheme.colorScheme
	val line = colors.primary
	Canvas(modifier.fillMaxWidth().height(CHART_DP.dp)) {
		fun high(height: Float) = size.height * (1f - CHART_FOOT - height * (1f - CHART_FOOT - CHART_HEAD))
		val hill = Path()
		val last = (climb.heights.size - 1).coerceAtLeast(1)
		climb.heights.forEachIndexed { index, height ->
			val x = size.width * index / last
			if (index == 0) hill.moveTo(x, high(height)) else hill.lineTo(x, high(height))
		}
		drawPath(hill, line, style = Stroke(2.dp.toPx()))
		hill.lineTo(size.width, size.height)
		hill.lineTo(0f, size.height)
		hill.close()
		drawPath(hill, line.copy(alpha = CHART_ALPHA))
		at()?.let { part ->
			val spot = Offset(size.width * part, high(climb.heightAt(part)))
			drawLine(colors.onSurfaceVariant, Offset(spot.x, 0f), Offset(spot.x, size.height), 1.dp.toPx())
			drawCircle(colors.surface, 7.dp.toPx(), spot)
			drawCircle(line, 5.dp.toPx(), spot)
		}
	}
}

/** What one rides on, as parts of a bar with their names under it, and what slows a bicycle down. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Roads(roads: WayRoads, hurdles: String?) {
	val colors = MaterialTheme.colorScheme
	val isDark = colors.surface.luminance() < 0.5f
	val parts = RIDES.map { it to roads.share(it.ride).toFloat() }.filter { percent(it.second.toDouble()) > 0 }
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 8.dp)) {
		Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
			parts.forEach { (look, share) -> Box(Modifier.weight(share).fillMaxHeight().background(colorResource(look.colour(isDark)))) }
		}
		FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
			parts.forEach { (look, share) ->
				Row(verticalAlignment = Alignment.CenterVertically) {
					Box(Modifier.size(10.dp).background(colorResource(look.colour(isDark)), CircleShape))
					Text(stringResource(R.string.mine_way_road_part, stringResource(look.title), percent(share.toDouble())), Modifier.padding(start = 6.dp), maxLines = 1,
						style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
				}
			}
		}
		if (hurdles != null) {
			Text(hurdles, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
		}
	}
}

/** From what is made for a bicycle to what is not. The colours can be told apart by who sees no red or no green, too. */
private class RideLook(val ride: Ride, @StringRes val title: Int, @ColorRes private val light: Int, @ColorRes private val dark: Int) {
	fun colour(isDark: Boolean): Int = if (isDark) dark else light
}

private val RIDES = listOf(
	RideLook(Ride.LANE, R.string.mine_ride_lanes, R.color.mine_ride_lanes_light, R.color.mine_ride_lanes_dark),
	RideLook(Ride.PATH, R.string.mine_ride_paths, R.color.mine_ride_paths_light, R.color.mine_ride_paths_dark),
	RideLook(Ride.STREET, R.string.mine_ride_streets, R.color.mine_ride_streets_light, R.color.mine_ride_streets_dark),
	RideLook(Ride.MAIN_ROAD, R.string.mine_ride_main_roads, R.color.mine_ride_main_roads_light, R.color.mine_ride_main_roads_dark)
)

/** A line under all the others that leads to a page of its own. */
@Composable
private fun More(@DrawableRes icon: Int, text: String, about: String? = null, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	HorizontalDivider(Modifier.padding(top = 8.dp), color = colors.outlineVariant)
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = SIDE, vertical = 14.dp),
		verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(icon), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Column(Modifier.padding(start = 16.dp)) {
			Text(text, style = MaterialTheme.typography.bodyLarge)
			about?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
		}
	}
}

/**
 * The steps, which are to be seen once the sheet is pulled up: the first few until then. The others come a few at a time, one
 * frame after another: a long route has hundreds, and to write them all at once would hold the sheet up while it moves.
 */
@Composable
private fun Steps(list: RouteList) {
	val state = list.state
	val steps = state.steps
	val listed = if (state.allSteps) steps.size else minOf(steps.size, STEPS_AT_FIRST)
	val wanted = if (state.isLow) minOf(listed, STEPS_WHILE_LOW) else listed
	var written by remember(steps) { mutableIntStateOf(minOf(STEPS_PER_FRAME, wanted)) }
	LaunchedEffect(steps, wanted) {
		while (written < wanted) {
			withFrameNanos { }
			written = minOf(written + STEPS_PER_FRAME, wanted)
		}
		// Once more: the last ones take their place in the next frame
		withFrameNanos { }
		list.stepsWritten()
	}
	Text(stringResource(R.string.mine_way_steps), Modifier.padding(start = SIDE, top = 12.dp, bottom = 4.dp),
		style = MaterialTheme.typography.titleMedium)
	Column(Modifier.fillMaxWidth()) {
		for (index in 0 until minOf(written, steps.size)) {
			StepRow(steps[index]) { list.show(steps[index]) }
		}
		if (listed < steps.size) {
			TextButton(onClick = { list.showAllSteps() }, modifier = Modifier.padding(start = 8.dp)) {
				Text(stringResource(R.string.mine_way_all_steps, steps.size))
			}
		}
	}
}

/** A step, in large letters. How far it is from there to the next one stands at the beginning of the line between the two: what to do, how far, what to do, down one edge. */
@Composable
private fun StepRow(step: RouteStep, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
		Row(Modifier.padding(start = SIDE, end = SIDE, top = 16.dp, bottom = if (step.turn == null) 18.dp else 12.dp)) {
			StepSign(step)
			Text(step.text, Modifier.weight(1f).padding(start = STEP_TEXT - SIDE - STEP_SIGN), fontSize = 20.sp, lineHeight = 25.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
		}
		if (step.turn != null) {
			Row(Modifier.padding(start = STEP_TEXT), verticalAlignment = Alignment.CenterVertically) {
				if (step.distance.isNotEmpty()) {
					Text(step.distance, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = colors.onSurfaceVariant)
				}
				HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
			}
		}
	}
}

/** The arrow of a step, and at the end of the way a flag. */
@Composable
internal fun StepSign(step: RouteStep) {
	if (step.turn == null) {
		Icon(painterResource(R.drawable.mine_ic_flag), null, Modifier.size(STEP_SIGN), tint = MaterialTheme.colorScheme.onSurface)
	} else {
		TurnArrow(step.turn, MaterialTheme.colorScheme.onSurface, STEP_SIGN)
	}
}

private val SIDE = 20.dp
/** The list while another route is worked out, once that takes a while. */
private const val FAINT = 0.4f
/** The highest of the bars of other hours, and a line of what stands over and under them. */
private const val BARS_DP = 56
private val BAR_LINE = 18.sp
private const val BAR_ALPHA = 0.35f
/** Letters of a clock that fit under a bar. */
private const val SHORT_CLOCK = 5
private const val CHART_DP = 80
private const val CHART_ALPHA = 0.15f
/** What is left free under the lowest place and over the highest, of the height of the chart. */
private const val CHART_FOOT = 0.15f
private const val CHART_HEAD = 0.05f
private const val STEPS_AT_FIRST = 40
private const val STEPS_WHILE_LOW = 6
private const val STEPS_PER_FRAME = 4
private val STEP_SIGN = 24.dp
/** Where the words of a step begin. */
private val STEP_TEXT = 64.dp
