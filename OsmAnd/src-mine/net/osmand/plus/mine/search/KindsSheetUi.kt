package net.osmand.plus.mine.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.osmand.plus.mine.map.MineTheme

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
			contentColor = colors.onSurface
		) {
			LazyColumn(Modifier.padding(horizontal = 12.dp)) {
				sheet.groups.forEach { (heading, kinds) ->
					item(key = heading) {
						Text(heading, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
							style = MaterialTheme.typography.titleMedium)
					}
					items(kinds.chunked(COLUMNS), key = { it.first().title }) { row ->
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
