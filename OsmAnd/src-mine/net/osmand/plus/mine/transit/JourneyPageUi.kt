package net.osmand.plus.mine.transit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.StartSign
import net.osmand.plus.mine.map.Pill
import kotlin.math.roundToInt

/** What the page of a journey is about: one that is planned, or one that somebody is on. */
internal interface JourneyAbout {
	val journey: Journey
	val from: String
	val to: String

	/** It sets off where the phone is. */
	val isFromHere: Boolean

	/** What the clock says. */
	val now: Long

	/** When somebody last told how it goes. */
	val askedAt: Long

	/** How far somebody is on it; null for one that is only planned. */
	val progress: Progress?

	/** The ride that comes next: how long it is until then is counted. */
	val next: Leg?

	/** What is known of the bus or the train that the journey goes by there. */
	fun due(ride: Leg): Departure

	/** What leaves after that. */
	fun after(ride: Leg): List<Departure>

	/** That part on the map. */
	fun look(leg: Leg)

	fun lookAtEnd(isStart: Boolean)

	/** Whether anybody tells where that bus or train goes: see [openRun]. */
	fun knows(ride: Leg, departure: Departure): Boolean

	fun openRun(ride: Leg, departure: Departure)

	fun distance(metres: Int): String
}

/** The rows of the page and where they lie on it, for the mark that shows where somebody is. */
private class Rows {
	data class Row(val top: Float, val height: Float)

	var page: LayoutCoordinates? = null
	val places = mutableStateMapOf<String, Row>()
}

/**
 * The page of a journey, as Google Maps has it: one line from where it begins to where it ends, each ride in its own colour, and
 * beside it all that there is to do on the way. When to be at the stop is the largest thing on it. For somebody who is on it a mark on that line
 * goes along, and what lies behind is pale. [onHere]: told how far down the page that mark is, in pixels.
 */
@Composable
internal fun JourneyPage(about: JourneyAbout, onHere: (Int) -> Unit = {}) {
	val journey = about.journey
	val legs = journey.legs
	val progress = about.progress
	val rows = if (progress == null) null else remember { Rows() }
	val newDays = remember(journey, dayOf(about.now, journey.start.zone)) { findNewDays(journey, about.now) }
	Box(Modifier.fillMaxWidth().onPlaced { rows?.page = it }) {
		Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
			val isOff = progress != null && progress.doing != Doing.LEAVE
			End(journey.start, journey.start in newDays, about.from, null, legs.first(), about.isFromHere, isStart = true, Modifier.placed(rows, START).behind(isOff)) {
				about.lookAtEnd(isStart = true)
			}
			legs.forEachIndexed { index, leg ->
				val before = legs.getOrNull(index - 1)
				val after = legs.getOrNull(index + 1)
				val isHere = progress != null && progress.index == index && progress.doing != Doing.LEAVE && progress.doing != Doing.THERE
				val isBehind = progress != null && (progress.index > index || progress.doing == Doing.THERE)
				val isRidden = isHere && progress?.doing != Doing.WAIT
				when {
					leg.isStep -> Steps(leg, Modifier.placed(rows, "$PART$index").behind(isBehind))
					leg.isWalk -> Walk(leg, about, isHere, Modifier.placed(rows, "$PART$index").behind(isBehind))
					else -> {
						GetOn(about, leg, leg.from in newDays, before, isHere && !isRidden, isBehind || isRidden, Modifier.placed(rows, "$ON$index"))
						if (leg.isMissed) {
							// Of who is on the way nobody knows why they are too late
							NoticeCard(if (progress == null) Notice(stringResource(R.string.mine_transit_missed), stringResource(R.string.mine_transit_missed_about), Notice.Weight.SEVERE)
								else Notice(stringResource(R.string.mine_follow_too_late), "", Notice.Weight.SEVERE), leg.rail)
						}
						Way(leg, rows, index, isBehind, progress?.takeIf { isRidden })
						if (!isBehind) {
							leg.notices.forEach { NoticeCard(it, leg.rail) }
						}
						GetOff(leg, leg.to in newDays, after, Modifier.placed(rows, "$OFF$index").behind(isBehind))
					}
				}
			}
			End(journey.end, journey.end in newDays, about.to, legs.last(), null, isHere = false, isStart = false, Modifier.placed(rows, END)) { about.lookAtEnd(isStart = false) }
			About(about)
		}
		if (progress != null && rows != null) {
			placeOf(progress, journey, rows)?.let {
				SideEffect { onHere(it.roundToInt()) }
				Here(it)
			}
		}
	}
}

