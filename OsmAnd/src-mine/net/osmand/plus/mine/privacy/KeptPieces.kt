package net.osmand.plus.mine.privacy

import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.engine.EngineAreas
import net.osmand.plus.mine.place.Wikipedia
import net.osmand.plus.mine.search.TilePlaces
import net.osmand.plus.utils.PicassoUtils
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * What stays on the phone of all that was looked at, so that it is there at once the next time: pieces of the map, photos, articles. Whoever reads it knows where somebody has looked.
 */
class KeptPieces(private val app: OsmandApplication, private val wikipedia: Wikipedia, private val tiles: TilePlaces) {

	/** All of it goes, but for the areas that were saved by name. [onDone], on the main thread: whether it has. */
	fun forget(onDone: (Boolean) -> Unit) {
		thread(name = "Kept pieces") {
			val isGone = try {
				wikipedia.forget()
				tiles.forget()
				// Those of OsmAnd's own rows and layers
				PicassoUtils.getPicasso(app).clearAllPicassoCache()
				File(app.cacheDir, OSMAND_PICTURES).deleteRecursively()
				true
			} catch (e: IOException) {
				LOG.warn("Privacy: some of what was kept could not be deleted", e)
				false
			}
			app.runInUIThread { EngineAreas.forgetRest(app) { onDone(it && isGone) } }
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(KeptPieces::class.java)

		/** NetworkImageLoader's name for it. */
		const val OSMAND_PICTURES = "net_images_cache"
	}
}
