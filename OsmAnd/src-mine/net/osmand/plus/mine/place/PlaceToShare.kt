package net.osmand.plus.mine.place

import net.osmand.data.LatLon
import java.util.Locale

/** What somebody is told of a place: its [name], its [address] and one link, which shows it on a map in any browser. Either of the two can be missing. */
class PlaceToShare(name: String?, address: String?, at: LatLon) {

	val link: String
	val text: String

	init {
		val latitude = at.latitude.toMetre()
		val longitude = at.longitude.toMetre()
		link = "https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=$ZOOM/$latitude/$longitude"
		text = listOf(name.orEmpty().trim(), address.orEmpty().trim(), link).filter { it.isNotEmpty() }.distinct().joinToString("\n")
	}

	private fun Double.toMetre() = String.format(Locale.US, "%.5f", this)

	private companion object {
		const val ZOOM = 18
	}
}
