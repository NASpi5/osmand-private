package net.osmand.plus.mine.transit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.osmand.plus.R
import java.util.Date
import java.util.TimeZone
import kotlin.math.roundToInt

/** What goes down the side of a page beside the words: the line that one rides on in its colour, the dots of a walk, or a thin line where one [isDriven]. [isPale]: that part lies behind. */
internal class Rail(val color: Int, val isWalk: Boolean = false, val isPale: Boolean = false, val isDriven: Boolean = false)

internal val Leg.rail: Rail get() = rail(false)

internal fun Leg.rail(isPale: Boolean): Rail = Rail(color, isWalk, isPale, isDriven)

/** A stop that one passes: small and in grey, a light dot on the line. */
@Composable
internal fun StopOnTheWay(rail: Rail, name: String, time: String?, punctuality: Punctuality, modifier: Modifier = Modifier, isCancelled: Boolean = false) {
	val colors = MaterialTheme.colorScheme
	Beside(rail, modifier, dot = true) {
		Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
			Text(name, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant,
				textDecoration = if (isCancelled) TextDecoration.LineThrough else null)
			time?.let {
				Text(it, Modifier.padding(start = 12.dp), fontSize = 14.sp, maxLines = 1,
					color = if (punctuality == Punctuality.PLANNED) colors.onSurfaceVariant else colorOf(punctuality))
			}
		}
	}
}

/** A stop that one can look at: a tap opens it. [isStrong]: one of the ends of the line, or the stop that counts. At the end of its row is [time]. */
@Composable
internal fun RailStop(stop: Stop, color: Int, above: Rail?, below: Rail?, isStrong: Boolean, onClick: () -> Unit, time: @Composable () -> Unit = {}) {
	val colors = MaterialTheme.colorScheme
	val isPale = (above ?: below)?.isPale == true
	Box(Modifier.fillMaxWidth().heightIn(min = STOP_HEIGHT).clickable(enabled = stop.place != null, onClickLabel = stringResource(R.string.mine_run_stop_open), onClick = onClick)
		.rail(above, below, STOP_HEIGHT / 2)) {
		if (isStrong) {
			EndDot(color, STOP_HEIGHT / 2)
		} else {
			Box(Modifier.offset(RAIL_X - 4.dp, STOP_HEIGHT / 2 - 4.dp).size(8.dp).background(Color.White.copy(alpha = 0.8f), CircleShape))
		}
		Row(Modifier.padding(start = WORDS_X, end = SIDE, top = 9.dp, bottom = 9.dp)) {
			Text(stop.name, Modifier.weight(1f), fontSize = if (isStrong) 16.sp else 15.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
				fontWeight = if (isStrong && !isPale) FontWeight.Medium else null, color = if (isPale) colors.onSurfaceVariant else colors.onSurface,
				textDecoration = if (stop.isCancelled) TextDecoration.LineThrough else null)
			time()
		}
	}
}

/** The end of a line on the rail: round, with a white dot in it. */
@Composable
internal fun EndDot(color: Int, knot: Dp) {
	Box(Modifier.offset(RAIL_X - RIDE_WIDTH / 2, knot - RIDE_WIDTH / 2).size(RIDE_WIDTH).background(Color(color), CircleShape),
		contentAlignment = Alignment.Center) {
		Box(Modifier.size(12.dp).background(Color.White, CircleShape))
	}
}

/** What the service has to say of a line or of a stop. A tap shows all of it. */
@Composable
internal fun NoticeCard(notice: Notice, rail: Rail?) {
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
			Icon(painterResource(if (isWord) R.drawable.mine_ic_info else R.drawable.mine_ic_alert), null, Modifier.size(18.dp), tint = shade)
			Column(Modifier.padding(start = 10.dp)) {
				notice.title?.let {
					Text(it, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = shade, maxLines = if (isWhole) Int.MAX_VALUE else 2,
						overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading))
				}
				if (notice.text.isNotEmpty() && notice.text != notice.title) {
					Text(notice.text, fontSize = 14.sp, lineHeight = 19.sp, maxLines = if (isWhole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
						color = colors.onSurfaceVariant)
				}
			}
		}
	}
	if (rail == null) Box(Modifier.padding(horizontal = SIDE)) { card() } else Beside(rail) { card() }
}

@Composable
internal fun standing(at: Date, planned: Date?, punctuality: Punctuality): String = standing(LocalContext.current, at, planned, punctuality)

/** How a departure stands to the timetable, with the sign that it is known live. */
@Composable
internal fun Standing(departure: Departure, planned: Date?, modifier: Modifier = Modifier, more: String? = null) {
	val colors = MaterialTheme.colorScheme
	val isPlanned = departure.punctuality == Punctuality.PLANNED
	val shade = if (departure.isCancelled) colorOf(Punctuality.LATE) else if (isPlanned) colors.onSurfaceVariant else colorOf(departure.punctuality)
	Row(modifier, verticalAlignment = Alignment.CenterVertically) {
		if (!isPlanned && !departure.isCancelled) {
			LiveSign(shade, Modifier.padding(end = 5.dp))
		}
		Text(if (departure.isCancelled) stringResource(R.string.mine_transit_state_cancelled) else standing(departure.at, planned, departure.punctuality), fontSize = 14.sp,
			lineHeight = 20.sp, maxLines = 1, color = shade)
		more?.let {
			Text(" · $it", Modifier.weight(1f, fill = false), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
				color = colors.onSurfaceVariant)
		}
	}
}

