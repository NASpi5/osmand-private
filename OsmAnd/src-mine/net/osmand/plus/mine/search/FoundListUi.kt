package net.osmand.plus.mine.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Popping
import net.osmand.plus.mine.map.RisingSheetUi
import net.osmand.plus.mine.map.SheetHandle
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.place.HolidayText
import net.osmand.plus.mine.place.Picture
import net.osmand.plus.mine.place.WheelchairAccess
import net.osmand.plus.mine.place.hoursText

@Composable
fun FoundListUi(list: FoundList) {
	val state = list.state
	RisingSheetUi(list.sheet, state.night, if (state.filters.isEmpty()) HEAD else HEAD + FILTERS, SEARCH_BAR, state.bar, head = {
		Column(Modifier.fillMaxWidth()) {
			Head(list)
			Filters(list)
		}
	}) { below -> Rows(list, below) }
	MineTheme(state.night) {
		Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(16.dp), contentAlignment = Alignment.BottomEnd) {
			Popping(list.isFull) { MapButton(list) }
		}
		FilterPage(list)
	}
}

/** Over a list that has the whole screen: back to the map. */
@Composable
private fun MapButton(list: FoundList) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = { list.sheet.moveTo(SheetHeight.LOW) }, shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary, shadowElevation = 4.dp) {
		Row(Modifier.height(48.dp).padding(start = 18.dp, end = 22.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_map), null, Modifier.size(20.dp))
			Text(stringResource(R.string.mine_list_map), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/** The handle, and how many places there are. With the filters below it that is all that is left of the sheet when it is low. */
@Composable
private fun Head(list: FoundList) {
	val sheet = list.sheet
	val count = list.state.places.size.let { if (it == 0) list.state.doubtful.size else it }
	val places = pluralStringResource(R.plurals.mine_saved_places, count, count)
	val title = list.state.tripTitle
	Column(Modifier.fillMaxWidth().height(HEAD)
		.clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.mine_found_list)) {
			sheet.moveTo(if (sheet.height == SheetHeight.LOW) SheetHeight.HALF else SheetHeight.LOW)
		}) {
		SheetHandle(Modifier.align(Alignment.CenterHorizontally))
		if (title == null) {
			Text(places, Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), style = MaterialTheme.typography.titleMedium)
		} else {
			// On a trip there is no search bar to tell what the places are, and to take them away
			Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
				Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
					Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 1,
						overflow = TextOverflow.Ellipsis)
					if (count > 0) {
						Text(places, Modifier.padding(start = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
							style = MaterialTheme.typography.bodyMedium, maxLines = 1)
					}
				}
				IconButton(onClick = { list.close() }, modifier = Modifier.size(40.dp)) {
					Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_clear),
						tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
	}
}

/** The way to all of the filters, "Open now", and what some of the places have. */
@Composable
private fun Filters(list: FoundList) {
	val state = list.state
	if (state.filters.isEmpty()) {
		return
	}
	val row = rememberLazyListState()
	LaunchedEffect(state.filters) { row.scrollToItem(0) }
	LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		if (state.all.isNotEmpty()) {
			item { AllFilters(list) }
		}
		items(state.filters, key = { "${it.group} ${it.name}" }) { filter -> Chip(filter.name, filter in state.chosen) { list.toggle(filter) } }
	}
}

/** How many of them are on stands beside the sign, for those that are out of sight in the row. */
@Composable
private fun AllFilters(list: FoundList) {
	val colors = MaterialTheme.colorScheme
	val count = list.state.chosen.count { it.group != FilterGroup.WAY }
	val name = if (count == 0) stringResource(R.string.mine_filters) else pluralStringResource(R.plurals.mine_filters_on, count, count)
	Surface(onClick = list::openFilters, modifier = Modifier.semantics { contentDescription = name }, shape = MaterialTheme.shapes.small,
		color = if (count == 0) colors.surface else colors.secondaryContainer,
		contentColor = if (count == 0) colors.onSurfaceVariant else colors.onSecondaryContainer,
		border = if (count == 0) BorderStroke(1.dp, colors.outlineVariant) else null) {
		Row(Modifier.height(FilterChipDefaults.Height).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_options), null, Modifier.size(18.dp))
			if (count > 0) {
				Text(count.toString(), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
			}
		}
	}
}

/** One of the filters, on or off. */
@Composable
internal fun Chip(name: String, isOn: Boolean, onClick: () -> Unit) = FilterChip(
	selected = isOn,
	onClick = onClick,
	label = { Text(name) },
	leadingIcon = if (isOn) {
		{ Icon(painterResource(R.drawable.mine_ic_check), null, Modifier.size(FilterChipDefaults.IconSize)) }
	} else null
)

@Composable
private fun Rows(list: FoundList, below: Dp) {
	val state = list.state
	val rows = rememberLazyListState()
	LaunchedEffect(state.version) { rows.scrollToItem(0) }
	// The button to the map lies over the end of the list
	LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(bottom = below + 72.dp)) {
		if (state.places.isEmpty() && state.doubtful.isEmpty()) {
			item { Nothing(list) }
		} else {
			state.holiday?.let { holiday ->
				item { HolidayText(holiday, Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)) }
			}
		}
		items(state.places) { FoundRow(it, list) }
		if (state.doubtful.isNotEmpty()) {
			item { DoubtfulHead(state.chosen) }
			items(state.doubtful) { FoundRow(it, list) }
		}
	}
}

