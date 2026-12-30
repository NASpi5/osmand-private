package net.osmand.plus.mine.navigation

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.directions.RouteStep
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.views.TurnPathHelper
import net.osmand.router.TurnType

/** How often what the trip's screen says is looked at anew. */
private const val REFRESH_MILLIS = 500L

/** Size of OsmAnd's turn arrows before scaling. */
private const val ARROW_UNITS = 72f

private const val LANE_DP = 32
private const val DIM_LANE_ALPHA = 0.4f

private val CARD_CORNER = 16.dp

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
			modifier = Modifier.onSizeChanged { panels.turnFoot = it.height },
			enter = slideInVertically { -it } + fadeIn(),
			exit = slideOutVertically { -it } + fadeOut()
		) {
			Box(Modifier.windowInsetsPadding(insets).padding(8.dp).widthIn(max = 560.dp).fillMaxWidth()) {
				key(state.route) { TurnCard(panels) }
			}
		}
	}
}

/**
 * The next turn, and beside it all that come after it: they are swiped through, and the map goes to each. The card is grey as long as it is not the next one, and a turn
 * that is passed meanwhile leaves it where it is. What follows right after the next turn hangs under it.
 */
@Composable
private fun TurnCard(panels: NavigationPanels) {
	val state = panels.state
	val later = state.later
	val pages = rememberPagerState { 1 + later.size }
	val isNext = pages.currentPage == 0
	LaunchedEffect(pages) { snapshotFlow { pages.settledPage }.collect { panels.turnedTo(it) } }
	LaunchedEffect(state.looked) {
		val page = state.looked?.let { looked -> state.later.indexOfFirst { it.index == looked } + 1 } ?: 0
		if (page != pages.targetPage) {
			pages.animateScrollToPage(page)
		}
	}
	val ink = colorResource(R.color.mine_nav_on_banner)
	val green = colorResource(R.color.mine_nav_banner)
	val grey = colorResource(R.color.mine_nav_later)
	Column(verticalArrangement = Arrangement.spacedBy(-CARD_CORNER)) {
		Surface(Modifier.zIndex(1f), shape = RoundedCornerShape(CARD_CORNER), color = Color.Transparent, contentColor = ink, shadowElevation = 6.dp) {
			Column(Modifier.drawBehind { drawRect(lerp(green, grey, (pages.currentPage + pages.currentPageOffsetFraction).coerceIn(0f, 1f))) }) {
				HorizontalPager(pages, userScrollEnabled = !state.searching, key = { page -> if (page == 0) state.index else later.getOrNull(page - 1)?.index ?: -page }) { page ->
					val step = later.getOrNull(page - 1)
					if (page == 0) NextTurn(state) else if (step != null) LaterTurn(step, panels.format((state.metresLeft - step.left).coerceAtLeast(0)))
				}
				if (isNext) {
					state.lanes?.let { LaneStrip(it, state.leftSide) }
				}
			}
		}
		// What it said last, while it goes
		var last by remember { mutableStateOf<NavigationState.Then?>(null) }
		state.then?.let { last = it }
		AnimatedVisibility(isNext && state.then != null && state.waiting == null, enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
			last?.let { SecondTurn(it) }
		}
	}
}

