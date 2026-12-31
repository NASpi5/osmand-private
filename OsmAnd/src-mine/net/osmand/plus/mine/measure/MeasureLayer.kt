package net.osmand.plus.mine.measure

import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import net.osmand.data.RotatedTileBox
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings

/** While somebody measures, a tap brings its spot to the middle of the map, under the ring. Nothing else on the map opens then. Draws nothing. */
internal class MeasureLayer(context: Context, private val page: () -> MeasurePage?) : OsmandMapLayer(context) {

	override fun onSingleTap(point: PointF, tileBox: RotatedTileBox): Boolean {
		val page = page()?.takeIf { it.isOpen } ?: return false
		page.lookAt(tileBox.getLatLonFromPixel(point.x, point.y))
		return true
	}

	override fun onLongPressEvent(point: PointF, tileBox: RotatedTileBox): Boolean = page()?.isOpen == true

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = true
}
