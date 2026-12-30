package net.osmand.plus.mine.engine

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.animation.LinearInterpolator
import net.osmand.PlatformUtil
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.util.MapUtils
import org.maplibre.android.location.LocationIndicatorLayer
import org.maplibre.android.location.LocationPropertyFactory
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.TransitionOptions
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * Where the phone is, drawn by the new engine with its map. What OsmAnd paints over the map comes to the screen
 * a frame after the map while fingers move it; this stays on the map, and glides from fix to fix.
 *
 * OsmAnd's location layer goes on deciding what shows (PointLocationLayer.drawMarkers): the place, the icon of
 * the profile at rest or under way, the way it faces, how sure the fix is. Here that goes into two layers of
 * the engine's: one for the compass's beam and the circle of the fix, and one over it for the icon, which
 * turns with the way the phone travels.
 *
 * The glide is made here, a step for each frame of the screen and at an even pace: the engine's own way of
 * moving a layer from one value to the next starts fast and ends slow, which a location that gets a fix a
 * second would do once a second.
 */
internal class EnginePuck(context: Context) {

	private val densityDpi = context.resources.displayMetrics.densityDpi
	private val art = PuckArt(context.resources.displayMetrics.density)
	private val tint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

	private var style: Style? = null
	private var beamLayer: LocationIndicatorLayer? = null
	private var iconLayer: LocationIndicatorLayer? = null
	private var failed = false
	private var told = false
	private var toldUnderWay: Boolean? = null
	private var asked = false

	// What the layers show now. The place is where the location is going; it shows at shownLatitude,
	// shownLongitude on its way there
	private var visible = false
	private var latitude = Double.NaN
	private var longitude = Double.NaN
	private var placedAt = 0L
	private var shownLatitude = Double.NaN
	private var shownLongitude = Double.NaN
	private var glide: ValueAnimator? = null

	// The map carries the location at its centre; and how far from there the icon was when the map took it up,
	// and when that was (0: it is there)
	private var carried = false
	private var offLatitude = 0.0
	private var offLongitude = 0.0
	private var offSince = 0L
	private var accuracy = -1f
	private var colour = 0
	private var beamTurn = Turn(TURN_NOISE)
	private var iconTurn = Turn(0.0)
	private var icon: Any? = null
	private var iconScale = 0f
	private var iconUnderWay = false
	private var iconColour = 0
	private var beam: Any? = null
	private var beamColour = 0
	private var beamScale = 0f
	private var iconImage = ""
	private var beamImage = ""

	// The images this style has of the icon and the beam, by their names, and what the last of them were
	// drawn from: see imageOf
	private val images = HashSet<String>()
	private val drawn = ArrayList<Drawn>()

	private class Drawn(val from: Any, val scale: Float, val underWay: Boolean, val colour: Int, val image: String)

	/** The way one of the layers points. Less of a turn than [noise] is not shown. */
	private class Turn(private val noise: Double) {

		private var shown = Float.NaN

		// It has the map's own turn, and by how much it was off that when it took it up, and when
		private var isWithMap = false
		private var cameFrom = 0.0
		private var cameSince = 0L

		/** [withMap]: [to] is the map's own turn, new at each frame while the map turns. */
		fun show(layer: LocationIndicatorLayer, to: Float, withMap: Boolean) {
			if (withMap != isWithMap) {
				isWithMap = withMap
				// A turn by a fix or by the compass takes the layer a moment to come to, so it does not jump. The
				// map's own is new at each frame, and the layer is there with the map, not a moment behind it
				layer.bearingTransition = TransitionOptions(if (withMap) 0L else TURN_MILLIS, 0)
				// From where it points it comes round to the map's turn in that moment, by steps of its own
				cameFrom = if (withMap && !shown.isNaN()) MapUtils.degreesDiff(shown.toDouble(), to.toDouble()) else 0.0
				cameSince = SystemClock.uptimeMillis()
			}
			var turn = to
			if (cameFrom != 0.0) {
				val left = 1 - (SystemClock.uptimeMillis() - cameSince) / TURN_MILLIS.toDouble()
				if (left > 0.0) {
					turn += (cameFrom * left).toFloat()
				} else {
					cameFrom = 0.0
				}
			}
			if (turn != shown && (withMap || !(abs(MapUtils.degreesDiff(turn.toDouble(), shown.toDouble())) < noise))) {
				shown = turn
				layer.setProperties(LocationPropertyFactory.bearing(turn.toDouble()))
			}
		}
	}

