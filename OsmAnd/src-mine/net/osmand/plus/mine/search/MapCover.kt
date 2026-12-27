package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils
import java.io.IOException

/**
 * Which parts of the world the phone has a map of. A map file says so itself, but only by a rectangle: that of London
 * reaches far into Surrey and Essex. OsmAnd has the outlines of all maps there are.
 */
class MapCover(private val app: OsmandApplication) {

	/** The last spot that a map had. */
	@Volatile
	private var covered: LatLon? = null

	/** The map of the whole world does not count: it has the towns, and no café. Reads a file: not for the screen's thread. */
	@WorkerThread
	fun has(at: LatLon): Boolean {
		if (covered.let { it != null && MapUtils.getDistance(it, at) < SAME_SPOT_METRES }) {
			return true
		}
		return try {
			app.regions.getRegionsToDownload(at.latitude, at.longitude, ArrayList()).any { app.resourceManager.checkIfObjectDownloaded(it) }
				.also { if (it) covered = at }
		} catch (e: IOException) {
			LOG.warn("The outlines of the maps cannot be read", e)
			true
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(MapCover::class.java)
		const val SAME_SPOT_METRES = 100.0
	}
}
