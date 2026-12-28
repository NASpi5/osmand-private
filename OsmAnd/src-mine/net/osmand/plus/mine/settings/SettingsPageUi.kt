package net.osmand.plus.mine.settings

import android.webkit.URLUtil
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.shared.settings.enums.MetricsConstants

private val THEMES = listOf(
	OsmandSettings.SYSTEM_DEFAULT_THEME to R.string.mine_settings_theme_phone,
	OsmandSettings.OSMAND_LIGHT_THEME to R.string.mine_settings_theme_light,
	OsmandSettings.OSMAND_DARK_THEME to R.string.mine_settings_theme_dark)

/** Kilometres, or miles with feet or yards: the three that the roads of the world use. */
private val UNITS = listOf(
	MetricsConstants.KILOMETERS_AND_METERS to R.string.mine_settings_units_km,
	MetricsConstants.MILES_AND_YARDS to R.string.mine_settings_units_yards,
	MetricsConstants.MILES_AND_FEET to R.string.mine_settings_units_feet)

private val AVOIDED = SettingsPage.AVOIDABLE.zip(listOf(R.string.mine_settings_avoid_motorways,
	R.string.mine_settings_avoid_tolls, R.string.mine_settings_avoid_ferries))

/** OsmAnd's screens that have a row of their own. */
private val SCREENS = listOf(
	Triple(R.drawable.ic_action_gdirections_dark, R.string.mine_settings_navigation, SettingsScreenType.NAVIGATION),
	Triple(R.drawable.ic_action_settings, R.string.mine_settings_general, SettingsScreenType.GENERAL_PROFILE),
	Triple(R.drawable.ic_action_history, R.string.mine_settings_history, SettingsScreenType.HISTORY_SETTINGS),
	Triple(R.drawable.ic_action_folder, R.string.mine_settings_storage, SettingsScreenType.DATA_STORAGE))

/** The whole screen, one list. Back closes it. */
@Composable
fun SettingsPageUi(page: SettingsPage) {
	val state = page.state
	if (!state.open) {
		return
	}
	Dialog(onDismissRequest = page::close,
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
					Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
						IconButton(onClick = page::close, modifier = Modifier.padding(start = 4.dp)) {
							Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.mine_back),
								tint = colors.onSurfaceVariant)
						}
						Text(stringResource(R.string.mine_menu_settings), Modifier.padding(start = 8.dp),
							style = MaterialTheme.typography.titleLarge)
					}
					Column(Modifier.verticalScroll(rememberScrollState())) {
						Chips(R.string.mine_settings_theme, THEMES, { state.theme == it }, page::setTheme)
						Chips(R.string.mine_settings_units, UNITS, { state.units == it }, page::setUnits)
						Chips(R.string.mine_settings_avoid, AVOIDED, { it in state.avoided }) {
							page.setAvoided(it, it !in state.avoided)
						}
						SwitchRow(R.drawable.ic_action_volume_up, stringResource(R.string.mine_settings_voice),
							stringResource(R.string.mine_settings_voice_detail), state.voice, page::setVoice)
						SwitchRow(R.drawable.ic_map, stringResource(R.string.mine_settings_engine),
							stringResource(R.string.mine_settings_engine_detail), state.engine, page::setEngine)
						SwitchRow(R.drawable.ic_action_photo_dark, stringResource(R.string.mine_settings_photos),
							stringResource(R.string.mine_settings_photos_detail), state.photos, page::setPhotos)
						SwitchRow(R.drawable.ic_action_search_dark, stringResource(R.string.mine_settings_online),
							stringResource(R.string.mine_settings_online_detail), state.online, page::setOnline)
						if (state.online) {
							ServerRow(page)
						}
						SwitchRow(R.drawable.ic_action_bus_dark, stringResource(R.string.mine_transitous_setting),
							stringResource(R.string.mine_transitous_setting_about), state.transitous, page::setTransitous)
						HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
						LinkRow(R.drawable.ic_action_map_download, R.string.mine_settings_maps, page::openOfflineMaps)
						for ((iconId, titleId, screen) in SCREENS) {
							LinkRow(iconId, titleId) { page.openScreen(screen) }
						}
						HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
						LinkRow(R.drawable.ic_navigation_drawer, R.string.mine_settings_all) {
							page.openScreen(SettingsScreenType.MAIN_SETTINGS)
						}
						Text(state.version, Modifier.padding(16.dp), color = colors.onSurfaceVariant,
							style = MaterialTheme.typography.labelMedium)
					}
				}
			}
		}
	}
}

/** A title with chips under it, one for each of [choices]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(@StringRes titleId: Int, choices: List<Pair<T, Int>>, isOn: (T) -> Boolean, onTap: (T) -> Unit) {
	Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
		Text(stringResource(titleId), style = MaterialTheme.typography.bodyLarge)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			for ((choice, labelId) in choices) {
				FilterChip(selected = isOn(choice), onClick = { onTap(choice) }, label = { Text(stringResource(labelId)) })
			}
		}
	}
}

@Composable
private fun SwitchRow(@DrawableRes iconId: Int, title: String, detail: String, on: Boolean, set: (Boolean) -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = set).heightIn(min = 64.dp)
			.padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Spacer(Modifier.width(24.dp))
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.bodyLarge)
			Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		}
		Spacer(Modifier.width(16.dp))
		// The whole row is the switch
		Switch(checked = on, onCheckedChange = null)
	}
}

/** The server that the search online asks: its rules want an app to be able to change it without an update. */
@Composable
private fun ServerRow(page: SettingsPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().clickable { state.editingServer = true }
		.padding(start = 64.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
		Text(stringResource(R.string.mine_settings_online_server), style = MaterialTheme.typography.bodyLarge)
		Text(state.onlineServer.substringAfter("://").substringBefore('/'), color = colors.onSurfaceVariant,
			style = MaterialTheme.typography.bodyMedium)
	}
	if (state.editingServer) {
		var typed by remember { mutableStateOf(state.onlineServer) }
		val address = typed.trim()
		AlertDialog(
			onDismissRequest = { state.editingServer = false },
			title = { Text(stringResource(R.string.mine_settings_online_server)) },
			text = {
				Column {
					Text(stringResource(R.string.mine_settings_online_server_about),
						style = MaterialTheme.typography.bodyMedium)
					OutlinedTextField(value = typed, onValueChange = { typed = it },
						modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
						label = { Text(stringResource(R.string.mine_settings_online_server_address)) }, singleLine = true,
						keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done))
				}
			},
			confirmButton = {
				TextButton(onClick = { page.setOnlineServer(address) },
					enabled = address.isEmpty() || URLUtil.isNetworkUrl(address)) {
					Text(stringResource(R.string.shared_string_save))
				}
			},
			dismissButton = {
				TextButton(onClick = { state.editingServer = false }) {
					Text(stringResource(R.string.shared_string_cancel))
				}
			},
			containerColor = colors.surface
		)
	}
}

@Composable
private fun LinkRow(@DrawableRes iconId: Int, @StringRes titleId: Int, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp)
			.padding(horizontal = 16.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Spacer(Modifier.width(24.dp))
		Text(stringResource(titleId), style = MaterialTheme.typography.bodyLarge)
	}
}
