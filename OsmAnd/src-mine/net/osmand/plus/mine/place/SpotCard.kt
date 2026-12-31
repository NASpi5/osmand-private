package net.osmand.plus.mine.place

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.openlocationcode.OpenLocationCode
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.plus.GeocodingLookupService.AddressLookupRequest
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.coordinates.CoordinateFormatFormatter
import net.osmand.shared.settings.coordinates.CoordinateFormatIds
import java.util.Locale
import kotlin.math.abs

/** What one can tell others of a spot that is no place of its own: a dropped pin, or where the phone is. */
internal class SpotCard(private val app: OsmandApplication, val at: LatLon, val isPin: Boolean) {

	/** Its Plus Code. Once the town is known it is the short one with that, as people pass them on: "GV2G+75 London". */
	var code: String by mutableStateOf(OpenLocationCode.encode(at.latitude, at.longitude))
		private set

	/** As OsmAnd's settings want them. Plain degrees are written the way that other apps read them. */
	val coordinates: String = app.settings.run { coordinateFormatSettingsStorage.getPrimaryId(applicationMode) }.let {
		if (it == CoordinateFormatIds.BUILTIN_DDD || it == CoordinateFormatIds.BUILTIN_OLC) String.format(Locale.US, "%.5f, %.5f", at.latitude, at.longitude)
		else CoordinateFormatFormatter.formatPrimary(app, at.latitude, at.longitude)
	}

	/** Somebody wants to know what that code is. */
	var isAsked by mutableStateOf(false)

	init {
		val addresses = app.geocodingLookupService
		addresses.lookupAddress(AddressLookupRequest(at, { addresses.lastFoundCity?.let(::goBy) }, null))
	}

	private fun goBy(town: City) {
		val middle = town.location ?: return
		// Of a suburb or a hamlet nobody finds the middle by its name
		if (town.type in TOWNS && abs(at.latitude - middle.latitude) < NEAR && abs(at.longitude - middle.longitude) < NEAR) {
			val name = town.getName(app.settings.MAP_PREFERRED_LOCALE.get(), app.settings.MAP_TRANSLITERATE_NAMES.get())
			code = OpenLocationCode.encode(at.latitude, at.longitude).drop(REGION_LETTERS) + " " + name
		}
	}

	private companion object {
		/** Those stand for a field of one degree. Without them the code is right within half of that from the town: a little less, since others may have its middle elsewhere. */
		const val REGION_LETTERS = 4
		const val NEAR = 0.3
		val TOWNS = setOf(CityType.CITY, CityType.TOWN, CityType.VILLAGE)
	}
}
