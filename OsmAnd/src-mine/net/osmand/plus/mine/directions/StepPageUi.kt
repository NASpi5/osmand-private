package net.osmand.plus.mine.directions

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.osmand.plus.R
import net.osmand.plus.mine.map.LocationButton
import net.osmand.plus.mine.map.MapLocation
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Popping
import net.osmand.plus.mine.map.RisingSheet
import net.osmand.plus.mine.map.SHEET_CORNER
import kotlin.math.roundToInt

/** The step at the top, the buttons to the next one and the one before at the lower right, the heights at the foot. A finger on what is between them is on the map. */
@Composable
internal fun StepPageUi(page: StepPage) {
	val state = page.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
	MineTheme(state.isNight) {
		val colors = MaterialTheme.colorScheme
		Box(Modifier.fillMaxSize()) {
			if (state.isOpen && state.along != null) {
				Here(state)
			}
			AnimatedVisibility(state.isOpen, Modifier.align(Alignment.TopCenter), enter = slideInVertically { -it }, exit = slideOutVertically { -it } + fadeOut()) {
				Surface(Modifier.fillMaxWidth().onSizeChanged { state.head = it.height }, color = colors.surface, contentColor = colors.onSurface, shadowElevation = 4.dp) {
					Column(Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
						Bar(page)
						HorizontalDivider(color = colors.outlineVariant)
						Strip(page)
					}
				}
			}
			Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
				Box(Modifier.align(Alignment.End).windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal))) {
					Popping(state.isOpen) {
						Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.End) {
							// This map shows the way: it goes to the phone and does not stay with it
							val location = page.map.location
							LocationButton(if (location == MapLocation.UNKNOWN || location == MapLocation.PAST) location else MapLocation.AWAY, page.onLocation)
							Spacer(Modifier.height(12.dp))
							StepButtons(page)
						}
					}
				}
				AnimatedVisibility(state.isOpen, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
					Box(Modifier.fillMaxWidth().onSizeChanged { state.foot = it.height }, contentAlignment = Alignment.BottomCenter) {
						val climb = state.climb
						if (climb != null && !isOnItsSide()) {
							Heights(page, climb)
						} else {
							Spacer(Modifier.windowInsetsBottomHeight(insets))
						}
					}
				}
			}
		}
	}
}

@Composable
private fun isOnItsSide(): Boolean = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

@Composable
private fun Bar(page: StepPage) {
	val state = page.state
	Box(Modifier.fillMaxWidth().height(48.dp)) {
		IconButton(onClick = page::close, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
			Icon(painterResource(R.drawable.mine_ic_back), stringResource(R.string.mine_back))
		}
		Text(stringResource(R.string.mine_step_of, state.index + 1, state.steps.size), Modifier.align(Alignment.Center), fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1)
		IconButton(onClick = page::share, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
			Icon(painterResource(R.drawable.mine_ic_share), stringResource(R.string.mine_trip_share_way))
		}
	}
}

/** The step in words, which a finger swipes on to the next one. */
@Composable
private fun Strip(page: StepPage) {
	val state = page.state
	val steps = state.steps
	val pages = rememberPagerState(state.index) { state.steps.size }
	LaunchedEffect(pages) {
		pages.interactionSource.interactions.collect { if (it is DragInteraction.Start) state.isSwiped = true }
	}
	LaunchedEffect(pages) {
		// The map sets off once most of the next one is there, and not only when that is at rest
		snapshotFlow { pages.currentPage to pages.isScrollInProgress }.collect { (index, isMoving) ->
			if (state.isSwiped) {
				page.swipedTo(index)
				state.isSwiped = isMoving
			} else if (!isMoving && (index != state.index || pages.currentPageOffsetFraction != 0f)) {
				// A finger was on the words while a button was tapped, and they have come to rest where that has left them. On its own: the next slide may end it
				launch { pages.scrollToPage(state.index) }
			}
		}
	}
	LaunchedEffect(state.index) {
		// Two taps in one go lead back to the page that is still half there
		if (!state.isSwiped && (pages.currentPage != state.index || pages.currentPageOffsetFraction != 0f)) {
			if (state.along == null) pages.animateScrollToPage(state.index) else pages.scrollToPage(state.index)
		}
	}
	val isAside = isOnItsSide()
	val height = (if (isAside) 64.dp else 96.dp) * maxOf(1f, LocalDensity.current.fontScale)
	HorizontalPager(pages, Modifier.fillMaxWidth().height(height)) { index -> steps.getOrNull(index)?.let { StepWords(it, isAside, page::look) } }
}

