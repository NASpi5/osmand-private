package net.osmand.plus.mine.engine

import android.os.Handler
import android.os.Looper
import gnu.trove.list.array.TIntArrayList
import gnu.trove.list.array.TLongArrayList
import gnu.trove.set.hash.TLongHashSet
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.data.TransportRoute
import net.osmand.data.TransportStop
import net.osmand.osm.edit.Node
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.transit.Tfl
import net.osmand.plus.mine.transit.TflColors
import net.osmand.render.RenderingRuleSearchRequest
import net.osmand.render.RenderingRulesStorage
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The lines of public transport each in its own colour on the new engine's map: every Tube, tram and rail
 * line to which OsmAnd's maps give a colour. The tiles of the engine's map know the rails, not whose they are.
 * London's lines are in TfL's own colours ([londonLine]).
 *
 * While public transport is chosen in the layers sheet, OsmAnd's layer of stops reads the stops of the part
 * of the map on the screen, and their lines with them. It hands them here from its own thread ([take]). A
 * line is read once and then stays for as long as the app runs: after one look at a city its lines are there
 * from any distance.
 *
 * Lines that share rails lie side by side, as on a map of the Tube: the Circle line beside the District line,
 * which hid it. So the rails are kept stretch by stretch, from one point to the next, each with the lines
 * that run over it. Stretches with the same lines are joined end to end into chains, and a chain is written
 * once for each of its lines, with the line's place beside the middle of the rails ("side"); the map style
 * moves it there (mine-style/make_style.py, "transit-lines"). Railways other than London's own have routes
 * by the dozen on a main line, in a handful of colours: of those a stretch shows one.
 */
object EngineTransit {

	private val LOG = PlatformUtil.getLog(EngineTransit::class.java)

	/** On rails. Buses have routes by the hundred, and a colour only here and there. */
	private val ON_RAILS = setOf("subway", "light_rail", "tram", "train", "monorail", "funicular")

	/** More stretches of line than a few cities have: the map then starts again with the part on the screen. */
	private const val MOST_STRETCHES = 250_000

	/** So many parts of the map are known as read: a part looked at long ago is read again. */
	private const val MOST_PARTS = 12

	/** A point of a line is left out if it is this near the one before it, in 0.00001 degrees: some 10 m. */
	private const val NEAR = 10

	/** A stretch tells its lines by a bit each. */
	private const val MOST_LINES = 64

	/** What the name of a line that is no line of London's and no metro begins with: see [plain]. */
	private const val RAILWAY = "train:"

	private val main = Handler(Looper.getMainLooper())

	/** The lines looked at so far, by OsmAnd's number for each, also those not drawn. */
	private val seen = TLongHashSet()

	// The points where stretches begin and end, each once: where it is by its number, and its number by where
	// it is
	private val points = TLongArrayList()
	private val pointNumbers = Places()

	// The stretches from one point to the next: the numbers of their two ends, the smaller first, and the lines
	// that run over each, a bit for each line. The services of a line run over the same rails, and so do other
	// lines
	private val begins = TIntArrayList()
	private val ends = TIntArrayList()
	private val lines = TLongArrayList()
	private val stretchNumbers = Places()

	/** The stretches that the line being read has come to: if it cannot be read whole, it is taken off them. */
	private val written = TIntArrayList()
	private var writing = 0L
	private var changed = false

	/**
	 * Day and night colour by the name OsmAnd's maps give a line's colour, or by TfL's name for a line of
	 * London. Null: the map style has none.
	 */
	private val colours = HashMap<String, Array<String>?>()

	/** The lines that are drawn, by name, and the name and colours of each by its number: its bit in [lines]. */
	private val numbers = HashMap<String, Int>()
	private val names = ArrayList<String>()
	private val drawn = ArrayList<Array<String>>()

	/** The bits of the railways that are no lines of London's and no metros: a stretch shows one of them. */
	private var plain = 0L
	private var tooMany = false

	/** The Tube's lines as OpenStreetMap names them, and as TfL does. */
	private val TUBE = mapOf("bakerloo" to "bakerloo", "central" to "central", "circle" to "circle",
		"district" to "district", "hammersmith & city" to "hammersmith-city", "jubilee" to "jubilee",
		"metropolitan" to "metropolitan", "northern" to "northern", "piccadilly" to "piccadilly",
		"victoria" to "victoria", "waterloo & city" to "waterloo-city")

	/** London's railways that TfL runs under a name and a colour of their own. */
	private val TFL_RAIL = arrayOf("elizabeth", "liberty", "lioness", "mildmay", "suffragette", "weaver", "windrush")