/** Where on the page a time is on another day than the one above it, the first of them than today: these have the day under them. */
private fun findNewDays(journey: Journey, now: Long): Set<LegEnd> {
	var day = dayOf(now, journey.start.zone)
	return (listOf(journey.start) + journey.legs.filter { !it.isWalk }.flatMap { listOf(it.from, it.to) } + journey.end).filterTo(HashSet()) { end ->
		(end.day != day).also { day = end.day }
	}
}

/** Where that mark belongs, in pixels from the top of the page. */
@Composable
private fun placeOf(progress: Progress, journey: Journey, rows: Rows): Float? {
	val places = rows.places
	val index = progress.index
	return with(LocalDensity.current) {
		when (progress.doing) {
			Doing.LEAVE -> places[START]?.let { it.top + END_KNOT.toPx() }
			// Before the sign of the stop, not over it
			Doing.WAIT -> places["$ON$index"]?.let { it.top + 2.dp.toPx() }
			Doing.THERE -> places[END]?.let { it.top + 2.dp.toPx() }
			Doing.WALK -> places["$PART$index"]?.along(progress.share, minOf(14.dp.toPx(), places.getValue("$PART$index").height / 2))
			Doing.RIDE, Doing.GET_OFF -> {
				val last = journey.legs[index].stops.lastIndex
				val row = if (last < 1) null else if (progress.next >= last) places["$OFF$index"].takeIf { "$STOP$index/0" in places } else places["$STOP$index/${progress.next}"]
				row?.top ?: places["$WAY$index"]?.along(progress.share, 8.dp.toPx())
			}
		}
	}
}

/** So far down a row; [edge]: of the row above and below that is not for the mark. */
private fun Rows.Row.along(share: Float, edge: Float): Float = top + edge + (height - 2 * edge).coerceAtLeast(0f) * share

/** Where one is, as the map has it. */
@Composable
private fun Here(at: Float) {
	val place = remember { Animatable(at) }
	LaunchedEffect(at) { place.animateTo(at, tween(MOVE_MS)) }
	val accent = MaterialTheme.colorScheme.primary
	Box(Modifier.offset { IntOffset((RAIL_X - HALO / 2).roundToPx(), (place.value - HALO.toPx() / 2).roundToInt()) }.size(HALO)
		.background(accent.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
		Box(Modifier.size(20.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
			Box(Modifier.size(14.dp).background(accent, CircleShape))
		}
	}
}

@Composable
private fun Modifier.placed(rows: Rows?, key: String): Modifier {
	if (rows == null) {
		return this
	}
	DisposableEffect(key) { onDispose { rows.places.remove(key) } }
	return onPlaced { row ->
		rows.page?.takeIf { it.isAttached }?.let {
			val place = Rows.Row(it.localPositionOf(row, Offset.Zero).y, row.size.height.toFloat())
			if (rows.places[key] != place) {
				rows.places[key] = place
			}
		}
	}
}

private fun Modifier.behind(isBehind: Boolean): Modifier = if (isBehind) alpha(BEHIND) else this

/** Where the journey begins or ends: what it is called, its address, and when one is there. */
@Composable
private fun End(end: LegEnd, isNewDay: Boolean, name: String, before: Leg?, after: Leg?, isHere: Boolean, isStart: Boolean, modifier: Modifier, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	val address = end.address?.takeIf { it != name }
	val knot = END_KNOT
	Box(modifier.fillMaxWidth().clickable(onClick = onClick).rail(before?.takeIf { it.isWalk }?.rail, after?.takeIf { it.isWalk }?.rail, knot, SIGN_ROOM)) {
		Box(Modifier.padding(start = RAIL_X - 12.dp, top = knot - 12.dp)) {
			if (isStart) StartSign(isHere)
				else Icon(painterResource(R.drawable.mine_ic_pin), null, Modifier.size(24.dp), tint = colorResource(R.color.mine_pin))
		}
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 13.dp, bottom = 13.dp)) {
			Column(Modifier.weight(1f)) {
				Text(name, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
				address?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant) }
			}
			Clock(end, isNewDay)
		}
	}
}

