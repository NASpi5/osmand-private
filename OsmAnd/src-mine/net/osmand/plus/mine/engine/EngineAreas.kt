package net.osmand.plus.mine.engine

import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import java.util.concurrent.atomic.AtomicInteger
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
 * saved in parts that the person asks for one by one.
 *
 * The names on the map need the letters of their fonts, which the engine fetches script by script as names
 * show. A region would fetch every script there is of each font, more than its tiles weigh. So the first
 * area brings the scripts in [LETTERS] along, some 3 MB, and later ones find them there.
 */
internal object EngineAreas {

	/** A saved part of the map. */
	class Area(
		val id: Long, val name: String, val savedAt: Long, val bytes: Long, val whole: Boolean,
		val west: Double, val south: Double, val east: Double, val north: Double,
		val region: OfflineRegion
	)

	/** [SAVED_IN_PART]: stopped at the limit of one download. [HALTED]: no more of it came, the rest is kept. */
	enum class Outcome { SAVED, SAVED_IN_PART, HALTED, FAILED, STOPPED }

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
	private const val FONT = "{fontstack}"
	private const val RANGE = "{range}"
	private const val HEX = "0123456789abcdef"
	/**
	 * The name the style of a region goes by in MapLibre's store. It is put there by hand and never fetched:
	 * no such host exists. It holds the tiles' address alone, so a region is its tiles and nothing else.
	 */
	private const val SAVING_STYLE = "https://mapsand.invalid/saving-style.json"
	/**
	 * The letters kept with a saved area, as the files of a font are cut: Latin with all its accents, the
	 * marks that go with it, Greek, Cyrillic, Armenian and Hebrew, Arabic, and dashes and quotes. Chinese,
	 * Japanese and Korean are drawn with the phone's own fonts. Other scripts need a connection once.
	 */
	private val LETTERS = arrayOf("0-255", "256-511", "512-767", "768-1023", "1024-1279", "1280-1535",
		"1536-1791", "7680-7935", "8192-8447")
	/** Where the files of letters are said to lie as pictures: nowhere that matters, the style is never drawn. */
	private const val NOWHERE = "[[0,1],[1,1],[1,0],[0,0]]"

	/** MapLibre writes what it has fetched, and tells how far the download is, once in so many tiles. */
	private const val LOT = 64
	/** At least so many tiles tell what a tile of the area weighs. */
	private const val WEIGHED = 32
	/** The download is looked at this often, in milliseconds. */
	private const val LOOK_MILLIS = 1000L
	/** After so many looks in a row at a download that neither gets anything nor waits to ask again, it is over. */
	private const val QUIET_LOOKS = 60
	/** A reason MapLibre gives for a failure, which its class for them does not name: the server asks for a pause. */
	private const val REASON_RATE_LIMIT = "REASON_RATE_LIMIT"

	// Read by the threads that fetch (isSaving)
	@Volatile
	private var saving: OfflineRegion? = null
	/** Asked for, and the region not there yet; given up meanwhile. */
	@Volatile
	private var preparing = false
	private var givenUp = false
	private var share = 0f
	private var waiting = false
	private var started = false

	private val handler = Handler(Looper.getMainLooper())
	/** What has come through the network since MapLibre last told how far the download is. From any thread. */
	private val fetched = AtomicInteger()
	private var fetchedThen = 0
	/** By MapLibre's last count: what is there of the area, and what it needs. */
	private var there = 0L
	private var needed = 0L
	/** What a file of the area weighs, by the last lot of them, and the count and size that lot began at. */
	private var weight = 0L
	private var countThen = 0L
	private var sizeThen = 0L
	/** MapLibre's last word was a failure after which it asks again by itself. */
	private var retrying = false
	private var quiet = 0
	private var lookedAt = 0L

	val isSaving: Boolean get() = saving != null || preparing

