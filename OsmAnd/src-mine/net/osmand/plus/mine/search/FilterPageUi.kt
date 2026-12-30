package net.osmand.plus.mine.search

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.osmand.plus.R
import net.osmand.plus.mine.directions.clockHour
import net.osmand.plus.mine.map.ModalSheetHandle
import java.util.Calendar
import java.util.Date

/**
 * All that the places of the list can be narrowed down to, each kind of it under its heading. What is tapped here counts once the button at the foot is, which
 * tells how many places that leaves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterPage(list: FoundList) {
	val draft = list.state.draft ?: return
	val colors = MaterialTheme.colorScheme
	val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
	val scope = rememberCoroutineScope()
	ModalBottomSheet(
		onDismissRequest = list::closeFilters,
		sheetState = sheetState,
		containerColor = colors.surface,
		contentColor = colors.onSurface,
		dragHandle = { ModalSheetHandle() }
	) {
		Column(Modifier.fillMaxWidth()) {
			Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
				Hours(list, draft)
				Cuisines(list, draft)
				Chips(list, draft, FilterGroup.DIET, R.string.mine_filter_diet)
				Chips(list, draft, FilterGroup.SERVICE, R.string.mine_filter_service)
				Chips(list, draft, FilterGroup.ACCESS, R.string.mine_filter_access)
				Chips(list, draft, FilterGroup.PAYMENT, R.string.mine_filter_payment)
			}
			HorizontalDivider(color = colors.outlineVariant)
			Foot(list, draft) {
				list.applyDraft()
				scope.launch { sheetState.hide() }.invokeOnCompletion { list.closeFilters() }
			}
		}
	}
}

@Composable
private fun Foot(list: FoundList, draft: Set<FoundFilter>, onShow: () -> Unit) {
	// The number of before stays until the new one is there
	val count by produceState<Pair<Int, Int>?>(null, draft) { value = withContext(Dispatchers.Default) { list.countOf(draft) } }
	val (sure, doubtful) = count ?: (list.state.places.size to list.state.doubtful.size)
	Row(Modifier.fillMaxWidth().padding(start = SIDE - 12.dp, end = SIDE, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
		TextButton(onClick = list::clearDraft, enabled = draft.any { it.group != FilterGroup.WAY }) { Text(stringResource(R.string.mine_clear)) }
		Spacer(Modifier.weight(1f))
		Button(onClick = onShow, enabled = sure + doubtful > 0) {
			Text(when {
				sure > 0 -> pluralStringResource(R.plurals.mine_filter_show, sure, sure)
				doubtful > 0 -> stringResource(R.string.mine_filter_show_doubtful, doubtful)
				else -> stringResource(R.string.mine_filter_none)
			})
		}
	}
}

/** One of them at a time, or a moment of one's own: a day of the week to come and a full hour. */
@Composable
private fun Hours(list: FoundList, draft: Set<FoundFilter>) {
	val offered = list.state.all.filter { it.group == FilterGroup.HOURS && it.at == null }
	if (offered.isEmpty()) {
		return
	}
	val chosen = draft.firstOrNull { it.group == FilterGroup.HOURS }
	val at = chosen?.at
	Section(R.string.mine_place_hours) {
		Chip(stringResource(R.string.mine_filter_any_time), chosen == null) { list.draftHours(null) }
		offered.forEach { Chip(it.name, it == chosen) { list.draftHours(it) } }
		Chip(if (at == null) stringResource(R.string.mine_filter_choose_time) else chosen?.name.orEmpty(), at != null) {
			list.draftHours(list.openAt(at ?: nextHour().timeInMillis))
		}
	}
	if (at != null) {
		Moment(at) { list.draftHours(list.openAt(it)) }
	}
}

@Composable
private fun Moment(at: Long, onChoose: (Long) -> Unit) {
	val context = LocalContext.current
	val chosen = Calendar.getInstance().apply { timeInMillis = at }
	val first = remember { nextHour() }
	val day = daysBetween(first, chosen)
	val hour = chosen.get(Calendar.HOUR_OF_DAY)
	// Of the first day only what is left of it
	val hours = (if (day == 0) first.get(Calendar.HOUR_OF_DAY) else 0)..23
	fun moment(day: Int, hour: Int): Long = (first.clone() as Calendar).apply {
		add(Calendar.DAY_OF_YEAR, day)
		set(Calendar.HOUR_OF_DAY, hour)
	}.timeInMillis.coerceAtLeast(first.timeInMillis)

	LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		items((0 until DAYS).toList()) { Chip(dayName(moment(it, NOON)), it == day) { onChoose(moment(it, hour)) } }
	}
	val row = rememberLazyListState((hour - hours.first - 1).coerceAtLeast(0))
	LazyRow(state = row, contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		items(hours.toList()) { Chip(clockHour(context, Date(moment(day, it))), it == hour) { onChoose(moment(day, it)) } }
	}
}

@Composable
private fun dayName(at: Long): String = when {
	DateUtils.isToday(at) -> stringResource(R.string.today)
	DateUtils.isToday(at - DateUtils.DAY_IN_MILLIS) -> stringResource(R.string.tomorrow)
	else -> DateUtils.formatDateTime(LocalContext.current, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
}

private fun nextHour(): Calendar = Calendar.getInstance().apply {
	add(Calendar.HOUR_OF_DAY, 1)
	set(Calendar.MINUTE, 0)
	set(Calendar.SECOND, 0)
	set(Calendar.MILLISECOND, 0)
}

private fun daysBetween(first: Calendar, other: Calendar): Int {
	val day = first.clone() as Calendar
	var days = 0
	while (days < DAYS - 1 && (day.get(Calendar.DAY_OF_YEAR) != other.get(Calendar.DAY_OF_YEAR) || day.get(Calendar.YEAR) != other.get(Calendar.YEAR))) {
		day.add(Calendar.DAY_OF_YEAR, 1)
		days++
	}
	return days
}

/** Any one of those that are chosen will do. The most common ones first, and the rest once they are asked for. */
@Composable
private fun Cuisines(list: FoundList, draft: Set<FoundFilter>) {
	val all = list.state.all.filter { it.group == FilterGroup.CUISINE }
	if (all.isEmpty()) {
		return
	}
	var isUnfolded by remember { mutableStateOf(false) }
	val isShort = all.size <= FEW_CUISINES + 1
	val shown = if (isUnfolded || isShort) all else all.take(FEW_CUISINES) + all.drop(FEW_CUISINES).filter { it in draft }
	Section(R.string.mine_filter_cuisine) {
		Chip(stringResource(R.string.mine_filter_any_cuisine), all.none { it in draft }) { list.draftAnyCuisine() }
		shown.forEach { Chip(it.name, it in draft) { list.draft(it) } }
		if (!isUnfolded && !isShort) {
			Chip(stringResource(R.string.mine_more), false) { isUnfolded = true }
		}
	}
}

@Composable
private fun Chips(list: FoundList, draft: Set<FoundFilter>, group: FilterGroup, @StringRes title: Int) {
	val filters = list.state.all.filter { it.group == group }
	if (filters.isNotEmpty()) {
		Section(title) { filters.forEach { Chip(it.name, it in draft) { list.draft(it) } } }
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(@StringRes title: Int, chips: @Composable () -> Unit) {
	Text(stringResource(title), Modifier.padding(start = SIDE, end = SIDE, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
	FlowRow(Modifier.padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp)) { chips() }
}

private val SIDE = 20.dp
private const val DAYS = 7
private const val NOON = 12
private const val FEW_CUISINES = 11
