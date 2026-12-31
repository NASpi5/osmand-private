package net.osmand.plus.mine.search

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.osmand.plus.R
import net.osmand.plus.mine.directions.timeColor
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.map.BAR_HEIGHT
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.searchStyle
import net.osmand.plus.mine.privacy.noConnectionText
import net.osmand.plus.mine.transit.LineTitle
import net.osmand.plus.mine.transit.NamedLine
import net.osmand.plus.mine.transit.TransitLine
import net.osmand.plus.mine.transit.modeIcon
import net.osmand.plus.routepreparationmenu.data.PointType
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult

@Composable
fun SearchPageUi(page: SearchPage) {
	val state = page.state
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime)
	MineTheme(state.night) {
		AnimatedVisibility(
			visible = state.open,
			enter = fadeIn(tween(120)) + slideInVertically(tween(200)) { it / 30 },
			exit = fadeOut(tween(120))
		) {
			Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
				Column(Modifier.windowInsetsPadding(insets)) {
					val history = state.history
					if (history != null) HistoryPage(page, history) else FieldAndRows(page)
				}
				state.removing?.let { RemoveDialog(it, page) }
			}
		}
	}
}

@Composable
private fun FieldAndRows(page: SearchPage) {
	val state = page.state
	val way = state.newWay
	if (way != null && !page.isTyping) NewWayHead(page, way) else SearchField(page)
	Box(Modifier.fillMaxWidth().height(2.dp)) {
		if (state.searching) {
			LinearProgressIndicator(Modifier.fillMaxSize())
		}
	}
	if (state.text.text.isBlank()) Suggestions(page) else Results(page)
}

/** A long press on a place looked for before takes it out of the list, once that is confirmed. */
@Composable
private fun RemoveDialog(recent: Recent, page: SearchPage) {
	AlertDialog(
		onDismissRequest = { page.askToRemove(null) },
		title = { Text(recent.name) },
		text = { Text(stringResource(R.string.mine_recent_remove)) },
		confirmButton = {
			TextButton(onClick = { page.remove(recent) }) { Text(stringResource(R.string.mine_recent_remove_yes)) }
		},
		dismissButton = {
			TextButton(onClick = { page.askToRemove(null) }) { Text(stringResource(R.string.shared_string_cancel)) }
		}
	)
}

@Composable
private fun SearchField(page: SearchPage) {
	val colors = MaterialTheme.colorScheme
	Surface(
		modifier = Modifier
			.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)
			.fillMaxWidth()
			.height(BAR_HEIGHT),
		shape = CircleShape,
		color = colors.surface,
		border = BorderStroke(1.dp, colors.outlineVariant)
	) {
		Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			BackArrow(page)
			Input(page)
		}
	}
}

