package net.osmand.plus.mine.engine

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import gnu.trove.list.array.TIntArrayList
import gnu.trove.list.array.TLongArrayList
import gnu.trove.map.hash.TLongObjectHashMap
import gnu.trove.set.hash.TLongHashSet
import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.RotatedTileBox
import net.osmand.data.TransportRoute
import net.osmand.data.TransportStop
import net.osmand.osm.edit.Node
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.transit.Tfl
import net.osmand.plus.mine.transit.TflColors
import net.osmand.render.RenderingRuleSearchRequest
import net.osmand.render.RenderingRulesStorage
import net.osmand.router.TransportStopsRouteReader
import net.osmand.util.MapUtils
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The lines of public transport each in its own colour on the new engine's map: every Tube, tram and rail
 * line to which OsmAnd's maps give a colour. The tiles of the engine's map know the rails, not whose they are.
 * London's lines are in TfL's own colours ([londonLine]).
 *
 * While public transport is chosen in the layers sheet, the lines are read for all that the map shows, tile
 * by tile and each tile once, from far enough out to see a town whole: so they are there as in Google Maps,
 * without a look at each part from close up first, and also where no stop of a line is on the screen.
 * OsmAnd's layer of stops asks which part to read next ([toRead]) and reads it on its own thread
 * ([readPart]): the stops of that part with the routes on rails that call at them, and no bus route. What is
 * read stays for as long as the app runs.
 *
 * A line is one line and not one for each direction, and lines of one corridor lie side by side, as on a map of the
 * Tube: the Circle line beside the District line, which hid it. So the rails are kept stretch by stretch, from one
 * point to the next, each with the lines that run over it ([LineNet]), and laid out from there ([LineLayout]).
 * Stretches with the same lines are joined end to end into chains, and a chain is written once for each of its
 * lines, with the line's place beside the middle of the track ("side"); the map style moves it there
 * (mine-style/make_style.py, "transit-lines").
 *
 * Railways other than London's own have routes by the dozen on a main line, in a handful of colours that mean little:
 * they are one thin grey line ("kind": "rail"), and none where a line with a colour runs. But for those of a city, by
 * their numbers ([CITY_RAILWAY]).
 */
object EngineTransit {

	private val LOG = PlatformUtil.getLog(EngineTransit::class.java)

	/** On rails. Buses have routes by the hundred, and a colour only here and there. */
	private val ON_RAILS = setOf("subway", "light_rail", "tram", "train", "monorail", "funicular")

	/**
	 * More stretches of line than the towns of a long look around have: the map then starts again with what
	 * it shows.
	 */
	private const val MOST_STRETCHES = 250_000

	/** Not twice within this long: a part of the map with more than that of its own is left as it is. */
	private const val START_AGAIN_MILLIS = 60_000L

	/** A stretch tells its lines by a bit each. */
	private const val MOST_LINES = 64

	/** The lines are read tile by tile, of this zoom: some 25 km across in London. */
	private const val CELL_ZOOM = 10

	/**
	 * A map that shows more of these tiles than this is too far out to read the lines for. So many does a
	 * phone show at OsmAnd's zoom 9, with all of London on it.
	 */
	private const val MOST_CELLS = 48

	/** Nor are they read from further out than this zoom of OsmAnd's, whatever the screen. */
	private const val FROM_ZOOM = 9

	/** So many tiles across and down are read in one go: a town's lines come part by part, the middle first. */
	private const val CELLS_AT_ONCE = 3

	/**
	 * A tile that no map of public transport on the phone covers, or that could not be read, is tried again
	 * after this long: a map may have been downloaded since.
	 */
	private const val AGAIN_MILLIS = 60_000L

	/** And after this long, if the app was still starting. */
	private const val SOON_MILLIS = 2_000L

	// The names of the lines that have no colour of their own
	private const val RAILWAY = "rail"
	private const val METRO = "metro"
	private const val TRAM = "tram"

