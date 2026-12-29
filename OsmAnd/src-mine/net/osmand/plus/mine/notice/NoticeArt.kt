package net.osmand.plus.mine.notice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import net.osmand.plus.views.TurnPathHelper
import net.osmand.router.TurnType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The pictures of a notification: the phone draws it, so that they have to be ready. */
internal class NoticeArt(private val context: Context) {

	private val density = context.resources.displayMetrics.density

	/** The arrow of a turn as large as it can be, white on nothing. */
	fun sign(turn: TurnType): Bitmap = square(SIGN_DP) { canvas, size -> draw(canvas, turn, RectF(size / 12, size / 12, size - size / 12, size - size / 12)) }

	fun sign(@DrawableRes icon: Int): Bitmap = square(SIGN_DP) { canvas, size -> draw(canvas, icon, 0f, size, WHITE) }

	/** The same on a disc in the colour of the card that has it on the screen. */
	fun picture(turn: TurnType, @ColorInt color: Int): Bitmap = square(PICTURE_DP) { canvas, size ->
		disc(canvas, size, color)
		draw(canvas, turn, RectF(size / 4, size / 4, size * 3 / 4, size * 3 / 4))
	}

	fun picture(@DrawableRes icon: Int, @ColorInt color: Int): Bitmap = square(PICTURE_DP) { canvas, size ->
		disc(canvas, size, color)
		draw(canvas, icon, size / 4, size * 3 / 4, WHITE)
	}

	/** What moves along the bar: the sign of the phone itself, as on the map. */
	fun mover(@ColorInt color: Int): Bitmap = square(MOVER_DP) { canvas, size ->
		disc(canvas, size, WHITE)
		val arrow = Path().apply {
			moveTo(size * 0.80f, size * 0.50f)
			lineTo(size * 0.30f, size * 0.76f)
			lineTo(size * 0.41f, size * 0.50f)
			lineTo(size * 0.30f, size * 0.24f)
			close()
		}
		canvas.drawPath(arrow, paint(color))
	}

	/** On a disc of that colour, for a bus or a train. */
	fun mover(@DrawableRes icon: Int, @ColorInt color: Int): Bitmap = square(MOVER_DP) { canvas, size ->
		disc(canvas, size, WHITE)
		draw(canvas, icon, size * 0.14f, size * 0.86f, color)
	}

	private fun disc(canvas: Canvas, size: Float, @ColorInt color: Int) = canvas.drawCircle(size / 2, size / 2, size / 2, paint(color))

	private fun draw(canvas: Canvas, turn: TurnType, room: RectF) {
		val path = Path()
		TurnPathHelper.calcTurnPath(path, Path(), turn, null, PointF(), false, false, true, false)
		val bounds = RectF()
		path.computeBounds(bounds, true)
		if (bounds.isEmpty) {
			return
		}
		val scale = min(room.width(), room.height()) / max(bounds.width(), bounds.height())
		path.transform(Matrix().apply {
			setTranslate(-bounds.centerX(), -bounds.centerY())
			postScale(scale, scale)
			postTranslate(room.centerX(), room.centerY())
		})
		canvas.drawPath(path, paint(WHITE))
	}

	private fun draw(canvas: Canvas, @DrawableRes icon: Int, from: Float, to: Float, @ColorInt color: Int) {
		val drawable = ContextCompat.getDrawable(context, icon)?.mutate() ?: return
		drawable.setTint(color)
		drawable.setBounds(from.roundToInt(), from.roundToInt(), to.roundToInt(), to.roundToInt())
		drawable.draw(canvas)
	}

	private fun paint(@ColorInt color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }

	private inline fun square(dp: Int, draw: (Canvas, Float) -> Unit): Bitmap {
		val size = (dp * density).roundToInt()
		return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), size.toFloat()) }
	}

	private companion object {
		const val SIGN_DP = 24
		const val PICTURE_DP = 48
		const val MOVER_DP = 20
		const val WHITE = 0xFFFFFFFF.toInt()
	}
}
