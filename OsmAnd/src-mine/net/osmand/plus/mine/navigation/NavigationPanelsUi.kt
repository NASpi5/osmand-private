package net.osmand.plus.mine.navigation

import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeColor
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.views.TurnPathHelper
import net.osmand.router.TurnType

private const val REFRESH_MILLIS = 500L
// How often an answer that fills by itself is drawn anew: about one pixel at a time, and hardly ever where things are not to move
private const val STEP_MS = 60L
private const val CALM_STEP_MS = 1000L

/** Size of OsmAnd's turn arrows before scaling. */
private const val ARROW_UNITS = 72f

private const val LANE_DP = 32
private const val DIM_LANE_ALPHA = 0.4f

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
				Column {
					Row(
						modifier = Modifier.heightIn(min = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						state.turn?.let {
							TurnArrow(it, colorResource(R.color.mine_nav_on_banner), 56.dp)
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
					state.lanes?.let { LaneStrip(it, state.leftSide) }
				}
			}
		}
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

@Composable
fun TripPanel(panels: NavigationPanels) {
	val state = panels.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
	MineTheme(state.night) {
		AnimatedVisibility(
			visible = state.shown && !state.searching,
			enter = slideInVertically { it } + fadeIn(),
			exit = slideOutVertically { it } + fadeOut()
		) {
			val colors = MaterialTheme.colorScheme
			Column {
				SpeedBadges(state)
				OtherWay(panels.ahead)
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
								color = colorResource(timeColor(state.load, state.night)))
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
}

/** Another way than the one that is followed, as long as it is offered; for a moment after it was taken the way back to the one before. */
@Composable
private fun OtherWay(ahead: TripTraffic) {
	val offer = ahead.offer
	val isTaken = ahead.before != null
	// What it said last, while it goes
	var last by remember { mutableStateOf<TripTraffic.Offer?>(null) }
	if (offer != null) {
		last = offer
	}
	AnimatedVisibility(offer != null || isTaken, enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) {
		val colors = MaterialTheme.colorScheme
		Surface(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), shape = RoundedCornerShape(20.dp), color = colors.surface, shadowElevation = 6.dp) {
			Column(Modifier.padding(16.dp)) {
				if (isTaken) {
					Row(verticalAlignment = Alignment.CenterVertically) {
						Text(stringResource(R.string.mine_trip_taken), Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
						Choice(stringResource(R.string.mine_trip_back), false, ahead::goBack)
					}
				} else last?.let {
					Text(it.title, style = MaterialTheme.typography.titleLarge)
					Text(it.about, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
					Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						val gone = remember(it) { mutableFloatStateOf(0f) }
						LaunchedEffect(it) { fill(TripTraffic.OFFER_MS) { share -> gone.floatValue = share } }
						Choice(stringResource(R.string.mine_trip_stay), false, ahead::refuse, Modifier.weight(1f)) { gone.floatValue }
						Choice(stringResource(R.string.mine_trip_take), true, ahead::take, Modifier.weight(1f))
					}
				}
			}
		}
	}
}

/** Tells how much of the time is over, in steps that are too small to be seen: with each frame of the screen it would keep the phone drawing all that time. */
private suspend fun fill(millis: Long, tell: (Float) -> Unit) {
	val step = if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) CALM_STEP_MS else STEP_MS
	val began = SystemClock.elapsedRealtime()
	do {
		val share = (SystemClock.elapsedRealtime() - began).toFloat() / millis
		tell(share.coerceAtMost(1f))
		delay(step)
	} while (share < 1f)
}

/** One of two answers. [filled]: how much of it is filled by now, for the one that holds without a word. */
@Composable
private fun Choice(text: String, isFirst: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, filled: () -> Float = { 0f }) {
	val colors = MaterialTheme.colorScheme
	val more = colors.outlineVariant
	Surface(onClick = onClick, modifier = modifier.height(48.dp), shape = RoundedCornerShape(24.dp), color = if (isFirst) colors.primary else colors.surfaceVariant,
		contentColor = if (isFirst) colors.onPrimary else colors.onSurface) {
		Box(Modifier.drawBehind { drawRect(more, size = size.copy(width = size.width * filled())) }.padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
			Text(text, style = MaterialTheme.typography.labelLarge, fontSize = 16.sp, maxLines = 1)
		}
	}
}

/** The road's limit as a sign and the current speed beside it, red when over: bottom left, as in Google Maps. */
@Composable
private fun SpeedBadges(state: NavigationState) {
	val limit = state.limit
	if (state.speed.isEmpty() && limit == null) {
		return
	}
	Row(
		Modifier.padding(start = 16.dp, bottom = 12.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(8.dp)
	) {
		if (limit != null) {
			LimitSign(limit, state.americanSigns)
		}
		if (state.speed.isNotEmpty()) {
			SpeedBox(state.speed, state.speedUnit, state.overLimit, state.night)
		}
	}
}

@Composable
private fun LimitSign(limit: String, american: Boolean) {
	if (american) {
		Surface(shape = RoundedCornerShape(8.dp), color = Color.White, border = BorderStroke(2.dp, Color.Black),
			shadowElevation = 4.dp) {
			Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
				Text(stringResource(R.string.mine_speed_limit_sign), color = Color.Black, fontSize = 8.sp,
					lineHeight = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
				Text(limit, color = Color.Black, fontSize = 22.sp, fontWeight = FontWeight.Bold)
			}
		}
	} else {
		Surface(Modifier.size(SIGN_DP.dp), shape = CircleShape, color = Color.White,
			border = BorderStroke(5.dp, colorResource(R.color.mine_limit_ring)), shadowElevation = 4.dp) {
			Box(contentAlignment = Alignment.Center) {
				Text(limit, color = Color.Black, fontSize = if (limit.length > 2) 17.sp else 21.sp,
					fontWeight = FontWeight.Bold)
			}
		}
	}
}

@Composable
private fun SpeedBox(speed: String, unit: String, over: Boolean, night: Boolean) {
	val colors = MaterialTheme.colorScheme
	Surface(Modifier.defaultMinSize(minWidth = SIGN_DP.dp, minHeight = SIGN_DP.dp), shape = RoundedCornerShape(12.dp),
		color = colors.surface, shadowElevation = 4.dp) {
		Column(
			Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
			horizontalAlignment = Alignment.CenterHorizontally,
			verticalArrangement = Arrangement.Center
		) {
			Text(speed, fontSize = 21.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
				color = if (over) colorResource(if (night) R.color.mine_over_limit_dark else R.color.mine_over_limit_light)
				else colors.onSurface)
			Text(unit, fontSize = 11.sp, lineHeight = 12.sp, color = colors.onSurfaceVariant)
		}
	}
}

private const val SIGN_DP = 54

@Composable
private fun PanelButton(iconId: Int, description: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = Modifier.size(48.dp), shape = CircleShape, color = colors.surfaceVariant) {
		Row(Modifier.padding(12.dp)) {
			Icon(painterResource(iconId), description, Modifier.size(24.dp), tint = colors.onSurface)
		}
	}
}
