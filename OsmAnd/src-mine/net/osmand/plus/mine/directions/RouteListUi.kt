package net.osmand.plus.mine.directions

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.navigation.TurnArrow

/** The ways to go, the hills, what can be done with the route, and its steps. */
@Composable
fun RouteListUi(list: RouteList) {
	val state = list.state
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		Surface(color = colors.surface, contentColor = colors.onSurface) {
			Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
				if (state.lines.isEmpty()) {
					Finding()
				} else {
					Column(Modifier.alpha(if (state.finding) FAINT else 1f)) {
						state.lines.forEach { line -> WayRow(line, state.lines.size > 1, state.night) { list.take(line) } }
						state.climb?.let { Climb(it) }
						Actions(list)
						if (state.steps.isNotEmpty()) {
							Steps(list)
						}
					}
				}
			}
		}
	}
}

/** While the route is worked out: the place of its line, so that the sheet keeps its shape. */
@Composable
private fun Finding() {
	val grey = MaterialTheme.colorScheme.surfaceVariant
	val label = stringResource(R.string.mine_rerouting)
	Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).semantics { contentDescription = label }) {
		Box(Modifier.size(150.dp, 24.dp).background(grey, RoundedCornerShape(6.dp)))
		Spacer(Modifier.height(10.dp))
		Box(Modifier.size(220.dp, 16.dp).background(grey, RoundedCornerShape(6.dp)))
	}
}

@Composable
private fun WayRow(line: RouteLine, amongOthers: Boolean, night: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val marked = line.isRoute && amongOthers
	Row(
		Modifier
			.fillMaxWidth()
			.background(if (marked) colors.primary.copy(alpha = MARKED_ALPHA) else Color.Transparent)
			.selectable(selected = line.isRoute, enabled = amongOthers, role = Role.RadioButton, onClick = onClick)
			.padding(horizontal = 16.dp, vertical = 10.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Column(Modifier.weight(1f)) {
			Row {
				Text(line.time, Modifier.alignByBaseline(), fontSize = 22.sp, lineHeight = 28.sp,
					fontWeight = if (line.isRoute) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1,
					color = if (line.isRoute) colorResource(if (night) R.color.mine_eta_dark else R.color.mine_eta_light)
						else colors.onSurface)
				Text("(${line.distance})", Modifier.alignByBaseline().padding(start = 8.dp), fontSize = 18.sp,
					lineHeight = 28.sp, maxLines = 1, color = colors.onSurfaceVariant)
			}
			// Kept as high as a line of text before it is known, so that nothing jumps
			Text(line.about.ifEmpty { " " }, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
				overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
		}
		Text(line.arrival, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1,
			color = if (line.isRoute) colors.onSurface else colors.onSurfaceVariant)
	}
}

/** The heights along the way as a small hill, with what goes up and down in all. */
@Composable
private fun Climb(climb: RouteClimb) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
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

@Composable
private fun Actions(list: RouteList) {
	Row(
		Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		Action(R.drawable.ic_action_list_flat, stringResource(R.string.mine_way_steps)) { list.showSteps() }
		Action(R.drawable.ic_action_plus, stringResource(R.string.mine_add_stop)) { list.addStop() }
		Action(R.drawable.ic_action_info_outlined, stringResource(R.string.mine_way_details)) { list.openDetails() }
	}
}

@Composable
private fun Action(@DrawableRes icon: Int, text: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, shape = CircleShape, color = colors.surface, contentColor = colors.primary,
		border = BorderStroke(1.dp, colors.outlineVariant)) {
		Row(Modifier.height(36.dp).padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(icon), null, Modifier.size(18.dp))
			Text(text, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/**
 * The steps, under the half of the sheet that shows at first. A few at a time, one frame after another: a long
 * route has hundreds, and to write them all at once would hold the sheet up while it comes.
 */
@Composable
private fun Steps(list: RouteList) {
	val state = list.state
	val colors = MaterialTheme.colorScheme
	val steps = state.steps
	val wanted = if (state.allSteps) steps.size else minOf(steps.size, STEPS_AT_FIRST)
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
	HorizontalDivider(Modifier.padding(top = 8.dp), color = colors.outlineVariant)
	Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
		for (index in 0 until minOf(written, steps.size)) {
			StepRow(steps[index]) { list.show(steps[index]) }
		}
		if (wanted < steps.size) {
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
		Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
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

private const val MARKED_ALPHA = 0.06f
/** The list while another route is worked out. */
private const val FAINT = 0.4f
private const val CHART_DP = 40
private const val CHART_ALPHA = 0.15f
/** What is left free under the lowest place and over the highest, of the height of the chart. */
private const val CHART_FOOT = 0.15f
private const val CHART_HEAD = 0.05f
private const val STEPS_AT_FIRST = 40
private const val STEPS_PER_FRAME = 4
