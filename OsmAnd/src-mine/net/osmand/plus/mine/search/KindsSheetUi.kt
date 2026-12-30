package net.osmand.plus.mine.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.ModalSheetHandle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KindsSheetUi(sheet: KindsSheet) {
	if (!sheet.isOpen) {
		return
	}
	MineTheme(sheet.night) {
		val colors = MaterialTheme.colorScheme
		ModalBottomSheet(
			onDismissRequest = { sheet.close() },
			sheetState = rememberModalBottomSheetState(),
			containerColor = colors.surface,
			contentColor = colors.onSurface,
			dragHandle = { ModalSheetHandle() }
		) {
			LazyColumn(Modifier.padding(horizontal = 12.dp)) {
				if (sheet.forTrip.isNotEmpty()) {
					item(key = "search") { SearchLine(sheet) }
				}
				sheet.groups.forEach { (heading, kinds) ->
					item(key = heading) {
						Text(heading, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
							style = MaterialTheme.typography.titleMedium)
					}
					items(kinds.chunked(COLUMNS), key = { heading + it.first().title }) { row ->
						Row(Modifier.fillMaxWidth()) {
							row.forEach { KindTile(it, sheet, Modifier.weight(1f)) }
							if (row.size < COLUMNS) {
								Box(Modifier.weight((COLUMNS - row.size).toFloat()))
							}
						}
					}
				}
			}
		}
	}
}

/** Looks like the search bar, which a trip has none of, and leads to the same page. */
@Composable
private fun SearchLine(sheet: KindsSheet) {
	val colors = MaterialTheme.colorScheme
	Surface(onClick = { sheet.type() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(52.dp), shape = CircleShape,
		color = colors.surfaceVariant) {
		Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.ic_action_search_dark), null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
			Text(stringResource(R.string.mine_way_search), Modifier.weight(1f).padding(horizontal = 12.dp), color = colors.onSurfaceVariant,
				style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (sheet.onSpeak != null) {
				IconButton(onClick = { sheet.speak() }) {
					Icon(painterResource(R.drawable.ic_action_micro_dark), stringResource(R.string.mine_voice_search),
						tint = colors.onSurfaceVariant)
				}
			}
		}
	}
}

@Composable
private fun KindTile(kind: PlaceKind, sheet: KindsSheet, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { sheet.choose(kind) }
			.heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Box(Modifier.size(36.dp).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
			TintedIcon(remember(kind) { sheet.icon(kind) }, colors.primary, 20.dp)
		}
		Text(kind.title, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 2,
			overflow = TextOverflow.Ellipsis)
	}
}

private const val COLUMNS = 2
