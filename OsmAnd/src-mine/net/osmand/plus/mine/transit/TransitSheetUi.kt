package net.osmand.plus.mine.transit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.map.RisingSheetUi
import net.osmand.plus.mine.map.SheetButton
import net.osmand.plus.mine.map.SheetHandle

/** The page that is on top of the [TransitSheet], and at the foot of the screen what the journey can make of it. */
@Composable
internal fun TransitSheetUi(sheet: TransitSheet) {
	val page = sheet.page
	val taken = (page as? RunPage)?.takeIf(sheet::canTake)
	val take: @Composable () -> Unit = { taken?.let { TakeFoot(sheet, it) } }
	RisingSheetUi(sheet.sheet, sheet.night, LOW, covered = sheet.covered, foot = if (taken == null) null else take, head = {
		Column(Modifier.fillMaxWidth()) {
			SheetHandle(Modifier.align(Alignment.CenterHorizontally))
			key(page) {
				when (page) {
					is RunPage -> RunHead(sheet, page)
					is BoardPage -> BoardHead(sheet, page)
					is LinePage -> LineHead(sheet, page)
					is StatesPage -> StatesHead(sheet)
					null -> Unit
				}
			}
			HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
		}
	}) { below ->
		val free = if (taken == null) below else below + TAKE_FOOT
		key(page) {
			when (page) {
				is RunPage -> RunRows(sheet, page, free)
				is BoardPage -> BoardRows(sheet, page, free)
				is LinePage -> LineRows(sheet, page, free)
				is StatesPage -> StatesRows(sheet, page, free)
				null -> Unit
			}
		}
	}
}

/** What the page is about, with the way back to the one before it and the way out of all of them. [about] stands under it, after a [badge] that is too long for the title. */
@Composable
internal fun PageTitle(sheet: TransitSheet, about: String?, badge: (@Composable () -> Unit)? = null, title: @Composable RowScope.() -> Unit) {
	val start = if (sheet.isBehind) BESIDE_BACK else SIDE
	Row(Modifier.fillMaxWidth().padding(start = if (sheet.isBehind) 6.dp else SIDE, end = SIDE - 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
		if (sheet.isBehind) {
			IconButton(onClick = sheet::back) { Icon(painterResource(R.drawable.mine_ic_back), stringResource(R.string.mine_back), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
		}
		title()
		SheetButton(R.drawable.mine_ic_close, stringResource(R.string.mine_close), sheet::close)
	}
	if (!about.isNullOrEmpty()) {
		Row(Modifier.padding(start = start, end = SIDE, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
			if (badge != null) {
				badge()
				Spacer(Modifier.width(8.dp))
			}
			Text(about, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** Until the first answer is there. */
@Composable
internal fun Waiting(modifier: Modifier = Modifier) {
	Box(modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.CenterStart) {
		CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
	}
}

/** Who told what is on the page, and how old that is. */
@Composable
internal fun PageFoot(sheet: TransitSheet, page: TransitPage, services: List<TransitService>) {
	if (page.toldAt > 0) {
		Age(page.toldAt, sheet.now, Modifier.padding(start = SIDE, end = SIDE, top = 10.dp))
	}
	Credit(services)
}

/** What shows of a page when the sheet is low: the handle, what it is about, and from where one looks. */
private val LOW = 82.dp
/** Where the words begin beside the arrow back. */
private val BESIDE_BACK = 54.dp