@Composable
internal fun BackArrow(page: SearchPage) {
	IconButton(onClick = { page.back() }) {
		Icon(painterResource(R.drawable.mine_ic_back), stringResource(R.string.mine_back),
			tint = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

/** The text that is typed, with the microphone or the cross after it. */
@Composable
private fun RowScope.Input(page: SearchPage) {
	val colors = MaterialTheme.colorScheme
	val text = page.state.text
	val focus = remember { FocusRequester() }
	val keyboard = LocalSoftwareKeyboardController.current
	var focused by remember { mutableStateOf(false) }
	LaunchedEffect(Unit) {
		// What the user types must land here: keys that reach the map open OsmAnd's own search instead.
		// A request made before the page is laid out over the map can come to nothing, so try again
		repeat(FOCUS_TRIES) {
			withFrameNanos { }
			focus.requestFocus()
			keyboard?.show()
			delay(FOCUS_CHECK_MS)
			if (focused) {
				return@LaunchedEffect
			}
		}
	}
	val isEmpty = text.text.isEmpty()
	// A screen reader does not see the words that lie under an empty field. "Search here" is said of the map's bar already
	val hint = page.hint()
	val label = if (hint == stringResource(R.string.mine_search_here)) stringResource(R.string.mine_search_field) else hint
	Box(Modifier.weight(1f).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
		if (isEmpty) {
			Text(hint, color = colors.onSurfaceVariant, style = searchStyle)
		}
		BasicTextField(
			value = text,
			onValueChange = page::onTextEdited,
			modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused }
				.semantics { if (isEmpty) contentDescription = label },
			textStyle = searchStyle.copy(color = colors.onSurface),
			keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
			keyboardActions = KeyboardActions(onSearch = { page.submit() }),
			singleLine = true,
			cursorBrush = SolidColor(colors.primary)
		)
	}
	if (text.text.isEmpty() && page.voice.isThere) {
		IconButton(onClick = page.voice::listen) {
			Icon(painterResource(R.drawable.mine_ic_microphone), stringResource(R.string.mine_voice_search), tint = colors.primary)
		}
	}
	if (text.text.isNotEmpty()) {
		IconButton(onClick = {
			page.setText("")
			focus.requestFocus()
			keyboard?.show()
		}) {
			Icon(painterResource(R.drawable.mine_ic_close), stringResource(R.string.mine_clear), tint = colors.onSurfaceVariant)
		}
	}
}

/**
 * Before anything is typed: the car that was left somewhere, home, work and what was searched before, or if that is next to nothing, what
 * people look for. For a point of a route, as in Google Maps: the phone's location, a spot chosen on the map, home and work, and the places
 * looked at or gone to before.
 */
@Composable
private fun Suggestions(page: SearchPage) {
	val state = page.state
	val routePoint = state.routePoint
	// Without a place they are set from here. Neither can be the other
	val shortcuts = if (routePoint == PointType.HOME || routePoint == PointType.WORK) emptyList() else state.shortcuts
	val isPoint = routePoint != null && state.choosing == null
	val myLocation = remember(state.open, routePoint) { page.offersMyLocation() }
	val lines = remember(state.open, page.isChoosing) { page.rowOfLines() }
	// What is chosen is a place: a type of places looked at before is none
	val recents = remember(state.recents, page.isChoosing) {
		if (page.isChoosing) state.recents.filter { page.isPlace(it.result) } else state.recents
	}
	LazyColumn(Modifier.fillMaxSize()) {
		state.car?.takeIf { page.offersCar }?.let { car -> item { CarCard(car, page) } }
		if (isPoint) {
			if (myLocation) {
				item {
					ActionRow(R.drawable.mine_ic_location, stringResource(R.string.mine_your_location)) {
						page.chooseMyLocation()
					}
				}
			}
			item {
				ActionRow(R.drawable.mine_ic_map, stringResource(R.string.mine_choose_on_map)) {
					page.chooseOnMap()
				}
			}
		}
		// What one stops for, as the search on a trip has it: its places along the route come up as if it had been typed
		val onWay = page.kindsOnWay()
		if (onWay.isNotEmpty()) {
			item {
				Row(
					modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = SIGNS, end = 16.dp, top = 4.dp, bottom = 4.dp),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					onWay.forEach { kind -> AssistChip(onClick = { page.setText(kind.title) }, label = { Text(kind.title) }) }
				}
			}
		}
		if (state.choosing == null && shortcuts.isNotEmpty()) {
			item { Shortcuts(shortcuts, page) }
		}
		if (recents.isNotEmpty()) {
			item { RowsHead(stringResource(R.string.mine_recent)) }
			items(if (page.isChoosing) recents else recents.take(SOME_RECENTS)) { RecentRow(it, page) }
			if (recents.size > SOME_RECENTS && !page.isChoosing) {
				item { ActionRow(R.drawable.mine_ic_history, stringResource(R.string.mine_history_all), page::openHistory) }
			}
		}
		if (state.isHistoryRead && recents.size <= FEW_RECENTS) {
			items(page.firstKinds()) { ResultRow(it.result, page, it.text) }
		}
		lines?.let { row -> item { ResultRow(row.result, page, row.text, row.icon) } }
		if (routePoint == null && state.newWay == null) {
			item {
				ActionRow(R.drawable.mine_ic_list, stringResource(R.string.mine_more_search_options)) {
					page.openFullSearch()
				}
			}
		}
	}
}

/** Over rows that belong together. */
@Composable
internal fun RowsHead(text: String) = Text(text, Modifier.padding(start = SIGNS, end = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
	style = MaterialTheme.typography.titleSmall)

@Composable
internal fun RecentRow(recent: Recent, page: SearchPage) =
	ResultRow(recent.result, page, page.describe(recent), R.drawable.mine_ic_history, onLongClick = { page.askToRemove(recent) })

/** A tap leads back to it, and the pen opens its sheet: from there it can be moved, or forgotten. */
@Composable
private fun CarCard(car: ParkedCar, page: SearchPage) {
	val colors = MaterialTheme.colorScheme
	Column {
		Row(Modifier.fillMaxWidth().clickable { page.go(car.shortcut) }.heightIn(min = 72.dp).padding(start = SIGNS, end = 4.dp),
			verticalAlignment = Alignment.CenterVertically) {
			Box(Modifier.size(SIGN).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(car.shortcut.iconId), null, Modifier.size(20.dp), tint = colors.onPrimary)
			}
			Column(Modifier.weight(1f).padding(start = AFTER_SIGN)) {
				Text(car.shortcut.title, style = MaterialTheme.typography.bodyLarge)
				if (car.text.isNotEmpty()) {
					Text(car.text, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			if (!page.isChoosing) {
				IconButton(onClick = { page.open(car.shortcut) }) {
					Icon(painterResource(R.drawable.mine_ic_edit), stringResource(R.string.mine_car_change), tint = colors.onSurfaceVariant)
				}
			}
		}
		Box(Modifier.fillMaxWidth().height(8.dp).background(colors.surfaceVariant))
	}
}

/** Home and work side by side, set off from what was searched before. */
@Composable
private fun Shortcuts(shortcuts: List<Shortcut>, page: SearchPage) {
	val colors = MaterialTheme.colorScheme
	Column {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
			shortcuts.forEachIndexed { index, shortcut ->
				if (index > 0) {
					VerticalDivider(Modifier.height(40.dp), color = colors.outlineVariant)
				}
				ShortcutCard(shortcut, page, Modifier.weight(1f))
			}
		}
		Box(Modifier.fillMaxWidth().height(8.dp).background(colors.surfaceVariant))
	}
}

/** Its second line: how long the drive there takes, in the colour of the traffic if that is known, else the address. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutCard(shortcut: Shortcut, page: SearchPage, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val drive = if (page.tellsDrives && shortcut.point != null) page.drives.all[shortcut.type] else null
	val time = drive?.let { tripTime(LocalContext.current, it.seconds) }
	val address = if (shortcut.point == null) stringResource(R.string.mine_set_location) else shortcut.point.address.orEmpty()
	val said = time?.let { stringResource(R.string.mine_shortcut_drive, it) }
	val hasSheet = shortcut.point != null && !page.isChoosing
	Row(
		modifier.heightIn(min = 64.dp)
			.combinedClickable(
				onLongClickLabel = if (hasSheet) stringResource(R.string.mine_shortcut_place) else null,
				onLongClick = if (hasSheet) ({ page.open(shortcut) }) else null,
				onClick = { page.go(shortcut) })
			.padding(start = SIGNS, end = 10.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Box(Modifier.size(SIGN).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
			Icon(painterResource(shortcut.iconId), null, Modifier.size(20.dp), tint = colors.primary)
		}
		Column(Modifier.padding(start = AFTER_SIGN)) {
			Text(shortcut.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			val line = time ?: address
			if (line.isNotEmpty()) {
				Text(line, Modifier.semantics { if (said != null) contentDescription = said }, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					color = if (drive?.load == null) colors.onSurfaceVariant else colorResource(timeColor(drive.load, page.state.night)))
			}
		}
	}
}

@Composable
private fun Results(page: SearchPage) {
	val state = page.state
	val list = rememberLazyListState()
	val keyboard = LocalSoftwareKeyboardController.current
	LaunchedEffect(state.listVersion) { list.scrollToItem(0) }
	LaunchedEffect(list.isScrollInProgress) {
		if (list.isScrollInProgress && list.canScrollBackward) {
			keyboard?.hide()
		}
	}
	val searched = state.corrected ?: state.text.text
	val typed = remember(searched) { wordsOf(searched) }
	// The row on top, if it is a place: one that was found, or one from before
	val lead = remember(state.results, state.quick, state.chain, state.isOld) {
		val first = if (state.quick.isNotEmpty()) state.quick.first().result
			else state.results.firstOrNull()?.takeIf { state.onlineAt > 0 && !state.isOld && (state.chain == null || state.chainAt > 0) }
		first?.takeIf(page::offersWay)
	}
	LazyColumn(Modifier.fillMaxSize(), list) {
		state.start?.let { start -> item { StartRow(start) } }
		items(state.quick) { row ->
			val named = row.result.`object` as? NamedLine
			if (named != null) LineRow(named.line, row.text.detail) { page.open(row.result) }
			else WithWay(row.result, page, row.result === lead) {
				ResultRow(row.result, page, row.text, row.icon, typed) {
					if (row.shortcut != null) page.open(row.shortcut) else page.open(row.result)
				}
			}
		}
		state.corrected?.let { corrected -> item { Corrected(corrected.trim(), state.text.text.trim(), page::searchAsTyped) } }
		// Where the names that were typed end, what the search online has to say
		val named = state.results.take(state.onlineAt)
		val first = if (state.chain == null) emptyList() else named.take(state.chainAt)
		items(first) { PlaceRow(it, page, typed, it === lead) }
		state.chain?.let { chain ->
			item { ResultRow(ResultText(chain.title, stringResource(R.string.mine_see_all), ""), typed) { page.showChain(chain) } }
		}
		items(named.drop(first.size)) { PlaceRow(it, page, typed, it === lead) }
		// Right under the places it is about
		if (page.showsWorldPlaces()) {
			item { Note(stringResource(R.string.mine_world_credit)) }
		}
		if (page.showsOnlinePlaces()) {
			item { Note(stringResource(R.string.mine_online_credit)) }
		}
		if (page.showsPostcode()) {
			item { Note(stringResource(R.string.mine_online_credit_postcode)) }
		}
		if (state.online.canAsk) {
			item {
				ActionRow(R.drawable.mine_ic_globe,
					stringResource(R.string.mine_search_online, state.text.text.trim())) { page.searchOnline() }
			}
		}
		val isNothing = state.results.isEmpty() && state.quick.isEmpty() && !state.searching && state.online != Online.NOTHING
		if (state.online in OUTCOMES && !(isNothing && state.trouble == state.online)) {
			// What Photon has found is from there as well
			item { Note(if (state.online == Online.NOTHING && page.showsOnlinePlaces()) stringResource(R.string.mine_online_nothing_more) else outcomeOf(state.online).orEmpty()) }
		}
		if (!isNothing && (state.onlineAt == 0 || state.corrected != null) && state.trouble != null && state.trouble != state.online) {
			// None of the places has the name, and somebody who may know one that does could not be asked
			item { Note(outcomeOf(state.trouble).orEmpty()) }
		}
		items(state.results.drop(named.size)) { ResultRow(it, page, typed = typed) }
		if (isNothing) {
			item {
				Column(Modifier.padding(horizontal = SIGNS, vertical = 16.dp)) {
					Text(stringResource(R.string.mine_nothing_found), style = MaterialTheme.typography.bodyLarge)
					Text(outcomeOf(state.trouble) ?: stringResource(R.string.mine_nothing_found_try),
						Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
				}
			}
			if (state.routePoint == null) {
				item {
					ActionRow(R.drawable.mine_ic_list, stringResource(R.string.mine_more_search_options)) {
						page.openFullSearch()
					}
				}
			}
		}
	}
}

/** What came of a question to somebody online. Null if it had places, or if none went out. */
@Composable
private fun outcomeOf(online: Online?): String? {
	val text = if (online == null) null else OUTCOMES[online]
	return if (text == null) null else stringResource(if (online == Online.NO_CONNECTION) noConnectionText(LocalContext.current, text) else text)
}

@Composable
private fun PlaceRow(result: SearchResult, page: SearchPage, typed: List<String>, isLead: Boolean) =
	WithWay(result, page, isLead) { ResultRow(result, page, typed = typed) }

/** The [row] of a place. [isLead]: it is the first of all, and one gets there from right under it, or sets out at once. */
@Composable
private fun WithWay(result: SearchResult, page: SearchPage, isLead: Boolean, row: @Composable () -> Unit) {
	Column {
		row()
		if (isLead) {
			// More is found while a finger is on its way. A trip begins without a question, and it should not be one to the place that has just come first
			val since = remember(result.location, result.localeName) { SystemClock.uptimeMillis() }
			fun isSeen() = SystemClock.uptimeMillis() - since > SEEN_MILLIS
			Row(Modifier.padding(start = SIGNS + SIGN + AFTER_SIGN, end = 20.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				Pill(R.drawable.mine_ic_directions, stringResource(R.string.mine_directions)) { if (isSeen()) page.openWay(result) }
				if (page.offersStart(result)) {
					Pill(R.drawable.mine_ic_start, stringResource(R.string.shared_string_control_start)) { if (isSeen()) page.startWay(result) }
				}
			}
		}
	}
}

/** The places are those of a name that is spelled nearly as what was typed. A tap finds what is spelled just like that. */
@Composable
private fun Corrected(name: String, typed: String, onAsTyped: () -> Unit) {
	Column(Modifier.fillMaxWidth().clickable(onClick = onAsTyped).padding(horizontal = SIGNS, vertical = 8.dp)) {
		Text(stringResource(R.string.mine_results_for, name), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
		Text(stringResource(R.string.mine_results_instead, typed), Modifier.padding(top = 2.dp), color = MaterialTheme.colorScheme.primary,
			style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

/** Where a way begins: what is under it is for its end. */
@Composable
private fun StartRow(start: WayStart) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
			Icon(painterResource(R.drawable.mine_ic_from), null, Modifier.size(20.dp), tint = colors.primary)
		}
		Spacer(Modifier.width(12.dp))
		Text(stringResource(if (start.isKnown) R.string.mine_way_from else R.string.mine_way_from_nowhere, start.title),
			color = if (start.isKnown) colors.onSurface else colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
			overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun Note(text: String) {
	Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
		modifier = Modifier.padding(horizontal = SIGNS, vertical = 12.dp))
}

@Composable
private fun ActionRow(@DrawableRes iconId: Int, title: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(
		modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp)
			.padding(horizontal = 16.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
			Icon(painterResource(iconId), null, Modifier.size(22.dp), tint = colors.primary)
		}
		Spacer(Modifier.width(12.dp))
		Text(title, color = colors.primary, style = MaterialTheme.typography.titleSmall, maxLines = 2,
			overflow = TextOverflow.Ellipsis)
	}
}

/** A line of public transport in the colours that it has at its stations. */
@Composable
private fun LineRow(line: TransitLine, about: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
			Box(Modifier.size(SIGN).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(modeIcon(line.mode)), null, Modifier.size(20.dp), tint = colors.primary)
			}
		}
		Column(Modifier.weight(1f).padding(start = 12.dp)) {
			LineTitle(line, 16.sp)
			Text(about, Modifier.padding(top = 2.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

/** [iconId]: 0 for the icon of what was found. [typed]: the words that were typed, which are bold in the name. */
@Composable
private fun ResultRow(result: SearchResult, page: SearchPage, text: ResultText? = null, @DrawableRes iconId: Int = 0,
	typed: List<String> = emptyList(), onLongClick: (() -> Unit)? = null, onClick: () -> Unit = { page.open(result) }) {
	val keyboard = LocalSoftwareKeyboardController.current
	val cost = page.costOf(result)
	val says = remember(result, text, cost) { text ?: page.describe(result) }
	if (page.isAlongRoute) {
		LaunchedEffect(result) { page.askCost(result) }
	}
	val icon = if (iconId == 0 && result.objectType == ObjectType.SUGGESTION) R.drawable.mine_ic_search else iconId
	ResultRow(says, typed, onLongClick, if (!page.takesMore(result, typed.isNotEmpty())) null else {{
		page.fill(result, says.title)
		keyboard?.show()
	}}, isTinted = icon == 0 && isStation(result), icon = { if (icon != 0) RowIcon(icon) else ResultIcon(result, page) }, onClick = onClick)
}

/** [onFill]: an arrow at the end of the row puts its words into the field, to go on from there. [isTinted]: its sign is not one in grey among others. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(text: ResultText, typed: List<String>, onLongClick: (() -> Unit)? = null, onFill: (() -> Unit)? = null, isTinted: Boolean = false,
	icon: @Composable () -> Unit = { RowIcon(R.drawable.mine_ic_search) }, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val title = remember(text, typed) { marked(text.title, typed) }
	Row(
		modifier = Modifier.fillMaxWidth().combinedClickable(onLongClick = onLongClick, onClick = onClick).heightIn(min = 60.dp)
			.padding(horizontal = 16.dp, vertical = 8.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
			Box(Modifier.size(SIGN).background(if (isTinted) colors.secondaryContainer else colors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) { icon() }
			if (text.distance.isNotEmpty()) {
				Text(text.distance, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
					maxLines = 1, modifier = Modifier.padding(top = 2.dp))
			}
		}
		Spacer(Modifier.width(12.dp))
		Column(Modifier.weight(1f)) {
			Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (text.detail.isNotEmpty()) {
				Text(text.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
					maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		if (onFill != null) {
			IconButton(onClick = onFill) {
				Icon(painterResource(R.drawable.mine_ic_fill_in), stringResource(R.string.mine_fill, text.title), Modifier.size(20.dp), tint = colors.onSurfaceVariant)
			}
		}
	}
}

@Composable
private fun RowIcon(@DrawableRes iconId: Int) =
	Icon(painterResource(iconId), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** The name with the letters of it in bold that were typed: "kings" is the beginning of "King's". */
private fun marked(title: String, typed: List<String>): AnnotatedString = buildAnnotatedString {
	append(title)
	for (word in if (typed.isEmpty()) emptySequence() else WORD.findAll(title)) {
		val plain = wordsOf(word.value).joinToString("")
		var left = typed.filter { plain.startsWith(it) }.maxOfOrNull { it.length } ?: continue
		var end = word.range.first
		while (end <= word.range.last && left > 0) {
			if (title[end] !in APOSTROPHES) {
				left--
			}
			end++
		}
		addStyle(SpanStyle(fontWeight = FontWeight.Bold), word.range.first, end)
	}
}

/** The picture for what was found, in our grey, or for a station in our blue. */
@Composable
private fun ResultIcon(result: SearchResult, page: SearchPage) = TintedIcon(remember(result) { page.icon(result) },
	MaterialTheme.colorScheme.run { if (isStation(result)) primary else onSurfaceVariant }, 20.dp)

/** Down the whole page the discs begin at one line, and so do the words after them. */
private val SIGNS = 22.dp
private val SIGN = 36.dp
private val AFTER_SIGN = 18.dp

/** What is said when the search online came to nothing. */
private val OUTCOMES = mapOf(
	Online.NOTHING to R.string.mine_online_nothing,
	Online.NO_CONNECTION to R.string.mine_online_no_connection,
	Online.NO_ANSWER to R.string.mine_online_no_answer
)
/** So many of those before stand on the page. The rest has a page of its own. */
private const val SOME_RECENTS = 10
/** With no more than these there is room for what people look for. */
private const val FEW_RECENTS = 3
private const val APOSTROPHES = "'’ʼ"
private val WORD = Regex("[\\p{L}\\p{M}\\p{N}$APOSTROPHES]+")
/** Since the first place of the list is another one: until then a finger may have been on its way to what was there before. */
private const val SEEN_MILLIS = 500L
private const val FOCUS_TRIES = 5
private const val FOCUS_CHECK_MS = 120L
