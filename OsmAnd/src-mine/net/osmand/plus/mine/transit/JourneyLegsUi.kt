package net.osmand.plus.mine.transit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import kotlin.math.roundToInt

/** How the journey goes, part by part: the time, the line in its colour, and where one gets on and off. */
@Composable
internal fun JourneyLegs(journey: Journey, start: String, end: String, distance: (Int) -> String) {
	Column(Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, bottom = 12.dp)) {
		val legs = journey.legs
		if (legs.first().isWalk) {
			Place(legs.first().from, start, null, legs.first())
		}
		legs.forEachIndexed { index, leg ->
			if (leg.isWalk) {
				Walk(leg, distance)
			} else {
				// From one line to the next in the same station there is nothing between the two
				Ride(leg, before = legs.getOrNull(index - 1)?.takeIf { it.isWalk }, after = legs.getOrNull(index + 1)?.takeIf { it.isWalk })
			}
		}
		if (legs.last().isWalk) {
			Place(legs.last().to, end, legs.last(), null)
		}
	}
}

@Composable
private fun Ride(leg: Leg, before: Leg?, after: Leg?) {
	val colors = MaterialTheme.colorScheme
	var isListed by remember(leg) { mutableStateOf(false) }
	Place(leg.from, listOfNotNull(leg.from.name, leg.from.platform).joinToString(", "), before, leg)
	Part(leg) {
		Row(Modifier.padding(top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
			LineBadge(leg.lineName ?: leg.mode, leg.color, 13.sp)
			leg.towards?.let {
				Text(stringResource(R.string.mine_transit_towards, it), Modifier.padding(start = 8.dp), fontSize = 14.sp, maxLines = 1,
					overflow = TextOverflow.Ellipsis)
			}
		}
	}
	leg.notice?.let { notice ->
		Part(leg) {
			Text(notice, Modifier.padding(bottom = 4.dp), fontSize = 14.sp, lineHeight = 19.sp, color = colorOf(Punctuality.LATE))
		}
	}
	val count = leg.stops.size
	val time = lasting(leg.minutes)
	Part(leg, Modifier.clickable(enabled = count > 1) { isListed = !isListed }) {
		Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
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
		// The last one stands under them, with its time
		leg.stops.dropLast(1).forEach { stop ->
			Part(leg) { Text(stop, Modifier.padding(vertical = 5.dp), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
		}
	}
	Place(leg.to, leg.to.name, leg, after)
}

@Composable
private fun Walk(leg: Leg, distance: (Int) -> String) {
	val colors = MaterialTheme.colorScheme
	Part(leg) {
		Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(modeIcon(leg.mode)), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
			val time = lasting(leg.minutes)
			Text(if (leg.metres == 0) stringResource(R.string.mine_transit_walk, time)
				else stringResource(R.string.mine_transit_walk_far, time, distance(leg.metres)),
				Modifier.padding(start = 6.dp), fontSize = 14.sp, color = colors.onSurfaceVariant)
		}
	}
}

/** Where one is at that time, between what leads there and what goes on from it. */
@Composable
private fun Place(end: LegEnd, name: String, before: Leg?, after: Leg?) {
	val colors = MaterialTheme.colorScheme
	val ring = colors.onSurface
	val inside = colors.surface
	Row(Modifier.fillMaxWidth().drawBehind {
		val at = Offset(RAIL_X.toPx(), NODE_Y.toPx())
		before?.let { rail(it, 0f, at.y) }
		after?.let { rail(it, at.y, size.height) }
		drawCircle(ring, 6.dp.toPx(), at)
		drawCircle(inside, 3.5.dp.toPx(), at)
	}.padding(vertical = 4.dp)) {
		Text(clockAt(end), Modifier.width(TIME_WIDTH), fontSize = 14.sp, lineHeight = 22.sp, maxLines = 1,
			color = if (end.isLive) colorOf(end.punctuality) else colors.onSurfaceVariant)
		Text(name, Modifier.padding(start = RAIL_WIDTH).weight(1f), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
	}
}

/** Something to read beside the line, or the walk. */
@Composable
private fun Part(leg: Leg, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	Row(modifier.fillMaxWidth().drawBehind { rail(leg, 0f, size.height) }.padding(start = TIME_WIDTH + RAIL_WIDTH)) { content() }
}

/** The line in its colour. A walk is a row of dots, which goes on at the same step from one row to the next only roughly. */
private fun DrawScope.rail(leg: Leg, from: Float, to: Float) {
	val x = RAIL_X.toPx()
	val color = Color(leg.color)
	if (!leg.isWalk) {
		drawLine(color, Offset(x, from), Offset(x, to), 6.dp.toPx())
		return
	}
	val step = 8.dp.toPx()
	val count = ((to - from) / step).roundToInt()
	for (dot in 0 until count) {
		val y = from + (dot + 0.5f) * (to - from) / count
		drawLine(color, Offset(x, y), Offset(x, y), 4.dp.toPx(), StrokeCap.Round)
	}
}

private val TIME_WIDTH = 64.dp
/** From the times to the names; the line is in the middle of it. */
private val RAIL_WIDTH = 32.dp
private val RAIL_X = TIME_WIDTH + 12.dp
/** The middle of a place's name. */
private val NODE_Y = 15.dp
