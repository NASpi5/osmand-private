package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import net.osmand.PlatformUtil
import net.osmand.binary.ObfConstants
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.RotatedTileBox
import net.osmand.osm.edit.Entity.EntityType
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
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
 * Draws nothing. It comes after the layers that know of things on the map, and speaks when none of them does.
 */
class EnginePlacesLayer(context: Context) : OsmandMapLayer(context), IContextMenuProvider {

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		if (rules.isOnlyTouchableObjects || !result.isEmpty) {
			return
		}
		val place = MapEngine.placeAt(result.point) ?: return
		val location = LatLon(place.latitude, place.longitude)
		val asked = Amenity()
		val type = when (place.osmType) {
			NODE -> EntityType.NODE
			WAY -> EntityType.WAY
			RELATION -> EntityType.RELATION
			else -> null
		}
		if (type != null && place.osmId > 0) {
			asked.id = ObfConstants.createMapObjectIdFromCleanOsmId(place.osmId, type)
		}
		asked.location = location
		val known = find(asked, place.names)
		// OsmAnd's layer knows how to open a place
		val places = application.osmandMap.mapLayers.poiMapLayer
		if (known != null) {
			result.collect(known, places)
		} else {
			result.collect(describe(asked, place), places)
		}
		result.objectLatLon = location
		LOG.info("Map engine: tap on a place of the map, "
				+ if (known != null) "known to OsmAnd" else "known from the map alone")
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

	/** What the tiles tell of a place: its name, where it is, and its kind in OpenStreetMap's words. */
	private fun describe(asked: Amenity, place: EnginePlace): Amenity {
		val kinds = application.poiTypes
		val kind = kinds.getPoiTypeByKey(place.subclass) ?: kinds.getPoiTypeByKey(place.kind)
		// A sign without a name (a car park, a cash machine) is called what it is
		asked.name = place.names.firstOrNull() ?: kind?.translation ?: place.subclass.ifEmpty { place.kind }
		if (kind != null) {
			asked.type = kind.category
			asked.subType = kind.keyName
		} else {
			asked.type = kinds.otherPoiCategory
			asked.subType = place.subclass.ifEmpty { place.kind }
		}
		return asked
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

		/** What a thing is in OpenStreetMap, as the tiles number it. */
		const val NODE = 1
		const val WAY = 2
		const val RELATION = 3
	}
}
