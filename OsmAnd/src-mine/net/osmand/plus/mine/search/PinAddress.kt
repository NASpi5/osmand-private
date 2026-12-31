package net.osmand.plus.mine.search

import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import java.io.IOException
import java.util.Locale
import java.util.function.Consumer
import kotlin.concurrent.thread

/** The address of a pin where the phone has no map. OpenStreetMap knows it, and is told the spot. */
class PinAddress(private val app: OsmandApplication, private val sources: OnlineSources) {

	/** [onFound] is told on the screen's thread: an empty text where there is none. False if nobody is asked. */
	fun ask(at: LatLon, onFound: Consumer<String>): Boolean {
		if (!sources.names.asks(SearchService.NAMES) || !app.settings.isInternetConnectionAvailable) {
			return false
		}
		val language = app.language?.takeIf { it.isNotEmpty() } ?: Locale.getDefault().language
		thread(name = "Address of a pin") {
			val address = find(at, language).orEmpty()
			app.runInUIThread { onFound.accept(address) }
		}
		return true
	}

	private fun find(at: LatLon, language: String): String? {
		if (sources.cover.has(at)) {
			// The map there has no street
			return null
		}
		val address = try {
			sources.names.addressAt(at, language)
		} catch (e: IOException) {
			null
		}
		LOG.info("Place: ${if (address == null) "no" else "an"} address of a pin from online")
		return address
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PinAddress::class.java)
	}
}
