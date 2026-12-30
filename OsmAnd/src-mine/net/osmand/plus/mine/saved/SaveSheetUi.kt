package net.osmand.plus.mine.saved

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.ModalSheetHandle

/** The lists, one under the other, each with a box. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSheetUi(sheet: SaveSheet) {
	val state = sheet.state
	if (!state.open) {
		return
	}
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
		val scope = rememberCoroutineScope()
		val leave: () -> Unit = {
			scope.launch { sheetState.hide() }.invokeOnCompletion { sheet.close() }
		}
		ModalBottomSheet(onDismissRequest = sheet::close, sheetState = sheetState, containerColor = colors.surface,
			contentColor = colors.onSurface, dragHandle = { ModalSheetHandle() }) {
			Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(if (state.saved.isEmpty()) R.string.mine_save_to_list else R.string.mine_saved_in),
					Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
				TextButton(onClick = {
					sheet.done()
					leave()
				}) { Text(stringResource(R.string.shared_string_done)) }
			}
			Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
				ToDo(R.drawable.mine_ic_plus, R.string.mine_list_new, colors.primary) { state.naming = true }
				state.lists.forEach { list ->
					ListRow(list, list.id in state.ticked) { sheet.tick(list) }
				}
				if (state.saved.size == 1) {
					HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
					ToDo(R.drawable.mine_ic_edit, R.string.mine_saved_describe, colors.onSurface) { state.describing = true }
				}
			}
		}
		if (state.naming) {
			ListDialog(null, { name, colour ->
				sheet.create(name, colour)
				leave()
			}) { state.naming = false }
		}
		val point = state.saved.singleOrNull()?.point
		if (state.describing && point != null) {
			PlaceDialog(point, { name, note ->
				if (sheet.describe(name, note)) {
					leave()
				}
			}) { state.describing = false }
		}
	}
}

/** Before and after the lists. */
@Composable
private fun ToDo(@DrawableRes iconId: Int, @StringRes titleId: Int, colour: Color, onClick: () -> Unit) {
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(iconId), null, Modifier.padding(horizontal = 6.dp).size(24.dp), tint = colour)
		Spacer(Modifier.width(16.dp))
		Text(stringResource(titleId), color = colour, style = MaterialTheme.typography.bodyLarge)
	}
}

@Composable
private fun ListRow(list: SavedList, isTicked: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().toggleable(isTicked, role = Role.Checkbox, onValueChange = { onClick() }).heightIn(min = 60.dp)
		.padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
		ListSign(list)
		Spacer(Modifier.width(16.dp))
		Column(Modifier.weight(1f)) {
			Text(list.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(pluralStringResource(R.plurals.mine_saved_places, list.points.size, list.points.size),
				style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
		}
		// The whole row is the box
		Checkbox(checked = isTicked, onCheckedChange = null)
	}
}
