package net.osmand.plus.mine.saved

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MapPill
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Popping
import net.osmand.plus.mine.map.RisingSheetUi
import net.osmand.plus.mine.map.SheetButton
import net.osmand.plus.mine.map.SheetHandle
import net.osmand.plus.mine.map.SheetHeight
import net.osmand.plus.mine.place.Picture
import net.osmand.plus.mine.place.hoursText
import net.osmand.plus.mine.search.FoundPlace

@Composable
fun ListSheetUi(sheet: ListSheet) {
	val state = sheet.state
	val list = state.list ?: return
	// With large letters its name and what it has need more
	var head by remember { mutableIntStateOf(0) }
	val low = if (head == 0) HEAD else with(LocalDensity.current) { head.toDp() }
	RisingSheetUi(sheet.sheet, state.night, low, SEARCH_BAR, head = {
		Column(Modifier.fillMaxWidth()) {
			Head(list, sheet, Modifier.onSizeChanged { head = it.height })
			if (state.places.size > 1) {
				Orders(sheet)
			}
		}
	}) { below -> Rows(list, sheet, below) }
	MineTheme(state.night) {
		Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
			Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
				Popping(sheet.isFull && sheet.edits.removed == null) { MapPill(sheet.sheet) }
			}
			// The name of the list is at the foot when it is low
			Removed(sheet.edits, state.night, Modifier.align(Alignment.BottomCenter).padding(bottom = if (sheet.sheet.height == SheetHeight.LOW) low else 0.dp))
		}
		SavedDialogs(sheet.edits)
	}
}

/** The handle, the sign and the name of the list, how many places it has, and what can be done with it. All that is left of the sheet when it is low. */
@Composable
private fun Head(list: SavedList, sheet: ListSheet, modifier: Modifier) {
	val rising = sheet.sheet
	val edits = sheet.edits
	val count = pluralStringResource(R.plurals.mine_saved_places, list.points.size, list.points.size)
	Column(modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.mine_list_places)) {
		rising.moveTo(if (rising.height == SheetHeight.LOW) SheetHeight.HALF else SheetHeight.LOW)
	}.heightIn(min = HEAD).padding(bottom = 6.dp)) {
		SheetHandle(Modifier.align(Alignment.CenterHorizontally))
		Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
			ListSign(list)
			Column(Modifier.weight(1f).padding(start = 2.dp)) {
				Text(list.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
				Text(if (list.isShown) count else count + " · " + stringResource(R.string.mine_list_hidden), color = MaterialTheme.colorScheme.onSurfaceVariant,
					style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
			if (list.points.isNotEmpty()) {
				SheetButton(R.drawable.mine_ic_share, stringResource(R.string.mine_list_share), { edits.share(list) })
			}
			if (list.isOwn) {
				SheetButton(R.drawable.mine_ic_edit, stringResource(R.string.mine_list_edit), { edits.askChange(list) })
			}
			Options(list.name, buildList {
				if (list.points.isNotEmpty()) {
					add((if (list.isShown) R.string.mine_list_hide else R.string.mine_list_show) to { edits.show(list, !list.isShown) })
				}
				if (list.isOwn) {
					add(R.string.mine_list_delete to { edits.askDelete(list) })
				}
			})
		}
	}
}

/** What the places are sorted by. */
@Composable
private fun Orders(sheet: ListSheet) {
	Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
		SavedOrder.entries.forEach { order ->
			FilterChip(selected = sheet.state.order == order, onClick = { sheet.sort(order) }, label = { Text(stringResource(order.titleId)) })
		}
	}
}

@Composable
private fun Rows(list: SavedList, sheet: ListSheet, below: Dp) {
	val state = sheet.state
	val rows = rememberLazyListState()
	LaunchedEffect(state.version) { rows.scrollToItem(0) }
	// The button to the map lies over the end of the list
	LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(bottom = below + 72.dp)) {
		if (list.points.isEmpty()) {
			item {
				Text(stringResource(R.string.mine_list_empty), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
		items(state.places) { PlaceRow(it, sheet) }
	}
}

/** What the place is, how far and where, whether it is open, and the note on it, with its picture and what can be done with it. */
@Composable
private fun PlaceRow(place: SavedPlace, sheet: ListSheet) {
	val colors = MaterialTheme.colorScheme
	val type = MaterialTheme.typography
	val edits = sheet.edits
	val found = place.known?.found
	LaunchedEffect(place) { sheet.read(place) }
	Column(Modifier.fillMaxWidth().clickable { sheet.open(place) }) {
		Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
			Column(Modifier.weight(1f)) {
				Text(place.name, style = type.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				val about = place.about
				if (about.isNotEmpty()) {
					Text(about, Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant, style = type.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				found?.isOpen?.let { isOpen ->
					Text(hoursText(isOpen, found.next.orEmpty()), Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant, style = type.bodyMedium,
						maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				if (place.note.isNotEmpty()) {
					Text(place.note, Modifier.padding(top = 6.dp), style = type.bodyMedium, maxLines = NOTE_LINES, overflow = TextOverflow.Ellipsis)
				}
			}
			if (found != null && sheet.photos.mayHave(found)) {
				Photo(found, place.name, sheet)
			}
			Options(place.name, listOf(R.string.mine_saved_describe to { edits.askDescription(place.point) },
				R.string.mine_saved_move to { edits.move(place.point, sheet.state.night) },
				R.string.mine_saved_remove to { edits.remove(place.point) }))
		}
		HorizontalDivider(Modifier.padding(start = 16.dp), color = colors.outlineVariant)
	}
}

@Composable
private fun Photo(found: FoundPlace, name: String, sheet: ListSheet) {
	val modifier = Modifier.padding(start = 12.dp).size(60.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
	val address = sheet.photos.addressOf(found)
	if (address == null) {
		Box(modifier)
	} else {
		Picture(sheet.wikipedia, address, stringResource(R.string.mine_found_photo, name), modifier, ContentScale.Crop)
	}
}

private val HEAD = 76.dp
/** The search bar with the space around it. */
private val SEARCH_BAR = 72.dp
private const val NOTE_LINES = 3
