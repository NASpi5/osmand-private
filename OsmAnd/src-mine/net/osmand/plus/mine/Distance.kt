package net.osmand.plus.mine

import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.OsmAndFormatterParams

/** How far it is in miles or kilometres, with one digit behind the point: "0.4 mi", "12.3 mi". OsmAnd tells two of them below ten miles. */
fun distanceText(app: OsmandApplication, metres: Number): String {
	val far = metres.toFloat()
	val told = OsmAndFormatter.getFormattedDistanceValue(far, app)
	val isTooFine = told.valueSrc < TEN && told.unitId in LARGE_UNITS
	return (if (isTooFine) OsmAndFormatter.getFormattedDistanceValue(far, app, ONE_DIGIT) else told).format(app)
}

private const val TEN = 9.99f
private val LARGE_UNITS = setOf(R.string.mile, R.string.km, R.string.nm)
private val ONE_DIGIT = OsmAndFormatterParams().apply { setExtraDecimalPrecision(0) }
