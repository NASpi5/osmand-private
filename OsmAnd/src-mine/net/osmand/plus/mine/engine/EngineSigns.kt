package net.osmand.plus.mine.engine

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import net.osmand.PlatformUtil
import net.osmand.plus.R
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
 * The names of the commonest signs come with the app (mapsand_signs.txt, which mine-style/make_style.py
 * writes): without them the first run on a phone had every one of those waits once. What else the map has
 * asked for is kept in a small file, the names of the light map and those of the dark one. When a style has
 * been loaded, the signs of all those names are drawn on a thread of their own and handed to the style, some
 * at each frame: a tile finds them there. A name that was never asked for before is still drawn at the moment
 * it is asked for, and kept from then on.
 *
 * All of it on the main thread, but for the drawing and the files.
 */
internal object EngineSigns {
	private val LOG = PlatformUtil.getLog(EngineSigns::class.java)

	/** The names that come with the app, the commonest first: never forgotten, and not kept in the file. */
	private var common: List<String> = emptyList()
	private var commonSet: Set<String> = emptySet()

	/** The other names asked for by the light style and by the dark one, the oldest first. */
	private val names = arrayOf(LinkedHashSet<String>(), LinkedHashSet<String>())

	/** Whether the files have been read in this run of the app, and whether names came before they were. */
	private var read = false
	private var early = false

	/** What the files had: the names that come with the app, and those kept for the light map and the dark. */
	private class Kept(val common: List<String>, val lists: Array<List<String>>)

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
		val own = of(forNight)
		val known = if (read) wanted(common, names[own], names[1 - own]) else null
		worker.execute {
			val fromFile = if (known == null) Kept(readCommon(app), readFile(app)) else null
			val toDraw = known ?: wanted(fromFile!!.common, fromFile.lists[own], fromFile.lists[1 - own])
			val began = System.nanoTime()
			val drawn = HashMap<String, Bitmap>()
			// An artist of this thread's own: the engine's draws on the main thread
			val artist = EngineImages(app)
			for (name in toDraw) {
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

	/**
	 * The names to draw for a style: those that come with the app, those it has asked for itself, and the
	 * signs of places that the other style has asked for. A place has the same sign by day and by night (the
	 * name of the image says its colour), so the first night does not wait for what the days have drawn.
	 */
	private fun wanted(common: List<String>, own: Collection<String>, other: Collection<String>): List<String> {
		val all = LinkedHashSet(common)
		all.addAll(own)
		other.filterTo(all) { it.startsWith(EngineImages.POI) || it.startsWith(EngineImages.SPOT) }
		return ArrayList(all)
	}

	private fun hand(app: Context, loaded: Style, fromFile: Kept?, drawn: HashMap<String, Bitmap>, millis: Long) {
		if (fromFile != null && !read) {
			read = true
			common = fromFile.common
			commonSet = HashSet(common)
			// What the map asked for while the files were read comes after what the file has
			for (i in names.indices) {
				val since = ArrayList(names[i])
				names[i].clear()
				names[i].addAll(fromFile.lists[i])
				names[i].addAll(since)
				names[i].removeAll(commonSet)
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
		handOn(loaded, drawn.entries.iterator())
	}

	/**
	 * Some of the signs go to the style now, the rest a frame later and so on. For each image it is given the
	 * engine copies the list of all it has, on its own thread between two frames: some hundred at once held a
	 * frame up, shortly after the start.
	 */
	private fun handOn(loaded: Style, drawn: Iterator<Map.Entry<String, Bitmap>>) {
		if (style !== loaded) {
			return
		}
		val some = HashMap<String, Bitmap>()
		while (some.size < SLICE && drawn.hasNext()) {
			val sign = drawn.next()
			// The map may have asked for it since, and has it then
			if (given.add(sign.key)) {
				some[sign.key] = sign.value
			}
		}
		try {
			if (some.isNotEmpty()) {
				loaded.addImages(some)
			}
		} catch (e: RuntimeException) {
			// The style has gone with its map
			return
		}
		if (drawn.hasNext()) {
			main.postDelayed({ handOn(loaded, drawn) }, SLICE_MILLIS)
		}
	}

	/** The map asked for an image the style did not have, and the engine has drawn it: its name is kept. */
	fun onAsked(context: Context, name: String) {
		given.add(name)
		if (!keeps(name) || name in commonSet) {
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

	/** The names that come with the app: a name a line. */
	private fun readCommon(app: Context): List<String> {
		val list = ArrayList<String>()
		try {
			app.resources.openRawResource(R.raw.mapsand_signs).bufferedReader().useLines { lines ->
				lines.filterTo(list) { list.size < MOST && keeps(it) }
			}
		} catch (e: IOException) {
			LOG.warn("Map engine: could not read which signs to draw at the start", e)
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: could not read which signs to draw at the start", e)
		}
		return list
	}

	private fun readFile(app: Context): Array<List<String>> {
		val lists = arrayOf(ArrayList<String>(), ArrayList<String>())
		try {
			// It has the signs of places as they were before they were pins
			File(app.cacheDir, FILE_BEFORE).delete()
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

	private const val FILE = "mapsand-pins.txt"
	private const val FILE_BEFORE = "mapsand-signs.txt"

	/** How a line of the file begins: a name of the light map, a name of the dark one. Of one length. */
	private const val LIGHT = "l "
	private const val DARK = "d "

	/**
	 * So many names of each style are kept besides those that come with the app, the newest: the commonest
	 * come with the app, and what a town and its country have beyond those is some dozens.
	 */
	private const val MOST = 500
	private const val LONGEST = 120

	/** So many signs are handed to the style at a time, and the next after so many milliseconds. */
	private const val SLICE = 32
	private const val SLICE_MILLIS = 16L

	/** New names come in bursts: the file is written once they have. */
	private const val SAVE_MILLIS = 5000L
}
