package net.osmand.plus.mine.directions

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.navigation.TurnArrow

/** What there is to read when the sheet is pulled up: the other ways to go, the hills, the steps. */
@Composable
fun RouteListUi(list: RouteList) {
	val state = list.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Surface(color = colors.surface, contentColor = colors.onSurface) {
			Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
				state.trouble?.let { Trouble(it) }
				if (state.lines.isNotEmpty()) {
					Column(Modifier.alpha(if (state.isLate) FAINT else 1f)) {
						state.lines.filter { !it.isRoute }.forEach { line -> WayRow(line) { list.take(line) } }
						state.climb?.let { Climb(it) }
						if (state.steps.isNotEmpty()) {
							Steps(list)
						}
						More(R.drawable.ic_action_info_outlined, stringResource(R.string.mine_way_all_details)) { list.openDetails() }
						if (state.lacksTraffic) {
							More(R.drawable.mine_traffic, stringResource(R.string.mine_way_no_traffic), stringResource(R.string.mine_way_no_traffic_about)) { list.askForTraffic() }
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

@Composable
internal fun Trouble(trouble: RouteTrouble) {
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 16.dp)) {
		Text(trouble.title, style = MaterialTheme.typography.titleMedium)
		if (trouble.about.isNotEmpty()) {
			Text(trouble.about, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Spacer(Modifier.height(16.dp))
		Pill(trouble.icon, trouble.action, filled = true, onClick = trouble.act)
	}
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
			Text(listOfNotNull(line.rank, line.via, line.traffic?.about).joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
				maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
		}
		Text(line.arrival, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
			color = colors.onSurfaceVariant)
	}
}

/** The heights along the way as a small hill, with what goes up and down in all. */
@Composable
private fun Climb(climb: RouteClimb) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().padding(horizontal = SIDE, vertical = 8.dp)) {
		Text(stringResource(climb.about) + " · " + stringResource(R.string.mine_way_climb, climb.up, climb.down),
			style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
		val line = colors.primary
		Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(CHART_DP.dp)) {
			val hill = Path()
			val last = (climb.heights.size - 1).coerceAtLeast(1)
			climb.heights.forEachIndexed { index, height ->
				val x = size.width * index / last
				val y = size.height * (1f - CHART_FOOT - height * (1f - CHART_FOOT - CHART_HEAD))
				if (index == 0) hill.moveTo(x, y) else hill.lineTo(x, y)
			}
			drawPath(hill, line, style = Stroke(2.dp.toPx()))
			hill.lineTo(size.width, size.height)
			hill.lineTo(0f, size.height)
			hill.close()
			drawPath(hill, line.copy(alpha = CHART_ALPHA))
		}
	}
}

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

@Composable
private fun StepRow(step: RouteStep, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = SIDE, vertical = 10.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		val turn = step.turn
		if (turn == null) {
			Icon(painterResource(R.drawable.ic_action_flag), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		} else {
			TurnArrow(turn, colors.onSurface, 24.dp)
		}
		Spacer(Modifier.width(16.dp))
		Text(step.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2,
			overflow = TextOverflow.Ellipsis)
		Text(step.distance, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
			color = colors.onSurfaceVariant)
	}
}

private val SIDE = 20.dp
/** The list while another route is worked out, once that takes a while. */
private const val FAINT = 0.4f
private const val CHART_DP = 40
private const val CHART_ALPHA = 0.15f
/** What is left free under the lowest place and over the highest, of the height of the chart. */
private const val CHART_FOOT = 0.15f
private const val CHART_HEAD = 0.05f
private const val STEPS_AT_FIRST = 40
private const val STEPS_WHILE_LOW = 6
private const val STEPS_PER_FRAME = 4