	/** The parts of the map whose stops were read, each with north as its top. */
	@Volatile
	private var known = emptyList<QuadRect>()

	private val features = StringBuilder()
	private var onRails = 0
	private var coloured = 0
	private var ofLondon = 0
	private var parts = 0
	private var beside = 0

	/**
	 * [stops] of a part of the map, with the lines that call at them. [part] is what was read for them, in
	 * degrees, null if not all of it was. From any thread.
	 */
	fun take(app: OsmandApplication, stops: List<TransportStop>, part: QuadRect?) {
		val made = synchronized(this) { read(app, stops, part) }
		if (made != null) {
			main.post {
				EngineOverlays.setTransit(made.first)
				LOG.info(made.second)
			}
		}
	}

	/**
	 * Whether the lines of this part of the map have been read. OsmAnd's layer asks at every frame it draws,
	 * and reads the stops of a part that has not: a wait for [take] would hold the screen up, so the list is
	 * one that is replaced, never changed.
	 */
	fun has(part: QuadRect): Boolean = known.any {
		it.left <= part.left && it.right >= part.right && it.top >= part.top && it.bottom <= part.bottom
	}

	private fun remember(part: QuadRect) {
		if (!has(part)) {
			known = (known.filterNot {
				part.left <= it.left && part.right >= it.right && part.top >= it.top && part.bottom <= it.bottom
			} + QuadRect(part)).takeLast(MOST_PARTS)
		}
	}

	/** All the lines so far, as GeoJSON features, and what to log of them. Null if [stops] brought no new one. */
	private fun read(app: OsmandApplication, stops: List<TransportStop>, part: QuadRect?): Pair<String, String>? {
		val style: RenderingRulesStorage = app.rendererRegistry.currentSelectedRenderer ?: return null
		if (begins.size() > MOST_STRETCHES) {
			known = emptyList()
			seen.clear()
			points.clear()
			pointNumbers.clear()
			begins.clear()
			ends.clear()
			lines.clear()
			stretchNumbers.clear()
			numbers.clear()
			names.clear()
			drawn.clear()
			plain = 0L
			features.setLength(0)
			onRails = 0
			coloured = 0
			ofLondon = 0
			parts = 0
			beside = 0
		}
		changed = false
		try {
			for (stop in stops) {
				val routes = stop.routes ?: continue
				for (route in routes) {
					val id = route?.id ?: continue
					if (!seen.add(id)) {
						continue
					}
					written.resetQuick()
					writing = 0L
					try {
						add(route, style)
					} catch (e: RuntimeException) {
						// Not half a line: what is drawn has to be whole, and another service of the line may
						// still draw these rails
						for (i in 0 until written.size()) {
							val stretch = written.getQuick(i)
							lines.setQuick(stretch, lines.getQuick(stretch) and writing.inv())
						}
						LOG.warn("Map engine: left out a line of public transport", e)
					}
				}
			}
			// A part without stops may be one whose map comes later
			if (part != null && stops.isNotEmpty()) {
				remember(part)
			}
		} catch (e: RuntimeException) {
			// OsmAnd's own lists, changed while they were read. What is there so far is shown
			LOG.warn("Map engine: could not read all lines of public transport", e)
		}
		if (!changed) {
			return null
		}
		val text = try {
			write()
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: could not lay out the lines of public transport", e)
			return null
		}
		val unknown = colours.filterValues { it == null }.keys
		return Pair(text, "Map engine: lines of public transport in their colours, $coloured of $onRails on rails, " +
				"$ofLondon in TfL's colours, $parts parts, $beside of them beside other lines, " +
				"${text.length / 1024} kB" +
				(if (unknown.isEmpty()) "" else ", no colour in the map style for " + unknown.joinToString(" ")) +
				(if (tooMany) ", more lines than can be told apart" else ""))
	}