	/** The numbers of a city's own trains, which have their colours as the metro has: S1, S 42, RER A, R2, C-3, FL1. */
	private val CITY_RAILWAY = Regex("(S|R|C|FL|SFM)[ -]?\\d{1,2}[A-Za-z]?|(RER )?[A-E]")

	/** Of a railway: the map style has the colours for it. */
	private val NO_COLOURS = emptyArray<String>()

	/** Day and night colours of the lines that OsmAnd's maps give none: those of the metro and trams of the tiles. */
	private val METRO_COLOURS = arrayOf("#5b5fc7", "#a3a6f2")
	private val TRAM_COLOURS = arrayOf("#178f85", "#5fcfc4")

	/** So many times each point of a line is moved towards those beside it: rails have no corners. */
	private const val SMOOTHED = 2

	private val main = Handler(Looper.getMainLooper())

	/** The lines looked at so far, by OsmAnd's number for each, also those not drawn. */
	private val seen = TLongHashSet()

	/** The rails of all the lines read so far: the services of a line run over the same ones, and so do other lines. */
	private val rails = LineNet()

	/** The stretches that the line being read has come to: if it cannot be read whole, it is taken off them. */
	private val written = TIntArrayList()
	private var writing = 0L
	private var changed = false

	/**
	 * Day and night colour by the name OsmAnd's maps give a line's colour, or by TfL's name for a line of
	 * London. Null: the map style has none.
	 */
	private val colours = HashMap<String, Array<String>?>()

	/**
	 * The lines that are drawn, by name, and the name, the colours and the kind (see [LineLayout]) of each by its number,
	 * which is its bit in [rails].
	 */
	private val numbers = HashMap<String, Int>()
	private val names = ArrayList<String>()
	private val drawn = ArrayList<Array<String>>()
	private val kinds = TIntArrayList()
	private var tooMany = false

	/** The Tube's lines as OpenStreetMap names them, and as TfL does. */
	private val TUBE = mapOf("bakerloo" to "bakerloo", "central" to "central", "circle" to "circle",
		"district" to "district", "hammersmith & city" to "hammersmith-city", "jubilee" to "jubilee",
		"metropolitan" to "metropolitan", "northern" to "northern", "piccadilly" to "piccadilly",
		"victoria" to "victoria", "waterloo & city" to "waterloo-city")

	/** London's railways that TfL runs under a name and a colour of their own. */
	private val TFL_RAIL = arrayOf("elizabeth", "liberty", "lioness", "mildmay", "suffragette", "weaver", "windrush")

	/**
	 * The tiles of [CELL_ZOOM] whose lines have been read, each as one number ([cell]). The map's thread looks
	 * at every frame ([toRead]) and is not to wait for a reading: the set is replaced, never changed.
	 */
	@Volatile
	private var cells = TLongHashSet()

	/** When each tile that was tried in vain was last tried: see [AGAIN_MILLIS]. Replaced, never changed. */
	@Volatile
	private var vain = TLongObjectHashMap<Long>()

	/**
	 * The routes that have been looked at, by where each is in its map file, for each file by its name and
	 * date: they are on the map, or run on no rails, and are not read again.
	 */
	private val looked = HashMap<String, TLongHashSet>()

	/** When the map last started again ([MOST_STRETCHES]), and whether it still shows what was there before. */
	private var startedAgain = 0L
	private var stale = false

	private val features = StringBuilder()
	private var onRails = 0
	private var coloured = 0
	private var ofLondon = 0
	private var parts = 0
	private var beside = 0

	private fun cell(x: Int, y: Int): Long = (x.toLong() shl 16) or y.toLong()

	/** Whether a tile is still to read: not read, and not tried in vain a short while ago. */
	private fun unread(known: TLongHashSet, tried: TLongObjectHashMap<Long>, now: Long, x: Int, y: Int): Boolean {
		val key = cell(x, y)
		if (known.contains(key)) {
			return false
		}
		val at: Long? = tried.get(key)
		return at == null || now - at >= AGAIN_MILLIS
	}

