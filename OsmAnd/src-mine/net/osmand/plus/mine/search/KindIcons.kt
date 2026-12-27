package net.osmand.plus.mine.search

import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import net.osmand.plus.OsmandApplication
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult

/** OsmAnd's icons for the kinds of places: that of the first of a kind's types. */
class KindIcons(private val app: OsmandApplication) {

	fun of(kind: PlaceKind): Drawable? = QuickSearchListItem.getIcon(app, SearchResult().apply {
		objectType = ObjectType.POI_TYPE
		`object` = app.poiTypes.getPoiTypeByKey(kind.mainType)
	})
}

/** An icon of OsmAnd's in our colour. */
@Composable
internal fun TintedIcon(icon: Drawable?, color: Color, size: Dp) {
	val tint = color.toArgb()
	// OsmAnd hands out one drawable for all: ours has a colour of its own
	val own = remember(icon, tint) { icon?.let { it.constantState?.newDrawable()?.mutate() ?: it.mutate() }?.apply { setTint(tint) } }
	Spacer(Modifier.size(size).drawBehind {
		own?.setBounds(0, 0, this.size.width.toInt(), this.size.height.toInt())
		own?.draw(drawContext.canvas.nativeCanvas)
	})
}