/** A tap brings the map back that a finger has moved away. */
@Composable
private fun StepWords(step: RouteStep, isAside: Boolean, onClick: () -> Unit) {
	Row(Modifier.fillMaxSize().clickable(onClick = onClick).padding(start = 28.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
		StepSign(step)
		Column(Modifier.padding(start = 12.dp)) {
			Text(step.text, fontSize = 16.sp, lineHeight = 21.sp, maxLines = if (isAside) 2 else 3, overflow = TextOverflow.Ellipsis)
			if (step.distance.isNotEmpty() && !isAside) {
				Text(step.distance, style = MaterialTheme.typography.bodyMedium, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
	}
}

@Composable
private fun StepButtons(page: StepPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceBright, shadowElevation = 3.dp) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			StepButton(R.drawable.mine_ic_left, stringResource(R.string.mine_step_before), state.index > 0) { page.turnTo(state.index - 1) }
			VerticalDivider(Modifier.height(24.dp), color = colors.outlineVariant)
			StepButton(R.drawable.mine_ic_right, stringResource(R.string.mine_step_next), state.index < state.steps.lastIndex) { page.turnTo(state.index + 1) }
		}
	}
}

/** Grey where there is no step to go to. */
@Composable
private fun StepButton(@DrawableRes icon: Int, name: String, isPossible: Boolean, onClick: () -> Unit) {
	val colour = MaterialTheme.colorScheme.onSurface
	IconButton(onClick = onClick, modifier = Modifier.size(48.dp), enabled = isPossible) {
		Icon(painterResource(icon), name, tint = if (isPossible) colour else colour.copy(alpha = 0.38f))
	}
}

/** The heights of the way with a mark where one looks. A finger takes that along them. */
@Composable
private fun Heights(page: StepPage, climb: RouteClimb) {
	val colors = MaterialTheme.colorScheme
	Surface(Modifier.widthIn(max = RisingSheet.WIDEST_DP.dp).fillMaxWidth(), shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER), color = colors.surface,
		shadowElevation = 8.dp) {
		val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		Column(Modifier.windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(horizontal = 20.dp, vertical = 14.dp)) {
			Text(stringResource(climb.about) + " · " + stringResource(R.string.mine_way_climb, climb.up, climb.down), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
				overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			// Near the edge of the screen a finger would else be on its way back
			ClimbChart(climb, Modifier.padding(top = 6.dp).systemGestureExclusion().pointerInput(page) {
				awaitEachGesture {
					val down = awaitFirstDown()
					page.goAlong(down.position.x / size.width)
					drag(down.id) {
						page.goAlong(it.position.x / size.width)
						it.consume()
					}
				}
			}) { page.part }
		}
	}
}

/** Where on the way a finger on the heights is. */
@Composable
private fun Here(state: StepPageState) {
	val colors = MaterialTheme.colorScheme
	Canvas(Modifier.offset { state.middle - IntOffset((SPOT / 2).toPx().roundToInt(), (SPOT / 2).toPx().roundToInt()) }.size(SPOT)) {
		drawCircle(colors.surfaceBright, 9.dp.toPx())
		drawCircle(colors.primary, 6.dp.toPx())
	}
}

private val SPOT = 20.dp
