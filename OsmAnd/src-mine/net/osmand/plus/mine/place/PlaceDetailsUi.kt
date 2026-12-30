package net.osmand.plus.mine.place

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.saved.PlaceDialog
import net.osmand.plus.mine.saved.SavedIn
import net.osmand.plus.mine.saved.SavedList
import net.osmand.plus.mine.search.TintedIcon

private val PHOTO_HEIGHT = 176.dp
private val PHOTO_SHAPE = RoundedCornerShape(12.dp)
/** How many lines of the text show until it is tapped. */
private const val FEW_LINES = 3

/** The details of a place, from its photos down to the way to OsmAnd's rows. */
@Composable
fun PlaceDetailsUi(sheet: PlaceSheet) {
	val state = sheet.state
	LaunchedEffect(state.returns) { state.readHours() }
	LaunchedEffect(state.seen) {
		if (state.seen) {
			state.load()
			// Nothing came, and there is nothing else to say: OsmAnd's rows then
			if (state.isEmpty && !state.more) {
				sheet.toggleRows()
			}
		}
	}
	var height by remember { mutableIntStateOf(0) }
	CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
		Details(sheet, Modifier.onSizeChanged {
			// The sheet measures itself when it opens; from then on it wants to be told
			if (height != 0 && height != it.height) {
				sheet.onLaidOut()
			}
			height = it.height
		})
	}
	val shown = state.article?.photos.orEmpty()
	state.viewed?.takeIf { it in shown.indices }?.let { first ->
		PhotoViewer(shown, first, state.wikipedia, sheet::openPage) { state.viewed = null }
	}
}

@Composable
private fun Details(sheet: PlaceSheet, modifier: Modifier) {
	val state = sheet.state
	Column(modifier.fillMaxWidth().padding(top = 4.dp)) {
		val photos = state.article?.photos
		if (!state.asked || !photos.isNullOrEmpty()) {
			Photos(state, photos)
		}
		if (state.text.isNotEmpty()) {
			About(sheet)
		}
		state.lists.forEach { ListRow(it, sheet) }
		if (state.note.isNotEmpty()) {
			DetailRow(R.drawable.mine_ic_note, onCopy = { sheet.copy(state.note) }) { Text(state.note) }
		}
		if (state.address.isNotEmpty()) {
			DetailRow(R.drawable.mine_ic_pin, sheet::showOnMap, { sheet.copy(state.address) }) {
				Text(state.address)
			}
		}
		if (state.hours.isNotEmpty()) {
			Hours(state)
		}
		if (state.site.isNotEmpty()) {
			DetailRow(R.drawable.mine_ic_globe, { sheet.openPage(state.site) }, { sheet.copy(state.site) }) {
				Text(state.site.substringAfter("://").removePrefix("www.").trimEnd('/'), maxLines = 1,
					overflow = TextOverflow.Ellipsis)
			}
		}
		if (state.phone.isNotEmpty()) {
			DetailRow(R.drawable.mine_ic_call, sheet::call, { sheet.copy(state.phone) }) { Text(state.phone) }
		}
		if (state.facts.isNotEmpty()) {
			Facts(state.facts)
		}
		HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
		DetailRow(R.drawable.mine_ic_info, sheet::toggleRows, unfolded = state.more) {
			Text(stringResource(R.string.mine_place_more))
		}
	}
}

/** Photos side by side. [photos] is null until it is known which there are. */
@Composable
private fun Photos(state: PlaceState, photos: List<PlacePhoto>?) {
	val back = MaterialTheme.colorScheme.surfaceVariant
	LazyRow(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(PHOTO_HEIGHT),
		contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		if (photos == null) {
			items(3) { Box(Modifier.size(PHOTO_HEIGHT).clip(PHOTO_SHAPE).background(back)) }
			return@LazyRow
		}
		itemsIndexed(photos) { index, photo ->
			Picture(state.wikipedia, photo.small, stringResource(R.string.mine_place_photo, index + 1),
				Modifier.height(PHOTO_HEIGHT).width(PHOTO_HEIGHT * photo.shape.coerceIn(0.66f, 1.7f)).clip(PHOTO_SHAPE)
					.background(back).clickable { state.viewed = index }, ContentScale.Crop)
		}
	}
}

/** A picture from the network, which comes up softly once it is there. */
@Composable
fun Picture(wikipedia: Wikipedia, address: String, says: String, modifier: Modifier, scale: ContentScale) {
	var picture by remember(address) { mutableStateOf(wikipedia.knownPicture(address)) }
	LaunchedEffect(address) {
		if (picture == null) {
			picture = wikipedia.picture(address)
		}
	}
	val strength by animateFloatAsState(if (picture != null) 1f else 0f, tween(200), label = "picture")
	Box(modifier) {
		picture?.let { Image(it, says, Modifier.matchParentSize().alpha(strength), contentScale = scale) }
	}
}

/** What the place is, and where that is from. */
@Composable
private fun About(sheet: PlaceSheet) {
	val state = sheet.state
	val colors = MaterialTheme.colorScheme
	var whole by remember { mutableStateOf(false) }
	Text(state.text, Modifier.fillMaxWidth().clickable { whole = !whole }.padding(horizontal = 16.dp, vertical = 6.dp),
		style = MaterialTheme.typography.bodyMedium, maxLines = if (whole) Int.MAX_VALUE else FEW_LINES,
		overflow = TextOverflow.Ellipsis)
	if (state.article?.address != null && state.article?.text?.isNotEmpty() == true) {
		// The licence of its articles asks for the source
		Text(stringResource(R.string.mine_place_wikipedia), Modifier.clickable(onClick = sheet::openArticle)
			.padding(horizontal = 16.dp, vertical = 8.dp), color = colors.primary, style = MaterialTheme.typography.labelLarge)
	}
}

