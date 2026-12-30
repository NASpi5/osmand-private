package net.osmand.plus.mine.navigation

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import net.osmand.plus.R
import kotlin.math.roundToInt

// How often an answer that fills by itself is drawn anew: about one pixel at a time, and hardly ever where things are not to move
private const val STEP_MS = 60L
private const val CALM_STEP_MS = 1000L

private const val SIGN_DP = 46

/** What stands on the edge of the trip's sheet: how fast one goes, the way back to where one is, and what there is to decide. */
@Composable
internal fun OverTrip(panels: NavigationPanels) {
	val state = panels.state
	val sheet = panels.sheet
	val sides = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
	AnimatedVisibility(sheet.isShown, enter = fadeIn(), exit = fadeOut()) {
		Column(Modifier.standingOn { sheet.edge }.windowInsetsPadding(sides)) {
			SpeedBadge(state)
			AnimatedVisibility(state.isAway, enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) {
				FollowPill(panels::goBack)
			}
			Box(Modifier.onSizeChanged { panels.answerHeight = it.height }) {
				if (state.asking) StopOrEnd(panels) else OtherWay(panels.ahead)
			}
		}
	}
}

/** At the foot of what is there, which stands on a line so many pixels down the screen. */
private fun Modifier.standingOn(line: () -> Float) = layout { measurable, constraints ->
	val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
	layout(constraints.maxWidth, constraints.maxHeight) {
		placeable.place(0, line().coerceAtMost(constraints.maxHeight.toFloat()).roundToInt() - placeable.height)
	}
}

/** The map goes along with the phone again. */
@Composable
private fun FollowPill(onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = Modifier.padding(start = 16.dp, bottom = 16.dp), shape = CircleShape, color = colors.surfaceBright, shadowElevation = 6.dp) {
		Row(Modifier.height(48.dp).padding(start = 16.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_start), null, Modifier.size(22.dp), tint = colors.primary)
			Text(stringResource(R.string.mine_trip_follow), Modifier.padding(start = 8.dp), color = colors.primary, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
		}
	}
}

/** The cross was tapped with a stop still ahead. */
@Composable
private fun StopOrEnd(panels: NavigationPanels) {
	val colors = MaterialTheme.colorScheme
	Surface(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), shape = RoundedCornerShape(20.dp), color = colors.surfaceBright, shadowElevation = 6.dp) {
		Column {
			val stop = panels.state.stop.orEmpty()
			Answer(R.drawable.mine_ic_close, if (stop.isEmpty()) stringResource(R.string.mine_trip_leave_out_next) else stringResource(R.string.mine_trip_leave_out, stop),
				panels::leaveOutStop)
			Answer(R.drawable.mine_ic_close, stringResource(R.string.mine_trip_end), panels::stop)
		}
	}
}

@Composable
private fun Answer(iconId: Int, text: String, onClick: () -> Unit) =
	Surface(onClick = onClick, color = Color.Transparent) {
		Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
			Text(text, Modifier.padding(start = 20.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
		}
	}

/** Another way than the one that is followed, as long as it is offered; for a moment after it was taken the way back to the one before. */
@Composable
private fun OtherWay(ahead: TripTraffic) {
	val offer = ahead.offer
	val isTaken = ahead.before != null
	DisposableEffect(ahead) {
		ahead.seenBy++
		onDispose { ahead.seenBy-- }
	}
	// What it said last, while it goes
	var last by remember { mutableStateOf<TripTraffic.Offer?>(null) }
	var saysTaken by remember { mutableStateOf(false) }
	if (isTaken) {
		saysTaken = true
	} else if (offer != null) {
		saysTaken = false
		last = offer
	}
	AnimatedVisibility(offer != null || isTaken, enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) {
		val colors = MaterialTheme.colorScheme
		Surface(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), shape = RoundedCornerShape(20.dp), color = colors.surfaceBright, shadowElevation = 6.dp) {
			Column(Modifier.padding(16.dp)) {
				if (saysTaken) {
					Row(verticalAlignment = Alignment.CenterVertically) {
						Text(stringResource(R.string.mine_trip_taken), Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
						Choice(stringResource(R.string.mine_trip_back), false, ahead::goBack)
					}
				} else last?.let {
					Text(it.title, style = MaterialTheme.typography.titleLarge)
					Text(it.about, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
					Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						val gone = remember(it) { mutableFloatStateOf(0f) }
						LaunchedEffect(it) { fill(it.madeAt, TripTraffic.OFFER_MS) { share -> gone.floatValue = share } }
						Choice(stringResource(R.string.mine_trip_stay), false, ahead::refuse, Modifier.weight(1f)) { gone.floatValue }
						Choice(stringResource(R.string.mine_trip_take), true, ahead::take, Modifier.weight(1f))
					}
				}
			}
		}
	}
}

/** Tells how much of the time since [began] is over, in steps that are too small to be seen: with each frame of the screen it would keep the phone drawing all that time. */
private suspend fun fill(began: Long, millis: Long, tell: (Float) -> Unit) {
	val step = if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) CALM_STEP_MS else STEP_MS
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

/** The current speed and the road's limit in one badge at the lower left: dark as long as it is within that, and a sign of its own once it is not. */
@Composable
private fun SpeedBadge(state: NavigationState) {
	val limit = state.limit
	if (state.speed.isEmpty() && limit == null) {
		return
	}
	val fill = colorResource(when (state.speeding) {
		NavigationState.Speeding.NO -> if (state.night) R.color.mine_speed_dark else R.color.mine_speed_light
		NavigationState.Speeding.SOME -> R.color.mine_speed_some
		NavigationState.Speeding.MUCH -> R.color.mine_speed_much
	})
	val ink = colorResource(if (state.speeding == NavigationState.Speeding.SOME) R.color.mine_speed_on_some else R.color.mine_nav_on_banner)
	Surface(Modifier.padding(start = 16.dp, bottom = 12.dp), shape = RoundedCornerShape(16.dp), color = fill, contentColor = ink, shadowElevation = 4.dp) {
		Row(Modifier.height(56.dp).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
			if (state.speed.isNotEmpty()) {
				Column(Modifier.defaultMinSize(minWidth = 46.dp).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
					Text(state.speed, fontSize = 25.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
					Text(state.speedUnit, fontSize = 11.sp, lineHeight = 12.sp, maxLines = 1)
				}
			}
			if (limit != null) {
				LimitSign(limit, state.americanSigns)
			}
		}
	}
}

@Composable
private fun LimitSign(limit: String, american: Boolean) {
	if (american) {
		Surface(shape = RoundedCornerShape(10.dp), color = Color.White, border = BorderStroke(2.dp, Color.Black)) {
			Column(Modifier.height(SIGN_DP.dp).padding(horizontal = 7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
				Text(stringResource(R.string.mine_speed_limit_sign), color = Color.Black, fontSize = 7.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
				Text(limit, color = Color.Black, fontSize = 21.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
			}
		}
	} else {
		Surface(Modifier.size(SIGN_DP.dp), shape = CircleShape, color = Color.White, border = BorderStroke(5.dp, colorResource(R.color.mine_limit_ring))) {
			Box(contentAlignment = Alignment.Center) {
				Text(limit, color = Color.Black, fontSize = if (limit.length > 2) 16.sp else 20.sp, fontWeight = FontWeight.Bold)
			}
		}
	}
}
