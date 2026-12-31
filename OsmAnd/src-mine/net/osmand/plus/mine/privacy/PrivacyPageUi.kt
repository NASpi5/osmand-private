package net.osmand.plus.mine.privacy

import android.net.Uri
import android.text.format.DateFormat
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.osmand.plus.R
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.tor.TorNews
import net.osmand.plus.mine.tor.TorStage
import java.util.Date

private val WAYS_OUT = listOf(
	Triple(Door.OPEN, R.string.mine_privacy_way_open, R.string.mine_privacy_way_open_about),
	Triple(Door.TOR, R.string.mine_privacy_way_tor, R.string.mine_privacy_way_tor_about),
	Triple(Door.VPN, R.string.mine_privacy_way_vpn, R.string.mine_privacy_way_vpn_about),
	Triple(Door.SHUT, R.string.mine_privacy_way_shut, R.string.mine_privacy_way_shut_about))

/** Those with their titles above them, in the order of the page. */
private val ROWS = buildList<Any> {
	for (group in ServiceGroup.entries) {
		add(group)
		addAll(AskedService.entries.filter { it.group == group })
	}
}

/** So many things are on the page before those. */
private const val BEFORE_ROWS = 2
private const val LOOK_MILLIS = 2000L
private const val FEW_QUESTIONS = 5
private const val FEW_LINES = 4

@Composable
fun PrivacyPageUi(page: PrivacyPage) {
	if (page.state.open) {
		Privacy(page)
	}
}