	/** A style has loaded: the layers go into it, under the pins. They show at OsmAnd's next drawing. */
	fun addTo(style: Style) {
		forget()
		if (failed) {
			return
		}
		try {
			val beam = LocationIndicatorLayer(BEAM_LAYER)
			val icon = LocationIndicatorLayer(ICON_LAYER)
			for (layer in arrayOf(beam, icon)) {
				layer.setProperties(LocationPropertyFactory.visibility(Property.NONE))
				// See the glide in place()
				layer.locationTransition = TransitionOptions(0, 0)
				layer.bearingTransition = TransitionOptions(TURN_MILLIS, 0)
			}
			if (style.getLayer(UNDER) != null) {
				style.addLayerBelow(beam, UNDER)
				style.addLayerBelow(icon, UNDER)
			} else {
				style.addLayer(beam)
				style.addLayer(icon)
			}
			this.style = style
			beamLayer = beam
			iconLayer = icon
		} catch (e: Throwable) {
			// OsmAnd goes on painting the location over the map
			failed = true
			LOG.error("Map engine: does not draw the location", e)
		}
	}

	/** The style is gone, and the layers with it. */
	fun forget() {
		glide?.cancel()
		glide = null
		style = null
		beamLayer = null
		iconLayer = null
		visible = false
		latitude = Double.NaN
		longitude = Double.NaN
		shownLatitude = Double.NaN
		shownLongitude = Double.NaN
		carried = false
		offSince = 0L
		accuracy = -1f
		colour = 0
		beamTurn = Turn(TURN_NOISE)
		iconTurn = Turn(0.0)
		icon = null
		beam = null
		iconImage = ""
		beamImage = ""
		images.clear()
		drawn.clear()
	}

	/**
	 * What OsmAnd would paint now. [atCentre]: the map follows the location, which stays where it is on the
	 * screen while the map moves on. [heading] is where the phone points, by a compass that says of itself how
	 * good it is ([compass]), [bearing] the way it travels: with one, [moving] shows, turned that way, in place
	 * of [rest]. Without a [rest] it is the disc and the beam of ours ([PuckArt]), in the [colour] of the
	 * profile. [withMap]: that bearing is the map's own turn, new at every frame while the map turns to the way
	 * of travel, and the icon is to point up the screen all the while. [headingWithMap]: so is the heading, while
	 * the map turns with the phone. False if the engine cannot draw it.
	 */
	fun show(latitude: Double, longitude: Double, atCentre: Boolean, pixelsPerMetre: Double, animate: Boolean,
		accuracy: Float, heading: Float?, headingWithMap: Boolean, compass: Int, bearing: Float?, withMap: Boolean,
		rest: Drawable?, moving: Drawable?, beam: Bitmap?, colour: Int, scale: Float): Boolean {
		val style = style ?: return false
		val beamLayer = beamLayer ?: return false
		val iconLayer = iconLayer ?: return false
		asked = true
		try {
			val underWay = bearing != null
			val wanted: Any? = if (underWay) moving else rest ?: OUR_DISC
			if (wanted !== icon || scale != iconScale || underWay != iconUnderWay || wanted === OUR_DISC && colour != iconColour) {
				icon = wanted
				iconScale = scale
				iconUnderWay = underWay
				iconColour = colour
				iconImage = when (wanted) {
					OUR_DISC -> imageOf(style, OUR_DISC, scale, false, colour) { art.disc(colour, scale) }
					// OsmAnd turns the icon of a phone under way by its bearing less a quarter turn
					is Drawable -> imageOf(style, wanted, scale, underWay, 0) { draw(wanted, scale, if (underWay) -90f else 0f) }
					else -> ""
				}
				iconLayer.setProperties(LocationPropertyFactory.topImage(iconImage))
			}
			if (underWay != toldUnderWay) {
				toldUnderWay = underWay
				LOG.info("Map engine: the location is ${if (underWay) "an arrow" else "a disc"}")
			}
			val beamWanted: Any? = if (heading == null) null else if (rest == null) PuckArt.Beam.of(compass) else beam
			if (beamWanted !== this.beam || beamWanted != null && (colour != beamColour || scale != beamScale)) {
				this.beam = beamWanted
				beamColour = colour
				beamScale = scale
				beamImage = when (beamWanted) {
					is PuckArt.Beam -> imageOf(style, beamWanted, scale, false, colour) { art.beam(beamWanted, colour, scale) }
					is Bitmap -> imageOf(style, beamWanted, 1f, false, colour) { drawBeam(beamWanted, colour) }
					else -> ""
				}
				beamLayer.setProperties(LocationPropertyFactory.bearingImage(beamImage))
			}
			if (colour != this.colour) {
				this.colour = colour
				beamLayer.setProperties(
					LocationPropertyFactory.accuracyRadiusColor(ColorUtilities.getColorWithAlpha(colour, ACCURACY_ALPHA)),
					LocationPropertyFactory.accuracyRadiusBorderColor(ColorUtilities.getColorWithAlpha(colour, ACCURACY_EDGE_ALPHA)))
			}
			if (accuracy != this.accuracy) {
				this.accuracy = accuracy
				beamLayer.setProperties(LocationPropertyFactory.accuracyRadius(accuracy))
			}
			if (heading != null) {
				beamTurn.show(beamLayer, heading, headingWithMap)
			}
			iconTurn.show(iconLayer, bearing ?: 0f, withMap)
			if (latitude != this.latitude || longitude != this.longitude || atCentre != carried || offSince != 0L) {
				place(beamLayer, iconLayer, latitude, longitude, atCentre, pixelsPerMetre, animate)
			}
			if (!visible) {
				visible = true
				beamLayer.setProperties(LocationPropertyFactory.visibility(Property.VISIBLE))
				iconLayer.setProperties(LocationPropertyFactory.visibility(Property.VISIBLE))
				if (!told) {
					told = true
					LOG.info("Map engine: draws the location")
				}
			}
			return true
		} catch (e: RuntimeException) {
			failed = true
			LOG.error("Map engine: does not draw the location", e)
			hide()
			forget()
			return false
		}
	}

