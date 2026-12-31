package net.osmand.plus.mine.engine

import gnu.trove.list.array.TIntArrayList
import net.osmand.data.LatLon
import net.osmand.plus.mine.traffic.Flow
import net.osmand.plus.mine.traffic.RouteTraffic
import net.osmand.plus.views.layers.RouteActionPoint
import net.osmand.util.MapUtils
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * What our own layers, and OsmAnd's of favourites, markers, stops and chosen places, have on the new engine's
 * map: the lines of routes and journeys, where a journey changes and on which lines, how long each way takes,
 * the lines of public transport in their colours, the saved places, the outline of the open place, the pins of
 * a search, and whether the map is quiet around those. The layers say what, the engine draws it with the map,
 * so it all moves as one. It is kept while there is no engine, and the next one shows it. On the main thread.
 *
 * With what stands at a place come the names of the pictures that it is drawn with ("...Pictures", see [EngineImages]): the engine
 * has these before the map is told of the places.
 */
object EngineOverlays {

	/** Told when something here has changed. */
	internal interface Listener {
		fun onLines()
		fun onJourney()
		fun onTransit()
		fun onSaved()
		fun onPins()
		fun onPois()
		fun onStops()
		fun onMarkers()
		fun onTracks()
		fun onTrackPoints()
		fun onOutline()
		fun onTimes()
		fun onKnown()
		fun onDetails()
		fun onMeasured()
	}

	/** Whose lines: the other routes of a trip, a public transport journey, the line chosen at a stop. */
	const val ROUTES = 0
	const val JOURNEY = 1
	const val STOP_LINE = 2

	/** The picture on a map marker. */
	private const val FLAG = "special_flag"

	internal var listener: Listener? = null

	private val linesOf = arrayOf("", "", "")

	/** GeoJSON for the style's source of lines. */
	internal val lines: String
		get() = collection(linesOf.filter { it.isNotEmpty() }.joinToString(","))

	/** GeoJSON for the style's source of what stands on the lines of a journey, and how many signs that is. */
	internal var journey = collection("")
		private set
	internal var journeyCount = 0
		private set
	internal var journeyPictures: Set<String> = emptySet()
		private set

	/** GeoJSON for the style's source of public transport lines in their colours: [EngineTransit] makes it. */
	internal var transit = collection("")
		private set

	/** GeoJSON for the style's source of saved places, and how many they are. */
	internal var saved = collection("")
		private set
	internal var savedCount = 0
		private set
	internal var savedPictures: Set<String> = emptySet()
		private set

	/** What decided which saved places show, and how, when they were last handed over ([savedChanged]). */
	private var savedShown: Boolean? = null
	private var savedStamp = 0L
	private var savedMoving: Any? = null

	/** GeoJSON for the style's source of the kinds of places chosen to show, and how many they are. */
	internal var pois = collection("")
		private set
	internal var poisCount = 0
		private set
	internal var poisPictures: Set<String> = emptySet()
		private set

	/** GeoJSON for the style's source of the single stops of public transport, and how many they are. */
	internal var stops = collection("")
		private set
	internal var stopsCount = 0
		private set
	internal var stopsWithSign = 0
		private set

	/** GeoJSON for the style's source of OsmAnd's map markers, the little flags, and how many they are. */
	internal var markers = collection("")
		private set
	internal var markersCount = 0
		private set
	internal var markersPictures: Set<String> = emptySet()
		private set

	/** Made of all that decides which markers show, when they were last handed over ([markersChanged]). */
	private var markersState = 0

	/** GeoJSON for the style's source of tracks (GPX), and how many lines they are: [EngineTracks] writes it. */
	internal var tracks = collection("")
		private set
	internal var tracksCount = 0
		private set

	/** GeoJSON for the style's source of the places along those tracks, and how many they are. */
	internal var trackPoints = collection("")
		private set
	internal var trackPointsCount = 0
		private set
	internal var trackPointsPictures: Set<String> = emptySet()
		private set

	/** GeoJSON for the style's source of the outline of the open place. */
	internal var outline = collection("")
		private set

	/** The place whose outline that is, and how many corners OsmAnd knew of it. */
	private var outlined: Any? = null
	private var corners = 0

	/** GeoJSON for the style's source of the times of the ways to go, and how many they are. */
	internal var times = collection("")
		private set
	internal var timesCount = 0
		private set
	internal var timesPictures: Set<String> = emptySet()
		private set

