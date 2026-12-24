package net.osmand.plus.mine.engine

import android.os.Handler
import android.os.Looper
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
 * line is made once and then stays for as long as the app runs: after one look at a city its lines are there
 * from any distance.
 */
object EngineTransit {

	private val LOG = PlatformUtil.getLog(EngineTransit::class.java)

	/** On rails. Buses have routes by the hundred, and a colour only here and there. */
	private val ON_RAILS = setOf("subway", "light_rail", "tram", "train", "monorail", "funicular")

	/** More stretches of line than a few cities have: the map then starts again with the part on the screen. */
	private const val MOST_STRETCHES = 400_000

	/** So many parts of the map are known as read: a part looked at long ago is read again. */
	private const val MOST_PARTS = 12

	/** A point of a line is left out if it is this near the one before it, in degrees: some 10 m. */
	private const val NEAR = 0.0001

	private val main = Handler(Looper.getMainLooper())

	/** The lines looked at so far, by OsmAnd's number for each, also those not drawn. */
	private val seen = TLongHashSet()

	/**
	 * The stretches from one point to the next that are drawn, each with its colour. The services of a line
	 * run over the same rails: a stretch is drawn once.
	 */
	private val stretches = TLongHashSet()

	/** The stretches of the line that is being written: if it cannot be written whole, they are not drawn. */
	private val written = TLongArrayList()

	/**
	 * Day and night colour by the name OsmAnd's maps give a line's colour, or by TfL's name for a line of
	 * London. Null: the map style has none.
	 */
	private val colours = HashMap<String, Array<String>?>()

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
		if (stretches.size() > MOST_STRETCHES) {
			known = emptyList()
			seen.clear()
			stretches.clear()
			features.setLength(0)
			onRails = 0
			coloured = 0
			ofLondon = 0
			parts = 0
		}
		val before = parts
		try {
			for (stop in stops) {
				val routes = stop.routes ?: continue
				for (route in routes) {
					val id = route?.id ?: continue
					if (!seen.add(id)) {
						continue
					}
					val length = features.length
					val had = parts
					written.resetQuick()
					try {
						add(route, style)
					} catch (e: RuntimeException) {
						// Not half a line: what is written has to stay whole, and another service of the
						// line may still draw these rails
						features.setLength(length)
						parts = had
						stretches.removeAll(written)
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
		if (parts == before) {
			return null
		}
		val text = features.toString()
		val unknown = colours.filterValues { it == null }.keys
		return Pair(text, "Map engine: lines of public transport in their colours, $coloured of $onRails on rails, " +
				"$ofLondon in TfL's colours, $parts parts, ${text.length / 1024} kB" +
				(if (unknown.isEmpty()) "" else ", no colour in the map style for " + unknown.joinToString(" ")))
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
		coloured++
		if (london != null) {
			ofLondon++
		}
		// The same rails in another colour are another stretch
		val tint = name.hashCode().toLong()
		for (way in route.forwardWays) {
			val nodes: List<Node?> = way?.nodes ?: continue
			// A part of the way that no line has drawn yet is being written, with so many points
			var points = 0
			// The last point written, and where the last stretch written ends
			var last: Node? = null
			var end: Node? = null
			for (i in 1 until nodes.size) {
				val from = nodes[i - 1]
				val to = nodes[i]
				if (from == null || to == null) {
					continue
				}
				val stretch = stretch(from, to, tint)
				if (!stretches.add(stretch)) {
					// Drawn already, for another service of the line
					if (points > 0) {
						finish(last, end, points)
						points = 0
					}
					continue
				}
				written.add(stretch)
				if (points == 0) {
					begin(colour)
					point(from, points++)
					last = from
				}
				end = to
				if (last == null || abs(to.latitude - last.latitude) >= NEAR || abs(to.longitude - last.longitude) >= NEAR) {
					point(to, points++)
					last = to
				}
			}
			if (points > 0) {
				finish(last, end, points)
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

	private fun begin(colour: Array<String>) {
		if (features.isNotEmpty()) {
			features.append(',')
		}
		features.append("{\"type\":\"Feature\",\"properties\":{\"colour\":\"").append(colour[0])
			.append("\",\"night\":\"").append(colour[1])
			.append("\"},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
	}

	private fun point(node: Node, index: Int) {
		if (index > 0) {
			features.append(',')
		}
		features.append('[').append(rounded(node.longitude)).append(',').append(rounded(node.latitude)).append(']')
	}

	/** The line ends where its last stretch does, also if that point was too near the one before to be written. */
	private fun finish(last: Node?, end: Node?, points: Int) {
		if (end != null && (end !== last || points < 2)) {
			point(end, points)
		}
		features.append("]}}")
		parts++
	}

	/** One number for the stretch between two points in a colour, the same in both directions. */
	private fun stretch(from: Node, to: Node, tint: Long): Long {
		val a = spot(from)
		val b = spot(to)
		return mixed(min(a, b)) * 31 + mixed(max(a, b)) + tint
	}

	/** A point to the metre or so, as one number. */
	private fun spot(node: Node): Long =
		(Math.round(node.latitude * 1e5) + 9_000_000L) * 40_000_000L + (Math.round(node.longitude * 1e5) + 18_000_000L)

	/** Spreads a number over all of a Long, so that sums of two seldom meet. */
	private fun mixed(value: Long): Long {
		var z = value * -0x61c8864680b583ebL
		z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
		z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
		return z xor (z ushr 31)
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

	private fun rounded(degrees: Double): Double = Math.round(degrees * 1e5) / 1e5
}