	private fun add(route: TransportRoute, style: RenderingRulesStorage) {
		val kind: String? = route.type
		if (kind == null || kind !in ON_RAILS) {
			return
		}
		onRails++
		val london = londonLine(route, kind)
		val name: String = london ?: route.color.orEmpty()
		if (name.isEmpty()) {
			return
		}
		if (!colours.containsKey(name)) {
			colours[name] = if (london != null) {
				val day = TflColors.of(london, "")
				arrayOf(hex(day), hex(byNight(day)))
			} else {
				coloursOf(name, style)
			}
		}
		val colour = colours[name] ?: return
		// A railway that is no line of London's and no metro is told from a metro of the same colour
		val railway = london == null && kind == "train"
		val line = if (railway) RAILWAY + name else name
		var number = numbers[line] ?: -1
		if (number < 0) {
			if (names.size >= MOST_LINES) {
				tooMany = true
				return
			}
			number = names.size
			numbers[line] = number
			names.add(line)
			drawn.add(colour)
			if (railway) {
				plain = plain or (1L shl number)
			}
		}
		coloured++
		if (london != null) {
			ofLondon++
		}
		val bit = 1L shl number
		writing = bit
		for (way in route.forwardWays) {
			val nodes: List<Node?> = way?.nodes ?: continue
			// The number of the point before, none at the beginning and after a point that is missing
			var from = -1
			for (node in nodes) {
				val to = if (node == null) -1 else point(node)
				if (from >= 0 && to >= 0 && from != to) {
					val stretch = stretch(min(from, to), max(from, to))
					val had = lines.getQuick(stretch)
					if (had and bit == 0L) {
						lines.setQuick(stretch, had or bit)
						written.add(stretch)
						changed = true
					}
				}
				from = to
			}
		}
	}

	/** The number of the point where [node] is, to the metre or so. */
	private fun point(node: Node): Int {
		val spot = (Math.round(node.latitude * 1e5) + 9_000_000L) * ACROSS +
				(Math.round(node.longitude * 1e5) + 18_000_000L)
		var number = pointNumbers[spot]
		if (number < 0) {
			number = points.size()
			points.add(spot)
			pointNumbers[spot] = number
		}
		return number
	}

	/** The number of the stretch between two points, [from] the one with the smaller number. */
	private fun stretch(from: Int, to: Int): Int {
		val key = (from.toLong() shl 32) or to.toLong()
		var number = stretchNumbers[key]
		if (number < 0) {
			number = begins.size()
			begins.add(from)
			ends.add(to)
			lines.add(0L)
			stretchNumbers[key] = number
		}
		return number
	}

	/**
	 * All the lines as GeoJSON features. Stretches with the same lines on them are joined end to end, for as
	 * long as there is one way on only, and such a chain is written once for each of its lines.
	 */
	private fun write(): String {
		features.setLength(0)
		parts = 0
		beside = 0
		// The lines in the order of their names: side by side they lie the same way round every time
		val order = names.indices.sortedBy { names[it] }
		val count = begins.size()
		// What shows of each stretch: of the railways that are no lines of London's, the first in that order
		val shown = LongArray(count)
		for (stretch in 0 until count) {
			val all = lines.getQuick(stretch)
			val railways = all and plain
			shown[stretch] = if (railways == 0L || railways and (railways - 1) == 0L) {
				all
			} else {
				(all and plain.inv()) or (1L shl order.first { railways and (1L shl it) != 0L })
			}
		}
		// The stretches that meet at each point: all in one list, in which those of a point follow each other
		val pointCount = points.size()
		val firstAt = IntArray(pointCount + 1)
		for (stretch in 0 until count) {
			if (shown[stretch] != 0L) {
				firstAt[begins.getQuick(stretch) + 1]++
				firstAt[ends.getQuick(stretch) + 1]++
			}
		}
		for (point in 0 until pointCount) {
			firstAt[point + 1] += firstAt[point]
		}
		val meeting = IntArray(firstAt[pointCount])
		val filled = IntArray(pointCount)
		for (stretch in 0 until count) {
			if (shown[stretch] != 0L) {
				val begin = begins.getQuick(stretch)
				meeting[firstAt[begin] + filled[begin]++] = stretch
				val end = ends.getQuick(stretch)
				meeting[firstAt[end] + filled[end]++] = stretch
			}
		}
		val done = BooleanArray(count)

		// The points that follow [point], where [stretch] ends, for as long as one stretch with the same lines,
		// and one only, goes on from there
		fun follow(stretch: Int, point: Int, into: TIntArrayList) {
			val same = shown[stretch]
			var last = stretch
			var at = point
			while (true) {
				var next = -1
				var ways = 0
				for (i in firstAt[at] until firstAt[at + 1]) {
					val other = meeting[i]
					if (other != last && shown[other] == same) {
						next = other
						ways++
					}
				}
				if (ways != 1 || done[next]) {
					return
				}
				done[next] = true
				at = if (begins.getQuick(next) == at) ends.getQuick(next) else begins.getQuick(next)
				into.add(at)
				last = next
			}
		}

		val chain = TIntArrayList()
		val before = TIntArrayList()
		for (stretch in 0 until count) {
			if (shown[stretch] == 0L || done[stretch]) {
				continue
			}
			done[stretch] = true
			before.resetQuick()
			follow(stretch, begins.getQuick(stretch), before)
			chain.resetQuick()
			for (i in before.size() - 1 downTo 0) {
				chain.add(before.getQuick(i))
			}
			chain.add(begins.getQuick(stretch))
			chain.add(ends.getQuick(stretch))
			follow(stretch, ends.getQuick(stretch), chain)
			write(chain, shown[stretch], order)
		}
		return features.toString()
	}