	/**
	 * GeoJSON for the style's source of the best-known places, how many they are, and the condition that keeps them out of the style's
	 * tiles, so that none is on the map twice. [KnownSigns] finds them.
	 */
	internal var known = collection("")
		private set
	internal var knownCount = 0
		private set
	internal var knownLeftOut = ""
		private set

	/** The name of the open place, which stands beside its pin: [EngineMarks] takes it from here each time OsmAnd's layer tells of the pin. */
	internal var openName: String? = null

	/** GeoJSON for the style's source of pins. */
	internal var pins = collection("")
		private set
	internal var pinsPictures: Set<String> = emptySet()
		private set

	/** What wants few signs of the map's own around it: the pins of a search, the ways of the directions, a trip by car. */
	enum class Quiet { SEARCH, WAY, TRIP }

	/** Which of the places of the map itself show. Of stations there are always all. */
	enum class PlacesShown { ALL, BEST_KNOWN, NONE }

	private val quietFor = HashSet<Quiet>()

	/** One of the best known may be under a pin. But the directions have the pins of a search taken away. */
	val placesShown: PlacesShown get() = when {
		Quiet.WAY in quietFor -> PlacesShown.BEST_KNOWN
		Quiet.SEARCH in quietFor -> PlacesShown.NONE
		quietFor.isNotEmpty() -> PlacesShown.BEST_KNOWN
		else -> PlacesShown.ALL
	}

	/** [features]: what [Lines] has made, empty for none. */
	fun setLines(owner: Int, features: String) {
		if (linesOf[owner] != features) {
			linesOf[owner] = features
			listener?.onLines()
		}
	}

	/** The stations and the lines of the journey that shows, none for no journey. */
	fun setJourney(signs: Signs) {
		val made = collection(signs.toString())
		if (journey != made) {
			journey = made
			journeyCount = signs.count
			journeyPictures = signs.pictures
			listener?.onJourney()
		}
	}

	/** [features]: the lines as [EngineTransit] has them now. They show while public transport is chosen. */
	fun setTransit(features: String) {
		transit = collection(features)
		listener?.onTransit()
	}

	/** The lines of a part of the map have been looked for. Where there are none it shows the rails of its tiles. */
	internal fun onTransitLooked() {
		listener?.onDetails()
	}

	/**
	 * Whether the saved places have to be handed over again ([setSaved]): OsmAnd's layer asks each time it is
	 * to draw. [show]: they are to show at all; [stamp]: when they last changed; [moving]: the one that is being
	 * moved to another place, which then does not show.
	 */
	fun savedChanged(show: Boolean, stamp: Long, moving: Any?, anyway: Boolean): Boolean {
		if (!anyway && savedShown == show && savedStamp == stamp && savedMoving === moving) {
			return false
		}
		savedShown = show
		savedStamp = stamp
		savedMoving = moving
		return true
	}

	/** [places]: the saved places that are to show. */
	fun setSaved(places: Saved) {
		val all = collection(places.toString())
		if (saved != all) {
			saved = all
			savedCount = places.count
			savedPictures = places.pictures
			listener?.onSaved()
		}
	}

	/** [places]: the places of the chosen kinds that are to show. */
	fun setPois(places: Places) {
		val all = collection(places.toString())
		if (pois != all) {
			pois = all
			poisCount = places.count
			poisPictures = places.pictures
			listener?.onPois()
		}
	}

	/** [places]: the stops of public transport that are to show, from OsmAnd's layer of them. */
	fun setStops(places: Stops) {
		val all = collection(places.toString())
		if (stops != all) {
			stops = all
			stopsCount = places.count
			stopsWithSign = places.withSign
			listener?.onStops()
		}
	}

	/** Whether the markers have to be handed over again ([setMarkers]): [state] is made of all that decides which show. */
	fun markersChanged(state: Int): Boolean {
		if (markersState == state) {
			return false
		}
		markersState = state
		return true
	}

	/** [places]: the markers that are to show. */
	fun setMarkers(places: Markers) {
		val all = collection(places.toString())
		if (markers != all) {
			markers = all
			markersCount = places.count
			markersPictures = places.pictures
			listener?.onMarkers()
		}
	}

	/** [features]: the tracks that show, [lines] of them. */
	internal fun setTracks(features: String, lines: Int) {
		tracks = collection(features)
		tracksCount = lines
		listener?.onTracks()
	}

	/** [places]: the places along the tracks that are to show, each with a sign as a saved place has it. */
	fun setTrackPoints(places: Saved) {
		val all = collection(places.toString())
		if (trackPoints != all) {
			trackPoints = all
			trackPointsCount = places.count
			trackPointsPictures = places.pictures
			listener?.onTrackPoints()
		}
	}

