package net.osmand.plus.mine.search

import net.osmand.ResultMatcher
import net.osmand.data.Amenity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.poi.PoiUIFilter

/** Finds the places of a kind the way OsmAnd's own filters do. */
class KindFilter(val kind: PlaceKind, app: OsmandApplication) :
	PoiUIFilter(kind.title, "mine_" + kind.title.lowercase().replace(' ', '_'), kind.accepted(app.poiTypes), app) {

	override fun wrapResultMatcher(matcher: ResultMatcher<Amenity>?): ResultMatcher<Amenity> =
		super.wrapResultMatcher(object : ResultMatcher<Amenity> {
			override fun publish(place: Amenity): Boolean = kind.accepts(place) && (matcher == null || matcher.publish(place))

			override fun isCancelled(): Boolean = matcher != null && matcher.isCancelled
		})
}
