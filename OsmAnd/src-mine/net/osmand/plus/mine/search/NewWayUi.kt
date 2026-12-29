package net.osmand.plus.mine.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.osmand.plus.R
import net.osmand.plus.mine.directions.StartSign
import net.osmand.plus.routepreparationmenu.data.PointType

/**
 * Directions that lead nowhere yet, as in Google Maps: their two ends one under the other, each of which is asked for by a tap on it,
 * the button that turns them round, and the ways to travel. The marked one is taken once both ends are known.
 */
@Composable
internal fun NewWayHead(page: SearchPage, way: NewWay) {
	Row(Modifier.fillMaxWidth().padding(4.dp)) {
		BackArrow(page)
		Signs(way)
		Column(Modifier.weight(1f).padding(start = 8.dp)) {
			EndField(way.start, stringResource(R.string.mine_choose_start), stringResource(R.string.mine_route_change_start)) {
				page.chooseEnd(PointType.START)
			}
			EndField(way.end, stringResource(R.string.mine_choose_destination), stringResource(R.string.mine_route_change_end)) {
				page.chooseEnd(PointType.TARGET)
			}
		}
		IconButton(onClick = page::turnWay, modifier = Modifier.align(Alignment.CenterVertically)) {
			Icon(painterResource(R.drawable.ic_action_change_navigation_points), stringResource(R.string.mine_route_swap),
				tint = MaterialTheme.colorScheme.onSurfaceVariant)
		}
	}
	WaysToTravel(page)
}

/** The start's and the destination's, each beside its field, and three dots that lead from the one to the other. */
@Composable
private fun Signs(way: NewWay) {
	val dots = MaterialTheme.colorScheme.outline
	Box(Modifier.size(SIGN, ROW * 2)) {
		Canvas(Modifier.matchParentSize()) {
			for (step in -1..1) {
				drawCircle(dots, 1.5.dp.toPx(), center + Offset(0f, step * 6.dp.toPx()))
			}
		}
		Box(Modifier.padding(top = (ROW - SIGN) / 2)) { StartSign(way.start?.isHere == true) }
		Icon(painterResource(R.drawable.ic_action_marker_dark), null, Modifier.padding(top = ROW + (ROW - SIGN) / 2).size(SIGN),
			tint = colorResource(R.color.mine_pin))
	}
}

@Composable
private fun EndField(end: WayEnd?, hint: String, change: String, onClick: () -> Unit) {
	val colors = MaterialTheme.colorScheme
	Box(Modifier.fillMaxWidth().height(ROW), contentAlignment = Alignment.Center) {
		Surface(Modifier.fillMaxWidth().height(40.dp).clip(FIELD_SHAPE).clickable(onClickLabel = change, onClick = onClick), FIELD_SHAPE,
			colors.surface, border = BorderStroke(1.dp, colors.outlineVariant)) {
			Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
				Text(when {
					end == null -> hint
					end.isHere -> stringResource(R.string.mine_your_location)
					else -> end.name ?: stringResource(R.string.mine_dropped_pin)
				}, color = if (end == null) colors.onSurfaceVariant else colors.onSurface, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
					overflow = TextOverflow.Ellipsis)
			}
		}
	}
}

/** Each a sign over a word, in the order of the tabs that the directions have. There is no time to tell yet. */
@Composable
private fun WaysToTravel(page: SearchPage) {
	val colors = MaterialTheme.colorScheme
	val state = page.state
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).padding(horizontal = 4.dp).selectableGroup(),
			horizontalArrangement = Arrangement.SpaceAround) {
			state.travels.forEach { mode ->
				val isMarked = mode == state.travel
				val colour = if (isMarked) colors.primary else colors.onSurfaceVariant
				Column(
					Modifier.selectable(isMarked, role = Role.RadioButton) { page.travelBy(mode) }.padding(horizontal = 14.dp)
						.width(IntrinsicSize.Max).heightIn(min = 72.dp),
					verticalArrangement = Arrangement.SpaceBetween,
					horizontalAlignment = Alignment.CenterHorizontally
				) {
					Column(Modifier.padding(top = 12.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
						Icon(painterResource(mode.iconRes), null, Modifier.size(SIGN), tint = colour)
						Text(mode.toHumanString(), Modifier.padding(top = 2.dp), color = colour, style = MaterialTheme.typography.labelLarge, maxLines = 1)
					}
					Box(Modifier.fillMaxWidth().height(3.dp).background(if (isMarked) colors.primary else Color.Transparent, LINE_SHAPE))
				}
			}
		}
	}
	HorizontalDivider(color = colors.outlineVariant)
}

/** A field with the space around it. */
private val ROW = 48.dp
private val SIGN = 24.dp
private val FIELD_SHAPE = RoundedCornerShape(10.dp)
private val LINE_SHAPE = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