/** When one is there, at the edge of the page. */
@Composable
private fun Clock(end: LegEnd, isNewDay: Boolean, color: Color = MaterialTheme.colorScheme.onSurface) = Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
	Text(clockAt(end), fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1, color = color)
	if (isNewDay) {
		Text(weekday(LocalContext.current, end), fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
	}
}

/** From the door of a station into it: nothing to tell of. */
@Composable
private fun Steps(leg: Leg, modifier: Modifier) = Box(modifier.fillMaxWidth().height(18.dp).rail(leg.rail, leg.rail, 9.dp))

/** A tap on it shows it on the map. [isHere]: somebody is on it. */
@Composable
private fun Walk(leg: Leg, about: JourneyAbout, isHere: Boolean, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	Column(modifier.fillMaxWidth().clickable { about.look(leg) }.rail(leg.rail(isHere), leg.rail, 27.dp, SIGN_ROOM)) {
		HorizontalDivider(Modifier.padding(start = WORDS_X, end = SIDE), color = colors.outlineVariant)
		Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
			Icon(painterResource(modeIcon(leg.mode)), null, Modifier.padding(start = RAIL_X - 10.dp).size(20.dp), tint = colors.onSurfaceVariant)
			Row(Modifier.fillMaxWidth().padding(start = WORDS_X, end = SIDE, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(walk(LocalContext.current, leg, about.distance(leg.metres)), Modifier.weight(1f), fontSize = 14.sp)
				Forward()
			}
		}
		HorizontalDivider(Modifier.padding(start = WORDS_X, end = SIDE), color = colors.outlineVariant)
	}
}

/**
 * The stop where one gets on: its platform, the line and where that goes, how it stands to the timetable, and in large when it leaves. A
 * tap shows where that bus or train is now, and those after it. [isHere]: somebody waits there, [isBehind]: or is past it.
 */
@Composable
private fun GetOn(about: JourneyAbout, ride: Leg, isNewDay: Boolean, before: Leg?, isHere: Boolean, isBehind: Boolean, modifier: Modifier) {
	val colors = MaterialTheme.colorScheme
	val isNext = ride === about.next
	val due = about.due(ride)
	// Who waits there sees better whether it has
	val hasLeft = about.progress == null && !due.isHeld && !due.isCancelled && due.at.time < about.now - LEFT_MS
	val knot = 25.dp
	val opens = about.knows(ride, due)
	val open = Modifier.clickable(enabled = opens, onClickLabel = stringResource(R.string.mine_run_open)) { about.openRun(ride, due) }
	Box(modifier.behind(isBehind).fillMaxWidth().then(open).rail(before?.takeIf { it.isWalk }?.rail(isHere), ride.rail, knot)) {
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
				} else if (!isBehind) {
					Standing(due, ride.from.planned, Modifier.padding(top = 6.dp))
				}
			}
			Leaving(due, ride.from.planned, ride.from.zone, if (isNext) about.now else Long.MAX_VALUE, Modifier.padding(start = 12.dp), hasLeft || isBehind,
				if (isNewDay) weekday(LocalContext.current, ride.from) else null)
		}
	}
	val later = if (isNext) about.after(ride).distinctBy { it.at.time / 60_000 }.take(3) else emptyList()
	if (later.isNotEmpty()) {
		Beside(ride.rail, open) {
			Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(stringResource(R.string.mine_transit_next, later.map { clockAt(it.at, ride.from.zone) }.joinToString(", ")), fontSize = 14.sp,
					maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
			}
		}
	} else {
		Beside(ride.rail, Modifier.behind(isBehind)) { Box(Modifier.height(8.dp)) }
	}
}

