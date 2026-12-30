package net.osmand.plus.mine.map

import net.osmand.plus.helpers.TargetPoint
import net.osmand.plus.mapcontextmenu.controllers.SelectedGpxMenuController.SelectedGpxPoint
import net.osmand.plus.mine.engine.MapEngine
import net.osmand.plus.mine.place.PinShape
import net.osmand.plus.views.layers.FavouritesLayer
import net.osmand.plus.views.layers.MapMarkersLayer
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.PlaceDetailsObject
import net.osmand.plus.views.layers.SelectedMapObject
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.shared.gpx.primitives.WptPt

/**
 * Of several things under a finger the one it is nearest to, which opens at once as in Google Maps. OsmAnd lists them all under
 * "What's here" and asks which was meant, and in a street full of bicycle parking nearly every tap ended there.
 *
 * A track is under the finger wherever that is on its line: it is meant where there is nothing else.
 */
class UnderFinger(private val result: MapSelectionResult) {

	/** Null if there are only tracks among them, or on OsmAnd's own map. Of two that are as near the later one: that lies on top, as a rule. */
	fun nearest(found: List<SelectedMapObject>): SelectedMapObject? =
		found.asReversed().mapNotNull { thing -> farFrom(thing)?.let { thing to it } }.minByOrNull { it.second }?.first

	/** How far the finger is from the middle of its sign, in pixels. Null for a track, and on OsmAnd's own map. */
	fun farFrom(thing: SelectedMapObject): Float? {
		val what = thing.`object`()
		val layer = thing.provider()
		if (layer == null || what is SelectedGpxPoint) {
			return null
		}
		val place = layer.getObjectLocation(what) ?: return null
		// The signs of these stand on their places, the others lie on them. A saved place and what it was saved from are one thing here
		val height = when {
			// By car all the signs of a route are larger
			what is TargetPoint -> if (what.start || what.intermediate) 0f else PinShape.CHOSEN.height * ((layer as? OsmandMapLayer)?.textScale ?: 1f)
			layer is FavouritesLayer || layer is MapMarkersLayer || what is WptPt
					|| what is PlaceDetailsObject && (what.favouritePoint != null || what.wptPt != null) -> PinShape.SIGN.height
			else -> 0f
		}
		return MapEngine.farFromSign(place.latitude, place.longitude, result.point, result.tileBox, height)
	}
}
