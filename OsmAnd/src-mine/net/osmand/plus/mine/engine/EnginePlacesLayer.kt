package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.RotatedTileBox
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
import net.osmand.plus.views.layers.PointLocationLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.search.AmenitySearcher

/**
 * A tap on a place that the new engine's map shows opens that place: on its sign, named or not, or on the
 * name of a town, a part of one, a country or a lake. OsmAnd finds what is under a tap in what its own
 * renderer has drawn, and with the engine that is nothing. So the engine is asked what shows at the tap, and
 * the place is looked up in OsmAnd's maps by its OpenStreetMap number or its name, as OsmAnd does for its own
 * map. Where OsmAnd has no map of the area, the place opens with what the tiles tell of it.
 *
 * Draws nothing. It comes after the layers that know of things on the map, and speaks when none of them does. The dot of the
 * location is one of them and reaches further than it is wide, for a fingertip: a sign close by is meant when the finger is on that.
 */
class EnginePlacesLayer(context: Context) : OsmandMapLayer(context), IContextMenuProvider {

	private val words by lazy { TileWords(application.poiTypes) }

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		if (rules.isOnlyTouchableObjects || !result.isEmpty && !isBesideDot(result)) {
			return
		}
		val place = MapEngine.placeAt(result.point) ?: return
		result.allObjects.clear()
		val location = LatLon(place.latitude, place.longitude)
		val told = describe(place)
		val known = find(told, place.names)
		// OsmAnd's layer knows how to open a place
		val places = application.osmandMap.mapLayers.poiMapLayer
		if (known != null) {
			result.collect(known, places)
		} else {
			result.collect(told, places)
		}
		result.objectLatLon = location
		LOG.info("Map engine: tap on a place of the map, "
				+ if (known != null) "known to OsmAnd" else "known from the map alone")
	}

	/** Nothing but the dot of the location was found under the finger, and that is only near it. */
	private fun isBesideDot(result: MapSelectionResult): Boolean {
		val found = result.allObjects
		val dot = found.singleOrNull()?.takeIf { it.provider() is PointLocationLayer }?.`object`() as? LatLon ?: return false
		val far = MapEngine.farFromSign(dot.latitude, dot.longitude, result.point, result.tileBox, false) ?: return false
		return far > DOT_DP * result.tileBox.density
	}

	/** The place in OsmAnd's own maps, with all they tell of it. On the main thread, as OsmAnd looks it up. */
	private fun find(asked: Amenity, names: List<String>): BaseDetailsObject? {
		val resources = application.resourceManager
		return try {
			resources.amenitySearcher.searchDetailedObject(AmenitySearcher.Request(asked, ArrayList(names)),
				resources.defaultAmenitySearchSettings, null)
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: could not look a place up in OsmAnd's maps", e)
			null
		}
	}

	/** What the tiles tell of a place: its name, where it is, and what it is. */
	private fun describe(place: TilePlace): Amenity {
		val type = words.typeOf(place)
		return words.toAmenity(place, type).apply {
			// A sign without a name (a car park, a cash machine) is called what it is
			if (name.isNullOrEmpty()) {
				name = type?.translation ?: place.word
			}
		}
	}

	/** The line at the foot of the engine's map that names where it comes from. */
	override fun onSingleTap(point: PointF, tileBox: RotatedTileBox): Boolean = MapEngine.tapOnAttribution(point)

	override fun getObjectLocation(o: Any?): LatLon? = (o as? Amenity)?.location

	override fun getObjectName(o: Any?): PointDescription? =
		(o as? Amenity)?.let { PointDescription(PointDescription.POINT_TYPE_POI, it.name) }

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = true

	private companion object {
		val LOG = PlatformUtil.getLog(EnginePlacesLayer::class.java)

		/** So near to its middle a finger means the dot of the location, whatever lies there as well. */
		const val DOT_DP = 11f
	}
}