/** How far one rides. A tap unfolds the stops on the way. [progress]: somebody sits in it, and is to see them. */
@Composable
private fun Way(ride: Leg, rows: Rows?, index: Int, isBehind: Boolean, progress: Progress?) {
	val colors = MaterialTheme.colorScheme
	var isListed by remember(ride.lineId, ride.from.name, progress != null) { mutableStateOf(progress != null) }
	val count = ride.stops.size
	val time = lasting(ride.minutes)
	Beside(ride.rail, Modifier.placed(rows, "$WAY$index").behind(isBehind || progress != null && isListed && count > 1).clickable(enabled = count > 1) { isListed = !isListed }) {
		Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(when (count) {
				0 -> time
				1 -> stringResource(R.string.mine_transit_one_stop, time)
				else -> stringResource(R.string.mine_transit_stops, count, time)
			}, fontSize = 14.sp, color = colors.onSurfaceVariant)
			if (count > 1) {
				Icon(painterResource(R.drawable.mine_ic_drop_down), null, Modifier.size(20.dp).rotate(if (isListed) 180f else 0f),
					tint = colors.onSurfaceVariant)
			}
		}
	}
	if (isListed) {
		// The last one stands under them
		ride.stops.dropLast(1).forEachIndexed { number, stop ->
			StopOnTheWay(ride.rail, stop.name, stop.at?.let { clockAt(it, ride.from.zone) }, stop.punctuality,
				Modifier.placed(rows, "$STOP$index/$number").behind(isBehind || progress != null && number < progress.next), stop.isCancelled)
		}
	}
}

@Composable
private fun GetOff(ride: Leg, isNewDay: Boolean, after: Leg?, modifier: Modifier) {
	val knot = 20.dp
	Box(modifier.fillMaxWidth().rail(ride.rail, after?.takeIf { it.isWalk }?.rail, knot, RIDE_WIDTH / 2)) {
		EndDot(ride.color, knot)
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 9.dp, bottom = 13.dp)) {
			Text(listOfNotNull(ride.to.name, ride.to.platform).joinToString(", "), Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp,
				fontWeight = FontWeight.Medium)
			Clock(ride.to, isNewDay, if (ride.to.isLive) colorOf(ride.to.punctuality) else MaterialTheme.colorScheme.onSurface)
		}
	}
}

/** What it costs, who runs it, and how old all this is. */
@Composable
private fun About(about: JourneyAbout) {
	val colors = MaterialTheme.colorScheme
	val journey = about.journey
	HorizontalDivider(Modifier.padding(horizontal = SIDE), color = colors.outlineVariant)
	Column(Modifier.padding(start = SIDE, end = SIDE, top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		journey.fare?.let { Text(stringResource(R.string.mine_transit_fare, it), fontSize = 14.sp, lineHeight = 20.sp) }
		if (journey.companies.isNotEmpty()) {
			Text(stringResource(R.string.mine_transit_run_by, journey.companies.joinToString(", ")), fontSize = 14.sp, lineHeight = 20.sp,
				color = colors.onSurfaceVariant)
		}
		Age(about.askedAt, about.now)
	}
}

/** At the foot of the page, wherever one is on it: what to do with the journey, how long it takes and when one is there. */
@Composable
internal fun JourneyFoot(planner: TransitPlanner) {
	val journey = planner.state.selected?.journey ?: return
	Row(Modifier.fillMaxSize().padding(end = SIDE)) {
		Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = SIDE, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			if (planner.canSetOff(journey)) {
				Pill(R.drawable.mine_ic_start, stringResource(R.string.shared_string_control_start), filled = true, onClick = planner::setOff)
			}
			Pill(R.drawable.mine_ic_share, stringResource(R.string.mine_share), onClick = planner::share)
		}
		Column(horizontalAlignment = Alignment.End) {
			Text(lasting(journey.minutes), fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1,
				color = MaterialTheme.colorScheme.onSurface)
			Text(stringResource(R.string.mine_way_arrive, clockAndDay(LocalContext.current, journey.end, planner.state.now)), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1,
				color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
}

private const val START = "start"
private const val END = "end"
/** A walk, by its number in the journey. */
private const val PART = "part/"
/** Where one gets on, how far one rides, a stop on the way by its own number as well, and where one gets off. */
private const val ON = "on/"
private const val WAY = "way/"
private const val STOP = "stop/"
private const val OFF = "off/"
/** So much is left to be seen of what lies behind. */
private const val BEHIND = 0.45f
private const val MOVE_MS = 300
private val HALO = 34.dp
private val END_KNOT = 24.dp
private val DISC = 26.dp
/** The doors may still be open. */
private const val LEFT_MS = 30_000L
/** From the middle of a sign to the first dot of a walk. */
private val SIGN_ROOM = 14.dp