	/**
	 * The outline of the open place [of], where OsmAnd's maps know its shape: its corners, in OsmAnd's numbers for
	 * places at zoom 31. Null for a place without one, and for none open. OsmAnd's layer tells at each of its
	 * drawings, and a place that it has told is not looked at again.
	 */
	fun setOutline(of: Any?, x: TIntArrayList?, y: TIntArrayList?) {
		val count = if (of == null || x == null || y == null) 0 else minOf(x.size(), y.size())
		if (outlined === of && corners == count) {
			return
		}
		outlined = of
		corners = count
		val all = collection(if (count > 2) shape(x!!, y!!, count) else "")
		if (outline != all) {
			outline = all
			listener?.onOutline()
		}
	}

	/** The points of a way that somebody measures: see [EngineMeasure]. */
	internal var measured = emptyList<LatLon>()
		private set

	fun setMeasured(points: List<LatLon>) {
		measured = points
		listener?.onMeasured()
	}

	/**
	 * The way through the one turn that is looked at before anybody sets off (mine.directions.StepPage). The engine has an arrow there, as at all turns on a trip:
	 * OsmAnd's route layer has it draw that with the next frame of the map ([EngineRoute.showTurns]). Null without one.
	 */
	internal var step: List<List<RouteActionPoint>>? = null
		private set

	fun setStep(points: List<RouteActionPoint>?) {
		step = points?.let { listOf(it) }
	}

	/** The line around the place, and its inside where the corners lead back to the first. */
	private fun shape(x: TIntArrayList, y: TIntArrayList, count: Int): String {
		val points = StringBuilder()
		for (i in 0 until count) {
			if (i > 0) {
				points.append(',')
			}
			points.append('[').append(rounded(MapUtils.get31LongitudeX(x[i]))).append(',')
				.append(rounded(MapUtils.get31LatitudeY(y[i]))).append(']')
		}
		val feature = "{\"type\":\"Feature\",\"properties\":{},\"geometry\":{\"type\":"
		val line = "$feature\"LineString\",\"coordinates\":[$points]}}"
		val closed = count > 3 && x[0] == x[count - 1] && y[0] == y[count - 1]
		return if (closed) "$line,$feature\"Polygon\",\"coordinates\":[[$points]]}}" else line
	}

	/** [places]: how long each way to go takes, for the trip that is being planned. */
	fun setTimes(places: Times) {
		val all = collection(places.toString())
		if (times != all) {
			times = all
			timesCount = places.count
			timesPictures = places.pictures
			listener?.onTimes()
		}
	}

	/** [features] and [count]: what [Known] has made. [leftOut]: the numbers of the things for which the tiles are to have no sign. */
	internal fun setKnown(features: String, count: Int, leftOut: Set<Long>) {
		val all = collection(features)
		// In order, so that the same are the same text
		val condition = if (leftOut.isEmpty()) "" else leftOut.sorted().joinToString(",", "[\"match\",[\"id\"],[", "],false,true]")
		if (known != all || knownLeftOut != condition) {
			known = all
			knownLeftOut = condition
			knownCount = count
			listener?.onKnown()
		}
	}

	/** [places]: where a search has found something, as far as that shows. */
	fun setPins(places: Pins) {
		val all = collection(places.toString())
		if (pins != all) {
			pins = all
			pinsPictures = places.pictures
			listener?.onPins()
		}
	}

	fun setQuiet(by: Quiet, on: Boolean) {
		if (if (on) quietFor.add(by) else quietFor.remove(by)) {
			listener?.onDetails()
		}
	}

	internal fun collection(features: String) = "{\"type\":\"FeatureCollection\",\"features\":[$features]}"

	/** Lines as GeoJSON features. [kind] is other, walk or ride, as the style knows them. */
	class Lines {
		private val out = StringBuilder()
		private var start = 0
		private var points = 0

