package net.osmand.plus.mine.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import net.osmand.plus.mine.map.RisingSheetUi
import net.osmand.plus.mine.map.SheetHandle
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.place.Picture
import net.osmand.plus.mine.place.hoursText

@Composable
fun FoundListUi(list: FoundList) = RisingSheetUi(list.sheet, list.state.night, HEAD, SEARCH_BAR, list.state.bar, head = {
	Column(Modifier.fillMaxWidth()) {
		Head(list)
		Filters(list)
	}
}) { below -> Rows(list, below) }

/** The handle, and how many places there are: all that is left of the sheet when it is low. */
@Composable
private fun Head(list: FoundList) {
	val sheet = list.sheet
	val count = list.state.places.size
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
					Icon(painterResource(R.drawable.ic_action_close), stringResource(R.string.mine_clear),
						tint = MaterialTheme.colorScheme.onSurfaceVariant)
				}
			}
		}
	}
}

/** "Open now", and what some of the places have. */
@Composable
private fun Filters(list: FoundList) {
	val state = list.state
	if (state.filters.isEmpty()) {
		return
	}
	val row = rememberLazyListState()
	LaunchedEffect(state.filters) { row.scrollToItem(0) }
	LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		items(state.filters, key = { it }) { filter ->
			val isOn = filter in state.chosen
			FilterChip(
				selected = isOn,
				onClick = { list.toggle(filter) },
				label = { Text(filter) },
				leadingIcon = if (isOn) {
					{ Icon(painterResource(R.drawable.ic_action_done), null, Modifier.size(18.dp)) }
				} else null
			)
		}
	}
}

@Composable
private fun Rows(list: FoundList, below: Dp) {
	val state = list.state
	val rows = rememberLazyListState()
	LaunchedEffect(state.version) { rows.scrollToItem(0) }
	LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(bottom = below + 16.dp)) {
		if (state.places.isEmpty()) {
			item {
				Text(stringResource(if (state.isWaiting) R.string.mine_searching else R.string.mine_found_none), Modifier.padding(16.dp),
					color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
			}
		}
		items(state.places) { FoundRow(it, list) }
	}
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
				if (found.detail.isNotEmpty()) {
					Text(found.detail, Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant, style = type.bodyMedium,
						maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				found.isOpen?.let { isOpen ->
					Text(hoursText(isOpen, found.next.orEmpty()), Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant,
						style = type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
				Icon(painterResource(R.drawable.ic_action_gdirections_dark),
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
			Icon(painterResource(R.drawable.ic_action_plus), null, Modifier.size(18.dp), tint = colors.primary)
			Text(stringResource(R.string.mine_add_stop), Modifier.padding(start = 6.dp), color = colors.primary,
				style = MaterialTheme.typography.labelLarge, maxLines = 1)
		}
	}
}

/** What shows of the sheet when it is low. */
private val HEAD = 56.dp
/** The search bar with the space around it. */
private val SEARCH_BAR = 72.dp