	/** Whether all the tiles from ([x0], [y0]) to ([x1], [y1]) are. */
	private fun unread(
		known: TLongHashSet, tried: TLongObjectHashMap<Long>, now: Long, x0: Int, y0: Int, x1: Int, y1: Int
	): Boolean {
		for (y in y0..y1) {
			for (x in x0..x1) {
				if (!unread(known, tried, now, x, y)) {
					return false
				}
			}
		}
		return true
	}

	/** The tiles of [CELL_ZOOM] that a map shows a part of. Null if it is too far out to read the lines for. */
	private fun tilesOf(view: RotatedTileBox): Rect? {
		val shown = (if (view.zoom < FROM_ZOOM) null else view.latLonBounds) ?: return null
		val zoom = CELL_ZOOM.toFloat()
		val tiles = Rect(floor(MapUtils.getTileNumberX(zoom, shown.left)).toInt(), floor(MapUtils.getTileNumberY(zoom, shown.top)).toInt(),
			floor(MapUtils.getTileNumberX(zoom, shown.right)).toInt(), floor(MapUtils.getTileNumberY(zoom, shown.bottom)).toInt())
		val isEmpty = tiles.right < tiles.left || tiles.bottom < tiles.top
		return tiles.takeUnless { isEmpty || (it.width() + 1) * (it.height() + 1) > MOST_CELLS }
	}

	/**
	 * Whether a map shows a part for which there are no lines of ours, as no map of OsmAnd's on the phone covers it: it has
	 * to do with the rails of its own tiles there.
	 */
	fun isBare(view: RotatedTileBox): Boolean {
		val shown = tilesOf(view) ?: return true
		val known = cells
		val tried = vain
		for (y in shown.top..shown.bottom) {
			for (x in shown.left..shown.right) {
				val key = cell(x, y)
				if (tried.containsKey(key) && !known.contains(key)) {
					return true
				}
			}
		}
		return false
	}

	/**
	 * The part of the map whose lines are to be read now, for a map that shows [view]. Null if the lines of
	 * all that it shows are there, or if it is too far out. Of the tiles it shows a part of, the one still to
	 * read that is nearest the middle, with those around it that are still to read: as a map of [CELL_ZOOM]
	 * that OsmAnd's layer can ask its reader for. The reader takes half as much again on each side, so this
	 * map is half as wide and as high as the tiles. OsmAnd's layer asks at every frame it draws.
	 */
	fun toRead(view: RotatedTileBox): RotatedTileBox? {
		val shown = tilesOf(view) ?: return null
		val zoom = CELL_ZOOM.toFloat()
		val left = shown.left
		val right = shown.right
		val top = shown.top
		val bottom = shown.bottom
		val known = cells
		val tried = vain
		val now = SystemClock.uptimeMillis()
		var nearest = Double.MAX_VALUE
		var x0 = 0
		var y0 = 0
		// Whether any of them has been read or tried
		var begun = false
		for (y in top..bottom) {
			for (x in left..right) {
				if (unread(known, tried, now, x, y)) {
					val aside = x - (left + right) / 2.0
					val below = y - (top + bottom) / 2.0
					val far = aside * aside + below * below
					if (far < nearest) {
						nearest = far
						x0 = x
						y0 = y
					}
				} else {
					begun = true
				}
			}
		}
		if (nearest == Double.MAX_VALUE) {
			return null
		}
		// The first lines of a town are soon there: one tile, then those around it by the handful
		val most = if (begun) CELLS_AT_ONCE else 1
		var x1 = x0
		var y1 = y0
		var grown = most > 1
		while (grown) {
			grown = false
			if (x1 - x0 + 1 < most) {
				if (x1 < right && unread(known, tried, now, x1 + 1, y0, x1 + 1, y1)) {
					x1++
					grown = true
				} else if (x0 > left && unread(known, tried, now, x0 - 1, y0, x0 - 1, y1)) {
					x0--
					grown = true
				}
			}
			if (y1 - y0 + 1 < most) {
				if (y1 < bottom && unread(known, tried, now, x0, y1 + 1, x1, y1 + 1)) {
					y1++
					grown = true
				} else if (y0 > top && unread(known, tried, now, x0, y0 - 1, x1, y0 - 1)) {
					y0--
					grown = true
				}
			}
		}
		val across = x1 - x0 + 1
		val down = y1 - y0 + 1
		return RotatedTileBox.RotatedTileBoxBuilder()
			.setLocation(MapUtils.getLatitudeFromTile(zoom, y0 + down / 2.0),
				MapUtils.getLongitudeFromTile(CELL_ZOOM.toDouble(), x0 + across / 2.0))
			.setZoom(CELL_ZOOM).setPixelDimensions(across * 128, down * 128).build()
	}

