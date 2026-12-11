package net.osmand.plus.mine.navigation

import android.graphics.Path
import android.graphics.PointF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.views.TurnPathHelper
import net.osmand.router.TurnType

private const val REFRESH_MILLIS = 500L

/** Size of OsmAnd's turn arrows before scaling. */
private const val ARROW_UNITS = 72f

@Composable
fun TurnPanel(panels: NavigationPanels) {
	val state = panels.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
	LaunchedEffect(state.shown) {
		while (state.shown) {
			panels.refresh()
			delay(REFRESH_MILLIS)
		}
	}
	MineTheme(state.night) {
		AnimatedVisibility(
			visible = state.shown,
			enter = slideInVertically { -it } + fadeIn(),
			exit = slideOutVertically { -it } + fadeOut()
		) {
			val white = colorResource(R.color.mine_nav_on_banner)
			Surface(
				modifier = Modifier
					.windowInsetsPadding(insets)
					.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
					.widthIn(max = 560.dp)
					.fillMaxWidth(),
				shape = RoundedCornerShape(16.dp),
				color = colorResource(R.color.mine_nav_banner),
				contentColor = white,
				shadowElevation = 6.dp
			) {
				Row(
					modifier = Modifier.heightIn(min = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					state.turn?.let {
						TurnArrow(it)
						Spacer(Modifier.width(16.dp))
					}
					Column {
						if (state.distance.isNotEmpty()) {
							Text(state.distance, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
						}
						Text(state.street, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 2,
							overflow = TextOverflow.Ellipsis)
					}
				}
			}
		}
	}
}

@Composable
private fun TurnArrow(turn: TurnType) {
	val color = colorResource(R.color.mine_nav_on_banner)
	val arrow = remember(turn) {
		Path().also {
			TurnPathHelper.calcTurnPath(it, Path(), turn, null, PointF(), false, false, true, false)
		}.asComposePath()
	}
	Canvas(Modifier.size(56.dp)) {
		scale(size.width / ARROW_UNITS, size.height / ARROW_UNITS, Offset.Zero) {
			drawPath(arrow, color)
		}
	}
}

@Composable
fun TripPanel(panels: NavigationPanels) {
	val state = panels.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
	MineTheme(state.night) {
		AnimatedVisibility(
			visible = state.shown,
			enter = slideInVertically { it } + fadeIn(),
			exit = slideOutVertically { it } + fadeOut()
		) {
			val colors = MaterialTheme.colorScheme
			Surface(
				onClick = { panels.openRoute() },
				modifier = Modifier.fillMaxWidth(),
				shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
				color = colors.surface,
				shadowElevation = 12.dp
			) {
				Row(
					modifier = Modifier.windowInsetsPadding(insets)
						.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					PanelButton(R.drawable.ic_action_close, stringResource(R.string.mine_stop_navigation)) {
						panels.stop()
					}
					Column(Modifier.weight(1f).padding(horizontal = 12.dp),
						horizontalAlignment = Alignment.CenterHorizontally) {
						Text(state.timeLeft, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
							color = colorResource(if (state.night) R.color.mine_eta_dark else R.color.mine_eta_light))
						Text("${state.distanceLeft} · ${state.arrival}", style = MaterialTheme.typography.bodyLarge,
							color = colors.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1)
					}
					PanelButton(
						if (state.muted) R.drawable.ic_action_volume_mute else R.drawable.ic_action_volume_up,
						stringResource(if (state.muted) R.string.mine_unmute else R.string.mine_mute)
					) { panels.toggleVoice() }
				}
			}
		}
	}
}

@Composable
private fun PanelButton(iconId: Int, description: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = Modifier.size(48.dp), shape = CircleShape, color = colors.surfaceVariant) {
		Row(Modifier.padding(12.dp)) {
			Icon(painterResource(iconId), description, Modifier.size(24.dp), tint = colors.onSurface)
		}
	}
}
