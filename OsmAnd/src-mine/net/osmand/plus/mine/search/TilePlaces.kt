package net.osmand.plus.mine.search

import androidx.annotation.WorkerThread
import net.osmand.PlatformUtil
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.engine.TilePlace
import net.osmand.plus.mine.engine.TileReader
import net.osmand.plus.mine.engine.TileWords
import net.osmand.plus.mine.privacy.DoorClient
import net.osmand.util.MapUtils
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The places of parts of the world that no map on the phone has: from the tiles that the new engine draws its map from.
 * They have every café by its name, though neither its hours nor its street.
 *
 * Their server learns which tiles that were, as it does from the map on the screen, and nothing of what was looked for.
 * An area is read from its middle on until there is enough: a tile of a big city is half a megabyte. What was read is
 * kept on the phone for a day. The switch of the search online is that of this one as well, and the page on privacy has one for it alone.
 */
class TilePlaces(private val app: OsmandApplication, private val cover: MapCover) {

	private val online = OnlineSearch(app)
	private val words by lazy { TileWords(app.poiTypes) }

	private val client by lazy {
		DoorClient(app.onlineDoor) {
			OkHttpClient.Builder().cache(Cache(File(app.cacheDir, "places"), CACHE_BYTES))
				.connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS).readTimeout(READ_SECONDS, TimeUnit.SECONDS)
		}
	}

	/** The last tiles that were read, or are being read. */
	private val tiles = object : LinkedHashMap<Long, FutureTask<List<TilePlace>>>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: Map.Entry<Long, FutureTask<List<TilePlace>>>) = size > MOST_KEPT
	}

	/** Whether this is where to look for places around that spot: no map on the phone has it, and the search may go online. */
	@WorkerThread
	fun isFor(at: LatLon): Boolean = online.asks(SearchService.TILES) && !cover.has(at)

	/** No tile that has been read stays on the phone. An IOException if one does. */
	@WorkerThread
	fun forget() {
		synchronized(tiles) { tiles.clear() }
		client.get().cache?.evictAll()
	}

	/** The places of a kind around the spot. No more tiles are read once there are [enough] that surely are one. Waits; an IOException if none comes. */
	@WorkerThread
	fun ofKind(kind: PlaceKind, at: LatLon, enough: Int, isCancelled: () -> Boolean): List<Amenity> =
		find(at, { all -> (if (kind.isMixed) all.count { kind.rankOf(it) == PlaceKind.SURE } else all.size) >= enough }, MOST_TILES, isCancelled) { place ->
			words.typeOf(place)?.takeIf { kind.mayBe(it.keyName) }?.let { words.toAmenity(place, it) }?.takeIf(kind::accepts)
		}

	/** The places around the spot that go by that name. Waits; an IOException if none comes. */
	@WorkerThread
	fun named(name: String, at: LatLon, isCancelled: () -> Boolean): List<Amenity> {
		val ranking = NameRanking(name)
		// Its longest word, or the beginning of that: a look at each of ten thousand names has to be a short one
		val glance = wordsOf(name).maxByOrNull { it.length }?.take(GLANCE) ?: return emptyList()
		fun fits(other: String) = other.isNotEmpty() && holds(other, glance) && ranking.fits(other)
		return find(at, { it.size >= ENOUGH_NAMED }, TILES_FOR_NAMES, isCancelled) { place ->
			if (fits(place.name) || fits(place.latinName) || fits(place.englishName)) words.toAmenity(place) else null
		}
	}

	private fun find(at: LatLon, isEnough: (Collection<Amenity>) -> Boolean, most: Int, isCancelled: () -> Boolean, pick: (TilePlace) -> Amenity?): List<Amenity> {
		val began = System.nanoTime()
		val x = MapUtils.getTileNumberX(ZOOM.toFloat(), at.longitude)
		val y = MapUtils.getTileNumberY(ZOOM.toFloat(), at.latitude)
		val nearest = (-2..2).flatMap { right -> (-2..2).map { down -> Tile(floor(x).toInt() + right, floor(y).toInt() + down) } }
			.sortedBy { hypot(it.x + 0.5 - x, it.y + 0.5 - y) }.take(most)
		val found = LinkedHashMap<Any, Amenity>()
		var read = 0
		var failure: IOException? = null
		for (part in nearest.chunked(AT_ONCE)) {
			if (isCancelled() || isEnough(found.values)) {
				break
			}
			val picked = arrayOfNulls<List<Amenity>>(part.size)
			val failures = arrayOfNulls<IOException>(part.size)
			part.mapIndexed { i, tile ->
				thread(name = "Tile places") {
					try {
						picked[i] = placesOf(tile).mapNotNull(pick)
					} catch (e: IOException) {
						failures[i] = e
					}
				}
			}.forEach { it.join() }
			read += picked.count { it != null }
			failure = failures.firstNotNullOfOrNull { it } ?: failure
			// What lies on the edge of a tile is in the next one as well
			picked.forEach { places -> places?.forEach { found.putIfAbsent(it.id ?: it.location, it) } }
			if (read == 0) {
				break
			}
		}
		LOG.info("Tile places: ${found.size} in $read tiles after ${(System.nanoTime() - began) / 1_000_000} ms" +
			(failure?.let { ", ${it.javaClass.simpleName}" }.orEmpty()))
		if (read == 0 && failure != null) {
			throw failure
		}
		return found.values.toList()
	}

	/** The first to ask for a tile loads it, and who comes meanwhile waits for that. */
	private fun placesOf(tile: Tile): List<TilePlace> {
		val across = 1 shl ZOOM
		if (tile.y !in 0 until across) {
			return emptyList()
		}
		val x = Math.floorMod(tile.x, across)
		val key = x.toLong() shl 32 or tile.y.toLong()
		val loading = synchronized(tiles) { tiles.getOrPut(key) { FutureTask { load(x, tile.y) } } }
		loading.run()
		try {
			return loading.get()
		} catch (e: ExecutionException) {
			synchronized(tiles) {
				if (tiles[key] === loading) {
					tiles.remove(key)
				}
			}
			throw e.cause as? IOException ?: IOException(e.cause)
		}
	}

	private fun load(x: Int, y: Int): List<TilePlace> {
		val request = Request.Builder().url("$TILES$ZOOM/$x/$y.pbf").build()
		client.get().newCall(request).execute().use { answer ->
			// The sea has no tiles
			if (answer.code == 404 || answer.code == 204) {
				return emptyList()
			}
			if (!answer.isSuccessful) {
				throw IOException("answer ${answer.code}")
			}
			return TileReader(ZOOM, x, y).read(answer.body?.bytes() ?: return emptyList())
		}
	}

	/** Whether the letters are somewhere in the name, whatever marks they have there. */
	private fun holds(name: String, letters: String): Boolean {
		for (from in name.indices) {
			var at = from
			var matched = 0
			while (at < name.length && matched < letters.length) {
				val letter = name[at]
				// "Joe's" is "joes", and "Pizza Express" may be typed as one word
				if (!letter.isLetterOrDigit()) {
					if (matched == 0) {
						break
					}
				} else if (plain(letter) == letters[matched]) {
					matched++
				} else {
					break
				}
				at++
			}
			if (matched == letters.length) {
				return true
			}
		}
		return false
	}

	private fun plain(letter: Char): Char = if (letter.code < PLAIN.size) PLAIN[letter.code] else letter.lowercaseChar()

	private class Tile(val x: Int, val y: Int)

	private companion object {
		val LOG = PlatformUtil.getLog(TilePlaces::class.java)

		/** As in mine-style/make_style.py. */
		const val TILES = "https://tiles.openfreemap.org/planet/latest/"

		/** Closer up there are no tiles, and further out these have only stations. */
		const val ZOOM = 14
		const val AT_ONCE = 4
		const val MOST_TILES = 16
		const val TILES_FOR_NAMES = 8
		const val ENOUGH_NAMED = 3
		const val MOST_KEPT = 24
		const val CACHE_BYTES = 40L * 1024 * 1024
		const val CONNECT_SECONDS = 5L
		const val READ_SECONDS = 10L
		const val GLANCE = 4

		/** The letters of the languages of Europe in small and without their marks: "É" is "e". */
		val PLAIN = CharArray(0x250) { code ->
			Normalizer.normalize(code.toChar().toString(), Normalizer.Form.NFD).first().lowercaseChar()
		}
	}
}