/** The whole screen, over that of the settings. Back closes it. */
@Composable
private fun Privacy(page: PrivacyPage) {
	val state = page.state
	Dialog(onDismissRequest = page::close,
		properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		// The window is the page's own: dark icons in its status bar by day, light ones by night
		val view = LocalView.current
		val window = (view.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !state.night }
		}
		LaunchedEffect(state.door) {
			while (true) {
				page.look()
				delay(LOOK_MILLIS)
			}
		}
		MineTheme(state.night) {
			val colors = MaterialTheme.colorScheme
			Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
				Column(Modifier.systemBarsPadding()) {
					Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
						IconButton(onClick = page::close, modifier = Modifier.padding(start = 4.dp)) {
							Icon(painterResource(R.drawable.mine_ic_back), stringResource(R.string.mine_back), tint = colors.onSurfaceVariant)
						}
						Text(stringResource(R.string.mine_privacy), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
					}
					val place = rememberLazyListState(state.unfolded?.let { BEFORE_ROWS + ROWS.indexOf(it) } ?: 0)
					LazyColumn(state = place) {
						item {
							Text(stringResource(R.string.mine_privacy_head), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
						}
						item { WayOut(page) }
						items(ROWS.size) { index ->
							when (val row = ROWS[index]) {
								is ServiceGroup -> GroupTitle(row.title)
								is AskedService -> ServiceRow(row, page)
							}
						}
						if (state.others.isNotEmpty()) {
							item { GroupTitle(R.string.mine_privacy_others, R.string.mine_privacy_others_about) }
							items(state.others.size) { index -> state.others.getOrNull(index)?.let { OtherRow(it) } }
						}
						item { OnPhone(page) }
						item {
							Text(stringResource(R.string.mine_privacy_rest), Modifier.padding(16.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
						}
					}
				}
			}
		}
	}
}

/** How the app goes online, what that means, and whether what it needs is there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WayOut(page: PrivacyPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth()) {
		GroupTitle(R.string.mine_privacy_way)
		FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			for ((way, titleId, _) in WAYS_OUT) {
				FilterChip(selected = state.door == way, onClick = { page.setDoor(way) }, label = { Text(stringResource(titleId)) })
			}
		}
		Text(stringResource(WAYS_OUT.first { it.first == state.door }.third), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = colors.onSurfaceVariant,
			style = MaterialTheme.typography.bodyMedium)
		when (state.door) {
			Door.OPEN -> if (state.vpn != VpnCover.NONE) {
				Text(stringResource(if (state.vpn == VpnCover.PART) R.string.mine_privacy_vpn_open_part else R.string.mine_privacy_vpn_open),
					Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
			}
			Door.TOR -> TorState(page.tor, page::renewTor)
			Door.VPN -> if (state.hasLooked) {
				WayState(state.noWay == null, R.string.mine_privacy_vpn_on, if (state.vpn == VpnCover.PART) R.string.mine_privacy_vpn_part else R.string.mine_privacy_vpn_off,
					R.string.mine_door_vpn_settings, page::openVpnSettings)
			}
			Door.SHUT -> Unit
		}
		for (note in when (state.door) {
			Door.TOR -> listOf(R.string.mine_privacy_tor_away, R.string.mine_privacy_way_limits)
			Door.VPN -> listOfNotNull(R.string.mine_privacy_vpn_names.takeIf { state.vpn == VpnCover.NO_NAMES }, R.string.mine_privacy_way_limits)
			else -> emptyList()
		}) {
			Text(stringResource(note), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		}
		if (state.door == Door.TOR) {
			TorRights(page::openTorPage)
		}
	}
}

/** How far Tor is, and what one can do about it. */
@Composable
private fun TorState(news: TorNews, onRenew: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val percent = news.percent
	Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		when (news.stage) {
			TorStage.OFF, TorStage.CONNECTS -> if (percent == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
				else CircularProgressIndicator({ percent / 100f }, Modifier.size(20.dp), strokeWidth = 2.dp)
			TorStage.READY -> Icon(painterResource(R.drawable.mine_ic_check), null, Modifier.size(20.dp), tint = colors.primary)
			TorStage.STUCK, TorStage.OFFLINE, TorStage.FAILED -> Icon(painterResource(R.drawable.mine_ic_alert), null, Modifier.size(20.dp), tint = colors.error)
		}
		Text(when (news.stage) {
			TorStage.OFF, TorStage.CONNECTS -> if (percent == null) stringResource(R.string.mine_privacy_tor_connects) else stringResource(R.string.mine_privacy_tor_comes, percent)
			TorStage.READY -> stringResource(R.string.mine_privacy_tor_on)
			TorStage.STUCK -> stringResource(R.string.mine_privacy_tor_stuck)
			TorStage.OFFLINE -> stringResource(R.string.mine_privacy_tor_offline)
			TorStage.FAILED -> stringResource(R.string.mine_privacy_tor_off)
		}, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
		when (news.stage) {
			TorStage.READY -> TextButton(onClick = onRenew) { Text(stringResource(R.string.mine_privacy_tor_renew)) }
			TorStage.STUCK, TorStage.FAILED -> TextButton(onClick = onRenew) { Text(stringResource(R.string.mine_privacy_tor_again)) }
			else -> Unit
		}
	}
}

/** Who made it, and on what terms the app has it. */
@Composable
private fun TorRights(onPage: () -> Unit) {
	var isOpen by remember { mutableStateOf(false) }
	Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
		Text(stringResource(R.string.mine_privacy_tor_rights), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
		Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
			LinkText(stringResource(R.string.mine_privacy_tor_page), onPage)
			LinkText(stringResource(R.string.mine_privacy_tor_licences)) { isOpen = true }
		}
	}
	if (isOpen) {
		val context = LocalContext.current
		val parts by produceState(emptyList<String>()) {
			value = withContext(Dispatchers.IO) { context.resources.openRawResource(R.raw.mine_tor_licences).bufferedReader().use { it.readText() } }.split(Regex("\n{2,}"))
		}
		AlertDialog(
			onDismissRequest = { isOpen = false },
			title = { Text(stringResource(R.string.mine_privacy_tor_licences)) },
			text = {
				LazyColumn {
					items(parts.size) { index -> Text(parts[index], Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodySmall) }
				}
			},
			confirmButton = { TextButton(onClick = { isOpen = false }) { Text(stringResource(R.string.shared_string_close)) } },
			containerColor = MaterialTheme.colorScheme.surface
		)
	}
}

/** Whether the VPN is there, and where one turns it on or off. */
@Composable
private fun WayState(isThere: Boolean, @StringRes thereId: Int, @StringRes goneId: Int, @StringRes actionId: Int, onAct: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(if (isThere) R.drawable.mine_ic_check else R.drawable.mine_ic_alert), null, Modifier.size(20.dp), tint = if (isThere) colors.primary else colors.error)
		Text(stringResource(if (isThere) thereId else goneId), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
		TextButton(onClick = onAct) { Text(stringResource(actionId)) }
	}
}

