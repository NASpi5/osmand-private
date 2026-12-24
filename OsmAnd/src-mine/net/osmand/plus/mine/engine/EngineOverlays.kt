package net.osmand.plus.mine.engine

import org.json.JSONObject
import java.util.Locale

/**
 * What our own layers have on the new engine's map: the lines of routes and journeys, the lines of public
 * transport in their colours, the pins of a search, and whether the map is quiet around those. The layers say
 * what, the engine draws it with the map, so it all moves as one. It is kept while there is no engine, and the
 * next one shows it. On the main thread.
 */
object EngineOverlays {

	/** Told when something here has changed. */
	internal interface Listener {
		fun onLines()
		fun onTransit()
		fun onPins()
		fun onDetails()
	}

	/** Whose lines: the other routes of a trip, a public transport journey. */
	const val ROUTES = 0
	const val JOURNEY = 1

	internal var listener: Listener? = null

	private val linesOf = arrayOf("", "")

	/** GeoJSON for the style's source of lines. */
	internal val lines: String
		get() = collection(linesOf.filter { it.isNotEmpty() }.joinToString(","))

	/** GeoJSON for the style's source of public transport lines in their colours: [EngineTransit] makes it. */
	internal var transit = collection("")
		private set

	/** GeoJSON for the style's source of pins. */
	internal var pins = collection("")
		private set

	/** The quiet map of a search: of the places of the map itself, stations only. */
	var quiet = false
		private set

	/** [features]: what [Lines] has made, empty for none. */
	fun setLines(owner: Int, features: String) {
		if (linesOf[owner] != features) {
			linesOf[owner] = features
			listener?.onLines()
		}
	}

	/** [features]: the lines as [EngineTransit] has them now. They show while public transport is chosen. */
	fun setTransit(features: String) {
		transit = collection(features)
		listener?.onTransit()
	}

	/** [features]: what [Pins] has made, empty for none. */
	fun setPins(features: String) {
		val all = collection(features)
		if (pins != all) {
			pins = all
			listener?.onPins()
		}
	}

	fun setQuiet(quiet: Boolean) {
		if (this.quiet != quiet) {
			this.quiet = quiet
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

		override fun toString(): String = out.toString()
	}

	/** Pins as GeoJSON features. [look] is dot, pin or named; a higher [order] lies on top. */
	class Pins {
		private val out = StringBuilder()

		fun pin(latitude: Double, longitude: Double, look: String, icon: String, name: String?, order: Int) {
			if (out.isNotEmpty()) {
				out.append(',')
			}
			out.append("{\"type\":\"Feature\",\"properties\":{\"look\":\"").append(look)
				.append("\",\"icon\":").append(JSONObject.quote(icon))
				.append(",\"order\":").append(order)
			if (name != null) {
				out.append(",\"name\":").append(JSONObject.quote(name))
			}
			out.append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
				.append(rounded(longitude)).append(',').append(rounded(latitude)).append("]}}")
		}

		override fun toString(): String = out.toString()
	}

	/** "#rrggbb", as the style's to-color reads it. */
	private fun hex(colour: Int): String = String.format(Locale.US, "#%06x", colour and 0xFFFFFF)

	/** To about a hand's width, which keeps the text short. */
	private fun rounded(degrees: Double): Double = Math.round(degrees * 1e6) / 1e6
}
