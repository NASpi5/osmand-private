package net.osmand.plus.mine.directions

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils

/**
 * The trip that is planned as an icon on the home screen, as in Google Maps, for a way that one goes often. A tap on it plans that trip again with its stops and by the same means, from where the
 * phone is by then, unless it was planned from somewhere else. By car from where the phone is, it begins with that tap.
 */
class TripIcon(private val app: OsmandApplication) {

	/** Not every home screen takes one from an app. */
	val isPossible: Boolean get() = ShortcutManagerCompat.isRequestPinShortcutSupported(app)

	/** The home screen has a window of its own that asks whether, and where. */
	fun offer() {
		val way = plannedWay(app) ?: return
		val mode = app.routingHelper.appMode
		val goes = way.from == null && mode.isDerivedRoutingFrom(ApplicationMode.CAR)
		val link = way.own(mode.stringKey, goes)
		val icon = ShortcutInfoCompat.Builder(app, ID + Integer.toHexString(link.hashCode()))
			.setShortLabel(way.to.label.substringBefore(',').trim().ifEmpty { way.to.name })
			.setIcon(signOf(mode))
			.setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClass(app, MapActivity::class.java))
			.build()
		val isTaken = ShortcutManagerCompat.requestPinShortcut(app, icon, null)
		LOG.info("Directions: the trip is offered to the home screen, by ${mode.stringKey}" + (if (goes) ", to begin at once" else "") + if (isTaken) "" else ", which does not take it")
	}

	/** The sign of the means, white on the colour of the app. The home screen cuts its own shape out of it. */
	private fun signOf(mode: ApplicationMode): IconCompat {
		val whole = AndroidUtils.dpToPx(app, WHOLE_DP)
		val from = AndroidUtils.dpToPx(app, (WHOLE_DP - SIGN_DP) / 2)
		val bitmap = Bitmap.createBitmap(whole, whole, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		canvas.drawColor(ContextCompat.getColor(app, R.color.mine_accent_light))
		AppCompatResources.getDrawable(app, mode.iconRes)?.mutate()?.apply {
			setTint(Color.WHITE)
			setBounds(from, from, whole - from, whole - from)
			draw(canvas)
		}
		return IconCompat.createWithAdaptiveBitmap(bitmap)
	}

	private companion object {
		val LOG = PlatformUtil.getLog(TripIcon::class.java)
		const val ID = "mine_trip_"
		const val WHOLE_DP = 108f
		const val SIGN_DP = 40f
	}
}