@Composable
private fun GroupTitle(@StringRes titleId: Int, @StringRes aboutId: Int? = null) {
	Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
		Text(stringResource(titleId), Modifier.semantics { heading() }, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
		if (aboutId != null) {
			Text(stringResource(aboutId), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		}
	}
}

/** What a service is asked for, who it is, how often it was asked and what it gets, with its switch. A tap tells the rest. */
@Composable
private fun ServiceRow(service: AskedService, page: PrivacyPage) {
	val state = page.state
	val colors = MaterialTheme.colorScheme
	val name = stringResource(service.title)
	val purposes = remember(service) { Purpose.of(service) }
	val asked = state.asked[service]
	val isWhole = state.unfolded == service
	val more = stringResource(if (isWhole) R.string.mine_privacy_fold else R.string.mine_privacy_unfold, name)
	Column(Modifier.fillMaxWidth().clickable(onClickLabel = more) { state.unfolded = if (isWhole) null else service }.padding(horizontal = 16.dp, vertical = 10.dp)) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f)) {
				Text(stringResource(service.purpose), style = MaterialTheme.typography.bodyLarge)
				Text(name + " · " + if (purposes.isEmpty() && !page.hasKey(service)) stringResource(R.string.mine_privacy_no_key) else askedText(asked, state.forgottenAt),
					color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
				if (service in state.turnedAway) {
					Text(stringResource(if (service == AskedService.TFL) R.string.mine_privacy_tfl_away else R.string.mine_privacy_away), color = colors.error,
						style = MaterialTheme.typography.bodyMedium)
				}
			}
			Spacer(Modifier.width(16.dp))
			if (purposes.isEmpty()) {
				TextButton(onClick = { page.askKey(service) }) { Text(stringResource(R.string.mine_privacy_key)) }
			} else {
				// All that it is asked for. Below, each of these has its own
				Switch(checked = purposes.any { it in state.on }, onCheckedChange = { page.set(purposes, it) }, modifier = Modifier.semantics { contentDescription = name })
			}
		}
		Text(stringResource(service.gets), Modifier.padding(top = 4.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		if (isWhole) {
			if (purposes.size > 1) {
				for (purpose in purposes) {
					PurposeRow(purpose, purpose in state.on) { page.set(listOf(purpose), it) }
				}
			}
			Told(R.string.mine_privacy_who, stringResource(service.who))
			Told(R.string.mine_privacy_keeps, stringResource(service.keeps))
			LinkText(stringResource(R.string.mine_privacy_policy)) { page.openPolicy(service) }
			Told(R.string.mine_privacy_without, stringResource(service.without))
			Questions(asked)
		}
		LinkText(more) { state.unfolded = if (isWhole) null else service }
	}
}

/** One of several things that a service is asked for. */
@Composable
private fun PurposeRow(purpose: Purpose, isOn: Boolean, set: (Boolean) -> Unit) {
	Row(Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = set).heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(stringResource(purpose.title), Modifier.weight(1f).padding(end = 16.dp), style = MaterialTheme.typography.bodyMedium)
		// The whole row is the switch
		Switch(checked = isOn, onCheckedChange = null)
	}
}

