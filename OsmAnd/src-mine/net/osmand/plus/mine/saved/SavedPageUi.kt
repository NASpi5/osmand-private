package net.osmand.plus.mine.saved

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme

private const val UNDO_MILLIS = 7000L

/** The whole screen: the lists, or the places of one of them. Back goes one step up. */
@Composable
fun SavedPageUi(page: SavedPage) {
	val state = page.state
	if (!state.open) {
		return
	}
	Dialog(onDismissRequest = page::back,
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
				Box(Modifier.systemBarsPadding()) {
					Column {
						val list = state.list
						TopBar(list, page)
						if (list == null) Lists(page) else Places(list, page)
					}
					Removed(page, Modifier.align(Alignment.BottomCenter))
				}
			}
			Dialogs(page)
		}
	}
}

@Composable
private fun TopBar(list: SavedList?, page: SavedPage) {
	Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
		IconButton(onClick = page::back, modifier = Modifier.padding(start = 4.dp)) {
			Icon(painterResource(R.drawable.mine_ic_back), stringResource(R.string.mine_back),
				tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Text(list?.name ?: stringResource(R.string.mine_saved), Modifier.padding(start = 8.dp).weight(1f),
			style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
		if (list != null) {
			Options(list.name, listOptions(list, page))
		}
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
				place?.detail?.ifEmpty { place.name } ?: stringResource(R.string.mine_set_location),
				place?.distance.orEmpty(), { page.open(label) }) {
				if (place != null) {
					Options(title, listOf(R.string.mine_saved_change_location to { page.set(label) },
						R.string.mine_saved_remove to { page.remove(place.point) }))
				}
			}
		}
		item {
			HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
			Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_saved_lists), Modifier.weight(1f),
					style = MaterialTheme.typography.titleMedium)
				TextButton(onClick = { page.state.naming = true }) {
					Icon(painterResource(R.drawable.mine_ic_plus), null, Modifier.size(18.dp))
					Spacer(Modifier.width(8.dp))
					Text(stringResource(R.string.mine_list_new))
				}
			}
		}
		items(state.lists) { list ->
			val count = pluralStringResource(R.plurals.mine_saved_places, list.points.size, list.points.size)
			SavedRow({ ListSign(list) }, list.name,
				if (list.isShown) count else count + " · " + stringResource(R.string.mine_saved_hidden), "",
				{ page.open(list) }) {
				Options(list.name, listOptions(list, page))
			}
		}
		item {
			HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
			SavedRow({ LabelIcon(R.drawable.mine_ic_settings, false) }, stringResource(R.string.mine_saved_manage),
				stringResource(R.string.mine_saved_manage_detail), "", page::manage) {}
		}
	}
}

/** What can be done with a list. The three that are always there keep their names, and stay. */
private fun listOptions(list: SavedList, page: SavedPage): List<Pair<Int, () -> Unit>> = buildList {
	if (list.points.isNotEmpty()) {
		add(R.string.mine_list_view to { page.showOnMap(list) })
		add((if (list.isShown) R.string.mine_list_hide else R.string.mine_list_show) to { page.show(list, !list.isShown) })
		add(R.string.mine_list_share to { page.share(list) })
	}
	if (list.isOwn) {
		add(R.string.mine_list_edit to { page.state.changing = list })
		add(R.string.mine_list_delete to { page.state.deleting = list })
	}
}

@Composable
private fun Places(list: SavedList, page: SavedPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	if (list.points.isEmpty()) {
		Text(stringResource(R.string.mine_list_empty), Modifier.padding(24.dp), color = colors.onSurfaceVariant)
		return
	}
	Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
		horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		SavedOrder.entries.forEach { order ->
			FilterChip(selected = state.order == order, onClick = { page.sort(order) },
				label = { Text(stringResource(order.titleId)) })
		}
	}
	LazyColumn(Modifier.fillMaxSize()) {
		items(state.places) { place ->
			SavedRow({ Sign(place.sign.picture, place.sign.colour) }, place.name, place.detail, place.distance, { page.open(place) }) {
				Options(place.name, listOf(
					R.string.mine_saved_describe to { page.state.describing = place },
					R.string.mine_saved_move to { page.move(place) },
					R.string.mine_saved_remove to { page.remove(place.point) }))
			}
		}
	}
}

/** The three dots at the end of a row, and the menu they open. [about]: the name of what it is for. */
@Composable
private fun Options(about: String, options: List<Pair<Int, () -> Unit>>) {
	if (options.isEmpty()) {
		return
	}
	var open by remember { mutableStateOf(false) }
	Box {
		IconButton(onClick = { open = true }) {
			Icon(painterResource(R.drawable.mine_ic_more_down), stringResource(R.string.mine_options_for, about),
				tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		DropdownMenu(open, onDismissRequest = { open = false }, containerColor = MaterialTheme.colorScheme.surface) {
			options.forEach { (titleId, run) ->
				DropdownMenuItem(text = { Text(stringResource(titleId)) }, onClick = {
					open = false
					run()
				})
			}
		}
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

/** For a while after a place was removed: the way to have it back. */
@Composable
private fun Removed(page: SavedPage, modifier: Modifier) {
	val point = page.state.removed ?: return
	val colors = MaterialTheme.colorScheme
	LaunchedEffect(point) {
		delay(UNDO_MILLIS)
		if (page.state.removed === point) {
			page.state.removed = null
		}
	}
	Surface(modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(8.dp), color = colors.inverseSurface,
		contentColor = colors.inverseOnSurface, shadowElevation = 4.dp) {
		Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(stringResource(R.string.mine_saved_removed), Modifier.weight(1f).padding(vertical = 14.dp),
				style = MaterialTheme.typography.bodyMedium)
			TextButton(onClick = page::undo) {
				// The page's own blue is made for the other ground
				Text(stringResource(R.string.mine_undo),
					color = colorResource(if (page.state.night) R.color.mine_accent_light else R.color.mine_accent_dark))
			}
		}
	}
}

@Composable
private fun Dialogs(page: SavedPage) {
	val state = page.state
	if (state.naming) {
		ListDialog(null, page::create, page::dismissDialog)
	}
	state.changing?.let { list ->
		ListDialog(list, { name, colour -> page.change(list, name, colour) }, page::dismissDialog)
	}
	state.describing?.let { place ->
		PlaceDialog(place.point, { name, note -> page.describe(place, name, note) }, page::dismissDialog)
	}
	state.deleting?.let { list ->
		AlertDialog(
			onDismissRequest = page::dismissDialog,
			title = { Text(stringResource(R.string.mine_list_delete_ask, list.name)) },
			text = {
				if (list.points.isNotEmpty()) {
					Text(pluralStringResource(R.plurals.mine_list_delete_places, list.points.size, list.points.size))
				}
			},
			confirmButton = { DialogButton(R.string.mine_list_delete) { page.delete(list) } },
			dismissButton = { DialogButton(R.string.shared_string_cancel, page::dismissDialog) },
			containerColor = MaterialTheme.colorScheme.surface
		)
	}
}

@Composable
private fun DialogButton(@StringRes titleId: Int, onClick: () -> Unit) {
	TextButton(onClick = onClick) { Text(stringResource(titleId)) }
}