@Composable
private fun Nothing(list: FoundList) {
	val state = list.state
	Column(Modifier.padding(top = 8.dp)) {
		Text(stringResource(if (state.isWaiting) R.string.mine_searching else R.string.mine_found_none), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
			color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		if (!state.isWaiting && state.chosen.isNotEmpty()) {
			TextButton(onClick = list::clearFilters, modifier = Modifier.padding(start = 4.dp)) { Text(stringResource(R.string.mine_filters_clear)) }
		}
	}
}

/** Over the places that may have what is chosen, or not. */
@Composable
private fun DoubtfulHead(chosen: Set<FoundFilter>) {
	val text = chosen.singleOrNull()?.let { stringResource(R.string.mine_found_unknown, it.name) } ?: stringResource(R.string.mine_found_unknown_all)
	Text(text, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 10.dp),
		color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun FoundRow(found: FoundPlace, list: FoundList) {
	val colors = MaterialTheme.colorScheme
	val type = MaterialTheme.typography
	LaunchedEffect(found) { list.readNext(found) }
	Column(Modifier.fillMaxWidth().clickable { list.open(found) }) {
		Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
			Column(Modifier.weight(1f)) {
				Text(found.name, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (found.ahead.isNotEmpty()) {
					Text(whereOnWay(found), Modifier.padding(top = 2.dp), style = type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				if (found.kind.isNotEmpty() || found.detail.isNotEmpty() || found.wheelchair != null) {
					About(found)
				}
				found.isOpen?.let { isOpen ->
					Text(hoursText(isOpen, found.next.orEmpty()), Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant,
						style = type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				found.mention?.let {
					Text(stringResource(R.string.mine_found_quote, it), Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant,
						style = type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
				}
			}
			if (list.photos.mayHave(found)) {
				Photo(found, list)
			}
			if (list.state.tripTitle != null) StopButton(found, list) else WayButton(found, list)
		}
		HorizontalDivider(Modifier.padding(start = 16.dp), color = colors.outlineVariant)
	}
}

/** "Coffee shop · 14 Villiers Street", and between the two how a wheelchair gets in. */
@Composable
private fun About(found: FoundPlace) {
	val color = MaterialTheme.colorScheme.onSurfaceVariant
	val style = MaterialTheme.typography.bodyMedium
	val access = found.wheelchair
	if (access == null) {
		Text(listOf(found.kind, found.detail).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 2.dp), color = color, style = style,
			maxLines = 1, overflow = TextOverflow.Ellipsis)
		return
	}
	Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
		if (found.kind.isNotEmpty()) {
			Text(found.kind + " ·", Modifier.widthIn(max = 180.dp), color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		WheelchairSign(access)
		if (found.detail.isNotEmpty()) {
			Text("· " + found.detail, Modifier.weight(1f, fill = false), color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

/** Blue where a wheelchair gets in, grey where it does not get everywhere, and grey with a line through it where it does not get in. */
@Composable
private fun WheelchairSign(access: WheelchairAccess) {
	val colors = MaterialTheme.colorScheme
	val tint = if (access == WheelchairAccess.FULL) colors.primary else colors.onSurfaceVariant
	Icon(painterResource(R.drawable.mine_ic_wheelchair), stringResource(access.textId), Modifier.size(16.dp).drawWithContent {
		drawContent()
		if (access == WheelchairAccess.NONE) {
			drawLine(tint, Offset(size.width * 0.08f, size.height * 0.08f), Offset(size.width * 0.92f, size.height * 0.92f), 1.5.dp.toPx(), StrokeCap.Round)
		}
	}, tint = tint)
}

/** How far ahead it is: after what a stop there costs, and before how far off the route it is until that is known. */
private fun whereOnWay(found: FoundPlace): AnnotatedString = buildAnnotatedString {
	val cost = found.cost
	if (cost != null) {
		withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(cost) }
		append(" · ")
	}
	append(found.ahead)
	if (cost == null) {
		append(" · ")
		append(found.off)
	}
}

@Composable
private fun Photo(found: FoundPlace, list: FoundList) {
	val modifier = Modifier.padding(start = 12.dp).size(60.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
	val address = list.photos.addressOf(found)
	if (address == null) {
		Box(modifier)
	} else {
		Picture(list.wikipedia, address, stringResource(R.string.mine_found_photo, found.name), modifier, ContentScale.Crop)
	}
}

/** The way to a place, and how far that is. */
@Composable
private fun WayButton(found: FoundPlace, list: FoundList) {
	val colors = MaterialTheme.colorScheme
	// As high as three lines, which most of the rows have
	Column(Modifier.padding(start = 12.dp).heightIn(min = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		Surface(onClick = { list.openDirections(found) }, modifier = Modifier.size(40.dp), shape = CircleShape,
			color = colors.secondaryContainer) {
			Box(contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.mine_ic_directions),
					stringResource(R.string.mine_directions_to, found.name), Modifier.size(20.dp), tint = colors.primary)
			}
		}
		if (found.distance.isNotEmpty()) {
			Text(found.distance, Modifier.padding(top = 4.dp), color = colors.onSurfaceVariant,
				style = MaterialTheme.typography.labelMedium, maxLines = 1)
		}
	}
}

/** On a trip a place is no longer where to go, but a stop on the way there. */
@Composable
private fun StopButton(found: FoundPlace, list: FoundList) {
	val colors = MaterialTheme.colorScheme
	val description = stringResource(R.string.mine_add_stop_at, found.name)
	Surface(onClick = { list.addStop(found) }, modifier = Modifier.padding(start = 12.dp).semantics { contentDescription = description },
		shape = CircleShape, color = colors.secondaryContainer) {
		Row(Modifier.height(40.dp).padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_plus), null, Modifier.size(18.dp), tint = colors.primary)
			Text(stringResource(R.string.mine_add_stop), Modifier.padding(start = 6.dp), color = colors.primary,
				style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/** What shows of the sheet when it is low, with the row of filters if there is one. */
private val HEAD = 56.dp
private val FILTERS = 52.dp
/** The search bar with the space around it. */
private val SEARCH_BAR = 72.dp