	/**
	 * Reads the lines on rails of [part] of the map, which [toRead] asked for, and draws them. On the thread
	 * of OsmAnd's layer of stops, with readers of its own for OsmAnd's maps: the layer's readers are also
	 * read where a stop is opened, and a town takes a second or more.
	 */
	fun readPart(app: OsmandApplication, part: QuadRect) {
		val zoom = CELL_ZOOM.toFloat()
		val x0 = MapUtils.getTileNumberX(zoom, part.left).roundToInt()
		val x1 = MapUtils.getTileNumberX(zoom, part.right).roundToInt() - 1
		val y0 = MapUtils.getTileNumberY(zoom, part.top).roundToInt()
		val y1 = MapUtils.getTileNumberY(zoom, part.bottom).roundToInt() - 1
		if (x1 < x0 || y1 < y0 || (x1 - x0 + 1) * (y1 - y0 + 1) > CELLS_AT_ONCE * CELLS_AT_ONCE) {
			return
		}
		val known = cells
		val todo = TLongArrayList()
		for (y in y0..y1) {
			for (x in x0..x1) {
				if (!known.contains(cell(x, y))) {
					todo.add(cell(x, y))
				}
			}
		}
		if (todo.isEmpty()) {
			return
		}
		val began = SystemClock.elapsedRealtime()
		val style: RenderingRulesStorage? = app.rendererRegistry.currentSelectedRenderer
		if (style == null) {
			// The app is still starting
			tried(todo, SystemClock.uptimeMillis() - AGAIN_MILLIS + SOON_MILLIS)
			return
		}
		val files: List<BinaryMapIndexReader> = try {
			val all: List<BinaryMapIndexReader?> =
				app.resourceManager.getTransportRepositories(part.top, part.left, part.bottom, part.right)
			all.filterNotNull()
		} catch (e: RuntimeException) {
			// OsmAnd's list of its maps, changed while it was read
			emptyList()
		}
		// The tiles that a map of public transport on the phone covers. The others may get one later
		val covered = TLongArrayList()
		val bare = TLongArrayList()
		for (i in 0 until todo.size()) {
			val key = todo.getQuick(i)
			val x = (key shr 16).toInt()
			val y = (key and 0xFFFFL).toInt()
			val north = MapUtils.getLatitudeFromTile(zoom, y.toDouble())
			val south = MapUtils.getLatitudeFromTile(zoom, y + 1.0)
			val west = MapUtils.getLongitudeFromTile(CELL_ZOOM.toDouble(), x.toDouble())
			val east = MapUtils.getLongitudeFromTile(CELL_ZOOM.toDouble(), x + 1.0)
			if (files.any { it.containTransportData(north, west, south, east) }) {
				covered.add(key)
			} else {
				bare.add(key)
			}
		}
		if (!bare.isEmpty()) {
			tried(bare, SystemClock.uptimeMillis())
			main.post(EngineOverlays::onTransitLooked)
		}
		if (covered.isEmpty()) {
			return
		}
		synchronized(this) {
			if (rails.size > MOST_STRETCHES) {
				val now = SystemClock.uptimeMillis()
				if (now - startedAgain < START_AGAIN_MILLIS) {
					tried(covered, now)
					return
				}
				startAgain(now)
			}
		}
		val stops = ArrayList<TransportStop>()
		val own = ArrayList<BinaryMapIndexReader>()
		val reader: RailsReader? = try {
			for (shared in files) {
				own.add(BinaryMapIndexReader(RandomAccessFile(shared.getFile(), "r"), shared))
			}
			val rails = RailsReader(own)
			val request = BinaryMapIndexReader.buildSearchTransportRequest(
				MapUtils.get31TileNumberX(part.left), MapUtils.get31TileNumberX(part.right),
				MapUtils.get31TileNumberY(part.top), MapUtils.get31TileNumberY(part.bottom), -1,
				ArrayList<TransportStop>())
			for (stop in rails.readMergedTransportStops(request)) {
				if (!stop.isDeleted && !stop.isMissingStop) {
					stops.add(stop)
				}
			}
			rails
		} catch (e: IOException) {
			LOG.warn("Map engine: could not read the lines of public transport of a part of the map, " +
					e.javaClass.simpleName)
			null
		} catch (e: RuntimeException) {
			// A map of OsmAnd's that was taken away while it was read
			LOG.warn("Map engine: could not read the lines of public transport of a part of the map", e)
			null
		} finally {
			for (mine in own) {
				try {
					mine.close()
				} catch (e: IOException) {
					// Nothing was written
				}
			}
		}
		if (reader == null) {
			tried(covered, SystemClock.uptimeMillis())
			return
		}
		var stretches = 0
		val made = synchronized(this) {
			val text = take(stops, style)
			for ((file, places) in reader.lookedNow) {
				looked.getOrPut(file) { TLongHashSet() }.addAll(places)
			}
			val all = TLongHashSet(cells)
			all.addAll(covered)
			cells = all
			stretches = rails.size
			text
		}
		LOG.info("Map engine: lines of public transport read for ${covered.size()} tiles of the map, " +
				"${stops.size} stops, ${reader.kept} of ${reader.named} routes on rails, " +
				"${SystemClock.elapsedRealtime() - began} ms, $stretches stretches of line so far")
		main.post {
			if (made != null) {
				EngineOverlays.setTransit(made.first)
				LOG.info(made.second)
			}
			EngineOverlays.onTransitLooked()
		}
	}

