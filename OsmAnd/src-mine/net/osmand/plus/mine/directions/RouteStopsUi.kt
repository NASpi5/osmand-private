package net.osmand.plus.mine.directions

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import net.osmand.plus.R
import kotlin.math.roundToInt

/** The points of the trip, a row for one more, and the button that leads back to the card. It is as high as [RouteStops.heightDp] says. */
@Composable
internal fun RouteStopsUi(stops: RouteStops) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth()) {
		StopRows(stops)
		if (stops.canAdd) {
			Row(Modifier.fillMaxWidth().clickable(onClick = stops::add).height(ROW).padding(start = SIGN_START), verticalAlignment = Alignment.CenterVertically) {
				Icon(painterResource(R.drawable.mine_ic_plus), null, Modifier.size(24.dp), tint = colors.primary)
				Text(stringResource(R.string.mine_add_stop), Modifier.padding(start = SIGN_GAP), style = MaterialTheme.typography.bodyLarge, maxLines = 1, color = colors.primary)
			}
			HorizontalDivider(color = colors.outlineVariant)
		}
		Box(Modifier.fillMaxWidth().height(ROW).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) {
			TextButton(onClick = stops::close) { Text(stringResource(R.string.shared_string_done)) }
		}
	}
}

/** The row that a finger has by its handle, and where the others are to be meanwhile. */
private class Taken(private val stops: RouteStops, val pitch: Float) {

	var id by mutableStateOf<Int?>(null)

	/** How far the finger has gone with it, in pixels. */
	private var gone by mutableFloatStateOf(0f)
	private val last: Int get() = stops.state.rows.lastIndex
	private val from: Int get() = stops.state.rows.indexOfFirst { it.id == id }

	/** Where it goes if the finger lets go of it now. */
	private val to: Int get() = from.let { if (it < 0) it else (it + (gone / pitch).roundToInt()).coerceIn(stops.state.first, last) }

	/** Where its upper edge is: it does not leave the list. */
	val top: Float get() = (from * pitch + gone).coerceIn(0f, last * pitch)

	fun take(row: Int) {
		gone = 0f
		id = row
	}

	/** True if the others make room for it somewhere else now. */
	fun move(by: Float): Boolean {
		val before = to
		gone += by
		return to != before
	}

	/** At which place the row is to be seen that is number [index] in the list. */
	fun slotOf(index: Int): Int {
		val from = from
		val to = to
		return when {
			from < 0 -> index
			index == from -> to
			index in from + 1..to -> index - 1
			index in to until from -> index + 1
			else -> index
		}
	}

	fun letGo() {
		val from = from
		val to = to
		id = null
		gone = 0f
		if (from >= 0) {
			stops.move(from, to)
		}
	}
}

@Composable
private fun StopRows(stops: RouteStops) {
	val rows = stops.state.rows
	val pitch = with(LocalDensity.current) { RouteStops.PITCH_DP.dp.toPx() }
	val taken = remember(stops, pitch) { Taken(stops, pitch) }
	Box(Modifier.fillMaxWidth().height(stops.listDp.dp).verticalScroll(rememberScrollState()).height((rows.size * RouteStops.PITCH_DP).dp)) {
		// The lines and the dots stay where they are, and the rows go over them
		Column {
			rows.indices.forEach { index ->
				Spacer(Modifier.height(ROW))
				if (index < rows.lastIndex) Between() else HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
			}
		}
		rows.forEachIndexed { index, row ->
			key(row.id) { StopRow(stops, taken, row, index) }
		}
	}
}

@Composable
private fun StopRow(stops: RouteStops, taken: Taken, row: TripPoint, index: Int) {
	val colors = MaterialTheme.colorScheme
	val view = LocalView.current
	val scope = rememberCoroutineScope()
	val isTaken = taken.id == row.id
	val slot by remember(taken, index) { derivedStateOf { taken.slotOf(index) } }
	val top = remember(taken) { Animatable(slot * taken.pitch) }
	LaunchedEffect(slot, isTaken, taken) {
		if (!isTaken) {
			top.animateTo(slot * taken.pitch, tween(SHIFT_MILLIS))
		}
	}
	val lift by animateDpAsState(if (isTaken) 6.dp else 0.dp, label = "lift")
	val isUp = isTaken || lift > 0.dp
	val last = stops.state.rows.lastIndex
	val canMove = index >= stops.state.first
	val change = stringResource(when (index) {
		0 -> R.string.mine_route_change_start
		last -> R.string.mine_route_change_end
		else -> R.string.mine_stop_change
	})
	val up = stringResource(R.string.mine_stop_up)
	val down = stringResource(R.string.mine_stop_down)
	Surface(
		Modifier.zIndex(if (isUp) 1f else 0f).offset { IntOffset(0, (if (isTaken) taken.top else top.value).roundToInt()) }.fillMaxWidth().height(ROW),
		shape = RoundedCornerShape(if (isUp) 8.dp else 0.dp), color = if (isUp) colors.surfaceBright else Color.Transparent, contentColor = colors.onSurface, shadowElevation = lift
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Row(
				Modifier.weight(1f).height(ROW).clickable(onClickLabel = change) { stops.change(index) }.semantics {
					customActions = listOfNotNull(
						if (canMove && index > stops.state.first) CustomAccessibilityAction(up) { stops.move(index, index - 1).let { true } } else null,
						if (canMove && index < last) CustomAccessibilityAction(down) { stops.move(index, index + 1).let { true } } else null)
				}.padding(start = SIGN_START),
				verticalAlignment = Alignment.CenterVertically
			) {
				Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { if (slot == last && !row.isHere) EndSign() else StartSign(row.isHere) }
				Spacer(Modifier.width(SIGN_GAP))
				Text(row.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (canMove) {
				Handle(stringResource(R.string.mine_stop_move, row.name), Modifier.pointerInput(taken, row.id) {
					awaitEachGesture {
						val finger = awaitFirstDown()
						finger.consume()
						taken.take(row.id)
						view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
						drag(finger.id) {
							if (taken.move(it.positionChange().y)) {
								view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
							}
							it.consume()
						}
						// From where the finger has left it to its place
						scope.launch {
							top.snapTo(taken.top)
							taken.letGo()
						}
					}
				})
			}
			if (canMove && last >= RouteStops.LEAST_POINTS) {
				IconButton(onClick = { stops.remove(index) }) {
					Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_stop_remove, row.name), Modifier.size(20.dp), tint = colors.onSurfaceVariant)
				}
			}
		}
	}
}

/** Two short lines, which a finger takes the row by. */
@Composable
private fun Handle(name: String, modifier: Modifier) {
	val colour = MaterialTheme.colorScheme.onSurfaceVariant
	Canvas(modifier.size(48.dp).semantics { contentDescription = name }) {
		for (step in intArrayOf(-1, 1)) {
			val middle = center + Offset(0f, step * 3.dp.toPx())
			drawLine(colour, middle - Offset(8.dp.toPx(), 0f), middle + Offset(8.dp.toPx(), 0f), 2.dp.toPx(), StrokeCap.Round)
		}
	}
}

private val ROW = RoutePoints.ROW_DP.dp
/** The others make room for the one that a finger has, and it goes to its place. */
private const val SHIFT_MILLIS = 180