@Composable
private fun Told(@StringRes labelId: Int, text: String) {
	Text(stringResource(labelId), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
	Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
	Text(text, Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
}

/** Addresses have a plus for a space, and other signs by their numbers. */
private fun readable(text: String): String = Uri.decode(text.replace('+', ' '))

/** What went out last, as it was, but for the keys. */
@Composable
private fun Questions(asked: AskedServer?) {
	val questions = asked?.questions.orEmpty()
	if (questions.isEmpty()) {
		return
	}
	var isAll by remember { mutableStateOf(false) }
	val time = DateFormat.getTimeFormat(LocalContext.current)
	Text(stringResource(R.string.mine_privacy_questions), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
	for (question in if (isAll) questions else questions.take(FEW_QUESTIONS)) {
		var isWhole by remember(question) { mutableStateOf(false) }
		Text(time.format(Date(question.at)) + "  " + readable(question.text), Modifier.fillMaxWidth().clickable { isWhole = !isWhole }.padding(vertical = 4.dp),
			color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = if (isWhole) Int.MAX_VALUE else FEW_LINES, overflow = TextOverflow.Ellipsis)
	}
	if (!isAll && questions.size > FEW_QUESTIONS) {
		LinkText(stringResource(R.string.mine_privacy_all_questions, questions.size)) { isAll = true }
	}
}

@Composable
private fun askedText(asked: AskedServer?, forgottenAt: Long): String {
	val time = DateFormat.getTimeFormat(LocalContext.current)
	return when {
		asked != null -> pluralStringResource(R.plurals.mine_privacy_asked, asked.times, asked.times, time.format(Date(asked.lastAt)))
		forgottenAt > 0 -> stringResource(R.string.mine_privacy_not_asked_since, time.format(Date(forgottenAt)))
		else -> stringResource(R.string.mine_privacy_not_asked)
	}
}

/** A server that is none of those services. */
@Composable
private fun OtherRow(server: AskedServer) {
	Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
		Text(server.name, style = MaterialTheme.typography.bodyLarge)
		Text(askedText(server, 0), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		Questions(server)
	}
}

/** What stays on the phone and tells of somebody, and how it is deleted. */
@Composable
private fun OnPhone(page: PrivacyPage) {
	val state = page.state
	Column(Modifier.fillMaxWidth()) {
		HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
		GroupTitle(R.string.mine_privacy_here)
		ActRow(R.drawable.mine_ic_history, R.string.mine_privacy_history, R.string.mine_privacy_history_about, page::openHistory)
		ActRow(R.drawable.mine_ic_delete, R.string.mine_privacy_forget, when (state.pieces) {
			null, PrivacyState.Pieces.ASKED -> R.string.mine_privacy_forget_about
			PrivacyState.Pieces.GOING -> R.string.mine_privacy_forgetting
			PrivacyState.Pieces.GONE -> R.string.mine_privacy_forgotten
			PrivacyState.Pieces.FAILED -> R.string.mine_privacy_forget_failed
		}) {
			if (state.pieces != PrivacyState.Pieces.GOING) {
				state.pieces = PrivacyState.Pieces.ASKED
			}
		}
		ActRow(R.drawable.mine_ic_close, R.string.mine_privacy_clear, R.string.mine_privacy_clear_about, page::forgetQuestions)
	}
	if (state.pieces == PrivacyState.Pieces.ASKED) {
		AlertDialog(
			onDismissRequest = { state.pieces = null },
			title = { Text(stringResource(R.string.mine_privacy_forget)) },
			text = { Text(stringResource(R.string.mine_privacy_forget_ask), style = MaterialTheme.typography.bodyMedium) },
			confirmButton = { TextButton(onClick = page::forgetPieces) { Text(stringResource(R.string.mine_privacy_forget_do)) } },
			dismissButton = { TextButton(onClick = { state.pieces = null }) { Text(stringResource(R.string.shared_string_cancel)) } },
			containerColor = MaterialTheme.colorScheme.surface
		)
	}
}

@Composable
private fun ActRow(@DrawableRes iconId: Int, @StringRes titleId: Int, @StringRes aboutId: Int, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		Column(Modifier.weight(1f).padding(start = 24.dp)) {
			Text(stringResource(titleId), style = MaterialTheme.typography.bodyLarge)
			Text(stringResource(aboutId), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		}
	}
}
