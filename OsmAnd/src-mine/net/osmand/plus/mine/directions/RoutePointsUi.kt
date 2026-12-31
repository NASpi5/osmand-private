package net.osmand.plus.mine.directions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme

private val SIDE = 20.dp
internal val SIGN_START = 10.dp
internal val SIGN_GAP = 8.dp

/** Start, stops and destination, one under the other, with a menu for the trip beside them and the button that swaps the two ends. They make way for the list in which they are put in order. */
@Composable
fun RoutePointsUi(points: RoutePoints) {
	val state = points.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
	MineTheme(state.night) {
		AnimatedVisibility(
			visible = state.shown,
			enter = slideInVertically { -it } + fadeIn(),
			exit = slideOutVertically { -it } + fadeOut()
		) {
			val colors = MaterialTheme.colorScheme
			Surface(
				modifier = Modifier.windowInsetsPadding(insets)
					.padding(horizontal = SIDE, vertical = RoutePoints.MARGIN_DP.dp).fillMaxWidth(),
				shape = RoundedCornerShape(16.dp),
				color = colors.surface,
				contentColor = colors.onSurface,
				shadowElevation = 6.dp
			) {
				Box(Modifier.animateContentSize()) {
					if (points.stops.state.isOpen) RouteStopsUi(points.stops) else Ends(points)
				}
			}
		}
	}
}

@Composable
private fun Ends(points: RoutePoints) {
	val state = points.state
	Row {
		Column(Modifier.weight(1f)) {
			PointRow(state.start, stringResource(R.string.mine_route_change_start), points::chooseStart) {
				StartSign(state.fromHere)
			}
			Between()
			if (state.stopCount > 0) {
				// A single one by its name
				val count = if (state.stopCount == 1) "" else pluralStringResource(R.plurals.mine_route_stops, state.stopCount, state.stopCount) + ": "
				PointRow(count + state.stops, stringResource(R.string.mine_route_edit_stops), points.stops::open) {
					StartSign(false)
				}
				Between()
			}
			PointRow(state.end, stringResource(R.string.mine_route_change_end), points::chooseEnd) { EndSign() }
		}
		Column(Modifier.padding(horizontal = 4.dp)) {
			MenuButton(points)
			if (state.stopCount == 0) {
				Spacer(Modifier.height(1.dp))
				IconButton(onClick = points::swap) {
					Icon(painterResource(R.drawable.mine_ic_swap), stringResource(R.string.mine_route_swap), tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
	}
}

@Composable
private fun MenuButton(points: RoutePoints) {
	val colors = MaterialTheme.colorScheme
	var isOpen by remember { mutableStateOf(false) }
	var choices by remember { mutableStateOf(emptyList<TripChoice>()) }
	Box {
		IconButton(onClick = {
			choices = points.choices()
			isOpen = true
		}) { Icon(painterResource(R.drawable.mine_ic_more_down), stringResource(R.string.mine_trip_menu), tint = colors.onSurfaceVariant) }
		DropdownMenu(isOpen, onDismissRequest = { isOpen = false }, shape = RoundedCornerShape(8.dp), containerColor = colors.surface) {
			choices.forEach { choice ->
				DropdownMenuItem(text = { Text(stringResource(choice.title), style = MaterialTheme.typography.bodyLarge) }, onClick = {
					isOpen = false
					choice.act()
				})
			}
		}
	}
}

@Composable
private fun PointRow(name: String, change: String, onClick: () -> Unit, sign: @Composable () -> Unit) {
	Row(Modifier.fillMaxWidth().clickable(onClickLabel = change, onClick = onClick).height(RoutePoints.ROW_DP.dp)
		.padding(start = SIGN_START), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { sign() }
		Spacer(Modifier.width(SIGN_GAP))
		Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

/** The blue dot of the phone's location, or a ring for a start or a stop somewhere else. */
@Composable
internal fun StartSign(isHere: Boolean) {
	val colors = MaterialTheme.colorScheme
	val blue = colors.primary
	val ring = colors.onSurfaceVariant
	Canvas(Modifier.size(24.dp)) {
		if (isHere) {
			drawCircle(blue.copy(alpha = 0.2f), 10.dp.toPx())
			drawCircle(Color.White, 7.dp.toPx())
			drawCircle(blue, 5.dp.toPx())
		} else {
			drawCircle(ring, 5.dp.toPx(), style = Stroke(2.dp.toPx()))
		}
	}
}

/** Where the way ends. */
@Composable
internal fun EndSign() = Icon(painterResource(R.drawable.mine_ic_pin), null, Modifier.size(24.dp), tint = colorResource(R.color.mine_pin))

/** Three dots that lead from one sign to the next, and a line between the names. */
@Composable
internal fun Between() {
	val dots = MaterialTheme.colorScheme.outline
	Row(verticalAlignment = Alignment.CenterVertically) {
		Canvas(Modifier.padding(start = SIGN_START).size(24.dp, 1.dp)) {
			for (step in -1..1) {
				drawCircle(dots, 1.5.dp.toPx(), center + Offset(0f, step * 5.dp.toPx()))
			}
		}
		HorizontalDivider(Modifier.padding(start = SIGN_GAP), color = MaterialTheme.colorScheme.outlineVariant)
	}
}