	private fun tried(tiles: TLongArrayList, at: Long) {
		val before = vain
		val all = TLongObjectHashMap<Long>()
		for (key in before.keys()) {
			all.put(key, before.get(key))
		}
		for (i in 0 until tiles.size()) {
			all.put(tiles.getQuick(i), at)
		}
		vain = all
	}

	/** Forgets all the lines: what is read from here on is all there is. */
	private fun startAgain(now: Long) {
		cells = TLongHashSet()
		looked.clear()
		seen.clear()
		rails.clear()
		numbers.clear()
		names.clear()
		drawn.clear()
		kinds.clear()
		tooMany = false
		features.setLength(0)
		onRails = 0
		coloured = 0
		ofLondon = 0
		parts = 0
		beside = 0
		startedAgain = now
		stale = true
		LOG.info("Map engine: more lines of public transport than the map keeps, it starts again")
	}

	/**
	 * Reads stops with those of their routes that run on rails, and leaves the others unread: a town has bus
	 * routes by the thousand, each with every bend of its way, and no line is drawn of them. Nor does it read
	 * a route that was looked at before.
	 */
	private class RailsReader(files: Collection<BinaryMapIndexReader>) : TransportStopsRouteReader(files) {
		/** The routes that the stops name and that had not been looked at, and those of them on rails. */
		var named = 0
			private set
		var kept = 0
			private set

		/** The routes looked at in this reading, by map file: see [looked]. */
		val lookedNow = HashMap<String, TLongArrayList>()

