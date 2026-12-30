package net.osmand.plus.mine.transit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.RisingSheetUi
import net.osmand.plus.mine.map.SheetButton
import net.osmand.plus.mine.map.SheetHandle
import net.osmand.plus.mine.map.SheetHeight

/**
 * The step of a journey that there is to do now, at the foot of the map: a sign for it, what it is in large, how long and how far, and when one is there. Pulled up
 * there is the page of the journey under it.
 */
@Composable
fun FollowSheetUi(follow: FollowSheet) {
	val step = follow.step ?: return
	val trip = follow.trip
	val app = LocalContext.current.applicationContext as OsmandApplication
	val words = remember { StepWords(app) }
	// All of its head is there when it is low, however much that has to say
	var head by remember { mutableIntStateOf(0) }
	RisingSheetUi(follow.sheet, follow.night, if (head == 0) LOW else with(LocalDensity.current) { head.toDp() }, SEARCH_BAR, head = {
		Head(follow, step, words.of(step.journey, step.progress, step.hitch, trip.to, trip.now), words, Modifier.onSizeChanged { head = it.height })
	}) { below -> WholeJourney(follow, step, below) }
}

@Composable
private fun Head(follow: FollowSheet, step: JourneyTrip.Step, now: StepWords.Words, words: StepWords, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val sheet = follow.sheet
	val trip = follow.trip
	Column(modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClickLabel = stringResource(R.string.mine_follow_journey)) {
		sheet.moveTo(if (sheet.height == SheetHeight.LOW) SheetHeight.HALF else SheetHeight.LOW)
	}.padding(bottom = 14.dp)) {
		SheetHandle(Modifier.align(Alignment.CenterHorizontally))
		Row(Modifier.padding(start = SIDE, end = 12.dp, top = 8.dp)) {
			val fill = now.ride?.let { Color(it.color) } ?: if (now.isHitch) colorOf(Punctuality.LATE) else colors.primary
			val ink = now.ride?.let { Color(TflColors.textOn(it.color)) } ?: colors.onPrimary
			Box(Modifier.padding(top = 4.dp).size(40.dp).background(fill, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(now.icon), null, Modifier.size(24.dp), tint = ink)
			}
			Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
				Text(now.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
					style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading))
				Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
					now.ride?.from?.punctuality?.takeIf { it != Punctuality.PLANNED && step.progress.doing == Doing.WAIT }?.let {
						LiveSign(colorOf(it), Modifier.padding(end = 5.dp))
					}
					Text(now.text, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
				}
				// With something in the way nobody can tell
				if (step.progress.doing != Doing.THERE && step.hitch == null) {
					Text(words.arrival(step.journey, trip.now), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			SheetButton(R.drawable.ic_action_close, stringResource(R.string.mine_follow_end), trip::end)
		}
		step.hitch?.let { hitch ->
			if (!now.isHitch) {
				// It is still ahead
				val about = words.of(hitch, step.journey)
				Box(Modifier.padding(top = 8.dp)) { NoticeCard(Notice(about.title, about.text, Notice.Weight.SEVERE), null) }
			}
			Box(Modifier.padding(start = SIDE, end = SIDE, top = 8.dp)) {
				Pill(R.drawable.ic_action_refresh_dark, stringResource(R.string.mine_follow_anew), filled = true, isBusy = trip.isSearching, onClick = trip::searchAnew)
			}
		}
	}
}

/** The whole journey. While it is out of sight it moves on to where one is, and once it is there only with a new step: somebody may read it. */
@Composable
private fun WholeJourney(follow: FollowSheet, step: JourneyTrip.Step, below: Dp) {
	val rows = rememberScrollState()
	val sheet = follow.sheet
	val isLow = sheet.height == SheetHeight.LOW
	val above = with(LocalDensity.current) { ABOVE_HERE.roundToPx() }
	var here by remember { mutableIntStateOf(0) }
	if (isLow) {
		LaunchedEffect(here) { rows.scrollTo((here - above).coerceAtLeast(0)) }
	} else {
		LaunchedEffect(step.progress.index, step.progress.doing) {
			if (here > 0) {
				rows.animateScrollTo((here - above).coerceAtLeast(0))
			}
		}
	}
	Column(Modifier.fillMaxSize().verticalScroll(rows).padding(bottom = below + 16.dp)) {
		HorizontalDivider(Modifier.padding(bottom = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
		if (step.progress.isByClock) {
			NoticeCard(Notice(null, stringResource(R.string.mine_follow_by_clock), Notice.Weight.WORD), null)
		}
		JourneyPage(remember(step) { JourneyUnderWay(step, follow) }) { here = it }
		Credit((listOfNotNull(follow.trip.source?.stops?.service) + step.journey.legs.mapNotNull { it.teller }).distinct())
	}
}

/** What shows of it when it is low, until it is known how much its head needs. */
private val LOW = 124.dp
/** The search bar with the space around it. */
private val SEARCH_BAR = 72.dp
/** Above the place on the page where one is. */
private val ABOVE_HERE = 72.dp
