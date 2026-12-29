package net.osmand.plus.mine.transit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.StartSign
import net.osmand.plus.mine.map.Pill
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The page of a journey, as Google Maps has it: one line from where it begins to where it ends, each ride in its own colour, and
 * beside it all that there is to do on the way. When to be at the stop is the largest thing on it.
 */
@Composable
internal fun JourneyPage(choice: Choice, planner: TransitPlanner) {
	val state = planner.state
	val journey = choice.journey
	val legs = journey.legs
	Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
		End(journey.start, state.from, null, legs.first(), state.isFromHere, isStart = true) { planner.lookAtEnd(isStart = true) }
		legs.forEachIndexed { index, leg ->
			val before = legs.getOrNull(index - 1)
			val after = legs.getOrNull(index + 1)
			when {
				leg.isStep -> Steps(leg)
				leg.isWalk -> Walk(leg, planner)
				else -> {
					GetOn(choice, leg, before, planner)
					Way(leg)
					leg.notices.forEach { NoticeCard(it, leg) }
					GetOff(leg, after)
				}
			}
		}
		End(journey.end, state.to, legs.last(), null, isHere = false, isStart = false) { planner.lookAtEnd(isStart = false) }
		About(journey, planner)
	}
}

/** Where the journey begins or ends: what it is called, its address, and when one is there. */
@Composable
private fun End(end: LegEnd, name: String, before: Leg?, after: Leg?, isHere: Boolean, isStart: Boolean, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val address = end.address?.takeIf { it != name }
	val knot = 24.dp
	Box(Modifier.fillMaxWidth().clickable(onClick = onClick).rail(before?.takeIf { it.isWalk }, after?.takeIf { it.isWalk }, knot, SIGN_ROOM)) {
		Box(Modifier.padding(start = RAIL_X - 12.dp, top = knot - 12.dp)) {
			if (isStart) StartSign(isHere)
				else Icon(painterResource(R.drawable.ic_action_marker_dark), null, Modifier.size(24.dp), tint = colorResource(R.color.mine_pin))
		}
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 13.dp, bottom = 13.dp)) {
			Column(Modifier.weight(1f)) {
				Text(name, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
				address?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant) }
			}
			Text(clockAt(end), Modifier.padding(start = 12.dp), fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1)
		}
	}
}

/** From the door of a station into it: nothing to tell of. */
@Composable
private fun Steps(leg: Leg) = Box(Modifier.fillMaxWidth().height(18.dp).rail(leg, leg, 9.dp))

/** A tap on it shows it on the map. */
@Composable
private fun Walk(leg: Leg, planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().clickable { planner.look(leg) }.rail(leg, leg, 27.dp, SIGN_ROOM)) {
		HorizontalDivider(Modifier.padding(start = WORDS_X, end = SIDE), color = colors.outlineVariant)
		Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
			Icon(painterResource(modeIcon(leg.mode)), null, Modifier.padding(start = RAIL_X - 10.dp).size(20.dp), tint = colors.onSurfaceVariant)
			Row(Modifier.fillMaxWidth().padding(start = WORDS_X, end = SIDE, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
				val time = lasting(leg.minutes)
				Text(if (leg.metres == 0) stringResource(R.string.mine_transit_walk, time)
					else stringResource(R.string.mine_transit_walk_far, time, planner.distance(leg.metres)), Modifier.weight(1f), fontSize = 14.sp)
				Forward()
			}
		}
		HorizontalDivider(Modifier.padding(start = WORDS_X, end = SIDE), color = colors.outlineVariant)
	}
}

