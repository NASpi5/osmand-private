package net.osmand.plus.mine.transit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.StartSign
import net.osmand.plus.mine.map.Pill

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
					if (leg.isMissed) {
						NoticeCard(Notice(stringResource(R.string.mine_transit_missed), stringResource(R.string.mine_transit_missed_about), Notice.Weight.SEVERE), leg.rail)
					}
					Way(leg)
					leg.notices.forEach { NoticeCard(it, leg.rail) }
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
	Box(Modifier.fillMaxWidth().clickable(onClick = onClick).rail(before?.takeIf { it.isWalk }?.rail, after?.takeIf { it.isWalk }?.rail, knot, SIGN_ROOM)) {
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
private fun Steps(leg: Leg) = Box(Modifier.fillMaxWidth().height(18.dp).rail(leg.rail, leg.rail, 9.dp))

/** A tap on it shows it on the map. */
@Composable
private fun Walk(leg: Leg, planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	Column(Modifier.fillMaxWidth().clickable { planner.look(leg) }.rail(leg.rail, leg.rail, 27.dp, SIGN_ROOM)) {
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

/**
 * The stop where one gets on: its platform, the line and where that goes, how it stands to the timetable, and in large when it leaves. A
 * tap shows where that bus or train is now, and those after it.
 */
@Composable
private fun GetOn(choice: Choice, ride: Leg, before: Leg?, planner: TransitPlanner) {
	val colors = MaterialTheme.colorScheme
	val state = planner.state
	val isFirst = ride === choice.journey.firstRide
	val due = if (isFirst) choice.first(ride) else ride.departure
	val hasLeft = !due.isHeld && !due.isCancelled && due.at.time < state.now - LEFT_MS
	val knot = 25.dp
	val opens = planner.knows(ride, due)
	val open = Modifier.clickable(enabled = opens, onClickLabel = stringResource(R.string.mine_run_open)) { planner.openRun(choice, ride, due) }
	Box(Modifier.fillMaxWidth().then(open).rail(before?.takeIf { it.isWalk }?.rail, ride.rail, knot)) {
		Box(Modifier.offset(RAIL_X - DISC / 2, knot - DISC / 2).size(DISC).background(Color(ride.color), CircleShape), contentAlignment = Alignment.Center) {
			Icon(painterResource(modeIcon(ride.mode)), null, Modifier.size(18.dp), tint = Color(TflColors.textOn(ride.color)))
		}
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 14.dp)) {
			Column(Modifier.weight(1f)) {
				Text(ride.from.name, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
				(due.platform ?: ride.from.platform)?.let { Text(it, fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurfaceVariant) }
				val name = ride.lineName ?: ride.mode
				val isBeside = !isLongName(name)
				if (!isBeside) {
					Box(Modifier.padding(top = 8.dp)) { LineBadge(name, ride.color) }
				}
				Row(Modifier.padding(top = if (isBeside) 8.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
					if (isBeside) {
						LineBadge(name, ride.color)
						Spacer(Modifier.width(8.dp))
					}
					ride.towards?.let {
						Text(stringResource(R.string.mine_transit_towards, it), Modifier.weight(1f, fill = false).padding(end = 4.dp), fontSize = 14.sp,
							lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
					}
					if (opens) {
						Forward()
					}
				}
				if (hasLeft) {
					Text(stringResource(R.string.mine_run_gone), Modifier.padding(top = 6.dp), fontSize = 14.sp, lineHeight = 20.sp, color = colors.onSurfaceVariant)
				} else {
					Standing(due, ride.from.planned, Modifier.padding(top = 6.dp))
				}
			}
			Leaving(due, ride.from.planned, ride.from.zone, if (isFirst) state.now else Long.MAX_VALUE, Modifier.padding(start = 12.dp), hasLeft)
		}
	}
	val later = if (isFirst) choice.after(ride).distinctBy { it.at.time / 60_000 }.take(3) else emptyList()
	if (later.isNotEmpty()) {
		Beside(ride.rail, open) {
			Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_transit_next, later.map { clockAt(it.at, ride.from.zone) }.joinToString(", ")), fontSize = 14.sp,
					maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			}
		}
	} else {
		Beside(ride.rail) { Box(Modifier.height(8.dp)) }
	}
}

/** How far one rides. A tap unfolds the stops on the way. */
@Composable
private fun Way(ride: Leg) {
	val colors = MaterialTheme.colorScheme
	var isListed by remember(ride.lineId, ride.from.name) { mutableStateOf(false) }
	val count = ride.stops.size
	val time = lasting(ride.minutes)
	Beside(ride.rail, Modifier.clickable(enabled = count > 1) { isListed = !isListed }) {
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
		ride.stops.dropLast(1).forEach { StopOnTheWay(ride.rail, it.name, it.at?.let { at -> clockAt(at, ride.from.zone) }, it.punctuality, isCancelled = it.isCancelled) }
	}
}

@Composable
private fun GetOff(ride: Leg, after: Leg?) {
	val knot = 20.dp
	Box(Modifier.fillMaxWidth().rail(ride.rail, after?.takeIf { it.isWalk }?.rail, knot, RIDE_WIDTH / 2)) {
		EndDot(ride.color, knot)
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 9.dp, bottom = 13.dp)) {
			Text(listOfNotNull(ride.to.name, ride.to.platform).joinToString(", "), Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp,
				fontWeight = FontWeight.Medium)
			Text(clockAt(ride.to), Modifier.padding(start = 12.dp), fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1,
				color = if (ride.to.isLive) colorOf(ride.to.punctuality) else MaterialTheme.colorScheme.onSurface)
		}
	}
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
		Age(state.askedAt, state.now)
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

private val DISC = 26.dp
/** The doors may still be open. */
private const val LEFT_MS = 30_000L
/** From the middle of a sign to the first dot of a walk. */
private val SIGN_ROOM = 14.dp
