package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import net.osmand.PlatformUtil
import org.maplibre.android.maps.Style
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The signs of the map, drawn ahead of need.
 *
 * The style asks for the sign of a place or of a road's number by its name
 * ([EngineImages] draws them), and the engine asks at the moment a tile first needs one: on the main thread,
 * a tile's worth of names in one go, in the middle of the pinch that brought the tile, and the tile waits for
 * the answer. A town has a hundred kinds of places, so the first zoom into one after each start of the app
 * held the map up for some frames.
 *
 * The names the map has asked for are kept in a small file, those of the light map and those of the dark one.
 * When a style has been loaded, the signs of its names are drawn on a thread of their own and handed to the
 * style together: a tile finds them there. A name that was never asked for before is still drawn at the
 * moment it is asked for, and kept from then on.
 *
 * All of it on the main thread, but for the drawing and the file.
 */
internal object EngineSigns {
	private val LOG = PlatformUtil.getLog(EngineSigns::class.java)

	/** The names asked for by the light style and by the dark one, the oldest first. */
	private val names = arrayOf(LinkedHashSet<String>(), LinkedHashSet<String>())

	/** Whether the file has been read into [names] in this run of the app, and whether names came before it was. */
	private var read = false
	private var early = false

	/** The style that is on the map, which of the two it is, and the names it has an image for. */
	private var style: Style? = null
	private var night = false
	private val given = HashSet<String>()

	private var saving = false
	private val main = Handler(Looper.getMainLooper())
	private val worker: Executor by lazy {
		Executors.newSingleThreadExecutor { work -> Thread(work, "mapsand-signs").apply { isDaemon = true } }
	}

	/** A style has been loaded: the signs it asked for in earlier days are drawn for it, off the main thread. */
	fun onStyle(context: Context, loaded: Style, forNight: Boolean) {
		style = loaded
		night = forNight
		given.clear()
		val app = context.applicationContext
		val known = if (read) ArrayList(names[of(forNight)]) else null
		worker.execute {
			val fromFile = if (known == null) readFile(app) else null
			val wanted = known ?: fromFile!![of(forNight)]
			val began = System.nanoTime()
			val drawn = HashMap<String, Bitmap>()
			// An artist of this thread's own: the engine's draws on the main thread
			val artist = EngineImages(app)
			for (name in wanted) {
				try {
					artist.draw(name)?.let { drawn[name] = it }
				} catch (e: RuntimeException) {
					// One sign less ahead of need: the map asks for it when it needs it
				}
			}
			val millis = (System.nanoTime() - began) / 1_000_000
			main.post { hand(app, loaded, fromFile, drawn, millis) }
		}
	}

	private fun hand(app: Context, loaded: Style, fromFile: Array<List<String>>?, drawn: HashMap<String, Bitmap>,
		millis: Long) {
		if (fromFile != null && !read) {
			read = true
			// What the map asked for while the file was read comes after what the file has
			for (i in names.indices) {
				val since = ArrayList(names[i])
				names[i].clear()
				names[i].addAll(fromFile[i])
				names[i].addAll(since)
				trim(names[i])
			}
			if (early) {
				early = false
				saveLater(app)
			}
		}
		if (style !== loaded) {
			// A newer style has its own turn
			return
		}
		// Those the map asked for in the meantime are there already
		val all = drawn.size
		drawn.keys.removeAll(given)
		if (all > 0) {
			LOG.info("Map engine: $all signs of the map drawn ahead of need, in $millis ms; the map had asked "
					+ "for ${all - drawn.size} of them by then")
		}
		if (drawn.isEmpty()) {
			return
		}
		try {
			loaded.addImagesAsync(drawn)
			given.addAll(drawn.keys)
		} catch (e: RuntimeException) {
			// The style has gone with its map
		}
	}

	/** The map asked for an image the style did not have, and the engine has drawn it: its name is kept. */
	fun onAsked(context: Context, name: String) {
		given.add(name)
		if (!keeps(name)) {
			return
		}
		val mine = names[of(night)]
		if (mine.add(name)) {
			trim(mine)
			if (read) {
				saveLater(context.applicationContext)
			} else {
				early = true
			}
		}
	}

	/** The map is gone: nothing is handed to its style any more. */
	fun onGone(gone: Style?) {
		if (gone == null || style === gone) {
			style = null
			given.clear()
		}
	}

	private fun of(forNight: Boolean) = if (forNight) 1 else 0

	private fun trim(set: LinkedHashSet<String>) {
		val oldest = set.iterator()
		while (set.size > MOST && oldest.hasNext()) {
			oldest.next()
			oldest.remove()
		}
	}

	/**
	 * Names that are many, and drawn from nothing but the name on any thread: the signs of places and of road
	 * numbers. The pins of a search and the signs of saved places are few, and are drawn with OsmAnd's own
	 * helpers on the main thread. Few as well are those the log tells of when the map asks for them (the arrow
	 * of one-way streets, the numbers of junctions, the sign of a summit): they stay drawn at that moment, so
	 * that the line in the log goes on meaning that the map has them on the screen. The tiles write part of a
	 * name: one that would not fit a line of the file is left out.
	 */
	private fun keeps(name: String): Boolean =
		(name.startsWith(EngineImages.POI) || name.startsWith(EngineImages.SHIELD))
				&& EngineImages.told(name) == null
				&& name.length <= LONGEST && name.all { it.isLetterOrDigit() || it in "/_:.-" }

	private fun saveLater(app: Context) {
		if (saving) {
			return
		}
		saving = true
		main.postDelayed({
			saving = false
			val lists = arrayOf(ArrayList(names[0]), ArrayList(names[1]))
			worker.execute { writeFile(app, lists) }
		}, SAVE_MILLIS)
	}

	private fun file(app: Context) = File(app.cacheDir, FILE)

	private fun readFile(app: Context): Array<List<String>> {
		val lists = arrayOf(ArrayList<String>(), ArrayList<String>())
		try {
			val file = file(app)
			if (file.isFile) {
				file.forEachLine { line ->
					val to = when {
						line.startsWith(LIGHT) -> lists[0]
						line.startsWith(DARK) -> lists[1]
						else -> null
					}
					val name = line.substring(LIGHT.length.coerceAtMost(line.length))
					if (to != null && to.size < MOST && keeps(name)) {
						to.add(name)
					}
				}
			}
		} catch (e: IOException) {
			LOG.warn("Map engine: could not read which signs the map has asked for", e)
		}
		return arrayOf<List<String>>(lists[0], lists[1])
	}

	private fun writeFile(app: Context, lists: Array<ArrayList<String>>) {
		try {
			val file = file(app)
			val draft = File(file.path + ".new")
			draft.bufferedWriter().use { out ->
				for (i in lists.indices) {
					for (name in lists[i]) {
						out.write(if (i == 0) LIGHT else DARK)
						out.write(name)
						out.newLine()
					}
				}
			}
			if (!draft.renameTo(file)) {
				draft.delete()
			}
		} catch (e: IOException) {
			LOG.warn("Map engine: could not write which signs the map has asked for", e)
		}
	}

	private const val FILE = "mapsand-signs.txt"

	/** How a line of the file begins: a name of the light map, a name of the dark one. Of one length. */
	private const val LIGHT = "l "
	private const val DARK = "d "

	/** So many names of each style are kept, the newest: a few hundred is what a town and its country have. */
	private const val MOST = 800
	private const val LONGEST = 120

	/** New names come in bursts: the file is written once they have. */
	private const val SAVE_MILLIS = 5000L
}
