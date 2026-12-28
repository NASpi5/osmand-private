package net.osmand.plus.mine.search

import android.os.Process
import android.os.SystemClock
import androidx.annotation.UiThread
import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.plus.OsmandApplication
import net.osmand.search.core.SearchSettings
import net.osmand.util.MapUtils
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The [KnownPlaces] of the maps on the phone, as far as somebody around here may think of them. Reading them takes a second or so, on a
 * thread that gives way to all others: once the map is on the screen, and again when the search is around some other place, or there are
 * other maps.
 */
class KnownMaps(private val app: OsmandApplication) {

	/** None until they have been read. */
	@Volatile
	internal var places = KnownPlaces(emptyList())
		private set

	/** What the [places] are from. Of the screen's thread, as is all below. */
	private var around: LatLon? = null
	private var sources = emptyList<Any?>()
	private var isBusy = false

	/** Has them read, if that was not done yet for [spot]. */
	@UiThread
	fun prepare(spot: LatLon) {
		if (isBusy) {
			return
		}
		if (app.isApplicationInitializing) {
			isBusy = true
			app.appInitializer.addOnFinishListener {
				app.runInUIThread {
					isBusy = false
					prepare(spot)
				}
			}
			return
		}
		val maps = mapsAround(spot)
		val language = app.settings.MAP_PREFERRED_LOCALE.get()
		val isTransliterated = app.settings.MAP_TRANSLITERATE_NAMES.get()
		val sources = maps.flatMap { listOf<Any?>(it.file.name, it.file.lastModified()) } + listOf<Any?>(language, isTransliterated)
		if (sources == this.sources && around.let { it != null && MapUtils.getDistance(it, spot) < MOVED_METRES }) {
			return
		}
		around = spot
		this.sources = sources
		isBusy = true
		val settings = app.searchUICore.core.searchSettings.setLangs(app.language, language, isTransliterated)
		Thread({
			Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
			read(maps, spot, settings)
			app.runInUIThread { isBusy = false }
		}, "Known places").start()
	}

	private fun read(maps: List<BinaryMapIndexReader>, spot: LatLon, settings: SearchSettings) {
		val reader = KnownPlaceReader(app.poiTypes, settings, spot)
		val all = LinkedHashMap<Any, KnownPlace>()
		val chains = HashMap<String, Int>()
		for ((i, map) in maps.withIndex()) {
			val began = SystemClock.elapsedRealtime()
			try {
				// A reader is for one thread, and the app's own are at work
				val own = BinaryMapIndexReader(RandomAccessFile(map.file, "r"), map.file)
				try {
					for (place in reader.read(own, map)) {
						all.putIfAbsent((place.`object` as MapObject).let { it.javaClass to it.id }, place)
					}
					reader.chainsOf(own).forEach { (name, count) -> chains[name] = (chains[name] ?: 0) + count }
				} finally {
					own.close()
				}
			} catch (e: IOException) {
				LOG.warn("Known places: a map cannot be read", e)
			}
			val news = KnownPlaces(all.values.toList(), HashMap(chains))
			places = news
			LOG.info("Known places: ${news.size} with map ${i + 1} of ${maps.size}, in ${SystemClock.elapsedRealtime() - began} ms")
		}
	}

	/** The nearest one, the map of the world for its towns, and the others by how near they are. Those of heights or of roads are not maps of their own. */
	private fun mapsAround(spot: LatLon): List<BinaryMapIndexReader> {
		val x = MapUtils.get31TileNumberX(spot.longitude)
		val y = MapUtils.get31TileNumberY(spot.latitude)
		val (world, others) = app.resourceManager.fileReaders.mapNotNull { it.shallowReader }
			.filter { it.containsPoiData() && (it.isBasemap || it.containsAddressData()) }.partition { it.isBasemap }
		val near = others.map { map -> map to map.poiIndexes.minOf {
			MapUtils.measuredDist31(x, y, x.coerceIn(it.left31, it.right31), y.coerceIn(it.top31, it.bottom31)) } }
			.filter { it.second <= AROUND_METRES }.sortedBy { it.second }.take(MOST_MAPS).map { it.first }
		return near.take(1) + world + near.drop(1)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(KnownMaps::class.java)
		const val AROUND_METRES = 100_000.0
		const val MOST_MAPS = 6
		/** From here on others are the well-known ones around there. */
		const val MOVED_METRES = 25_000.0
	}
}
