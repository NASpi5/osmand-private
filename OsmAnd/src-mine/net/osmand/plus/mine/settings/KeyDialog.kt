package net.osmand.plus.mine.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import net.osmand.plus.R

/** How it is with the key to a service: it is being tried, is good, was refused, or nobody could tell yet. */
enum class KeyStand { TRIED, GOOD, REFUSED, UNKNOWN }

/**
 * Asks for a key to a service, and says what the phone tells that service from then on. It stays until the key is known to be good, or says what is wrong with it. [stand] and
 * [word]: how it is with the key that was typed last. [onClose]: true if that one is not to stay. [more]: what is asked for besides the key, under it; true while that is tried.
 */
@Composable
internal fun KeyDialog(@StringRes title: Int, @StringRes about: Int, @StringRes label: Int, hasKey: Boolean, stand: KeyStand, @StringRes word: Int, onSite: () -> Unit,
	onSave: (String) -> Unit, onRemove: () -> Unit, onClose: (Boolean) -> Unit, isSafe: Boolean = true, more: @Composable (Boolean) -> Unit = {}) {
	var key by remember { mutableStateOf("") }
	val hadKey = remember { hasKey }
	var isTried by remember { mutableStateOf(false) }
	val isTrying = isTried && stand == KeyStand.TRIED
	val hasTrouble = isTried && !isTrying && stand != KeyStand.GOOD
	// One that nobody could try yet stays on the phone
	val isKept = hasTrouble && stand != KeyStand.REFUSED
	val close = { onClose(isTried && !isKept) }
	LaunchedEffect(isTried, stand) {
		if (isTried && stand == KeyStand.GOOD) {
			onClose(false)
		}
	}
	AlertDialog(
		onDismissRequest = close,
		title = { Text(stringResource(title)) },
		text = {
			Column(Modifier.verticalScroll(rememberScrollState())) {
				Text(stringResource(about), style = MaterialTheme.typography.bodyMedium)
				TextButton(onClick = onSite) {
					Text(stringResource(R.string.mine_key_get))
				}
				OutlinedTextField(value = key, onValueChange = { key = it }, modifier = Modifier.fillMaxWidth(), readOnly = isTrying,
					label = { Text(stringResource(if (hadKey) R.string.mine_key_other else label)) }, singleLine = true,
					supportingText = if (isTried) { { Text(stringResource(word)) } } else null, isError = hasTrouble,
					// The keyboard is not to learn it
					keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
				more(isTrying)
				if (hadKey) {
					TextButton(onClick = onRemove) {
						Text(stringResource(R.string.mine_key_remove))
					}
				}
			}
		},
		confirmButton = {
			TextButton(onClick = {
				isTried = true
				onSave(key)
			}, enabled = isSafe && !isTrying && (key.isNotBlank() || hadKey)) {
				Text(stringResource(R.string.shared_string_save))
			}
		},
		dismissButton = {
			TextButton(onClick = close) {
				Text(stringResource(if (isKept) R.string.shared_string_close else R.string.shared_string_cancel))
			}
		},
		containerColor = MaterialTheme.colorScheme.surface
	)
}