/** The stop where one gets on: its platform, the line and where that goes, how it stands to the timetable, and in large when it leaves. */
@Composable
private fun GetOn(choice: Choice, ride: Leg, before: Leg?, planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	val state = planner.state
	val isFirst = ride === choice.journey.firstRide
	val due = if (isFirst) choice.first(ride) else Departure(ride.from.at, ride.from.punctuality, ride.from.platform)
	val shade = colorOf(due.punctuality)
	val knot = 25.dp
	Box(Modifier.fillMaxWidth().rail(before?.takeIf { it.isWalk }, ride, knot)) {
		Box(Modifier.offset(RAIL_X - DISC / 2, knot - DISC / 2).size(DISC).background(Color(ride.color), CircleShape), contentAlignment = Alignment.Center) {
			Icon(painterResource(modeIcon(ride.mode)), null, Modifier.size(18.dp), tint = Color(TflColors.textOn(ride.color)))
		}
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 14.dp)) {
			Column(Modifier.weight(1f)) {
				Text(ride.from.name, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
				(due.platform ?: ride.from.platform)?.let { Text(it, fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurfaceVariant) }
				Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
					LineBadge(ride.lineName ?: ride.mode, ride.color)
					ride.towards?.let {
						Text(stringResource(R.string.mine_transit_towards, it), Modifier.padding(start = 8.dp), fontSize = 14.sp, lineHeight = 20.sp,
							maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
				}
				Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
					if (due.punctuality != Punctuality.PLANNED) {
						LiveSign(shade, Modifier.padding(end = 5.dp))
					}
					Text(standing(due.at, ride.from.planned, due.punctuality), fontSize = 14.sp, lineHeight = 20.sp,
						color = if (due.punctuality == Punctuality.PLANNED) colors.onSurfaceVariant else shade)
				}
			}
			Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
				Text(clockAt(due.at, ride.from.zone), fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1, color = shade)
				val planned = ride.from.planned
				if (planned != null && (due.punctuality == Punctuality.LATE || due.punctuality == Punctuality.EARLY)) {
					Text(clockAt(planned, ride.from.zone), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, color = colors.onSurfaceVariant,
						textDecoration = TextDecoration.LineThrough)
				}
				val left = ((due.at.time - state.now) / 60_000).toInt()
				if (isFirst && left in 0 until COUNTED) {
					Text(if (left == 0) stringResource(R.string.mine_transit_leaves_now) else stringResource(R.string.mine_transit_in_min, left), fontSize = 14.sp,
						lineHeight = 20.sp, maxLines = 1, color = colors.onSurfaceVariant)
				}
			}
		}
	}
	val later = if (isFirst) choice.after(ride).distinctBy { it.at.time / 60_000 }.take(3) else emptyList()
	if (later.isNotEmpty()) {
		Beside(ride) {
			Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_transit_next, later.map { clockAt(it.at, ride.from.zone) }.joinToString(", ")), fontSize = 14.sp,
					maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			}
		}
	} else {
		Beside(ride) { Box(Modifier.height(8.dp)) }
	}
}

/** How far one rides. A tap unfolds the stops on the way. */
@Composable
private fun Way(ride: Leg) {
	val colors = MaterialTheme.colorScheme
	var isListed by remember(ride.lineId, ride.from.name) { mutableStateOf(false) }
	val count = ride.stops.size
	val time = lasting(ride.minutes)
	Beside(ride, Modifier.clickable(enabled = count > 1) { isListed = !isListed }) {
		Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(when (count) {
				0 -> time
				1 -> stringResource(R.string.mine_transit_one_stop, time)
				else -> stringResource(R.string.mine_transit_stops, count, time)
			}, fontSize = 14.sp, color = colors.onSurfaceVariant)
			if (count > 1) {
				Icon(painterResource(R.drawable.ic_action_arrow_drop_down), null, Modifier.size(20.dp).rotate(if (isListed) 180f else 0f),
					tint = colors.onSurfaceVariant)
			}
		}
	}
	if (isListed) {
		// The last one stands under them
		ride.stops.dropLast(1).forEach { StopOnTheWay(ride, it.name, it.at?.let { at -> clockAt(at, ride.from.zone) }, it.punctuality) }
	}
}

/** A stop that one passes: small and in grey, a light dot on the line. */
@Composable
internal fun StopOnTheWay(ride: Leg, name: String, time: String?, punctuality: Punctuality) {
	val colors = MaterialTheme.colorScheme
	Beside(ride, Modifier, dot = true) {
		Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(name, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			time?.let {
				Text(it, Modifier.padding(start = 12.dp), fontSize = 14.sp, maxLines = 1,
					color = if (punctuality == Punctuality.PLANNED) colors.onSurfaceVariant else colorOf(punctuality))
			}
		}
	}
}

