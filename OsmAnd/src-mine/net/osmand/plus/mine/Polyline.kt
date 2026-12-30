package net.osmand.plus.mine

import net.osmand.data.LatLon

/** A line as many services write it: each point as its steps from the one before it, in letters. [precision]: how many digits of a degree it has after the point. */
internal fun readPolyline(text: String, precision: Int): List<LatLon> {
	val points = ArrayList<LatLon>()
	var unit = 1.0
	repeat(precision) { unit *= 10 }
	var at = 0
	var latitude = 0L
	var longitude = 0L
	fun next(): Long {
		var value = 0L
		var shift = 0
		while (at < text.length) {
			val bits = text[at++].code - 63
			value = value or ((bits and 0x1F).toLong() shl shift)
			shift += 5
			if (bits < 0x20) {
				break
			}
		}
		return if (value and 1L == 0L) value shr 1 else (value shr 1).inv()
	}
	while (at < text.length) {
		latitude += next()
		longitude += next()
		points.add(LatLon(latitude / unit, longitude / unit))
	}
	return points
}