@Composable
private fun NextTurn(state: NavigationState) {
	val turn = state.turn
	val waiting = state.waiting
	CardRow(waiting != null || turn != null, {
		when {
			waiting != null -> CircularProgressIndicator(Modifier.size(40.dp), color = LocalContentColor.current, strokeWidth = 4.dp)
			state.isEnd -> Flag(48.dp)
			turn != null -> TurnArrow(turn, LocalContentColor.current, 56.dp)
		}
	}) {
		if (waiting != null) {
			Text(waiting, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
		} else if (state.distance.isNotEmpty()) {
			Text(state.distance, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
		}
		if (state.street.isNotEmpty()) {
			Text(state.street, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
		}
	}
}

/** One of the turns after it. [distance]: how far it is to there from where the phone is. */
@Composable
private fun LaterTurn(step: RouteStep, distance: String) = CardRow(true, { if (step.turn != null) TurnArrow(step.turn, LocalContentColor.current, 56.dp) else Flag(48.dp) }) {
	Text(distance, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
	Text(step.sign, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CardRow(hasSign: Boolean, sign: @Composable () -> Unit, words: @Composable () -> Unit) {
	Row(Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
		if (hasSign) {
			Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { sign() }
			Spacer(Modifier.width(16.dp))
		}
		Column { words() }
	}
}

/** The end of the way. */
@Composable
private fun Flag(size: Dp) = Icon(painterResource(R.drawable.mine_ic_flag), null, Modifier.size(size))

/** What comes right after the next turn: it hangs under the left end of the card. */
@Composable
private fun SecondTurn(then: NavigationState.Then) =
	Surface(shape = RoundedCornerShape(CARD_CORNER), color = colorResource(R.color.mine_nav_lanes), contentColor = colorResource(R.color.mine_nav_on_banner), shadowElevation = 4.dp) {
		Row(Modifier.padding(start = 18.dp, end = 14.dp, top = CARD_CORNER + 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(stringResource(R.string.mine_trip_then), Modifier.padding(end = 8.dp), fontSize = 20.sp, maxLines = 1)
			if (then.turn != null) TurnArrow(then.turn, LocalContentColor.current, 30.dp) else Flag(26.dp)
		}
	}

/** The arrow of a turn, as OsmAnd draws it: over the map on a trip, and in the list of a route's steps. */
@Composable
fun TurnArrow(turn: TurnType, color: Color, size: Dp) {
	val arrow = remember(turn) {
		Path().also {
			TurnPathHelper.calcTurnPath(it, Path(), turn, null, PointF(), false, false, true, false)
		}.asComposePath()
	}
	Canvas(Modifier.size(size)) {
		scale(this.size.width / ARROW_UNITS, this.size.height / ARROW_UNITS, Offset.Zero) {
			drawPath(arrow, color)
		}
	}
}

/** Lanes under the turn, as on a road sign: the ones to take bright, the others dim. */
@Composable
private fun LaneStrip(lanes: IntArray, leftSide: Boolean) {
	val color = colorResource(R.color.mine_nav_on_banner)
	val slot = with(LocalDensity.current) { LANE_DP.dp.toPx() }
	val paths = remember(lanes, leftSide, slot) { lanePaths(lanes, slot, leftSide) }
	val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.background(colorResource(R.color.mine_nav_lanes))
			.padding(vertical = 8.dp),
		horizontalArrangement = Arrangement.Center
	) {
		Canvas(Modifier.width((LANE_DP * lanes.size).dp).height(LANE_DP.dp)) {
			drawIntoCanvas { canvas ->
				for (lane in paths) {
					paint.color = (if (lane.bright) color else color.copy(alpha = DIM_LANE_ALPHA)).toArgb()
					canvas.nativeCanvas.drawPath(lane.path, paint)
				}
			}
		}
	}
}

private class LanePath(val path: Path, val bright: Boolean)

/** OsmAnd's lane arrows, each lane centred in its slot. Combined lanes (straight and right) get all their arrows. */
private fun lanePaths(lanes: IntArray, slot: Float, leftSide: Boolean): List<LanePath> {
	val result = ArrayList<LanePath>()
	lanes.forEachIndexed { index, lane ->
		val active = (lane and 1) == 1
		val first = TurnType.getPrimaryTurn(lane)
		val second = TurnType.getSecondaryTurn(lane)
		val third = TurnType.getTertiaryTurn(lane)
		val parts = ArrayList<LanePath>()
		if (third > 0) {
			TurnPathHelper.getPathFromTurnType(first, second, third, TurnPathHelper.THIRD_TURN, slot, leftSide, true)
				?.let { parts.add(LanePath(it, false)) }
		}
		if (second > 0) {
			TurnPathHelper.getPathFromTurnType(first, second, third, TurnPathHelper.SECOND_TURN, slot, leftSide, true)
				?.let { parts.add(LanePath(it, false)) }
		}
		TurnPathHelper.getPathFromTurnType(first, second, third, TurnPathHelper.FIRST_TURN, slot, leftSide, true)
			?.let { parts.add(LanePath(it, active)) }
		if (parts.isEmpty()) {
			return@forEachIndexed
		}
		val bounds = RectF()
		val partBounds = RectF()
		parts.forEachIndexed { i, part ->
			part.path.computeBounds(partBounds, true)
			if (i == 0) bounds.set(partBounds) else bounds.union(partBounds)
		}
		val dx = index * slot + (slot - bounds.width()) / 2 - bounds.left
		val dy = (slot - bounds.height()) / 2 - bounds.top
		parts.forEach { it.path.offset(dx, dy) }
		result.addAll(parts)
	}
	return result
}
