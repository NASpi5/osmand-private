package net.osmand.plus.mine.directions

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

private val SIGN_START = 8.dp

/** Start, stops and destination, one under the other, with the button that swaps the two ends beside them. */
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
					.padding(horizontal = 12.dp, vertical = RoutePoints.MARGIN_DP.dp).fillMaxWidth(),
				shape = RoundedCornerShape(24.dp),
				color = colors.surface,
				contentColor = colors.onSurface,
				shadowElevation = 6.dp
			) {
				Row(verticalAlignment = Alignment.CenterVertically) {
					if (state.canLeave) {
						IconButton(onClick = points::leave, modifier = Modifier.align(Alignment.Top).padding(start = 4.dp)) {
							Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.mine_back),
								tint = colors.onSurfaceVariant)
						}
					}
					Column(Modifier.weight(1f).padding(start = if (state.canLeave) 0.dp else 8.dp)) {
						PointRow(state.start, stringResource(R.string.mine_route_change_start), points::chooseStart) {
							StartSign(state.fromHere)
						}
						Between()
						if (state.stopCount > 0) {
							val count = pluralStringResource(R.plurals.mine_route_stops, state.stopCount, state.stopCount)
							PointRow("$count: ${state.stops}", stringResource(R.string.mine_route_edit_stops), points::editStops) {
								StartSign(false)
							}
							Between()
						}
						PointRow(state.end, stringResource(R.string.mine_route_change_end), points::chooseEnd) {
							Icon(painterResource(R.drawable.ic_action_marker_dark), null, Modifier.size(24.dp),
								tint = colorResource(R.color.mine_pin))
						}
					}
					IconButton(onClick = points::swap, modifier = Modifier.padding(horizontal = 4.dp)) {
						Icon(painterResource(R.drawable.ic_action_change_navigation_points),
							stringResource(R.string.mine_route_swap), tint = colors.onSurfaceVariant)
					}
				}
			}
		}
	}
}

@Composable
private fun PointRow(name: String, change: String, onClick: () -> Unit, sign: @Composable () -> Unit) {
	Row(Modifier.fillMaxWidth().clickable(onClickLabel = change, onClick = onClick).height(RoutePoints.ROW_DP.dp)
		.padding(start = SIGN_START), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { sign() }
		Spacer(Modifier.width(16.dp))
		Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

/** The blue dot of the phone's location, or a ring for a start or a stop somewhere else. */
@Composable
private fun StartSign(isHere: Boolean) {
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

/** Three dots that lead from one sign to the next, and a line between the names. */
@Composable
private fun Between() {
	val dots = MaterialTheme.colorScheme.outline
	Row(verticalAlignment = Alignment.CenterVertically) {
		Canvas(Modifier.padding(start = SIGN_START).size(24.dp, 1.dp)) {
			for (step in -1..1) {
				drawCircle(dots, 1.5.dp.toPx(), center + Offset(0f, step * 5.dp.toPx()))
			}
		}
		HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
	}
}