	/**
	 * The location has moved. It glides there in the time since it last moved, as fixes come one a second, but
	 * not while the map carries it along, not over less than a pixel (a phone at rest would keep the map drawing
	 * without end), and not after a long silence. Each step of the glide makes the engine draw the whole map
	 * again, so it takes only steps that show: a walk seen from far off moves the location a few pixels a
	 * second, and is a few frames a second and not all the screen can show.
	 *
	 * When the map takes the location up at its centre, the icon may be elsewhere: the map has come back to the
	 * location during a trip, to where the phone was when it set off, and the icon is at the newest fix a fix or
	 * two ahead. It does not jump back to the centre. What it is off by wears away over [CARRY_MILLIS], while
	 * the map makes up the way.
	 */
	private fun place(beamLayer: LocationIndicatorLayer, iconLayer: LocationIndicatorLayer, latitude: Double,
		longitude: Double, atCentre: Boolean, pixelsPerMetre: Double, animate: Boolean) {
		val now = SystemClock.uptimeMillis()
		val since = now - placedAt
		val fromLatitude = shownLatitude
		val fromLongitude = shownLongitude
		val atOnce = !animate || atCentre || !visible || fromLatitude.isNaN() || since > LONGEST_WAIT
				|| MapUtils.getDistance(fromLatitude, fromLongitude, latitude, longitude) * pixelsPerMetre < 1
		if (atCentre && !carried && animate && visible && !fromLatitude.isNaN() && since <= LONGEST_WAIT
			&& MapUtils.getDistance(fromLatitude, fromLongitude, latitude, longitude) * pixelsPerMetre >= CARRY_PX) {
			offLatitude = fromLatitude - latitude
			offLongitude = MapUtils.degreesDiff(fromLongitude, longitude)
			offSince = now
		} else if (!atCentre) {
			offSince = 0L
		}
		carried = atCentre
		this.latitude = latitude
		this.longitude = longitude
		placedAt = now
		glide?.cancel()
		glide = null
		if (atOnce) {
			val left = if (offSince != 0L) 1 - (now - offSince) / CARRY_MILLIS.toDouble() else 0.0
			if (left > 0.0) {
				put(beamLayer, iconLayer, latitude + offLatitude * left, longitude + offLongitude * left)
			} else {
				offSince = 0L
				put(beamLayer, iconLayer, latitude, longitude)
			}
			return
		}
		val animator = ValueAnimator.ofFloat(0f, 1f)
		animator.duration = since.coerceIn(SHORTEST_GLIDE, LONGEST_GLIDE)
		animator.interpolator = EVEN
		animator.addUpdateListener {
			val done = it.animatedFraction
			if (glide === it && this.beamLayer === beamLayer) {
				val toLatitude = fromLatitude + (latitude - fromLatitude) * done
				val toLongitude = fromLongitude + (longitude - fromLongitude) * done
				if (done >= 1f || MapUtils.getDistance(shownLatitude, shownLongitude, toLatitude, toLongitude) *
						pixelsPerMetre >= STEP_PX) {
					try {
						put(beamLayer, iconLayer, toLatitude, toLongitude)
					} catch (e: RuntimeException) {
						it.cancel()
					}
				}
			}
		}
		glide = animator
		animator.start()
	}

	private fun put(beamLayer: LocationIndicatorLayer, iconLayer: LocationIndicatorLayer, latitude: Double,
		longitude: Double) {
		shownLatitude = latitude
		shownLongitude = longitude
		val place = arrayOf(latitude, longitude, 0.0)
		beamLayer.setProperties(LocationPropertyFactory.location(place))
		iconLayer.setProperties(LocationPropertyFactory.location(place))
	}

	/** OsmAnd's layers have all drawn: a location that none of them asked for is gone. */
	fun drawn() {
		if (!asked) {
			hide()
		}
		asked = false
	}

