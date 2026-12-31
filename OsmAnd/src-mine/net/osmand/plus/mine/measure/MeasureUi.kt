package net.osmand.plus.mine.measure

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.BAR_HEIGHT
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SHEET_CORNER
import kotlin.math.roundToInt

/** The bar at the top, the ring in the middle of the map and the panel at the foot. A finger on what is between them is on the map. */
@Composable
internal fun MeasureUi(page: MeasurePage) {
	val state = page.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
	MineTheme(state.isNight) {
		Box(Modifier.fillMaxSize()) {
			AnimatedVisibility(state.isOpen, enter = fadeIn(), exit = fadeOut()) {
				Ring(state)
			}
			AnimatedVisibility(state.isOpen, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
				Box(Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) { Bar(page) }
			}
			AnimatedVisibility(state.isOpen, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it }, exit = slideOutVertically { it }) {
				Surface(
					modifier = Modifier.widthIn(max = RisingSheet.WIDEST_DP.dp).fillMaxWidth().onSizeChanged { state.panelHeight = it.height },
					shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER),
					color = MaterialTheme.colorScheme.surface,
					shadowElevation = 8.dp
				) {
					Box(Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) { Panel(page) }
				}
			}
		}
	}
}

@Composable
private fun Bar(page: MeasurePage) {
	val way = page.state.way
	Surface(
		modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp).widthIn(max = 560.dp).fillMaxWidth().height(BAR_HEIGHT),
		shape = CircleShape,
		color = MaterialTheme.colorScheme.surfaceBright,
		shadowElevation = 3.dp
	) {
		Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			BarButton(R.drawable.mine_ic_back, stringResource(R.string.mine_back), true, page.onBack)
			Text(stringResource(R.string.mine_measure), Modifier.weight(1f).padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurface,
				style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
			BarButton(R.drawable.mine_ic_undo, stringResource(R.string.mine_measure_back), way.points.isNotEmpty(), page::takeBack)
			BarButton(R.drawable.mine_ic_delete, stringResource(R.string.mine_clear), way.points.isNotEmpty(), page::clear)
		}
	}
}

@Composable
private fun BarButton(@DrawableRes icon: Int, name: String, isPossible: Boolean, onClick: () -> Unit) {
	val colour = MaterialTheme.colorScheme.onSurface
	IconButton(onClick = onClick, enabled = isPossible) {
		Icon(painterResource(icon), name, tint = if (isPossible) colour else colour.copy(alpha = 0.38f))
	}
}

@Composable
private fun Panel(page: MeasurePage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	val hasBegun = state.way.points.isNotEmpty()
	Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
		Column(Modifier.weight(1f).padding(end = 12.dp)) {
			if (hasBegun) {
				Text(state.length, color = colors.onSurface, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
			}
			Text(
				when {
					!hasBegun -> stringResource(R.string.mine_measure_none)
					else -> state.lastBit?.let { stringResource(R.string.mine_measure_last, it) } ?: stringResource(R.string.mine_measure_move)
				},
				color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
		}
		Pill(R.drawable.mine_ic_plus, stringResource(if (hasBegun) R.string.mine_measure_add else R.string.mine_measure_start), filled = true, onClick = page::add)
	}
}

/** Where the next point would be. */
@Composable
private fun Ring(state: MeasureState) {
	val ink = MeasureInk.on(state.isMapDark)
	Canvas(Modifier.offset { state.middle - IntOffset((RING / 2).toPx().roundToInt(), (RING / 2).toPx().roundToInt()) }.size(RING)) {
		val radius = 11.dp.toPx()
		drawCircle(Color(ink.edge), radius, style = Stroke(6.dp.toPx()))
		drawCircle(Color(ink.line), radius, style = Stroke(3.dp.toPx()))
		drawCircle(Color(ink.edge), 3.5.dp.toPx())
		drawCircle(Color(ink.line), 2.dp.toPx())
	}
}

private val RING = 30.dp