		fun begin(kind: String, colour: Int, edge: Int) {
			start = out.length
			points = 0
			if (start > 0) {
				out.append(',')
			}
			out.append("{\"type\":\"Feature\",\"properties\":{\"kind\":\"").append(kind)
				.append("\",\"colour\":\"").append(hex(colour))
				.append("\",\"edge\":\"").append(hex(edge))
				.append("\"},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
		}

		fun point(latitude: Double, longitude: Double) {
			if (points++ > 0) {
				out.append(',')
			}
			out.append('[').append(rounded(longitude)).append(',').append(rounded(latitude)).append(']')
		}

		/** A line needs two points: one with fewer is left out. */
		fun end() {
			if (points < 2) {
				out.setLength(start)
			} else {
				out.append("]}}")
			}
		}

		/** Where the cars are held up on a route, from so many metres along it to so many, as lines of their own: told after the route's line, they lie over it. [begin]: begins one. */
		internal fun jams(traffic: RouteTraffic, from: Double = 0.0, to: Double = traffic.way.length, begin: (Flow) -> Unit) {
			for (jam in traffic.jams) {
				val begins = max(jam.from, from)
				val ends = min(jam.to, to)
				if (ends - begins >= LEAST_JAM) {
					begin(jam.flow)
					traffic.way.part(begins, ends).forEach { point(it.latitude, it.longitude) }
					end()
				}
			}
		}

		override fun toString(): String = out.toString()

		private companion object {
			/** In metres. */
			const val LEAST_JAM = 2.0
		}
	}

	/**
	 * What stands on the lines of a journey as GeoJSON features: a ring where one gets on or off, mostly with
	 * the name of the stop, a smaller one where one only passes, and the names of the lines, each on its colour
	 * ([EngineImages] draws those).
	 */
	class Signs {
		private val out = StringBuilder()
		internal val pictures = HashSet<String>()

		var count = 0
			private set

		fun stop(latitude: Double, longitude: Double, name: String?) {
			begin("stop")
			if (!name.isNullOrEmpty()) {
				out.append(",\"name\":").append(JSONObject.quote(name))
			}
			end(latitude, longitude)
		}

		fun pass(latitude: Double, longitude: Double) {
			begin("pass")
			end(latitude, longitude)
		}

		fun line(latitude: Double, longitude: Double, colour: Int, name: String) {
			begin("line")
			val picture = EngineImages.LINE + hex(colour).drop(1) + '/' + name
			pictures.add(picture)
			out.append(",\"image\":").append(JSONObject.quote(picture))
			end(latitude, longitude)
		}

		/** Where the journey goes to. The directions have a pin of their own there. */
		fun goal(latitude: Double, longitude: Double) {
			begin("goal")
			end(latitude, longitude)
		}

		private fun begin(kind: String) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			out.append("{\"type\":\"Feature\",\"properties\":{\"kind\":\"").append(kind).append('"')
		}

