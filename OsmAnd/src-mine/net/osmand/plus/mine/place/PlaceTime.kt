package net.osmand.plus.mine.place

import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mine.directions.tripTime
import net.osmand.plus.mine.traffic.TrafficTimes
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.FlowLayout
import java.lang.ref.WeakReference

/**
 * How long it takes to the place whose sheet is open, as Google Maps says it: by the mode that directions begin with. It
 * stands after the distance. The phone's native router works it out a moment after the sheet has opened, and gives it up
 * when the sheet goes or a trip needs a route itself. By car it is as long as the [traffic] has it, once that is known.
 * Only for the UI thread.
 */
class PlaceTime(private val activity: MapActivity, private val traffic: TrafficTimes) {

	/** What was worked out. [seconds]: null where no way was found. */
	private class Way(val from: Location, val to: LatLon, val mode: ApplicationMode, var seconds: Int?, route: RouteCalculationResult?) {
		/** A long one is large: it is kept elsewhere for as long as it is of use. */
		private val route = WeakReference(route)

		/** Since when its time is one with the traffic. */
		var trafficAt = 0L

		val isOld: Boolean get() = trafficAt > 0 && SystemClock.elapsedRealtime() - trafficAt > TRAFFIC_MILLIS

		fun isBy(route: RouteCalculationResult) = this.route.get() === route
	}

	/** The line of the sheet that is open. */
	private class Line(val all: View, val icon: ImageView, val text: TextView, val menu: MapContextMenu)

	private val app = activity.getApp()
	private val routing = app.routingHelper
	private val handler = Handler(Looper.getMainLooper())
	private val ways = ArrayList<Way>()
	private var line: Line? = null

	/** Where the way that is asked for next, or is worked out now, leads to. */
	private var asked: LatLon? = null
	private var underWay = false

	/** Counts what was asked for: an answer that was given up says nothing about the next. */
	private var round = 0
	private val later = Runnable { ask() }

	/** A sheet that opened before the phone knew where it is gets its time, and its "Start", once it does: a link opens one so. */
	private val firstFix = object : OsmAndLocationListener {
		override fun updateLocation(location: Location?) {
			if (location != null) {
				app.locationProvider.removeLocationListener(this)
				app.runInUIThread { line?.menu?.updateMenuUI() }
			}
		}
	}

	/** Called each time the [sheet] is filled in. */
	fun show(sheet: View, menu: MapContextMenu, night: Boolean) {
		val row = sheet.findViewById<ViewGroup>(R.id.additional_info_row) ?: return
		val line = line?.takeIf { it.all.parent === row && it.menu === menu } ?: newLine(row, menu) ?: return
		this.line = line
		val grey = ColorUtilities.getSecondaryTextColor(app, night)
		line.text.setTextColor(grey)
		line.icon.imageTintList = ColorStateList.valueOf(grey)
		update()
	}

	/** What it says is told anew: also when the app comes back to the screen, after who knows how long. */
	fun update() {
		val line = line ?: return
		val from = app.locationProvider.lastKnownLocation
		if (from == null) {
			app.locationProvider.addLocationListener(firstFix)
		}
		val to = line.menu.latLon
		val mode = activity.mapActions.routeMode
		if (from == null || to == null || !line.menu.displayDistanceDirection() || !isUseful(from, to, mode)
			|| routing.isFollowingMode || routing.isRoutePlanningMode) {
			line.all.visibility = View.GONE
			stop()
			return
		}
		val way = ways.lastOrNull { it.mode == mode && it.to == to && it.from.distanceTo(from) < MOVED_METRES && !it.isOld }
		if (way == null) {
			line.all.visibility = View.GONE
			if (asked != to) {
				stop()
				asked = to
				handler.postDelayed(later, WAIT_MILLIS)
			}
			return
		}
		val seconds = way.seconds
		if (seconds == null) {
			line.all.visibility = View.GONE
			return
		}
		val time = tripTime(app, seconds)
		line.icon.setImageResource(mode.iconRes)
		line.text.text = time
		line.all.contentDescription = "$time, ${mode.toHumanString()}"
		if (line.all.visibility != View.VISIBLE) {
			line.all.visibility = View.VISIBLE
			// It can take a line of its own, and the sheet is as high as its text
			line.menu.updateLayout()
		}
	}