@Composable
private fun GetOff(ride: Leg, after: Leg?) {
	val knot = 20.dp
	Box(Modifier.fillMaxWidth().rail(ride, after?.takeIf { it.isWalk }, knot, RIDE_WIDTH / 2)) {
		EndDot(ride, knot)
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 9.dp, bottom = 13.dp)) {
			Text(listOfNotNull(ride.to.name, ride.to.platform).joinToString(", "), Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp,
				fontWeight = FontWeight.Medium)
			Text(clockAt(ride.to), Modifier.padding(start = 12.dp), fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1,
				color = if (ride.to.isLive) colorOf(ride.to.punctuality) else MaterialTheme.colorScheme.onSurface)
		}
	}
}

/** The end of a line on the rail: round, with a white dot in it. */
@Composable
internal fun EndDot(ride: Leg, knot: Dp) {
	Box(Modifier.offset(RAIL_X - RIDE_WIDTH / 2, knot - RIDE_WIDTH / 2).size(RIDE_WIDTH).background(Color(ride.color), CircleShape),
		contentAlignment = Alignment.Center) {
		Box(Modifier.size(12.dp).background(Color.White, CircleShape))
	}
}

/** What the service has to say of a ride. A tap shows all of it. */
@Composable
internal fun NoticeCard(notice: Notice, ride: Leg?) {
	val colors = MaterialTheme.colorScheme
	val isDark = colors.surface.luminance() < 0.5f
	val isWord = notice.weight == Notice.Weight.WORD
	var isWhole by remember(notice.text, notice.title) { mutableStateOf(false) }
	val shape = RoundedCornerShape(8.dp)
	val shade = if (isWord) colors.onSurfaceVariant else colorOf(if (notice.weight == Notice.Weight.SEVERE) Punctuality.LATE else Punctuality.EARLY)
	val card: @Composable () -> Unit = {
		Row(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(shape)
			.background(if (isWord) colors.surfaceVariant else if (isDark) Color(0xFF3A3222) else Color(0xFFFEF7E0))
			.border(1.dp, if (isWord) colors.outlineVariant else if (isDark) Color(0xFF6B5A2B) else Color(0xFFFBD56B), shape)
			.clickable { isWhole = !isWhole }.padding(horizontal = 12.dp, vertical = 9.dp)) {
			Icon(painterResource(if (isWord) R.drawable.ic_action_info_outlined else R.drawable.ic_action_alert), null, Modifier.size(18.dp), tint = shade)
			Column(Modifier.padding(start = 10.dp)) {
				notice.title?.let {
					Text(it, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = shade, maxLines = if (isWhole) Int.MAX_VALUE else 2,
						overflow = TextOverflow.Ellipsis)
				}
				if (notice.text.isNotEmpty() && notice.text != notice.title) {
					Text(notice.text, fontSize = 14.sp, lineHeight = 19.sp, maxLines = if (isWhole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
						color = colors.onSurfaceVariant)
				}
			}
		}
	}
	if (ride == null) Box(Modifier.padding(horizontal = SIDE)) { card() } else Beside(ride) { card() }
}

/** What it costs, who runs it, and how old all this is. */
@Composable
private fun About(journey: Journey, planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	val state = planner.state
	HorizontalDivider(Modifier.padding(horizontal = SIDE), color = colors.outlineVariant)
	Column(Modifier.padding(start = SIDE, end = SIDE, top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		journey.fare?.let { Text(stringResource(R.string.mine_transit_fare, it), fontSize = 14.sp, lineHeight = 20.sp) }
		if (journey.companies.isNotEmpty()) {
			Text(stringResource(R.string.mine_transit_run_by, journey.companies.joinToString(", ")), fontSize = 14.sp, lineHeight = 20.sp,
				color = colors.onSurfaceVariant)
		}
		val age = ((state.now - state.askedAt) / 1000).toInt()
		Text(when {
			age < 20 -> stringResource(R.string.mine_transit_age_now)
			age < 60 -> stringResource(R.string.mine_transit_age_s, age)
			else -> stringResource(R.string.mine_transit_age_min, age / 60)
		}, fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurfaceVariant)
	}
}

/** At the foot of the page, wherever one is on it: what to do with the journey, how long it takes and when one is there. */
@Composable
internal fun JourneyFoot(planner: TransitPlanner) {
	val journey = planner.state.selected?.journey ?: return
	Row(Modifier.fillMaxSize().padding(end = SIDE)) {
		Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = SIDE, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			Pill(R.drawable.ic_action_gshare_dark, stringResource(R.string.mine_share), onClick = planner::share)
		}
		Column(horizontalAlignment = Alignment.End) {
			Text(lasting(journey.minutes), fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1,
				color = MaterialTheme.colorScheme.onSurface)
			Text(stringResource(R.string.mine_way_arrive, clockAt(journey.end)), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1,
				color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

/** "On time", "3 min late", "Live", "By the timetable". */
@Composable
internal fun standing(at: Date, planned: Date?, punctuality: Punctuality): String {
	val minutes = abs(((at.time - (planned ?: at).time) / 60_000.0).roundToInt())
	return when (punctuality) {
		Punctuality.ON_TIME -> stringResource(R.string.mine_transit_state_on_time)
		Punctuality.EARLY -> if (minutes == 0) stringResource(R.string.mine_transit_state_early) else stringResource(R.string.mine_transit_state_early_by, minutes)
		Punctuality.LATE -> if (minutes == 0) stringResource(R.string.mine_transit_state_late) else stringResource(R.string.mine_transit_state_late_by, minutes)
		Punctuality.LIVE -> stringResource(R.string.mine_transit_state_live)
		Punctuality.PLANNED -> stringResource(R.string.mine_transit_state_planned)
	}
}

/** There is more behind it. */
@Composable
internal fun Forward() = Icon(painterResource(R.drawable.ic_arrow_right_16), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** Something to read beside the line of a ride. */
@Composable
internal fun Beside(ride: Leg, modifier: Modifier = Modifier, dot: Boolean = false, content: @Composable () -> Unit) {
	Box(modifier.fillMaxWidth().rail(ride, ride, 0.dp).drawBehind {
		if (dot) {
			drawCircle(Color.White.copy(alpha = 0.75f), 4.dp.toPx(), Offset(RAIL_X.toPx(), size.height / 2))
		}
	}.padding(start = WORDS_X, end = SIDE)) { content() }
}

/** The line beside a row: that of [above] down to the [knot], and from there on that of [below]. [gap]: around the knot is a sign, and no dots. */
@Composable
internal fun Modifier.rail(above: Leg?, below: Leg?, knot: Dp, gap: Dp = 0.dp): Modifier {
	val colors = MaterialTheme.colorScheme
	val isDark = colors.surface.luminance() < 0.5f
	val edge = colors.outline
	return drawBehind {
		val at = knot.toPx()
		above?.let { line(it, 0f, if (it.isWalk) at - gap.toPx() else at, isDark, edge) }
		below?.let { line(it, if (it.isWalk) at + gap.toPx() else at, size.height, isDark, edge) }
	}
}

private fun DrawScope.line(leg: Leg, from: Float, to: Float, isDark: Boolean, grey: Color) {
	val x = RAIL_X.toPx()
	if (!leg.isWalk) {
		val color = Color(leg.color)
		// A black line would not be seen on the dark sheet
		if (isDark && color.luminance() < DARK) {
			drawLine(grey, Offset(x, from), Offset(x, to), (RIDE_WIDTH + 2.dp).toPx())
		}
		drawLine(color, Offset(x, from), Offset(x, to), RIDE_WIDTH.toPx())
		return
	}
	val count = ((to - from) / 14.dp.toPx()).roundToInt()
	for (dot in 0 until count) {
		val y = from + (dot + 0.5f) * (to - from) / count
		drawCircle(grey, 3.5.dp.toPx(), Offset(x, y))
	}
}

/** The middle of the line, and where the words beside it begin. */
internal val RAIL_X = 32.dp
internal val WORDS_X = 64.dp
internal val RIDE_WIDTH = 18.dp
private val DISC = 26.dp
/** From the middle of a sign to the first dot of a walk. */
private val SIGN_ROOM = 14.dp
private const val DARK = 0.02f
/** What leaves later than in so many minutes has only the time of day. */
private const val COUNTED = 60
