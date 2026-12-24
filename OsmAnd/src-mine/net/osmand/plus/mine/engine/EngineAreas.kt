package net.osmand.plus.mine.engine

import android.content.res.Resources
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.RotatedTileBox
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.io.IOException
import java.util.Locale
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.tan

/**
 * Parts of the new engine's map saved on the phone for use without a connection, each when asked for. They are
 * MapLibre's offline regions: their tiles stay whatever else the phone keeps of the map (EngineHost.keepTiles)
 * and are the very tiles the map asks for, so a saved part draws as any other.
 *
 * The limits are those OpenFreeMap, whose tiles these are, sets in its terms of use (19 December 2026): one
 * download is at most 3,000 tiles and 50 MB, made by MapLibre's own offline download, and a larger area is
 * saved in parts that the person asks for one by one. The names on the map are not part of it: their fonts
 * are kept as the map shows them, and a region would fetch every script there is, more than the tiles weigh.
 */
internal object EngineAreas {

	/** A saved part of the map. */
	class Area(
		val id: Long, val name: String, val savedAt: Long, val bytes: Long, val whole: Boolean,
		val west: Double, val south: Double, val east: Double, val north: Double,
		val region: OfflineRegion
	)

	enum class Outcome { SAVED, SAVED_IN_PART, FAILED, STOPPED }

	/** Told on the main thread. */
	interface Watcher {
		fun onAreas(areas: List<Area>)

		/** [share] of the area being saved that is there, 0 to 1, or null when none is being saved. */
		fun onSaving(share: Float?, waiting: Boolean)

		fun onOutcome(outcome: Outcome)
	}

	var watcher: Watcher? = null

	private val LOG = PlatformUtil.getLog(EngineAreas::class.java)

	/** As far in as the tiles go: the map draws closer up from these. */
	private const val CLOSEST_ZOOM = 14
	/** Of one download: tiles at the closest zoom, tiles in all, and bytes. A tile of a town is 50 to 500 kB. */
	private const val MOST_CLOSE_TILES = 150
	private const val MOST_TILES = 3000
	private const val MOST_BYTES = 50L * 1024 * 1024
	private const val MAX_LATITUDE = 85.0
	private const val TILES_SOURCE = "openmaptiles"
	/**
	 * The name the style of a region goes by in MapLibre's store. It is put there by hand and never fetched:
	 * no such host exists. It holds the tiles' address alone, so a region is its tiles and nothing else.
	 */
	private const val SAVING_STYLE = "https://mapsand.invalid/saving-style.json"

	private var saving: OfflineRegion? = null
	/** Asked for, and the region not there yet; given up meanwhile. */
	private var preparing = false
	private var givenUp = false
	private var share = 0f
	private var waiting = false
	private var started = false

	val isSaving: Boolean get() = saving != null || preparing

	/** Whether the part of the map that [box] shows is small enough for one download. */
	fun fits(box: RotatedTileBox): Boolean {
		val bounds = box.latLonBounds
		val west = bounds.left
		val east = bounds.right
		val north = bounds.top
		val south = bounds.bottom
		if (!(west < east && south < north) || north > MAX_LATITUDE || south < -MAX_LATITUDE) {
			return false
		}
		var tiles = 0L
		for (zoom in 0..CLOSEST_ZOOM) {
			tiles += tilesIn(west, south, east, north, zoom)
		}
		return tiles <= MOST_TILES && tilesIn(west, south, east, north, CLOSEST_ZOOM) <= MOST_CLOSE_TILES
	}