		override fun loadRoutes(reader: BinaryMapIndexReader, localFileRoutes: TLongObjectHashMap<TransportRoute>) {
			val file = reader.getFile().name + ":" + reader.getDateCreated()
			val before: TLongHashSet? = synchronized(EngineTransit) { looked[file] }
			val wanted = TLongArrayList()
			val had = TLongArrayList()
			val each = localFileRoutes.iterator()
			while (each.hasNext()) {
				each.advance()
				if (each.value() == null) {
					if (before != null && before.contains(each.key())) {
						had.add(each.key())
					} else {
						wanted.add(each.key())
					}
				}
			}
			// Without an entry here, a stop goes without the route
			for (i in 0 until had.size()) {
				localFileRoutes.remove(had.getQuick(i))
			}
			if (wanted.isEmpty()) {
				return
			}
			wanted.sort()
			val kinds = try {
				reader.getTransportRouteTypes(wanted.toArray())
			} catch (e: Exception) {
				// A map whose routes do not tell their kind this way: all of them whole, as OsmAnd reads them
				LOG.warn("Map engine: could not tell the routes on rails from the others", e)
				super.loadRoutes(reader, localFileRoutes)
				named += wanted.size()
				kept += wanted.size()
				lookedNow.getOrPut(file) { TLongArrayList() }.addAll(wanted)
				return
			}
			val whole = TLongArrayList()
			for (i in 0 until wanted.size()) {
				val place = wanted.getQuick(i)
				val kind: String? = kinds.get(place)
				if (kind != null && kind in ON_RAILS) {
					whole.add(place)
				} else {
					localFileRoutes.remove(place)
				}
			}
			named += wanted.size()
			kept += whole.size()
			if (!whole.isEmpty()) {
				reader.loadTransportRoutes(whole.toArray(), localFileRoutes)
			}
			lookedNow.getOrPut(file) { TLongArrayList() }.addAll(wanted)
		}
	}

	/**
	 * Puts the lines that call at [stops] on the map. All the lines so far as GeoJSON features, and what to
	 * log of them: null if these brought no stretch of line that was not there.
	 */
	private fun take(stops: List<TransportStop>, style: RenderingRulesStorage): Pair<String, String>? {
		changed = false
		// A line is at many stops
		val taken = TLongHashSet()
		try {
			for (stop in stops) {
				val routes = stop.routes ?: continue
				for (route in routes) {
					val id = route?.id ?: continue
					if (!taken.add(id)) {
						continue
					}
					written.resetQuick()
					writing = 0L
					try {
						// One that was there may have more of its way now, from another of OsmAnd's maps
						add(route, style, seen.add(id))
					} catch (e: RuntimeException) {
						// Not half a line: what is drawn has to be whole, and another service of the line may
						// still draw these rails
						for (i in 0 until written.size()) {
							val stretch = written.getQuick(i)
							rails.lines.setQuick(stretch, rails.lines.getQuick(stretch) and writing.inv())
						}
						LOG.warn("Map engine: left out a line of public transport", e)
					}
				}
			}
		} catch (e: RuntimeException) {
			// OsmAnd's own lists, changed while they were read. What is there so far is shown
			LOG.warn("Map engine: could not read all lines of public transport", e)
		}
		if (!changed && !stale) {
			return null
		}
		val text = try {
			write()
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: could not lay out the lines of public transport", e)
			return null
		}
		stale = false
		val unknown = colours.filterValues { it == null }.keys
		return Pair(text, "Map engine: lines of public transport in their colours, $coloured of $onRails on rails, " +
				"$ofLondon in TfL's colours, $parts parts, $beside of them beside other lines, " +
				"${text.length / 1024} kB" +
				(if (unknown.isEmpty()) "" else ", no colour in the map style for " + unknown.joinToString(" ")) +
				(if (tooMany) ", more lines than can be told apart" else ""))
	}