	/** Something the engine asked for has come through the network. From the thread that fetched it. */
	fun onFetched() {
		if (saving != null) {
			fetched.incrementAndGet()
		}
	}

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
		fetched.set(0)
		fetchedThen = 0
		there = 0L
		needed = 0L
		weight = 0L
		countThen = 0L
		sizeThen = 0L
		retrying = false
		quiet = 0
		lookedAt = SystemClock.uptimeMillis()
		handler.postDelayed({ look(app, region) }, LOOK_MILLIS)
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
		// MapLibre tells its count once in 64 tiles that it fetches, which may weigh 20 MB: the download ends
		// before the lot that would take it over the limit, reckoned from what the tiles before weighed
		val count = status.completedResourceCount
		val size = status.completedResourceSize
		if (count - countThen >= WEIGHED) {
			weight = (size - sizeThen) / (count - countThen)
			countThen = count
			sizeThen = size
		}
		val next = if (started) (status.requiredResourceCount - count).coerceIn(0L, LOT.toLong()) else 0L
		if (whole || size > MOST_BYTES || size + next * weight > MOST_BYTES) {
			saving = null
			region.setObserver(null)
			region.setDownloadState(OfflineRegion.STATE_INACTIVE)
			// All but the tiles and the style are files of letters
			val letters = (status.completedResourceCount - status.completedTileCount - 1).coerceAtLeast(0)
			LOG.info(String.format(Locale.US, "Map engine: saved an area%s, %d tiles and %d files of letters, %.1f MB",
				if (whole) "" else " in part", status.completedTileCount, letters,
				status.completedResourceSize / 1048576.0))
			end(app, if (whole) Outcome.SAVED else Outcome.SAVED_IN_PART)
			return
		}
		there = count
		needed = status.requiredResourceCount
		fetched.set(0)
		fetchedThen = 0
		retrying = false
		quiet = 0
		show(false)
	}

	/**
	 * A look at the download, once a second. MapLibre says how far it is once in 64 tiles, says nothing while
	 * the phone has no connection, and nothing when it has given a tile up for good or cannot write: without
	 * this the sheet stood still, said that it saved where it waited, and a download that could not end never did.
	 */
	private fun look(app: OsmandApplication, region: OfflineRegion) {
		if (saving !== region) {
			return
		}
		val now = SystemClock.uptimeMillis()
		val offline = !app.settings.isInternetConnectionAvailable(true)
		val came = fetched.get()
		if (came != fetchedThen) {
			// Something came through: the connection is there
			fetchedThen = came
			retrying = false
			quiet = 0
		} else if (offline || retrying || !started || EngineFetch.isAsking || now - lookedAt > 3 * LOOK_MILLIS) {
			// Nothing is due: there is no connection, MapLibre waits before it asks again, an answer is on its
			// way (slowly), or the app has slept
			quiet = 0
		} else if (++quiet >= QUIET_LOOKS) {
			// Nothing comes and nothing is asked for again: the server refuses a tile for good, or the phone is full
			saving = null
			region.setObserver(null)
			region.setDownloadState(OfflineRegion.STATE_INACTIVE)
			LOG.warn("Map engine: saving an area came to a halt, $there of $needed files are kept")
			end(app, Outcome.HALTED)
			return
		}
		lookedAt = now
		show(offline || retrying)
		handler.postDelayed({ look(app, region) }, LOOK_MILLIS)
	}

	/** Tells the watcher how far the download is, and whether it [waits] for a connection. */
	private fun show(waits: Boolean) {
		// What has come since MapLibre's last count is on its way into the store. Never back: the count of what
		// came holds the map's own tiles too
		val far = if (started && needed > 0) {
			((there + minOf(fetched.get(), LOT)).toFloat() / needed).coerceIn(0f, 1f)
		} else {
			0f
		}
		if (far > share || waits != waiting) {
			share = maxOf(share, far)
			waiting = waits
			watcher?.onSaving(share, waiting)
		}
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
		} else if (error.reason == OfflineRegionError.REASON_CONNECTION || error.reason == OfflineRegionError.REASON_SERVER
			|| error.reason == REASON_RATE_LIMIT) {
			// The engine tries again by itself
			retrying = true
			quiet = 0
			show(true)
		} else {
			// It does not try this one again: whether anything else still comes is for look() to see
			retrying = false
		}
	}

	private fun end(app: OsmandApplication, outcome: Outcome) {
		preparing = false
		waiting = false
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

	/** What the map has kept of all that was looked at goes off the phone, but for the saved areas. [onDone]: whether it has. */
	fun forgetRest(app: OsmandApplication, onDone: (Boolean) -> Unit) {
		val manager = managerOf(app) ?: return onDone(false)
		manager.clearAmbientCache(object : OfflineManager.FileSourceCallback {
			override fun onSuccess() = onDone(true)

			override fun onError(message: String) {
				LOG.warn("Map engine: could not delete what it has kept of the map: $message")
				onDone(false)
			}
		})
	}

	private fun managerOf(app: OsmandApplication): OfflineManager? = try {
		MapLibre.getInstance(app)
		EngineFetch.install(app)
		OfflineManager.getInstance(app)
	} catch (e: RuntimeException) {
		LOG.warn("Map engine: no store for saved areas", e)
		null
	} catch (e: UnsatisfiedLinkError) {
		LOG.warn("Map engine: no store for saved areas", e)
		null
	}

	/**
	 * A style of what a saved area holds: the tiles, by the address the map's own style has for them, and
	 * the files of letters of each font the map writes in. Those are named as pictures: a region fetches a
	 * picture as it is and keeps it under its address, where the map then finds its letters. Named as the
	 * style's fonts they would come with every script there is.
	 */
	private fun savingStyle(app: OsmandApplication): ByteArray? = try {
		val style = JSONObject(app.resources.openRawResource(R.raw.mapsand_light).bufferedReader().use { it.readText() })
		val sources = JSONObject().put(TILES_SOURCE, style.getJSONObject("sources").getJSONObject(TILES_SOURCE))
		// The phone's own letters are on the phone already
		val address = if (PhoneLetters.areThere) "" else style.optString("glyphs")
		if (address.contains(FONT) && address.contains(RANGE)) {
			var number = 0
			for (font in fontsOf(style)) {
				for (range in LETTERS) {
					val file = address.replace(FONT, encoded(font)).replace(RANGE, range)
					sources.put("letters-${number++}", JSONObject().put("type", "image").put("url", file)
						.put("coordinates", JSONArray(NOWHERE)))
				}
			}
		}
		JSONObject()
			.put("version", 8)
			.put("sources", sources)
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

	/** The fonts a style writes in, each by the name the engine asks for its letters with. */
	private fun fontsOf(style: JSONObject): Set<String> {
		val fonts = LinkedHashSet<String>()
		val layers = style.optJSONArray("layers") ?: return fonts
		for (index in 0 until layers.length()) {
			val font = layers.optJSONObject(index)?.optJSONObject("layout")?.optJSONArray("text-font") ?: continue
			val names = (0 until font.length()).map { font.opt(it) }
			// Plain names only: not a rule that picks a font
			if (names.isNotEmpty() && names.all { it is String }) {
				fonts.add(names.joinToString(","))
			}
		}
		return fonts
	}

	/** A font's name as the engine writes it into an address (its util::percentEncode). */
	private fun encoded(name: String): String {
		val address = StringBuilder()
		for (byte in name.toByteArray()) {
			val letter = byte.toInt() and 0xFF
			val plain = letter in 'a'.code..'z'.code || letter in 'A'.code..'Z'.code || letter in '0'.code..'9'.code
					|| letter == '-'.code || letter == '_'.code || letter == '.'.code || letter == '~'.code
			if (plain) {
				address.append(letter.toChar())
			} else {
				address.append('%').append(HEX[letter shr 4]).append(HEX[letter and 0x0F])
			}
		}
		return address.toString()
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