		private fun end(latitude: Double, longitude: Double) {
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/** Saved places as GeoJSON features, each with a sign like those of the map's own places, but in the colour that it was given. */
	class Saved {
		private val out = StringBuilder()
		internal val pictures = HashSet<String>()

		var count = 0
			private set

		/** [picture]: the word that the pictures of the kinds of places have it under, or the name of OsmAnd's icon. */
		fun place(latitude: Double, longitude: Double, colour: Int, picture: String?, name: String?) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			val sign = signOf('p', colour, picture)
			pictures.add(sign)
			out.append("{\"type\":\"Feature\",\"properties\":{\"at\":\"").append(spot(latitude, longitude))
				.append("\",\"image\":\"").append(sign).append('"')
			if (!name.isNullOrEmpty()) {
				out.append(",\"name\":").append(JSONObject.quote(name))
			}
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/**
	 * Places of the kinds chosen to show, as GeoJSON features: each a dot in its colour, and a sign like those of
	 * the map's own places where there is room for one.
	 */
	class Places {
		private val out = StringBuilder()
		internal val pictures = HashSet<String>()

		var count = 0
			private set

		/** [icon]: the name of OsmAnd's picture for the place, or null; [colour]: of the sign. */
		fun place(latitude: Double, longitude: Double, colour: Int, icon: String?, name: String?) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			val sign = signOf('o', colour, icon)
			pictures.add(sign)
			out.append("{\"type\":\"Feature\",\"properties\":{\"colour\":\"").append(hex(colour))
				.append("\",\"image\":\"").append(sign).append('"')
			if (!name.isNullOrEmpty()) {
				out.append(",\"name\":").append(JSONObject.quote(name))
			}
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/**
	 * The single stops of public transport as GeoJSON features: each a dot, and a small sign where the map has
	 * room for one and the stop has an icon.
	 */
	class Stops {
		private val out = StringBuilder()

		var count = 0
			private set

		/** How many of them have an icon, and so a sign. */
		var withSign = 0
			private set

		/** [icon]: the name of OsmAnd's picture for the sign of the stop, or null for a stop that is a dot only. */
		fun stop(latitude: Double, longitude: Double, icon: String?) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			out.append("{\"type\":\"Feature\",\"properties\":{")
			val picture = word(icon)
			if (picture.isNotEmpty()) {
				// The style makes the name of the sign's image of it, in the colour of its signs of stations
				out.append("\"icon\":\"").append(picture).append('"')
				withSign++
			}
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/** OsmAnd's map markers as GeoJSON features: signs like those of saved places, with a flag on them. */
	class Markers {
		private val out = StringBuilder()
		internal val pictures = HashSet<String>()

		var count = 0
			private set

		fun marker(latitude: Double, longitude: Double, colour: Int) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			val sign = signOf('p', colour, FLAG)
			pictures.add(sign)
			out.append("{\"type\":\"Feature\",\"properties\":{\"at\":\"").append(spot(latitude, longitude))
				.append("\",\"image\":\"").append(sign)
				.append("\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/** The times of the ways to go as GeoJSON features, each in a bubble that [EngineImages] draws. The last lies on top. */
	class Times {
		private val out = StringBuilder()
		internal val pictures = HashSet<String>()

		var count = 0
			private set

		/** [look]: as mine.directions.TimeArt has them; [toRight]: the side of the place that the bubble lies on. */
		fun time(latitude: Double, longitude: Double, look: String, toRight: Boolean, text: String) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			val side = if (toRight) EngineImages.TO_RIGHT else EngineImages.TO_LEFT
			val picture = EngineImages.TIME + look + '/' + side + '/' + text
			pictures.add(picture)
			out.append("{\"type\":\"Feature\",\"properties\":{\"image\":")
				.append(JSONObject.quote(picture))
				.append(",\"anchor\":\"").append(if (toRight) "bottom-left" else "bottom-right")
				.append("\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/**
	 * The best-known places as GeoJSON features: those written first get their room on the map first. They are told of in the words of the
	 * tiles, so that a tap on one finds its place as it does with those.
	 */
	internal class Known {
		private val out = StringBuilder()

		var count = 0
			private set

		/**
		 * [number]: see [TilePlace.number]; [from]: the zoom from which it has a sign, and until then it is a dot; [kind]: one of those that the style has a colour for;
		 * [type]: OsmAnd's word for what it is, and [icon] the name of its picture for that; [english]: its name in English.
		 */
		fun place(number: Long?, latitude: Double, longitude: Double, from: Int, kind: String, type: String, icon: String, name: String,
			english: String) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			out.append("{\"type\":\"Feature\"")
			if (number != null) {
				out.append(",\"id\":").append(number)
			}
			out.append(",\"properties\":{\"from\":").append(from).append(",\"class\":\"").append(kind)
				.append("\",\"subclass\":\"").append(word(type)).append("\",\"icon\":\"").append(word(icon))
				.append("\",\"name\":").append(JSONObject.quote(name))
			if (english.isNotEmpty() && english != name) {
				out.append(",\"name_en\":").append(JSONObject.quote(english))
			}
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
			count++
		}

		override fun toString(): String = out.toString()
	}

	/**
	 * Pins as GeoJSON features. [look] is dot or pin, or the side of the pin that its [name] stands on: right, left or below. [icon]: the
	 * name of its picture, see [EngineImages]. A pin written later lies over an earlier one.
	 */
	class Pins {
		private val out = StringBuilder()
		internal val pictures = HashSet<String>()

		fun pin(latitude: Double, longitude: Double, look: String, icon: String, name: String?) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			pictures.add(if (look == "dot") EngineImages.DOT else EngineImages.PIN + icon)
			out.append("{\"type\":\"Feature\",\"properties\":{\"look\":\"").append(look)
				.append("\",\"icon\":").append(JSONObject.quote(icon))
			if (name != null) {
				out.append(",\"name\":").append(JSONObject.quote(name))
			}
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
		}

		override fun toString(): String = out.toString()
	}

	/** What a sign may be named with. */
	private fun word(text: String?): String = text?.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.orEmpty()

	/** poi/shape/colour/subclass/class, as [EngineImages] reads the name of a sign. */
	private fun signOf(shape: Char, colour: Int, picture: String?): String =
		EngineImages.POI + shape + '/' + hex(colour).drop(1) + '/' + word(picture) + '/' + EngineImages.CHOSEN

	/** By this the signs of saved places know whether a red pin stands on them: to about a step. */
	internal fun spot(latitude: Double, longitude: Double): String = String.format(Locale.US, "%.5f,%.5f", latitude, longitude)

	/** "#rrggbb", as the style's to-color reads it. */
	internal fun hex(colour: Int): String = String.format(Locale.US, "#%06x", colour and 0xFFFFFF)

	/** To about a hand's width, which keeps the text short. */
	private fun rounded(degrees: Double): Double = Math.round(degrees * 1e6) / 1e6
}