	/** [fresh]: the line was not looked at before, and counts. */
	private fun add(route: TransportRoute, style: RenderingRulesStorage, fresh: Boolean) {
		val type: String? = route.type
		if (type == null || type !in ON_RAILS) {
			return
		}
		if (fresh) {
			onRails++
		}
		val kind = if (type == "train") LineLayout.TRAIN else if (type == "tram") LineLayout.TRAM else LineLayout.METRO
		val london = londonLine(route, type)
		val colour: String = london ?: route.color.orEmpty()
		if (colour.isNotEmpty() && !colours.containsKey(colour)) {
			colours[colour] = if (london != null) {
				val day = TflColors.of(london, "")
				arrayOf(hex(day), hex(byNight(day)))
			} else {
				coloursOf(colour, style)
			}
		}
		val own = colours[colour]?.takeIf { london != null || kind != LineLayout.TRAIN || CITY_RAILWAY.matches(route.ref.orEmpty().trim()) }
		val number = when {
			// A metro is another line than a tram of the same colour
			own != null -> number(london ?: "$type $colour", kind, own)
			kind == LineLayout.TRAIN -> number(RAILWAY, LineLayout.RAILWAY, NO_COLOURS)
			kind == LineLayout.TRAM -> number(TRAM, kind, TRAM_COLOURS)
			else -> number(METRO, kind, METRO_COLOURS)
		}
		if (number < 0) {
			tooMany = true
			return
		}
		if (fresh && own != null) {
			coloured++
			if (london != null) {
				ofLondon++
			}
		}
		val bit = 1L shl number
		writing = bit
		for (way in route.forwardWays) {
			val nodes: List<Node?> = way?.nodes ?: continue
			// The number of the point before, none at the beginning and after a point that is missing
			var from = -1
			for (node in nodes) {
				val to = if (node == null) -1 else rails.point(LineNet.spot(node.latitude, node.longitude))
				if (from >= 0 && to >= 0 && from != to) {
					val stretch = rails.stretch(from, to)
					val had = rails.lines.getQuick(stretch)
					if (had and bit == 0L) {
						rails.lines.setQuick(stretch, had or bit)
						written.add(stretch)
						changed = true
					}
				}
				from = to
			}
		}
	}

	/** The number of the line with this [name], or -1: there are more than can be told apart. */
	private fun number(name: String, kind: Int, colour: Array<String>): Int {
		numbers[name]?.let { return it }
		if (names.size >= MOST_LINES) {
			return -1
		}
		numbers[name] = names.size
		names.add(name)
		drawn.add(colour)
		kinds.add(kind)
		return names.size - 1
	}

	/** All the lines as GeoJSON features. */
	private fun write(): String {
		features.setLength(0)
		parts = 0
		beside = 0
		val layout = LineLayout(rails, kinds.toArray())
		layout.lay()
		val tracks = layout.tracks
		// The lines in the order of their names: side by side they lie the same way round every time
		val order = names.indices.sortedBy { names[it] }
		val railway = numbers[RAILWAY]?.let { 1L shl it } ?: 0L
		// What shows of each stretch: no railway where another line runs
		val shown = LongArray(tracks.size) {
			val all = tracks.lines.getQuick(it)
			if (all == railway) all else all and railway.inv()
		}
		tracks.Joints(shown).chains(-1L) { chain, set -> write(layout, chain, set, order) }
		return features.toString()
	}