	private fun hide() {
		if (visible) {
			visible = false
			glide?.cancel()
			glide = null
			try {
				beamLayer?.setProperties(LocationPropertyFactory.visibility(Property.NONE))
				iconLayer?.setProperties(LocationPropertyFactory.visibility(Property.NONE))
			} catch (e: RuntimeException) {
				LOG.warn("Map engine: could not hide the location", e)
			}
		}
	}

	/**
	 * The name of the image of [from] in the style, which gets it from [draw] unless it has it.
	 *
	 * No image is taken out of the style while it lives. To the engine an image that goes, whoever used it,
	 * means that every tile of the map is laid out anew: that happened each time the beam went (the location
	 * left the screen, or the phone set off) and each time the icon changed (it set off, it stopped), in the
	 * middle of a drag. The icon and the beam change by the layers taking another name; an image is named by
	 * what it shows, so a picture that OsmAnd makes anew is the image that is there, and there are as many
	 * images as there are looks: a handful.
	 */
	private fun imageOf(style: Style, from: Any, scale: Float, underWay: Boolean, colour: Int,
		draw: () -> Bitmap): String {
		for (known in drawn) {
			if (known.from === from && known.scale == scale && known.underWay == underWay && known.colour == colour) {
				return known.image
			}
		}
		val bitmap = draw()
		val pixels = IntArray(bitmap.width * bitmap.height)
		bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
		val image = IMAGES + bitmap.width + "/" + Integer.toHexString(pixels.contentHashCode())
		if (images.add(image)) {
			// The engine takes the size of an image on the screen from its density
			bitmap.density = densityDpi
			style.addImage(image, bitmap)
		}
		if (drawn.size >= REMEMBERED) {
			drawn.removeAt(0)
		}
		drawn.add(Drawn(from, scale, underWay, colour, image))
		return image
	}

	/** A drawable as OsmAnd draws it over the map, turned, in a square: the engine draws its images as squares. */
	private fun draw(drawable: Drawable, scale: Float, turn: Float): Bitmap {
		val size = ceil(max(drawable.intrinsicWidth, drawable.intrinsicHeight) * scale).toInt().coerceIn(1, MOST_PX)
		val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		canvas.rotate(turn, size / 2f, size / 2f)
		if (drawable is LayerDrawable) {
			AndroidUtils.drawScaledLayerDrawable(canvas, drawable, size / 2, size / 2, scale)
		} else {
			drawable.setBounds(0, 0, size, size)
			drawable.draw(canvas)
		}
		return bitmap
	}

	/** The compass's beam in the profile's colour. OsmAnd turns it by the heading less half a turn. */
	private fun drawBeam(beam: Bitmap, colour: Int): Bitmap {
		val size = max(beam.width, beam.height).coerceIn(1, MOST_PX)
		val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		canvas.rotate(180f, size / 2f, size / 2f)
		tint.colorFilter = PorterDuffColorFilter(colour, PorterDuff.Mode.SRC_IN)
		canvas.drawBitmap(beam, (size - beam.width) / 2f, (size - beam.height) / 2f, tint)
		return bitmap
	}

	private companion object {
		val LOG = PlatformUtil.getLog(EnginePuck::class.java)

		const val BEAM_LAYER = "mapsand-location-beam"
		const val ICON_LAYER = "mapsand-location"
		const val IMAGES = "mapsand-location/"

		/** The lowest layer of the pins, in mine-style/make_style.py: the location lies under them. */
		const val UNDER = "mapsand-pin-dot"

		/** Stands for the disc of ours among the icons that are known. */
		val OUR_DISC = Any()

		/** As OsmAnd fills the circle of the fix. */
		const val ACCURACY_ALPHA = 0.16f
		const val ACCURACY_EDGE_ALPHA = 0.4f

		/** A turn of the icon or the beam takes this long, so the compass does not jump. */
		const val TURN_MILLIS = 150L

		/**
		 * Less of a turn of the compass is not shown: every turn makes the engine draw the map anew, for as
		 * long as the turn takes and until its names have been placed again after it.
		 */
		const val TURN_NOISE = 2.0

		/** A step of the glide is taken once the location is this far on, in pixels. */
		const val STEP_PX = 1.0

		/** An icon this far from the centre of a map that takes it up there, in pixels, comes to it in this time. */
		const val CARRY_PX = 2.0
		const val CARRY_MILLIS = 300L

		/** Of so many icons and beams it is known which image they are, without drawing them to see. */
		const val REMEMBERED = 8

		val EVEN = LinearInterpolator()
		const val SHORTEST_GLIDE = 100L
		const val LONGEST_GLIDE = 1500L
		const val LONGEST_WAIT = 4000L
		const val MOST_PX = 1024
	}
}
