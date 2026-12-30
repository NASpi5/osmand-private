package net.osmand.plus.mine.search

import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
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
import net.osmand.data.Amenity
import net.osmand.data.FavouritePoint
import net.osmand.osm.AbstractPoiType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.place.PlaceGlyphs
import net.osmand.plus.mine.place.isJustArticle
import net.osmand.plus.mine.saved.SavedSign
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import java.util.Locale

/** The pictures of what is found and of what can be looked for: those that the map has on its signs. What has none of them has OsmAnd's icon. */
class KindIcons(private val app: OsmandApplication) {

	private val glyphs by lazy { PlaceGlyphs.of(app) }

	fun of(kind: PlaceKind): Drawable? = glyphs.of(word(kind.title), kind.mainType)?.asDrawable() ?: QuickSearchListItem.getIcon(app, SearchResult().apply {
		objectType = ObjectType.POI_TYPE
		`object` = app.poiTypes.getPoiTypeByKey(kind.mainType)
	})

	fun of(result: SearchResult): Drawable? = when (val thing = result.`object`) {
		is KindSearch -> of(thing.kind)
		is PlaceLink -> drawing(R.drawable.mine_ic_link)
		is Amenity -> if (isJustArticle(thing)) drawing(R.drawable.mine_ic_pin) else glyphs.of(thing)?.asDrawable()
		is OnlinePlace -> glyphs.of(word(thing.kind))?.asDrawable() ?: drawing(R.drawable.mine_ic_pin)
		is AbstractPoiType -> glyphs.of(thing.keyName)?.asDrawable()
		is FavouritePoint -> glyphs.of(SavedSign.pictureOf(app, thing))?.asDrawable()
		else -> if (result.objectType in SPOTS) drawing(R.drawable.mine_ic_pin) else null
	} ?: QuickSearchListItem.getIcon(app, result)

	private fun drawing(@DrawableRes id: Int): Drawable? = AppCompatResources.getDrawable(app, id)

	/** "Tea rooms", as the pictures go by it. */
	private fun word(title: String): String = title.lowercase(Locale.ENGLISH).replace(' ', '_')

	private companion object {
		/** No more than somewhere on the map. */
		val SPOTS = setOf(ObjectType.CITY, ObjectType.VILLAGE, ObjectType.BOUNDARY, ObjectType.POSTCODE, ObjectType.STREET, ObjectType.STREET_INTERSECTION,
			ObjectType.HOUSE, ObjectType.LOCATION)
	}
}

/** Such a picture in our colour. */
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
