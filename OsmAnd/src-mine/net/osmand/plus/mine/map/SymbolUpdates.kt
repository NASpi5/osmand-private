package net.osmand.plus.mine.map

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import net.osmand.PlatformUtil
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.IMapRenderer
import net.osmand.data.RotatedTileBox
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import java.lang.reflect.Field

/**
 * Labels, icons and pins show as their tiles arrive, as on Google Maps. The engine places the map's symbols
 * again only once the symbols of every visible tile have loaded (AtlasMapRendererSymbolsStage::prepare), so
 * after a move nothing new showed until the slowest tile was done. While symbols load and no gesture or
 * animation holds them, this layer asks for them to be placed again twice a second. It draws nothing.
 */
class SymbolUpdates(context: Context) : OsmandMapLayer(context) {

	private val main = Handler(Looper.getMainLooper())

	// Only the rendering thread touches these
	private var lastUpdate = 0L
	private var inRow = 0
	private var loading = false
	private var logged = false

	@Volatile
	private var pending = false

	@Volatile
	private var failed = false

	// So that OsmAnd keeps this layer among the renderer's listeners, which hear of every frame
	override fun areMapRendererViewEventsAllowed(): Boolean = true

	override fun onUpdateFrame(mapRenderer: MapRendererView) {
		super.onUpdateFrame(mapRenderer)
		val field = RENDERER
		if (field == null || failed) {
			return
		}
		try {
			val active = mapRenderer.isSymbolsLoadingActive
			if (active != loading) {
				loading = active
				// The screenshot run waits for the map's names by these
				LOG.info(if (active) "Map symbols load" else "Map symbols loaded")
			}
			if (!active || mapRenderer.isSymbolsUpdateSuspended) {
				inRow = 0
				return
			}
			// Each placement asks for a frame, so loading that never ends would keep the map drawing
			if (inRow >= MAX_IN_ROW) {
				return
			}
			val now = SystemClock.uptimeMillis()
			// Where a frame takes long, the symbols would wait for the processor behind frames that show
			// nothing new
			val frameRate = mapRenderer.frameRate
			val frameMillis = if (frameRate > 0) (1000 / frameRate).toLong() else 0L
			val wait = lastUpdate + maxOf(INTERVAL_MS, FRAMES_APART * frameMillis) - now
			if (wait > 0) {
				// Symbols that arrive now are placed at the next frame after the wait, even if nothing else
				// asks for one
				if (!pending) {
					pending = true
					main.postDelayed({
						pending = false
						mapRenderer.requestRender()
					}, wait)
				}
				return
			}
			val renderer = field.get(mapRenderer) as? IMapRenderer ?: return
			// Read by this frame, which the engine is about to prepare
			renderer.setUpdateSymbols(true)
			lastUpdate = now
			inRow++
			if (!logged) {
				logged = true
				LOG.info("Map symbols are placed as they load")
			}
		} catch (e: Exception) {
			failed = true
			LOG.error("Map symbols wait for every visible tile", e)
		}
	}

	override fun onDraw(canvas: Canvas, tileBox: RotatedTileBox, settings: DrawSettings) = Unit

	override fun drawInScreenPixels(): Boolean = false

	private companion object {
		val LOG = PlatformUtil.getLog(SymbolUpdates::class.java)

		/** Between placements while symbols load: the engine's own pace once they have loaded. */
		const val INTERVAL_MS = 500L

		/** At least this many times the time that a frame takes. */
		const val FRAMES_APART = 4

		/** 20 s of placements with the map at rest. */
		const val MAX_IN_ROW = 40

		/** MapRendererView._mapRenderer; null if the engine has changed. */
		val RENDERER: Field? = try {
			MapRendererView::class.java.getDeclaredField("_mapRenderer").takeIf {
				IMapRenderer::class.java.isAssignableFrom(it.type)
			}?.also { it.isAccessible = true }
		} catch (e: Exception) {
			LOG.error("Map symbols wait for every visible tile", e)
			null
		}
	}
}
