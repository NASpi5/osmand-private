package net.osmand.plus.mine.place

import android.graphics.Path
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The outline of a pin, in dp: a round head of [radius] whose middle is [height] over the foot, which is on the place. Its sides leave the
 * head without a corner, [leaves] degrees to the left and to the right of straight down, and come [foot] degrees off the upright into a
 * foot that is as round as [tip].
 */
internal class PinShape(val radius: Float, val height: Float, leaves: Double, foot: Double, tip: Float) {

	/** The foot is at zero, and the head over it. */
	val outline = Path()

	init {
		val from = Math.toRadians(leaves)
		val to = Math.toRadians(foot)
		val headX = radius * sin(from)
		val headY = -height + radius * cos(from)
		val footX = tip * cos(to)
		val footY = -tip + tip * sin(to)
		val length = hypot(headX - footX, headY - footY)
		// Where the side would go on as it leaves the head, and where it would come from into the foot
		val firstX = (headX - HEAD_PULL * length * cos(from)).toFloat()
		val firstY = (headY + HEAD_PULL * length * sin(from)).toFloat()
		val lastX = (footX + FOOT_PULL * length * sin(to)).toFloat()
		val lastY = (footY - FOOT_PULL * length * cos(to)).toFloat()
		outline.arcTo(-radius, -height - radius, radius, -height + radius, (90 + leaves).toFloat(), (360 - 2 * leaves).toFloat(), true)
		outline.cubicTo(firstX, firstY, lastX, lastY, footX.toFloat(), footY.toFloat())
		outline.arcTo(-tip, -2 * tip, tip, 0f, foot.toFloat(), (180 - 2 * foot).toFloat(), false)
		outline.cubicTo(-lastX, lastY, -firstX, firstY, -headX.toFloat(), headY.toFloat())
		outline.close()
	}

	companion object {
		private const val HEAD_PULL = 0.5
		private const val FOOT_PULL = 0.26

		/** The sign of a place on the map: hardly more than its head. */
		val SIGN = PinShape(11.5f, 15.2f, 56.0, 36.0, 1.05f)

		/** What a search found. */
		val FOUND = PinShape(12.2f, 22f, 56.0, 18.0, 1.4f)

		/** The one place that is open, or where a route ends. */
		val CHOSEN = PinShape(15f, 28f, 56.0, 18.0, 1.7f)
	}
}
