package net.osmand.plus.mine.saved

import androidx.annotation.ColorInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.osmand.data.FavouritePoint
import net.osmand.plus.R
import net.osmand.plus.mine.place.PlaceGlyphs
import net.osmand.plus.mine.place.inkOn
import net.osmand.plus.mine.search.TintedIcon
import net.osmand.plus.render.RenderingIcons

/** The sign of a list. */
@Composable
internal fun ListSign(list: SavedList) = Sign(list.icon, list.colour)

/** What a saved place has on the map, without the tip: white on a disc in its colour. [picture]: see [SavedSign]. */
@Composable
internal fun Sign(picture: String, @ColorInt colour: Int, size: Dp = 36.dp) {
	val context = LocalContext.current
	val icon = remember(picture) { PlaceGlyphs.of(context).of(picture)?.asDrawable() ?: RenderingIcons.getBigIcon(context, picture) }
	Box(Modifier.size(size).background(Color(colour), CircleShape), contentAlignment = Alignment.Center) {
		TintedIcon(icon, Color(inkOn(colour)), size * 0.56f)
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