	/** Saves the part of the map that [box] shows. The watcher hears how it goes. False if it cannot start. */
	fun save(app: OsmandApplication, box: RotatedTileBox): Boolean {
		if (isSaving || !fits(box)) {
			return false
		}
		val bounds = box.latLonBounds
		val west = bounds.left
		val east = bounds.right
		val north = bounds.top
		val south = bounds.bottom
		val manager = managerOf(app) ?: return false
		val style = savingStyle(app) ?: return false
		val ratio = app.resources.displayMetrics.density
		preparing = true
		givenUp = false
		share = 0f
		waiting = false
		watcher?.onSaving(0f, false)
		// The name of the region it lies in, from OsmAnd's list of them, which is read from a file
		Thread {
			val name = try {
				app.regions.getSmallestBinaryMapDataObjectAt(LatLon((north + south) / 2, (west + east) / 2))
					?.key?.localeName.orEmpty()
			} catch (e: IOException) {
				""
			} catch (e: RuntimeException) {
				""
			}
			app.runInUIThread {
				try {
					manager.putResourceWithUrl(SAVING_STYLE, style, 0, 0, null, false)
					val definition = OfflineTilePyramidRegionDefinition(SAVING_STYLE,
						LatLngBounds.from(north, east, south, west), 0.0, CLOSEST_ZOOM.toDouble(), ratio)
					val about = JSONObject().put("name", name).put("at", System.currentTimeMillis())
					manager.createOfflineRegion(definition, about.toString().toByteArray(),
						object : OfflineManager.CreateOfflineRegionCallback {
							override fun onCreate(offlineRegion: OfflineRegion) = start(app, offlineRegion)

							override fun onError(error: String) {
								LOG.warn("Map engine: an area could not be saved: no region")
								end(app, Outcome.FAILED)
							}
						})
				} catch (e: RuntimeException) {
					LOG.warn("Map engine: an area could not be saved", e)
					end(app, Outcome.FAILED)
				}
			}
		}.start()
		return true
	}

	/** Gives up the area being saved: what there is of it is deleted. */
	fun stop(app: OsmandApplication) {
		if (preparing) {
			givenUp = true
			return
		}
		val region = saving ?: return
		saving = null
		region.setObserver(null)
		region.setDownloadState(OfflineRegion.STATE_INACTIVE)
		delete(app, region)
		LOG.info("Map engine: saving an area was stopped")
		watcher?.onSaving(null, false)
		watcher?.onOutcome(Outcome.STOPPED)
	}

	fun delete(app: OsmandApplication, area: Area) = delete(app, area.region)