	/**
	 * A chain of points, once for each line of its [set]. Every chain runs to the east, or to the north where
	 * it runs more north than east: the lines of a chain and of the next lie the same way round then, mostly.
	 */
	private fun write(layout: LineLayout, chain: TIntArrayList, set: Long, order: List<Int>) {
		val size = chain.size()
		val latitudes = DoubleArray(size) { layout.latitude(chain.getQuick(it)) }
		val longitudes = DoubleArray(size) { layout.longitude(chain.getQuick(it)) }
		val north = latitudes[size - 1] - latitudes[0]
		val east = (longitudes[size - 1] - longitudes[0]) * cos(Math.toRadians(latitudes[0]))
		if (if (abs(east) >= abs(north)) east < 0 else north < 0) {
			latitudes.reverse()
			longitudes.reverse()
		}
		smooth(latitudes)
		smooth(longitudes)
		val among = java.lang.Long.bitCount(set)
		var place = 0
		for (number in order) {
			if (set and (1L shl number) == 0L) {
				continue
			}
			val colour = drawn[number]
			if (features.isNotEmpty()) {
				features.append(',')
			}
			features.append("{\"type\":\"Feature\",\"properties\":{")
			if (colour === NO_COLOURS) {
				features.append("\"kind\":\"rail\"")
			} else {
				features.append("\"colour\":\"").append(colour[0]).append("\",\"night\":\"").append(colour[1]).append('"')
			}
			features.append(",\"side\":").append(place - (among - 1) / 2.0)
				.append("},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
			for (i in 0 until size) {
				if (i > 0) {
					features.append(',')
				}
				features.append('[').append(Math.round(longitudes[i] * 1e6) / 1e6).append(',')
					.append(Math.round(latitudes[i] * 1e6) / 1e6).append(']')
			}
			features.append("]}}")
			parts++
			if (among > 1) {
				beside++
			}
			place++
		}
	}

	/** Moves each of the numbers but the first and the last towards those beside it. */
	private fun smooth(values: DoubleArray) {
		repeat(SMOOTHED) {
			var before = values[0]
			for (i in 1 until values.size - 1) {
				val own = values[i]
				values[i] = (before + 2 * own + values[i + 1]) / 4
				before = own
			}
		}
	}

	/**
	 * TfL's name for a line, if it is one of London's that TfL gives a colour: those are drawn in TfL's own
	 * colours. OsmAnd's maps have a dozen colours for all the lines there are, so the Bakerloo line came out
	 * orange and the Piccadilly line violet. Null for any other line.
	 */
	private fun londonLine(route: TransportRoute, kind: String): String? {
		val first = route.forwardWays?.firstOrNull()?.nodes?.firstOrNull() ?: return null
		if (!Tfl.covers(LatLon(first.latitude, first.longitude))) {
			return null
		}
		val ref = route.ref.orEmpty().trim().lowercase(Locale.ROOT)
		val title = route.name.orEmpty().trim().lowercase(Locale.ROOT)
		fun named(words: String) =
			ref == words || ref == "$words line" || title.startsWith("$words line") || title.startsWith("$words:")
		return when (kind) {
			"subway" -> TUBE.entries.firstOrNull { named(it.key) }?.value
			// London's only light railway, and its only trams
			"light_rail" -> "dlr"
			"tram" -> "tram"
			"train" -> TFL_RAIL.firstOrNull { named(it) }
			else -> null
		}
	}

	/** A line's colour on the dark map: the dark ones lighter, and black white. */
	private fun byNight(colour: Int): Int {
		val red = (colour shr 16) and 0xFF
		val green = (colour shr 8) and 0xFF
		val blue = colour and 0xFF
		val light = (0.299 * red + 0.587 * green + 0.114 * blue) / 255
		val share = if (light < 0.08) 1.0 else if (light < 0.35) 0.35 else 0.0
		fun lighter(value: Int) = (value + (255 - value) * share).roundToInt()
		return (lighter(red) shl 16) or (lighter(green) shl 8) or lighter(blue)
	}

	/**
	 * The colours of a line by day and by night. OsmAnd's maps name the colour that the style has for the
	 * letters of a line (subwayTextRedColor); the style's colour for the line itself is the one without Text.
	 */
	private fun coloursOf(name: String, style: RenderingRulesStorage): Array<String>? {
		val ofLine = name.replace("Text", "")
		val day = colourOf(style, ofLine, false) ?: colourOf(style, name, false) ?: return null
		val night = colourOf(style, ofLine, true) ?: colourOf(style, name, true) ?: day
		return arrayOf(hex(day), hex(night))
	}

	private fun colourOf(style: RenderingRulesStorage, attribute: String, night: Boolean): Int? = try {
		val request = RenderingRuleSearchRequest(style)
		request.setBooleanFilter(style.PROPS.R_NIGHT_MODE, night)
		if (request.searchRenderingAttribute(attribute)) {
			request.getIntPropertyValue(style.PROPS.R_ATTR_COLOR_VALUE)
		} else {
			null
		}
	} catch (e: RuntimeException) {
		null
	}

	private fun hex(colour: Int): String = String.format(Locale.US, "#%06x", colour and 0xFFFFFF)
}