	private fun ask() {
		val to = asked ?: return
		val from = app.locationProvider.lastKnownLocation
		val mode = activity.mapActions.routeMode
		if (from == null) {
			// It has just become too old to count
			asked = null
			app.locationProvider.addLocationListener(firstFix)
			return
		}
		if (underWay || routing.isRouteBeingCalculated) {
			handler.postDelayed(later, WAIT_MILLIS)
			return
		}
		val params = RouteCalculationParams()
		params.ctx = app
		params.mode = mode
		params.start = from
		params.end = to
		RoutingHelper.applyApplicationSettings(params, app.settings, mode)
		underWay = true
		val asking = ++round
		val began = SystemClock.elapsedRealtime()
		routing.calculateAside(params) { route: RouteCalculationResult? ->
			val took = SystemClock.elapsedRealtime() - began
			val givenUp = params.calculationProgress.isCancelled
			app.runInUIThread {
				if (asking == round) {
					underWay = false
					asked = null
					if (!givenUp) {
						val seconds = if (route != null && route.isCalculated) route.getLeftTime(null) else null
						LOG.info("The way to the place by ${mode.stringKey}: $seconds s, found in $took ms")
						if (ways.size == MOST_WAYS) {
							ways.removeAt(0)
						}
						ways.add(Way(from, to, mode, seconds, route))
						if (route != null && seconds != null && !traffic.ask(route)) {
							// It may have been asked a moment ago
							noteTraffic(route)
						}
						update()
					}
				}
			}
			true
		}
	}

	/** One of the ways takes another time than before. */
	fun trafficChanged(route: RouteCalculationResult) {
		if (noteTraffic(route)) {
			update()
		}
	}

	private fun noteTraffic(route: RouteCalculationResult): Boolean {
		val way = ways.lastOrNull { it.isBy(route) } ?: return false
		way.seconds = route.getLeftTime(null)
		way.trafficAt = traffic.of(route)?.at ?: 0L
		return true
	}

	/** The sheet is gone, or its place has no use for this. */
	fun stop() {
		handler.removeCallbacks(later)
		asked = null
		if (underWay) {
			underWay = false
			round++
			routing.stopAsides()
		}
	}

	private fun newLine(row: ViewGroup, menu: MapContextMenu): Line? {
		val distance = row.findViewById<View>(R.id.compass_layout) ?: return null
		val context = row.context
		val dp = { size: Float -> AndroidUtils.dpToPx(context, size) }
		val icon = ImageView(context)
		val text = TextView(context).apply { textSize = TEXT_SP }
		val all = LinearLayout(context).apply {
			orientation = LinearLayout.HORIZONTAL
			gravity = Gravity.CENTER_VERTICAL
			visibility = View.GONE
			addView(TextView(context).apply {
				setText("•")
				setTextColor(context.getColor(R.color.icon_color_default_light))
			})
			addView(icon, LinearLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP)).apply { marginStart = dp(8f) })
			addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
				.apply { marginStart = dp(4f) })
		}
		row.addView(all, row.indexOfChild(distance) + 1, FlowLayout.LayoutParams(dp(8f), dp(6f)))
		all.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
			override fun onViewAttachedToWindow(view: View) = Unit

			override fun onViewDetachedFromWindow(view: View) {
				if (line?.all === view) {
					line = null
					app.locationProvider.removeLocationListener(firstFix)
					stop()
				}
			}
		})
		return Line(all, icon, text, menu)
	}

	/** Not for a place across the street, nor for one that nobody goes to that way. */
	private fun isUseful(from: Location, to: LatLon, mode: ApplicationMode): Boolean {
		if (mode.routeService != RouteService.OSMAND) {
			return false
		}
		val metres = from.distanceTo(Location("", to.latitude, to.longitude))
		return metres > LEAST_METRES && metres < when {
			mode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT) -> 0f
			mode.isDerivedRoutingFrom(ApplicationMode.PEDESTRIAN) -> MOST_METRES_ON_FOOT
			mode.isDerivedRoutingFrom(ApplicationMode.BICYCLE) -> MOST_METRES_BY_BICYCLE
			else -> MOST_METRES
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PlaceTime::class.java)
		/** A sheet that is closed at once asks for nothing. */
		const val WAIT_MILLIS = 500L
		/** The phone may move so far with the time still good. */
		const val MOVED_METRES = 150f
		const val LEAST_METRES = 60f
		const val MOST_METRES_ON_FOOT = 10_000f
		const val MOST_METRES_BY_BICYCLE = 40_000f
		const val MOST_METRES = 150_000f
		const val MOST_WAYS = 20
		/** The traffic is another after that. */
		const val TRAFFIC_MILLIS = 5 * 60_000L
		const val ICON_DP = 16f
		const val TEXT_SP = 14f
	}
}