	/** Tells the watcher which areas are saved, and how far one that is being saved is. */
	fun tell(app: OsmandApplication) {
		watcher?.onSaving(if (isSaving) share else null, waiting)
		val manager = managerOf(app) ?: return
		manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
			override fun onList(offlineRegions: Array<OfflineRegion>?) {
				val regions = offlineRegions.orEmpty().filter { it.id != saving?.id }
				val areas = ArrayList<Area>()
				var left = regions.size
				if (left == 0) {
					watcher?.onAreas(areas)
				}
				for (region in regions) {
					region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
						override fun onStatus(status: OfflineRegionStatus?) {
							status?.let { areas.add(areaOf(region, it)) }
							counted()
						}

						override fun onError(error: String?) = counted()

						private fun counted() {
							if (--left == 0) {
								watcher?.onAreas(areas.sortedByDescending { it.savedAt })
							}
						}
					})
				}
			}

			override fun onError(error: String) {
				LOG.warn("Map engine: the saved areas could not be listed")
			}
		})
	}

	private fun start(app: OsmandApplication, region: OfflineRegion) {
		preparing = false
		if (givenUp) {
			delete(app, region)
			LOG.info("Map engine: saving an area was stopped")
			watcher?.onSaving(null, false)
			watcher?.onOutcome(Outcome.STOPPED)
			return
		}
		saving = region
		started = false
		region.setObserver(object : OfflineRegion.OfflineRegionObserver {
			override fun onStatusChanged(status: OfflineRegionStatus) = onStatus(app, region, status)

			override fun onError(error: OfflineRegionError) = onTrouble(app, region, error)

			override fun mapboxTileCountLimitExceeded(limit: Long) = Unit
		})
		region.setDownloadState(OfflineRegion.STATE_ACTIVE)
	}

	private fun onStatus(app: OsmandApplication, region: OfflineRegion, status: OfflineRegionStatus) {
		if (saving !== region) {
			return
		}
		// The style has been read: the tiles are known, and counted
		if (status.isRequiredResourceCountPrecise && status.requiredResourceCount > 1) {
			started = true
		}
		val whole = started && status.isComplete
		if (whole || status.completedResourceSize > MOST_BYTES) {
			saving = null
			region.setObserver(null)
			region.setDownloadState(OfflineRegion.STATE_INACTIVE)
			LOG.info(String.format(Locale.US, "Map engine: saved an area%s, %d tiles, %.1f MB",
				if (whole) "" else " in part", status.completedTileCount, status.completedResourceSize / 1048576.0))
			end(app, if (whole) Outcome.SAVED else Outcome.SAVED_IN_PART)
			return
		}
		waiting = false
		share = if (status.requiredResourceCount > 0) {
			(status.completedResourceCount.toFloat() / status.requiredResourceCount).coerceIn(0f, 1f)
		} else {
			0f
		}
		watcher?.onSaving(share, false)
	}

	private fun onTrouble(app: OsmandApplication, region: OfflineRegion, error: OfflineRegionError) {
		if (saving !== region) {
			return
		}
		// Without the place in it: the message names the tile
		LOG.warn("Map engine: saving an area: ${error.reason}")
		if (!started) {
			// Not even the list of what to fetch: nothing will come of it
			saving = null
			region.setObserver(null)
			region.setDownloadState(OfflineRegion.STATE_INACTIVE)
			delete(app, region)
			end(app, Outcome.FAILED)
		} else if (error.reason == OfflineRegionError.REASON_CONNECTION || error.reason == OfflineRegionError.REASON_SERVER) {
			// The engine tries again by itself
			waiting = true
			watcher?.onSaving(share, true)
		}
	}

	private fun end(app: OsmandApplication, outcome: Outcome) {
		preparing = false
		watcher?.onSaving(null, false)
		watcher?.onOutcome(outcome)
		tell(app)
	}

	private fun delete(app: OsmandApplication, region: OfflineRegion) {
		region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
			override fun onDelete() = tell(app)

			override fun onError(error: String) {
				LOG.warn("Map engine: a saved area could not be deleted")
				tell(app)
			}
		})
	}

	private fun areaOf(region: OfflineRegion, status: OfflineRegionStatus): Area {
		var name = ""
		var at = 0L
		try {
			val about = JSONObject(String(region.metadata))
			name = about.optString("name")
			at = about.optLong("at")
		} catch (e: JSONException) {
			// Not one of ours: shown without a name
		}
		val bounds = region.definition.bounds
		return Area(region.id, name, at, status.completedResourceSize,
			status.isRequiredResourceCountPrecise && status.isComplete,
			bounds?.longitudeWest ?: 0.0, bounds?.latitudeSouth ?: 0.0,
			bounds?.longitudeEast ?: 0.0, bounds?.latitudeNorth ?: 0.0, region)
	}

	private fun managerOf(app: OsmandApplication): OfflineManager? = try {
		MapLibre.getInstance(app)
		OfflineManager.getInstance(app)
	} catch (e: RuntimeException) {
		LOG.warn("Map engine: no store for saved areas", e)
		null
	} catch (e: UnsatisfiedLinkError) {
		LOG.warn("Map engine: no store for saved areas", e)
		null
	}

	/** A style of the tiles alone, by the address the map's own style has for them. */
	private fun savingStyle(app: OsmandApplication): ByteArray? = try {
		val style = JSONObject(app.resources.openRawResource(R.raw.mapsand_light).bufferedReader().use { it.readText() })
		val tiles = style.getJSONObject("sources").getJSONObject(TILES_SOURCE)
		JSONObject()
			.put("version", 8)
			.put("sources", JSONObject().put(TILES_SOURCE, tiles))
			.put("layers", JSONArray().put(JSONObject().put("id", "land").put("type", "background")))
			.toString().toByteArray()
	} catch (e: JSONException) {
		LOG.warn("Map engine: the style does not tell where the tiles are", e)
		null
	} catch (e: IOException) {
		null
	} catch (e: Resources.NotFoundException) {
		null
	}

	/** How many tiles of a zoom level touch the area. */
	private fun tilesIn(west: Double, south: Double, east: Double, north: Double, zoom: Int): Long {
		val side = 1 shl zoom
		val x1 = floor((west + 180) / 360 * side).toInt().coerceIn(0, side - 1)
		val x2 = floor((east + 180) / 360 * side).toInt().coerceIn(0, side - 1)
		val y1 = floor(tileY(north) * side).toInt().coerceIn(0, side - 1)
		val y2 = floor(tileY(south) * side).toInt().coerceIn(0, side - 1)
		return (x2 - x1 + 1).toLong() * (y2 - y1 + 1)
	}

	/** Where a latitude is from the top of the map of tiles (0) to its bottom (1). */
	private fun tileY(latitude: Double): Double = (1 - asinh(tan(Math.toRadians(latitude))) / PI) / 2
}