/** Whether it is open and until when; a tap opens the week. */
@Composable
private fun Hours(state: PlaceState) {
	val week = state.week
	if (week == null) {
		// The rules themselves where they cannot be read, or are nothing but words: "by appointment"
		DetailRow(R.drawable.mine_ic_clock) { Text(if (state.hoursRead) state.hours.removeSurrounding("\"") else "") }
		return
	}
	DetailRow(R.drawable.mine_ic_clock, { state.weekOpen = !state.weekOpen }, unfolded = state.weekOpen) {
		Column {
			Text(if (state.hasOurTime) hoursText(week.now.isOpen, week.now.next) else AnnotatedString(stringResource(R.string.mine_place_hours)))
			week.days.first().holiday?.takeIf { state.hasOurTime && !state.weekOpen }?.let { HolidayText(it) }
		}
	}
	if (state.weekOpen) {
		Column(Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp, bottom = 8.dp)) {
			week.days.forEachIndexed { index, day ->
				val weight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal
				Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
					Text(day.name, Modifier.width(120.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = weight)
					Column(Modifier.weight(1f)) {
						Text(day.hours, style = MaterialTheme.typography.bodyMedium, fontWeight = weight)
						day.holiday?.let { HolidayText(it) }
					}
				}
			}
			week.remarks.forEach { Text(it, Modifier.padding(vertical = 5.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
		}
	}
}

/** What the place offers and what it lacks, one after the other as the width allows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(facts: List<PlaceFact>) {
	val colors = MaterialTheme.colorScheme
	FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
		horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
		for (fact in facts) {
			Row(verticalAlignment = Alignment.CenterVertically) {
				val (iconId, tint) = when (fact.mark) {
					PlaceFact.Mark.HAS -> R.drawable.mine_ic_check to colorResource(R.color.text_color_positive)
					PlaceFact.Mark.LACKS -> R.drawable.mine_ic_close to colors.onSurfaceVariant
					PlaceFact.Mark.SAYS -> R.drawable.mine_ic_info to colors.onSurfaceVariant
				}
				Icon(painterResource(iconId), null, Modifier.size(18.dp), tint = tint)
				Spacer(Modifier.width(6.dp))
				Text(fact.text, style = MaterialTheme.typography.bodyMedium)
			}
		}
	}
}

/** The sign of a list of saved places, in the list's own colour as on the map. */
@Composable
private fun ListSign(list: SavedList) {
	val context = LocalContext.current
	TintedIcon(remember(list.icon) { PlaceGlyphs.of(context).of(list.icon)?.asDrawable() }, Color(list.colour), 24.dp)
}

/** One of the lists that the place is in, with what was written about it there. A tap opens the list. */
@Composable
private fun ListRow(saved: SavedIn, sheet: PlaceSheet) {
	var isWriting by remember { mutableStateOf(false) }
	val list = saved.list
	val note = saved.note
	Row(verticalAlignment = Alignment.CenterVertically) {
		Box(Modifier.weight(1f)) {
			DetailRow({ ListSign(list) }, if (sheet.takesList) ({ sheet.openList(list) }) else null, if (note.isEmpty()) null else ({ sheet.copy(note) })) {
				Column {
					Text(stringResource(R.string.mine_place_in_list, list.name))
					if (note.isNotEmpty()) {
						Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
					}
				}
			}
		}
		IconButton(onClick = { isWriting = true }, Modifier.padding(end = 4.dp)) {
			Icon(painterResource(R.drawable.mine_ic_edit), stringResource(R.string.mine_saved_describe), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
	if (isWriting) {
		PlaceDialog(saved.point, { name, words ->
			isWriting = false
			sheet.describe(saved, name, words)
		}) { isWriting = false }
	}
}

/** One line of the details. [unfolded]: whether what a tap opens is open; null for a line that opens nothing. */
@Composable
internal fun DetailRow(@DrawableRes iconId: Int, onClick: (() -> Unit)? = null, onCopy: (() -> Unit)? = null, unfolded: Boolean? = null, text: @Composable () -> Unit) =
	DetailRow({ Icon(painterResource(iconId), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary) }, onClick, onCopy, unfolded, text)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailRow(sign: @Composable () -> Unit, onClick: (() -> Unit)?, onCopy: (() -> Unit)?, unfolded: Boolean? = null, text: @Composable () -> Unit) {
	val colors = MaterialTheme.colorScheme
	// What a tap does nothing on does not answer to one either
	val touch = when {
		onClick != null -> Modifier.combinedClickable(onLongClick = onCopy, onClick = onClick)
		onCopy != null -> Modifier.combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = onCopy, onClick = {})
		else -> Modifier
	}
	Row(Modifier.fillMaxWidth().then(touch).heightIn(min = 52.dp)
		.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
		sign()
		Spacer(Modifier.width(24.dp))
		Box(Modifier.weight(1f)) { text() }
		if (unfolded != null) {
			Icon(painterResource(if (unfolded) R.drawable.mine_ic_up else R.drawable.mine_ic_down), null,
				Modifier.size(24.dp), tint = colors.onSurfaceVariant)
		}
	}
}
