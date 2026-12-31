package net.osmand.plus.mine.map

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import kotlin.math.roundToInt

/**
 * A [RisingSheet] as it is drawn. The [head] moves it, and so does the list in [rows] at its beginning: that is told how much of the
 * foot of the screen is not for it.
 *
 * [low]: how much of the head is left when the sheet is low. [above]: what lies over the sheet at the top of the screen, below the phone's own
 * bar, and has the sheet behind it once that is all the way up. [covered]: at least so many pixels at the top are not for the sheet.
 * [foot]: what stands at the foot of the screen as long as the sheet is at least half up.
 */
@Composable
fun RisingSheetUi(sheet: RisingSheet, night: Boolean, low: Dp, above: Dp = 0.dp, covered: Int = 0, foot: (@Composable () -> Unit)? = null, head: @Composable () -> Unit,
	rows: @Composable (below: Dp) -> Unit) {
	val density = LocalDensity.current
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
	val below = insets.getBottom(density)
	val lowest = below + with(density) { low.roundToPx() }
	val highest = maxOf(insets.getTop(density) + with(density) { above.roundToPx() }, covered)
	var room by remember { mutableIntStateOf(0) }
	val scope = rememberCoroutineScope()
	SideEffect {
		sheet.scope = scope
		sheet.density = density.density
	}
	LaunchedEffect(room, lowest, highest) {
		if (room > 0) {
			sheet.measure(room.toFloat(), lowest.toFloat(), highest.toFloat())
		}
	}
	MineTheme(night) {
		val colors = MaterialTheme.colorScheme
		Box(Modifier.fillMaxSize().onSizeChanged { room = it.height }) {
			if (room > 0) {
				if (above > 0.dp) {
					// All the way up, the sheet goes on behind the search bar to the top of the screen
					Box(Modifier.fillMaxWidth().height(with(density) { highest.toDp() } + SHEET_CORNER)
						.graphicsLayer { alpha = sheet.fullness.let { it * it } }
						.background(colors.surface)
						.then(if (sheet.isShown && sheet.height == SheetHeight.FULL) Modifier.pointerInput(Unit) { } else Modifier))
				}
				Surface(
					modifier = Modifier.align(Alignment.TopCenter)
						.offset { IntOffset(0, minOf(sheet.top, room.toFloat()).roundToInt()) }
						.widthIn(max = WIDEST).fillMaxWidth()
						.height(with(density) { (room - highest).toDp() }),
					shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER),
					color = colors.surface,
					shadowElevation = 8.dp
				) {
					Column(Modifier.nestedScroll(sheet.scrolling)) {
						Box(Modifier.fillMaxWidth().draggable(rememberDraggableState { sheet.drag(it) }, Orientation.Vertical,
							onDragStopped = { sheet.release(it) })) { head() }
						rows(with(density) { below.toDp() })
					}
				}
				foot?.let {
					Surface(Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, sheet.sunk.roundToInt()) }.widthIn(max = WIDEST).fillMaxWidth(),
						color = colors.surface, shadowElevation = 8.dp) {
						Box(Modifier.padding(bottom = with(density) { below.toDp() })) { it() }
					}
				}
			}
		}
	}
}

/** Closes a sheet, or does something else with all of it: 32 dp across, with 8 more for the finger on each side. [isOn]: something is chosen behind it. */
@Composable
fun SheetButton(@DrawableRes icon: Int, name: String, onClick: () -> Unit, isOn: Boolean = false, isPossible: Boolean = true) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = onClick, modifier = Modifier.alpha(if (isPossible) 1f else 0.4f).semantics { contentDescription = name }, enabled = isPossible, shape = CircleShape,
		color = if (isOn) colors.secondaryContainer else colors.surfaceVariant) {
		Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
			Icon(painterResource(icon), null, Modifier.size(18.dp), tint = if (isOn) colors.onSecondaryContainer else colors.onSurfaceVariant)
		}
	}
}

/** Over a list that has the whole screen: back to the map. */
@Composable
fun MapPill(sheet: RisingSheet) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = { sheet.moveTo(SheetHeight.LOW) }, shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary, shadowElevation = 4.dp) {
		Row(Modifier.height(48.dp).padding(start = 18.dp, end = 22.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_map), null, Modifier.size(20.dp))
			Text(stringResource(R.string.mine_list_map), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/** A finger can take the sheet by it. */
@Composable
fun SheetHandle(modifier: Modifier = Modifier) =
	Box(modifier.padding(top = 10.dp).size(40.dp, 4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))

/** The same for the sheets of Material, which have the space below it as well. */
@Composable
fun ModalSheetHandle() = SheetHandle(Modifier.padding(bottom = 10.dp))

/** All sheets are rounded like that: those of Material by themselves. */
val SHEET_CORNER = 28.dp
private val WIDEST = RisingSheet.WIDEST_DP.dp
