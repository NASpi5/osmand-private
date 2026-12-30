package net.osmand.plus.mine.saved

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import net.osmand.plus.R

/** The field over all saved places, and what leaves some of them only. */
@Composable
internal fun SavedField(page: SavedPage) {
	val state = page.state
	val wish = state.wish
	LaunchedEffect(wish, state.lists) { page.find() }
	Field(wish.text) { state.wish = wish.copy(text = it) }
	Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(8.dp)) {
		FilterChip(wish.isInView, { state.wish = wish.copy(isInView = !wish.isInView) }, { Text(stringResource(R.string.mine_saved_in_view)) })
		val lists = state.lists.filter { it.points.isNotEmpty() }
		if (lists.size > 1) {
			Choice(R.string.mine_saved_list, R.string.mine_saved_any_list, lists.map { it.id to it.name }, wish.list) { state.wish = wish.copy(list = it) }
		}
		if (state.kinds.size > 1) {
			Choice(R.string.mine_saved_kind, R.string.mine_saved_any_kind, state.kinds.map { it to it }, wish.kind) { state.wish = wish.copy(kind = it) }
		}
	}
}

@Composable
private fun Field(text: String, onText: (String) -> Unit) {
	val colors = MaterialTheme.colorScheme
	val focus = LocalFocusManager.current
	val hint = stringResource(R.string.mine_saved_search)
	Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = CircleShape, color = colors.surfaceVariant) {
		Row(Modifier.height(48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.mine_ic_search), null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
			Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
				if (text.isEmpty()) {
					Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
				}
				// A screen reader does not see the words that lie under an empty field
				BasicTextField(text, onText, Modifier.fillMaxWidth().semantics { if (text.isEmpty()) contentDescription = hint },
					textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), singleLine = true, cursorBrush = SolidColor(colors.primary),
					keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
			}
			if (text.isNotEmpty()) {
				IconButton(onClick = { onText("") }) {
					Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_clear), tint = colors.onSurfaceVariant)
				}
			}
		}
	}
}

/** A chip that opens a list to choose one from, and has its name then. [anyId]: the row that takes none of them, null for the choice. */
@Composable
private fun Choice(@StringRes titleId: Int, @StringRes anyId: Int, choices: List<Pair<String, String>>, chosen: String?, onChoose: (String?) -> Unit) {
	var open by remember { mutableStateOf(false) }
	Box {
		FilterChip(chosen != null, { open = true }, { Text(choices.find { it.first == chosen }?.second ?: stringResource(titleId)) },
			trailingIcon = { Icon(painterResource(R.drawable.mine_ic_drop_down), null, Modifier.size(18.dp)) })
		DropdownMenu(open, onDismissRequest = { open = false }, containerColor = MaterialTheme.colorScheme.surface) {
			(listOf<Pair<String?, String>>(null to stringResource(anyId)) + choices).forEach { (choice, name) ->
				DropdownMenuItem({ Text(name) }, onClick = {
					open = false
					onChoose(choice)
				}, trailingIcon = if (choice != chosen) null else ({ Icon(painterResource(R.drawable.mine_ic_check), null, Modifier.size(20.dp)) }))
			}
		}
	}
}

/** What there is of it, each place with the sign of its list. */
@Composable
internal fun FoundSaved(page: SavedPage) {
	val state = page.state
	val found = state.found ?: return
	val rows = rememberLazyListState()
	LaunchedEffect(state.wish) { rows.scrollToItem(0) }
	LazyColumn(Modifier.fillMaxSize(), rows, contentPadding = PaddingValues(bottom = 72.dp)) {
		item {
			Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(if (found.isEmpty()) stringResource(R.string.mine_saved_none_fits) else pluralStringResource(R.plurals.mine_saved_places, found.size, found.size),
					Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
				if (found.isEmpty()) {
					TextButton(onClick = { state.wish = SavedWish() }) { Text(stringResource(R.string.mine_saved_show_all)) }
				}
			}
		}
		items(found) { FoundRow(it, page) }
	}
}

@Composable
private fun FoundRow(found: SavedFound, page: SavedPage) {
	val place = found.place
	LaunchedEffect(place) { page.read(place) }
	Row(Modifier.fillMaxWidth().clickable { page.open(place.point) }.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
		Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) { ListSign(found.list) }
		Spacer(Modifier.width(12.dp))
		SavedTexts(place, Modifier.weight(1f))
		// Among those of one list it is that which the place is taken out of
		Options(place.name, placeOptions(place, found.list.takeIf { it.id == page.state.wish.list }, page.edits, page.state.night))
	}
}
