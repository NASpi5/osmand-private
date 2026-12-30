package net.osmand.plus.mine.directions

import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import java.text.DateFormatSymbols
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun TimeWindowUi(window: TimeWindow) {
	if (!window.isOpen) {
		return
	}
	MineTheme(window.night) {
		Dialog(onDismissRequest = window::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
			val colors = MaterialTheme.colorScheme
			Surface(Modifier.width(336.dp), shape = RoundedCornerShape(20.dp), color = colors.surface, contentColor = colors.onSurface) {
				Column {
					Pages(window)
					HorizontalDivider(color = colors.outlineVariant)
					// On a screen on its side there is no room for all of it
					Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
						if (window.page == TimeWindow.Page.LAST) {
							Box(Modifier.heightIn(min = ROW * 3).padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
								Text(stringResource(R.string.mine_when_last_about), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
							}
						} else {
							Clock(window)
						}
						Day(window)
						TextButton(onClick = window::reset) { Text(stringResource(R.string.mine_transit_now)) }
					}
					Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						TextButton(onClick = window::close, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.shared_string_cancel), maxLines = 1) }
						Button(onClick = window::set, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.shared_string_set), maxLines = 1) }
					}
				}
			}
		}
	}
}

@Composable
private fun Pages(window: TimeWindow) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().height(52.dp)) {
		for (page in window.pages) {
			val isChosen = page == window.page
			Box(Modifier.weight(1f).height(52.dp).selectable(selected = isChosen, role = Role.Tab) { window.page = page }, contentAlignment = Alignment.Center) {
				Text(stringResource(page.title), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
					color = if (isChosen) colors.primary else colors.onSurfaceVariant)
				if (isChosen) {
					Box(Modifier.align(Alignment.BottomCenter).size(64.dp, 3.dp).background(colors.primary, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
				}
			}
		}
	}
}

/** A wheel for the hours and one for the minutes, and one for the halves of the day where the phone has no clock of twenty-four hours. */
@Composable
private fun Clock(window: TimeWindow) {
	val context = LocalContext.current
	val isWhole = remember { DateFormat.is24HourFormat(context) }
	val hours = remember { if (isWhole) List(24) { twoDigits(it) } else List(12) { (if (it == 0) 12 else it).toString() } }
	val minutes = remember { List(60, ::twoDigits) }
	Row(verticalAlignment = Alignment.CenterVertically) {
		Wheel(stringResource(R.string.mine_when_hour), hours, window.hour % hours.size) { window.hour = if (isWhole) it else it + window.hour / 12 * 12 }
		Text(":", Modifier.width(16.dp), fontSize = 22.sp, textAlign = TextAlign.Center)
		Wheel(stringResource(R.string.mine_when_minute), minutes, window.minute) { window.minute = it }
		if (!isWhole) {
			val halves = remember { DateFormatSymbols.getInstance().amPmStrings.toList() }
			Box(Modifier.width(16.dp))
			Wheel(stringResource(R.string.mine_when_half), halves, window.hour / 12, isRound = false) { window.hour = window.hour % 12 + it * 12 }
		}
	}
}

private fun twoDigits(number: Int): String = number.toString().padStart(2, '0')

/** Numbers that go past under a finger and stay with one of them between the two lines. [isRound]: after the last one comes the first again. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Wheel(name: String, labels: List<String>, chosen: Int, isRound: Boolean = true, onChoose: (Int) -> Unit) {
	val colors = MaterialTheme.colorScheme
	val size = labels.size
	val list = rememberLazyListState(if (isRound) size * (ROUNDS / 2) + chosen else chosen)
	val view = LocalView.current
	val scope = rememberCoroutineScope()
	val high = with(LocalDensity.current) { ROW.roundToPx() }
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
	Box(Modifier.size(64.dp, ROW * 3).clearAndSetSemantics {
		contentDescription = name
		text = AnnotatedString(labels[chosen])
		stateDescription = labels[chosen]
		progressBarRangeInfo = ProgressBarRangeInfo(chosen.toFloat(), 0f..(size - 1).toFloat(), size - 2)
		setProgress { turnTo(it.roundToInt()) }
	}) {
		LazyColumn(Modifier.fillMaxWidth().height(ROW * 3), list, contentPadding = PaddingValues(vertical = ROW), flingBehavior = rememberSnapFlingBehavior(list)) {
			items(if (isRound) size * ROUNDS else size) { index ->
				Box(Modifier.fillMaxWidth().height(ROW).clickable(interactionSource = null, indication = null) { scope.launch { list.animateScrollToItem(index) } }.graphicsLayer {
					val away = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset ?: high
					alpha = 1f - PALER * min(1f, abs(away) / high.toFloat())
				}, contentAlignment = Alignment.Center) {
					Text(labels[index % size], fontSize = 22.sp, maxLines = 1)
				}
			}
		}
		HorizontalDivider(Modifier.offset(y = ROW), color = colors.primary)
		HorizontalDivider(Modifier.offset(y = ROW * 2), color = colors.primary)
	}
}

/** The day, with the one before and the one after it beside it; a tap on it leads to all of them. */
@Composable
private fun Day(window: TimeWindow) {
	val colors = MaterialTheme.colorScheme
	val day = window.day
	val name = when {
		day == 0 -> stringResource(if (window.page == TimeWindow.Page.LAST) R.string.mine_when_tonight else R.string.today)
		day == 1 && !window.isLate -> stringResource(R.string.tomorrow)
		else -> DateUtils.formatDateTime(LocalContext.current, window.date.time, DAY_FORMAT)
	}
	Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
		IconButton(onClick = { window.turnDay(-1) }, enabled = window.hasBefore) {
			Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.mine_when_day_before), Modifier.size(24.dp),
				tint = if (window.hasBefore) colors.onSurfaceVariant else colors.outlineVariant)
		}
		Box(Modifier.weight(1f).height(48.dp).clickable(onClick = window::askDay), contentAlignment = Alignment.Center) {
			Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		IconButton(onClick = { window.turnDay(1) }, enabled = window.hasAfter) {
			Icon(painterResource(R.drawable.ic_arrow_forward), stringResource(R.string.mine_when_day_after), Modifier.size(24.dp),
				tint = if (window.hasAfter) colors.onSurfaceVariant else colors.outlineVariant)
		}
	}
}

/** One number of a wheel. */
private val ROW = 50.dp
/** So often a round wheel has its numbers: nobody gets to its end. */
private const val ROUNDS = 200
/** How much paler than the one in the middle the numbers beside it are. */
private const val PALER = 0.62f
private const val DAY_FORMAT = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
