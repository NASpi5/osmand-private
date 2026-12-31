package net.osmand.plus.mine.map

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Numbers that go past under a finger and stay with one of them between the two lines. [isRound]: after the last one comes the first again. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Wheel(name: String, labels: List<String>, chosen: Int, isRound: Boolean = true, onChoose: (Int) -> Unit) {
	val colors = MaterialTheme.colorScheme
	val size = labels.size
	val list = rememberLazyListState(if (isRound) size * (ROUNDS / 2) + chosen else chosen)
	val view = LocalView.current
	val scope = rememberCoroutineScope()
	val high = with(LocalDensity.current) { WHEEL_ROW.roundToPx() }
	// The list begins under the first of its three rows, so its first number is the one in the middle
	val middle by remember { derivedStateOf { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > high / 2) 1 else 0 } }
	val choose by rememberUpdatedState(onChoose)
	LaunchedEffect(list) {
		snapshotFlow { middle }.drop(1).collect {
			view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
			choose(it % size)
		}
	}
	fun turnTo(number: Int): Boolean {
		scope.launch { list.scrollToItem(middle + number.coerceIn(0, size - 1) - middle % size) }
		return true
	}
	Box(Modifier.size(64.dp, WHEEL_ROW * 3).clearAndSetSemantics {
		contentDescription = name
		text = AnnotatedString(labels[chosen])
		stateDescription = labels[chosen]
		progressBarRangeInfo = ProgressBarRangeInfo(chosen.toFloat(), 0f..(size - 1).toFloat(), size - 2)
		setProgress { turnTo(it.roundToInt()) }
	}) {
		LazyColumn(Modifier.fillMaxWidth().height(WHEEL_ROW * 3), list, contentPadding = PaddingValues(vertical = WHEEL_ROW), flingBehavior = rememberSnapFlingBehavior(list)) {
			items(if (isRound) size * ROUNDS else size) { index ->
				Box(Modifier.fillMaxWidth().height(WHEEL_ROW).clickable(interactionSource = null, indication = null) { scope.launch { list.animateScrollToItem(index) } }.graphicsLayer {
					val away = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset ?: high
					alpha = 1f - PALER * min(1f, abs(away) / high.toFloat())
				}, contentAlignment = Alignment.Center) {
					Text(labels[index % size], fontSize = 22.sp, maxLines = 1)
				}
			}
		}
		HorizontalDivider(Modifier.offset(y = WHEEL_ROW), color = colors.primary)
		HorizontalDivider(Modifier.offset(y = WHEEL_ROW * 2), color = colors.primary)
	}
}

/** One number of a wheel, which shows three. */
val WHEEL_ROW = 50.dp
/** So often a round wheel has its numbers: nobody gets to its end. */
private const val ROUNDS = 200
/** How much paler than the one in the middle the numbers beside it are. */
private const val PALER = 0.62f
