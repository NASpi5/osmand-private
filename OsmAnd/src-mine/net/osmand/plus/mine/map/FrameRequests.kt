package net.osmand.plus.mine.map

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import net.osmand.PlatformUtil
import net.osmand.core.android.MapRendererView
import net.osmand.data.RotatedTileBox
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import java.lang.reflect.Field

/**
 * The map engine asks for every frame through the main thread's queue (OsmAnd-core 7a25cf1985), so a frame
 * waits whenever the main thread is busy with a touch, a layout or a sheet. This layer draws nothing: on the
 * first frame of each rendering view it gives those requests a thread of their own. GLSurfaceView's
 * requestRender may be called from any thread.
 */
class FrameRequests(context: Context) : OsmandMapLayer(context) {

	private val handler by lazy {
		val thread = HandlerThread("Mapsand frame requests", Process.THREAD_PRIORITY_DISPLAY)
		thread.start()
		Handler(thread.looper)
	}

	// The engine makes a new rendering view whenever the map starts again
	@Volatile
	private var moved: Any? = null

	@Volatile
	private var failed = false

	// So that OsmAnd keeps this layer among the renderer's listeners, which hear of every frame
	override fun areMapRendererViewEventsAllowed(): Boolean = true

	override fun onUpdateFrame(mapRenderer: MapRendererView) {
		super.onUpdateFrame(mapRenderer)
		val fields = FIELDS
		if (fields == null || failed) {
			return
		}
		try {
			val view = fields.first.get(mapRenderer) ?: return
			if (view !== moved) {
				fields.second.set(view, handler)
				moved = view
				LOG.info("Map frames are requested on their own thread")
			}
		} catch (e: Exception) {
			failed = true
			LOG.error("Map frames stay on the main thread", e)
		}
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = false

	private companion object {
		val LOG = PlatformUtil.getLog(FrameRequests::class.java)

		/** MapRendererView._renderingView and RenderingView.renderHandler; null if the engine has changed. */
		val FIELDS: Pair<Field, Field>? = try {
			val view = MapRendererView::class.java.getDeclaredField("_renderingView")
			val handler = MapRendererView.RenderingView::class.java.getDeclaredField("renderHandler")
			view.isAccessible = true
			handler.isAccessible = true
			if (handler.type == Handler::class.java) view to handler else null
		} catch (e: Exception) {
			LOG.error("Map frames stay on the main thread", e)
			null
		}
	}
}
