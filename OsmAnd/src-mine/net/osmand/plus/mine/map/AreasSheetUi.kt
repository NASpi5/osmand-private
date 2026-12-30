package net.osmand.plus.mine.map

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.engine.EngineAreas
import net.osmand.plus.mine.privacy.noConnectionText

/** The sheet of saved map areas: what it is for, the button that saves the part on the screen, the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AreasSheetUi(sheet: AreasSheet) {
	val state = sheet.state
	if (!state.open) {
		return
	}
	MineTheme(state.night) {
		val colors = MaterialTheme.colorScheme
		ModalBottomSheet(
			onDismissRequest = { sheet.close() },
			sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
			containerColor = colors.surface,
			contentColor = colors.onSurface,
			dragHandle = { ModalSheetHandle() }
		) {
			Column(
				Modifier
					.verticalScroll(rememberScrollState())
					.padding(start = 24.dp, end = 24.dp, bottom = 16.dp)
			) {
				Text(stringResource(R.string.mine_areas_title), style = MaterialTheme.typography.titleMedium)
				Spacer(Modifier.height(8.dp))
				Text(stringResource(R.string.mine_areas_about), style = MaterialTheme.typography.bodyMedium,
					color = colors.onSurfaceVariant)
				Spacer(Modifier.height(16.dp))
				val saving = state.saving
				if (saving == null) {
					Button(onClick = sheet::save, enabled = state.fits, modifier = Modifier.fillMaxWidth()) {
						Text(stringResource(R.string.mine_areas_save))
					}
					if (!state.fits) {
						Note(R.string.mine_areas_too_large)
					}
				} else {
					LinearProgressIndicator(progress = { saving }, modifier = Modifier.fillMaxWidth())
					Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
						Text(
							text = if (state.waiting) stringResource(noConnectionText(LocalContext.current, R.string.mine_areas_waiting))
								else stringResource(R.string.mine_areas_saving, (saving * 100).toInt()),
							modifier = Modifier.weight(1f),
							style = MaterialTheme.typography.bodyMedium
						)
						Spacer(Modifier.width(12.dp))
						OutlinedButton(onClick = sheet::stop) {
							Text(stringResource(R.string.mine_areas_stop))
						}
					}
				}
				if (state.note != 0) {
					Note(state.note)
				}
				HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 12.dp), color = colors.outlineVariant)
				Text(stringResource(R.string.mine_areas_list), style = MaterialTheme.typography.titleSmall)
				if (state.areas.isEmpty()) {
					Text(stringResource(R.string.mine_areas_none), Modifier.padding(vertical = 12.dp),
						style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
				}
				for (area in state.areas) {
					AreaRow(area, sheet)
				}
			}
		}
	}
}

@Composable
private fun Note(textId: Int) {
	Text(stringResource(textId), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
		color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A saved area: its name, when it was saved and what it weighs; a tap shows it, the bin deletes it. */
@Composable
private fun AreaRow(area: EngineAreas.Area, sheet: AreasSheet) {
	val colors = MaterialTheme.colorScheme
	val context = LocalContext.current
	val name = area.name.ifEmpty { stringResource(R.string.mine_areas_unnamed) }
	var about = Formatter.formatShortFileSize(context, area.bytes)
	if (area.savedAt > 0) {
		about = DateUtils.formatDateTime(context, area.savedAt,
			DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR) + " · " + about
	}
	if (!area.whole) {
		about += " · " + stringResource(R.string.mine_areas_in_part)
	}
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.clickable { sheet.show(area) }
			.heightIn(min = 56.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(R.drawable.mine_ic_map), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Spacer(Modifier.width(16.dp))
		Column(Modifier.weight(1f)) {
			Text(name, style = MaterialTheme.typography.bodyLarge)
			Text(about, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
		}
		IconButton(onClick = { sheet.delete(area) }) {
			Icon(painterResource(R.drawable.mine_ic_delete), stringResource(R.string.mine_areas_delete, name),
				tint = colors.onSurfaceVariant)
		}
	}
}