	/**
	 * A chain of points, once for each line of its [set]. Every chain runs to the east, or to the north where
	 * it runs more north than east: the lines of a chain and of the next lie the same way round then, mostly.
	 */
	private fun write(chain: TIntArrayList, set: Long, order: List<Int>) {
		val size = chain.size()
		val first = points.getQuick(chain.getQuick(0))
		val last = points.getQuick(chain.getQuick(size - 1))
		val north = (last / ACROSS - first / ACROSS).toDouble()
		val east = (last % ACROSS - first % ACROSS) * cos(Math.toRadians((first / ACROSS - 9_000_000L) / 1e5))
		val turned = if (abs(east) >= abs(north)) east < 0 else north < 0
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
			features.append("{\"type\":\"Feature\",\"properties\":{\"colour\":\"").append(colour[0])
				.append("\",\"night\":\"").append(colour[1])
				.append("\",\"side\":").append(place - (among - 1) / 2.0)
				.append("},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
			// Where the last point written is
			var north0 = 0L
			var east0 = 0L
			for (i in 0 until size) {
				val spot = points.getQuick(chain.getQuick(if (turned) size - 1 - i else i))
				val northing = spot / ACROSS
				val easting = spot % ACROSS
				// Not the points that are near the one before, but for the last, where the next chain begins
				if (i > 0 && i < size - 1 && abs(northing - north0) < NEAR && abs(easting - east0) < NEAR) {
					continue
				}
				if (i > 0) {
					features.append(',')
				}
				features.append('[').append((easting - 18_000_000L) / 1e5).append(',')
					.append((northing - 9_000_000L) / 1e5).append(']')
				north0 = northing
				east0 = easting
			}
			features.append("]}}")
			parts++
			if (among > 1) {
				beside++
			}
			place++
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

	/** A point is one number: its latitude in 0.00001 degrees from the south pole, times this, plus its longitude. */
	private const val ACROSS = 40_000_000L

	/**
	 * The place in a list by a number, as a map from one to the other without an object for each: there are
	 * points and stretches by the hundred thousand.
	 */
	private class Places {
		private var keys = LongArray(FIRST_SIZE)
		// The place and one more: nothing is at 0
		private var values = IntArray(FIRST_SIZE)
		private var count = 0

		/** The place of [key], or -1. */
		operator fun get(key: Long): Int {
			val mask = keys.size - 1
			var slot = spread(key) and mask
			while (true) {
				val value = values[slot]
				if (value == 0) {
					return -1
				}
				if (keys[slot] == key) {
					return value - 1
				}
				slot = (slot + 1) and mask
			}
		}

		/** For a [key] that is not in yet. */
		operator fun set(key: Long, place: Int) {
			if ((count + 1) * 2 > keys.size) {
				val oldKeys = keys
				val oldValues = values
				keys = LongArray(oldKeys.size * 2)
				values = IntArray(oldValues.size * 2)
				for (i in oldKeys.indices) {
					if (oldValues[i] != 0) {
						put(oldKeys[i], oldValues[i])
					}
				}
			}
			put(key, place + 1)
			count++
		}

		fun clear() {
			keys = LongArray(FIRST_SIZE)
			values = IntArray(FIRST_SIZE)
			count = 0
		}

		private fun put(key: Long, value: Int) {
			val mask = keys.size - 1
			var slot = spread(key) and mask
			while (values[slot] != 0) {
				slot = (slot + 1) and mask
			}
			keys[slot] = key
			values[slot] = value
		}

		/** Spreads a number over all of an Int, so that numbers that are near each other fall far apart. */
		private fun spread(key: Long): Int {
			var z = key * -0x61c8864680b583ebL
			z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
			z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
			return (z xor (z ushr 31)).toInt() and Int.MAX_VALUE
		}

		private companion object {
			const val FIRST_SIZE = 1 shl 12
		}
	}
}