/** When it leaves, in large, and under that when it should have, and in how many minutes that is. */
@Composable
internal fun Leaving(departure: Departure, planned: Date?, zone: TimeZone, now: Long, modifier: Modifier = Modifier, hasLeft: Boolean = false, day: String? = null) {
	val colors = MaterialTheme.colorScheme
	Column(modifier, horizontalAlignment = Alignment.End) {
		Text(clockAt(departure.at, zone), fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, maxLines = 1,
			color = if (departure.isCancelled || hasLeft) colors.onSurfaceVariant else colorOf(departure.punctuality),
			textDecoration = if (departure.isCancelled) TextDecoration.LineThrough else null)
		day?.let { Text(it, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, color = colors.onSurfaceVariant) }
		if (departure.isHeld) {
			// That is when it was to leave. Nobody knows when it does
			return@Column
		}
		if (planned != null && !departure.isCancelled && (departure.punctuality == Punctuality.LATE || departure.punctuality == Punctuality.EARLY)) {
			Text(clockAt(planned, zone), fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, color = colors.onSurfaceVariant, textDecoration = TextDecoration.LineThrough)
		}
		val left = ((departure.at.time - now) / 60_000).toInt()
		if (departure.at.time >= now && left < COUNTED && !departure.isCancelled) {
			Text(if (left == 0) stringResource(R.string.mine_transit_leaves_now) else stringResource(R.string.mine_transit_in_min, left), fontSize = 14.sp,
				lineHeight = 20.sp, maxLines = 1, color = colors.onSurfaceVariant)
		}
	}
}

/** How old what the page tells is. */
@Composable
internal fun Age(askedAt: Long, now: Long, modifier: Modifier = Modifier) {
	val age = ((now - askedAt) / 1000).toInt()
	Text(when {
		age < 20 -> stringResource(R.string.mine_transit_age_now)
		age < 60 -> stringResource(R.string.mine_transit_age_s, age)
		else -> stringResource(R.string.mine_transit_age_min, age / 60)
	}, modifier, fontSize = 14.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** There is more behind it. */
@Composable
internal fun Forward() = Icon(painterResource(R.drawable.mine_ic_right), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

/** Something to read beside the line of a ride. */
@Composable
internal fun Beside(rail: Rail, modifier: Modifier = Modifier, dot: Boolean = false, content: @Composable () -> Unit) {
	Box(modifier.fillMaxWidth().rail(rail, rail, 0.dp).drawBehind {
		if (dot) {
			drawCircle(Color.White.copy(alpha = 0.75f), 4.dp.toPx(), Offset(RAIL_X.toPx(), size.height / 2))
		}
	}.padding(start = WORDS_X, end = SIDE)) { content() }
}

/** The line beside a row: that of [above] down to the [knot], and from there on that of [below]. [gap]: around the knot is a sign, and no dots. */
@Composable
internal fun Modifier.rail(above: Rail?, below: Rail?, knot: Dp, gap: Dp = 0.dp): Modifier {
	val colors = MaterialTheme.colorScheme
	val surface = colors.surface
	val edge = colors.outline
	return drawBehind {
		val at = knot.toPx()
		above?.let { line(it, 0f, if (it.isWalk) at - gap.toPx() else at, surface, edge) }
		below?.let { line(it, if (it.isWalk) at + gap.toPx() else at, size.height, surface, edge) }
	}
}

private fun DrawScope.line(rail: Rail, from: Float, to: Float, surface: Color, grey: Color) {
	val x = RAIL_X.toPx()
	if (!rail.isWalk) {
		val color = Color(rail.color)
		// A black line would not be seen on the dark sheet
		if (surface.luminance() < 0.5f && color.luminance() < DARK) {
			drawLine(if (rail.isPale) lerp(grey, surface, PALE) else grey, Offset(x, from), Offset(x, to), (RIDE_WIDTH + 2.dp).toPx())
		}
		drawLine(if (rail.isPale) lerp(color, surface, PALE) else color, Offset(x, from), Offset(x, to), RIDE_WIDTH.toPx())
		return
	}
	if (rail.isDriven) {
		val color = Color(rail.color)
		if (to > from) {
			drawLine(if (rail.isPale) lerp(color, surface, PALE) else color, Offset(x, from), Offset(x, to), DRIVE_WIDTH.toPx())
		}
		return
	}
	val count = ((to - from) / 14.dp.toPx()).roundToInt()
	for (dot in 0 until count) {
		val y = from + (dot + 0.5f) * (to - from) / count
		drawCircle(if (rail.isPale) lerp(grey, surface, PALE) else grey, 3.5.dp.toPx(), Offset(x, y))
	}
}

/** The middle of the line, and where the words beside it begin. */
internal val RAIL_X = 32.dp
internal val WORDS_X = 64.dp
internal val RIDE_WIDTH = 18.dp
private val DRIVE_WIDTH = 6.dp
/** A stop with a name of one line, from one dot to the next. */
internal val STOP_HEIGHT = 40.dp
private const val DARK = 0.02f
/** So much of its colour the line loses where it lies behind. */
private const val PALE = 0.6f
/** What leaves later than in so many minutes has only the time of day. */
internal const val COUNTED = 60
