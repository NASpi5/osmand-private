package net.osmand.plus.mine.place

import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor

/** Finds whose holidays count at a place: OsmAnd has the outlines of all the maps there are, and with them those of the countries. */
class HolidaysAround(private val app: OsmandApplication) {

	/** By the tenth of a degree. A list asks for a thousand places at once, and each answer has to be read from a file. */
	private val known = ConcurrentHashMap<Pair<Int, Int>, BankHolidays>()

	@WorkerThread
	fun at(place: LatLon): BankHolidays {
		val field = floor(place.latitude * 10).toInt() to floor(place.longitude * 10).toInt()
		return known[field] ?: try {
			BankHolidays.of(app.regions.getRegionsToDownload(place.latitude, place.longitude, ArrayList())).also { known[field] = it }
		} catch (e: IOException) {
			LOG.warn("The outlines of the maps cannot be read", e)
			BankHolidays.of(emptyList())
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(HolidaysAround::class.java)
	}
}
