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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme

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
				Column(Modifier.systemBarsPadding()) {
					val list = state.list
					TopBar(list?.name ?: stringResource(R.string.mine_saved), page)
					if (list == null) Lists(page) else Places(list, page)
				}
			}
		}
	}
}

@Composable
private fun TopBar(title: String, page: SavedPage) {
	Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
		IconButton(onClick = page::back, modifier = Modifier.padding(start = 4.dp)) {
			Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.mine_back),
				tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Text(title, Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.titleLarge,
			maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun Lists(page: SavedPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	LazyColumn(Modifier.fillMaxSize()) {
		items(state.labels) { label ->
			SavedRow(label.iconId, colors.primary, stringResource(label.titleId),
				label.place?.detail?.ifEmpty { label.place.name } ?: stringResource(R.string.mine_set_location),
				label.place?.distance.orEmpty()) { page.open(label) }
		}
		item {
			HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
			Text(stringResource(R.string.mine_saved_lists), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
				style = MaterialTheme.typography.titleMedium)
		}
		if (state.lists.isEmpty()) {
			item {
				Text(stringResource(R.string.mine_saved_none), Modifier.padding(16.dp), color = colors.onSurfaceVariant)
			}
		}
		items(state.lists) { list ->
			val tint = if (list.colour != 0) Color(list.colour).copy(alpha = 1f) else colors.primary
			val count = pluralStringResource(R.plurals.mine_saved_places, list.places.size, list.places.size)
			SavedRow(R.drawable.ic_action_bookmark, tint, list.name,
				if (list.shown) count else count + " · " + stringResource(R.string.mine_saved_hidden), "") {
				page.open(list)
			}
		}
		item {
			HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
			SavedRow(R.drawable.ic_action_settings, colors.onSurfaceVariant, stringResource(R.string.mine_saved_manage),
				stringResource(R.string.mine_saved_manage_detail), "", page::manage)
		}
	}
}

@Composable
private fun Places(list: SavedList, page: SavedPage) {
	val tint = if (list.colour != 0) Color(list.colour).copy(alpha = 1f) else MaterialTheme.colorScheme.primary
	LazyColumn(Modifier.fillMaxSize()) {
		items(list.places) { place ->
			SavedRow(R.drawable.ic_action_bookmark, tint, place.name, place.detail, place.distance) { page.open(place) }
		}
	}
}

/** A round icon with the distance under it, a name and a line of detail. */
@Composable
private fun SavedRow(@DrawableRes iconId: Int, tint: Color, title: String, detail: String, distance: String,
	onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp)
			.padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
			Box(Modifier.size(36.dp).background(colors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(iconId), null, Modifier.size(20.dp), tint = tint)
			}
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
	}
}
