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
import net.osmand.plus.mine.map.UnderFinger
import net.osmand.plus.mine.place.PinShape
import net.osmand.plus.mine.search.SearchPins
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.search.AmenitySearcher
import kotlin.math.max

/**
 * A tap on a place that the new engine's map shows opens that place: on its sign, named or not, or on the
 * name of a town, a part of one, a country or a lake. OsmAnd finds what is under a tap in what its own
 * renderer has drawn, and with the engine that is nothing. So the engine is asked what shows at the tap, and
 * the place is looked up in OsmAnd's maps by its OpenStreetMap number or its name, as OsmAnd does for its own
 * map. Where OsmAnd has no map of the area, the place opens with what the tiles tell of it.
 *
 * Draws nothing. It comes after the layers that know of things on the map. They look further around a finger than what they show is
 * wide: a place of the map is meant when the finger is nearer to that, and on none of the others.
 */
class EnginePlacesLayer(context: Context) : OsmandMapLayer(context), IContextMenuProvider {

	private val words by lazy { TileWords(application.poiTypes) }

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		if (rules.isOnlyTouchableObjects) {
			return
		}
		val tapped = MapEngine.placeAt(result.point) ?: return
		if (!isMeant(tapped, result)) {
			return
		}
		val place = tapped.place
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

	/**
	 * What the other layers show lies on top: with the finger on that, or on what a search has found, it is meant. A track is under the
	 * finger wherever that is on its line, and gives way to a sign that is under it as well.
	 */
	private fun isMeant(tapped: TappedPlace, result: MapSelectionResult): Boolean {
		val finger = UnderFinger(result)
		val onSign = PinShape.SIGN.radius * result.tileBox.density
		return result.allObjects.none { thing ->
			val far = finger.farFrom(thing)
			SearchPins.isTouched(thing.`object`()) || if (far == null) tapped.far > onSign else far <= max(onSign, tapped.far)
		}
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
	}
}
