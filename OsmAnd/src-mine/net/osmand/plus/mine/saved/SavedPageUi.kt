package net.osmand.plus.mine.saved

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme

/** The whole screen. */
@Composable
fun SavedPageUi(page: SavedPage) {
	val state = page.state
	if (!state.open) {
		return
	}
	Dialog(onDismissRequest = page::leave,
		properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		// The window is the page's own: dark icons in its status bar by day, light ones by night
		val view = LocalView.current
		val window = (view.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !state.night }
		}
		MineTheme(state.night) {
			val colors = MaterialTheme.colorScheme
			Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
				Box(Modifier.systemBarsPadding().imePadding()) {
					Column {
						TopBar(page)
						// With the last of them gone it still says so, and takes the way back
						if (!state.wish.isEmpty || state.lists.any { it.points.isNotEmpty() }) {
							SavedField(page)
						}
						if (state.wish.isEmpty || state.found == null) {
							Lists(page)
						} else {
							FoundSaved(page)
						}
					}
					Removed(page.edits, state.night, Modifier.align(Alignment.BottomCenter))
				}
			}
			SavedDialogs(page.edits)
		}
	}
}

@Composable
private fun TopBar(page: SavedPage) {
	Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
		IconButton(onClick = page::leave, modifier = Modifier.padding(start = 4.dp)) {
			Icon(painterResource(R.drawable.mine_ic_back), stringResource(R.string.mine_back),
				tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Text(stringResource(R.string.mine_saved), Modifier.padding(start = 8.dp).weight(1f),
			style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun Lists(page: SavedPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	LazyColumn(Modifier.fillMaxSize()) {
		items(state.labels) { label ->
			val title = stringResource(label.titleId)
			val place = label.place
			SavedRow({ LabelIcon(label.iconId) }, title,
				place?.let { it.note.lineSequence().first().ifEmpty { it.address }.ifEmpty { it.name } } ?: stringResource(R.string.mine_set_location),
				place?.distance.orEmpty(), { page.open(label) }) {
				if (place != null) {
					Options(title, listOf(R.string.mine_saved_change_location to { page.set(label) },
						R.string.mine_saved_remove to { page.edits.remove(place.point, null) }))
				}
			}
		}
		item {
			HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
			Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_saved_lists), Modifier.weight(1f),
					style = MaterialTheme.typography.titleMedium)
				TextButton(onClick = page.edits::askName) {
					Icon(painterResource(R.drawable.mine_ic_plus), null, Modifier.size(18.dp))
					Spacer(Modifier.width(8.dp))
					Text(stringResource(R.string.mine_list_new))
				}
			}
		}
		// Home and work are off the map with them
		if (!state.areShown || state.lists.any { it.points.isNotEmpty() }) {
			item { OnMap(state.areShown, page.edits::showAny) }
		}
		items(state.lists) { list ->
			val count = pluralStringResource(R.plurals.mine_saved_places, list.points.size, list.points.size)
			SavedRow({ ListSign(list) }, list.name,
				if (list.isShown) count else count + " · " + stringResource(R.string.mine_saved_hidden), "",
				{ page.open(list) }) {
				Options(list.name, listOptions(list, page.edits, state.areShown))
			}
		}
		item {
			HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
			SavedRow({ LabelIcon(R.drawable.mine_ic_settings, false) }, stringResource(R.string.mine_saved_manage),
				stringResource(R.string.mine_saved_manage_detail), "", page::manage) {}
		}
	}
}

/** All of them on the map or none. Google Maps shows every list again after that, also those that were hidden. */
@Composable
private fun OnMap(isOn: Boolean, onChange: (Boolean) -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) { LabelIcon(R.drawable.mine_ic_map, false) }
		Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
			Text(stringResource(R.string.mine_saved_on_map), style = MaterialTheme.typography.bodyLarge)
			if (!isOn) {
				Text(stringResource(R.string.mine_saved_off_map), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
			}
		}
		// The whole row is the switch
		Switch(checked = isOn, onCheckedChange = null)
	}
}

/** What can be done with a list. The three that are always there keep their names, and stay. [areShown]: saved places are on the map at all. */
private fun listOptions(list: SavedList, edits: SavedEdits, areShown: Boolean): List<Pair<Int, () -> Unit>> = buildList {
	if (list.points.isNotEmpty()) {
		if (areShown) {
			add((if (list.isShown) R.string.mine_list_hide else R.string.mine_list_show) to { edits.show(list, !list.isShown) })
		}
		add(R.string.mine_list_share to { edits.share(list) })
	}
	if (list.isOwn) {
		add(R.string.mine_list_edit to { edits.askChange(list) })
		add(R.string.mine_list_delete to { edits.askDelete(list) })
	}
}

@Composable
private fun LabelIcon(@DrawableRes iconId: Int, isLabel: Boolean = true) {
	val colors = MaterialTheme.colorScheme
	Box(Modifier.size(36.dp).background(colors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
		Icon(painterResource(iconId), null, Modifier.size(20.dp), tint = if (isLabel) colors.primary else colors.onSurfaceVariant)
	}
}

/** A sign with the distance under it, a name, a line of detail and what stands at the end. */
@Composable
private fun SavedRow(sign: @Composable () -> Unit, title: String, detail: String, distance: String, onClick: () -> Unit,
	end: @Composable () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp)
			.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
			sign()
			if (distance.isNotEmpty()) {
				Text(distance, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
					maxLines = 1, modifier = Modifier.padding(top = 2.dp))
			}
		}
		Spacer(Modifier.width(12.dp))
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (detail.isNotEmpty()) {
				Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
					maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		end()
	}
}
