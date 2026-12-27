package net.osmand.plus.mine.engine

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.ColorUtils
import net.osmand.shared.gpx.enums.GpxLineStyleType
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.util.MapUtils
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The tracks (GPX) that show, for the new engine's map, so that they stay on it while fingers move it: OsmAnd
 * painted them over the map a frame late, and anew at each frame. OsmAnd's layer of tracks goes on deciding which
 * show and how each looks, and says so at each of its drawings. Here that is gathered, and where it differs from
 * what the engine has, the lines are written down on a thread of their own and handed over
 * ([EngineOverlays.setTracks]). A track in the colours of its speed or height is still OsmAnd's to paint, and so
 * are the labels of a track's parts. On the main thread.
 */
class EngineTracks internal constructor() {

	/** A line as the layer asks for it. [points]: how many its segment has, for a track that is being recorded grows. */
	private data class Line(val segment: TrkSegment, val points: Int, val colour: Int, val width: Float,
		val kind: String, val arrows: Boolean)

	private data class Ends(val start: WptPt, val end: WptPt?)

	private var asked = ArrayList<Any>()
	private var told: List<Any> = emptyList()
	private var turn = 0

	private val handler = Handler(Looper.getMainLooper())
	private val writer by lazy(LazyThreadSafetyMode.NONE) {
		Executors.newSingleThreadExecutor { Thread(it, "engine-tracks").apply { priority = Thread.MIN_PRIORITY } }
	}

	/** One stretch of a track. [width]: OsmAnd's name of a width, or a number of points of the screen. */
	fun line(segment: TrkSegment, colour: Int, width: String?, style: GpxLineStyleType, arrows: Boolean) {
		val points = segment.points.size
		if (points > 1) {
			asked.add(Line(segment, points, colour, widthOf(width), when (style) {
				GpxLineStyleType.DASHED -> "dashed"
				GpxLineStyleType.DOTTED -> "dotted"
				else -> "solid"
			}, arrows))
		}
	}

	/** Where a track starts and ends; it has no [end] while it is being recorded. */
	fun ends(start: WptPt, end: WptPt?) {
		asked.add(Ends(start, end))
	}

	/** The layer has said all that shows: the engine is told if that has changed. */
	fun drawn() {
		val now = asked
		if (now == told) {
			now.clear()
			return
		}
		told = now
		asked = ArrayList()
		val number = ++turn
		// The lists of points are OsmAnd's, and may grow while they are being written down
		val points = now.map { if (it is Line) ArrayList(it.segment.points) else null }
		writer.execute {
			val text = write(now, points)
			handler.post {
				// What was asked for since then is on its way
				if (number == turn) {
					EngineOverlays.setTracks(text, now.count { it is Line })
				}
			}
		}
	}

	private fun write(all: List<Any>, points: List<List<WptPt>?>): String {
		val out = StringBuilder()
		for ((index, one) in all.withIndex()) {
			if (one is Line) {
				begin(out).append("\"kind\":\"").append(one.kind)
					.append("\",\"colour\":\"").append(rgba(one.colour))
					.append("\",\"width\":").append(one.width)
				if (one.arrows) {
					// On the line, so in what stands out from its colour
					val light = ColorUtils.calculateLuminance(one.colour or OPAQUE) > LIGHT
					out.append(",\"arrow\":\"").append(if (light) "000000" else "ffffff").append('"')
				}
				out.append("},\"geometry\":{\"type\":\"LineString\",\"coordinates\":[")
				for ((place, point) in points[index].orEmpty().withIndex()) {
					if (place > 0) {
						out.append(',')
					}
					place(out, point)
				}
				out.append("]}}")
			} else if (one is Ends) {
				val end = one.end
				if (end != null && MapUtils.getDistance(one.start.lat, one.start.lon, end.lat, end.lon) < SAME_PLACE_METRES) {
					end(out, one.start, "both")
				} else {
					end?.let { end(out, it, "finish") }
					end(out, one.start, "start")
				}
			}
		}
		return out.toString()
	}

	private fun end(out: StringBuilder, point: WptPt, which: String) {
		begin(out).append("\"kind\":\"end\",\"image\":\"").append(EngineImages.TRACK).append(which)
			.append("\"},\"geometry\":{\"type\":\"Point\",\"coordinates\":")
		place(out, point)
		out.append("}}")
	}

	private fun begin(out: StringBuilder): StringBuilder {
		if (out.isNotEmpty()) {
			out.append(',')
		}
		return out.append("{\"type\":\"Feature\",\"properties\":{")
	}

	private fun place(out: StringBuilder, point: WptPt) {
		out.append('[').append(Math.round(point.lon * 1e6) / 1e6).append(',')
			.append(Math.round(point.lat * 1e6) / 1e6).append(']')
	}

	private fun rgba(colour: Int): String = String.format(Locale.US, "rgba(%d,%d,%d,%.2f)", Color.red(colour),
		Color.green(colour), Color.blue(colour), Color.alpha(colour) / 255f)

	/** From close up, in points of the screen: the style makes the line thinner further out. */
	private fun widthOf(width: String?): Float = when (width) {
		"thin" -> 3f
		"medium" -> 5f
		"bold" -> 8f
		else -> width?.toFloatOrNull()?.coerceIn(1f, MOST_DP) ?: 4f
	}

	private companion object {
		const val OPAQUE = -0x1000000
		const val LIGHT = 0.4
		const val MOST_DP = 48f
		/** A way round: one sign for both its ends. */
		const val SAME_PLACE_METRES = 25
	}
}
