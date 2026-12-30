package net.osmand.plus.mine.saved

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import net.osmand.data.FavouritePoint
import net.osmand.plus.R
import net.osmand.plus.mine.place.PlaceGlyphs
import net.osmand.plus.mine.place.hoursText
import net.osmand.plus.mine.place.inkOn
import net.osmand.plus.mine.search.TintedIcon
import net.osmand.plus.render.RenderingIcons

/** The sign of a list: what its places have on the map, without the tip. */
@Composable
internal fun ListSign(list: SavedList) {
	val context = LocalContext.current
	val icon = remember(list.icon) { PlaceGlyphs.of(context).of(list.icon)?.asDrawable() ?: RenderingIcons.getBigIcon(context, list.icon) }
	Box(Modifier.size(36.dp).background(Color(list.colour), CircleShape), contentAlignment = Alignment.Center) {
		TintedIcon(icon, Color(inkOn(list.colour)), 20.dp)
	}
}

/** Name and colour of a list: of a new one, or of [list]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListDialog(list: SavedList?, onDone: (String, Int) -> Unit, onDismiss: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val colours = SavedPlaces.OWN_COLOURS
	val names = stringArrayResource(R.array.mine_list_colours)
	var name by remember { mutableStateOf(list?.name.orEmpty()) }
	var colour by remember { mutableIntStateOf(list?.colour ?: colours.first()) }
	val field = remember { FocusRequester() }
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text(stringResource(if (list == null) R.string.mine_list_new else R.string.mine_list_edit)) },
		text = {
			if (list == null) {
				// A new list has no name yet: the keyboard comes up for it
				LaunchedEffect(Unit) { field.requestFocus() }
			}
			Column {
				OutlinedTextField(value = name, onValueChange = { name = it },
					modifier = Modifier.fillMaxWidth().focusRequester(field),
					label = { Text(stringResource(R.string.mine_saved_name)) }, singleLine = true,
					keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
				FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
					colours.forEachIndexed { index, each ->
						val isChosen = each == colour
						Box(Modifier.clip(CircleShape)
							.selectable(isChosen, role = Role.RadioButton) { colour = each }
							.semantics { contentDescription = names[index] }
							.padding(4.dp).size(36.dp)
							.border(2.dp, if (isChosen) colors.onSurface else Color.Transparent, CircleShape)
							.padding(4.dp).background(Color(each), CircleShape), contentAlignment = Alignment.Center) {
							if (isChosen) {
								Icon(painterResource(R.drawable.mine_ic_check), null, Modifier.size(18.dp), tint = Color.White)
							}
						}
					}
				}
			}
		},
		confirmButton = {
			TextButton(onClick = { onDone(name.trim(), colour) }, enabled = name.isNotBlank()) {
				Text(stringResource(if (list == null) R.string.mine_list_create else R.string.shared_string_save))
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text(stringResource(R.string.shared_string_cancel)) }
		},
		containerColor = colors.surface
	)
}

/** Name of a saved place and the note on it. */
@Composable
internal fun PlaceDialog(point: FavouritePoint, onDone: (String, String) -> Unit, onDismiss: () -> Unit) {
	var name by remember { mutableStateOf(point.name) }
	var note by remember { mutableStateOf(point.description.orEmpty()) }
	val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
	AlertDialog(
		onDismissRequest = onDismiss,
		title = { Text(stringResource(R.string.mine_saved_describe)) },
		text = {
			Column {
				OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
					label = { Text(stringResource(R.string.mine_saved_name)) }, singleLine = true, keyboardOptions = sentences)
				OutlinedTextField(value = note, onValueChange = { note = it },
					modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
					label = { Text(stringResource(R.string.mine_saved_note)) }, maxLines = 5, keyboardOptions = sentences)
			}
		},
		confirmButton = {
			TextButton(onClick = { onDone(name.trim(), note.trim()) }, enabled = name.isNotBlank()) {
				Text(stringResource(R.string.shared_string_save))
			}
		},
		dismissButton = {
			TextButton(onClick = onDismiss) { Text(stringResource(R.string.shared_string_cancel)) }
		},
		containerColor = MaterialTheme.colorScheme.surface
	)
}

/** The row of a saved place: its name, what it is, how far and where, whether it is open, and the note on it. */
@Composable
internal fun SavedTexts(place: SavedPlace, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val type = MaterialTheme.typography
	val found = place.known?.found
	Column(modifier) {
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
}

/** What can be done with a saved place. */
internal fun placeOptions(place: SavedPlace, edits: SavedEdits, night: Boolean): List<Pair<Int, () -> Unit>> = listOf(
	R.string.mine_saved_describe to { edits.askDescription(place.point) },
	R.string.mine_saved_move to { edits.move(place.point, night) },
	R.string.mine_saved_remove to { edits.remove(place.point) })

/** The three dots at the end of a row, and the menu they open. [about]: the name of what it is for. */
@Composable
internal fun Options(about: String, options: List<Pair<Int, () -> Unit>>) {
	if (options.isEmpty()) {
		return
	}
	// Another row may come to stand in this place
	var open by remember(about) { mutableStateOf(false) }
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

/** For a while after a place was removed: the way to have it back. */
@Composable
internal fun Removed(edits: SavedEdits, night: Boolean, modifier: Modifier) {
	val point = edits.removed ?: return
	val colors = MaterialTheme.colorScheme
	val accessibility = LocalAccessibilityManager.current
	LaunchedEffect(point) {
		delay(accessibility?.calculateRecommendedTimeoutMillis(UNDO_MILLIS, containsIcons = false, containsText = true, containsControls = true) ?: UNDO_MILLIS)
		if (edits.removed === point) {
			edits.forget()
		}
	}
	Surface(modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, shape = RoundedCornerShape(8.dp), color = colors.inverseSurface,
		contentColor = colors.inverseOnSurface, shadowElevation = 4.dp) {
		Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(stringResource(R.string.mine_saved_removed), Modifier.weight(1f).padding(vertical = 14.dp),
				style = MaterialTheme.typography.bodyMedium)
			TextButton(onClick = edits::undo) {
				// The blue around it is made for the other ground
				Text(stringResource(R.string.mine_undo), color = colorResource(if (night) R.color.mine_accent_light else R.color.mine_accent_dark))
			}
		}
	}
}

/** What is asked before a list or a place is changed. */
@Composable
internal fun SavedDialogs(edits: SavedEdits) {
	if (edits.isNaming) {
		ListDialog(null, edits::create, edits::dismiss)
	}
	edits.changing?.let { list ->
		ListDialog(list, { name, colour -> edits.change(list, name, colour) }, edits::dismiss)
	}
	edits.describing?.let { point ->
		PlaceDialog(point, { name, note -> edits.describe(point, name, note) }, edits::dismiss)
	}
	edits.deleting?.let { list ->
		AlertDialog(
			onDismissRequest = edits::dismiss,
			title = { Text(stringResource(R.string.mine_list_delete_ask, list.name)) },
			text = {
				if (list.points.isNotEmpty()) {
					Text(pluralStringResource(R.plurals.mine_list_delete_places, list.points.size, list.points.size))
				}
			},
			confirmButton = { DialogButton(R.string.mine_list_delete) { edits.delete(list) } },
			dismissButton = { DialogButton(R.string.shared_string_cancel, edits::dismiss) },
			containerColor = MaterialTheme.colorScheme.surface
		)
	}
}

@Composable
private fun DialogButton(@StringRes titleId: Int, onClick: () -> Unit) {
	TextButton(onClick = onClick) { Text(stringResource(titleId)) }
}

private const val UNDO_MILLIS = 7000L
private const val NOTE_LINES = 3
