package net.osmand.plus.mine.directions

import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.ImageView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import java.util.function.Consumer

/** A mode to travel by, for its tab. */
class ModeTab(val mode: ApplicationMode, val name: String, val icon: Int)

/**
 * The tabs of the directions sheet: by car, by bicycle, on foot, by public transport, each with the time the trip
 * takes that way, as in Google Maps ([ModeTimes]). OsmAnd's own have no times. With them go OsmAnd's arrow that
 * folds the sheet, which a finger does, and the row with the switch for the voice and the way to the route's
 * settings: those open from the button beside the tabs.
 */
class ModeTabs(private val activity: MapActivity, private val times: ModeTimes, private val transitMinutes: () -> Int?) {

	var tabs by mutableStateOf(emptyList<ModeTab>())
		private set
	var chosen by mutableStateOf<ApplicationMode?>(null)
		private set
	var night by mutableStateOf(false)
		private set

	/** Of TfL's journey, once that was asked for. */
	private var transit by mutableStateOf<Int?>(null)

	private val app = activity.getApp()
	private var onChoose: Consumer<ApplicationMode> = Consumer { }

	/** Puts the tabs in the place of OsmAnd's in its [sheet], or brings those that are there up to date. */
	fun show(sheet: View, night: Boolean, onChoose: Consumer<ApplicationMode>) {
		this.night = night
		this.onChoose = onChoose
		val modes = ApplicationMode.getModesForRouting(app)
		val mode = app.routingHelper.appMode
		if (modes.isNotEmpty() && mode !in modes) {
			// The profile was turned off since: the sheet is drawn up anew with the first there is
			onChoose.accept(modes.first())
			return
		}
		if (tabs.map { it.mode } != modes) {
			tabs = modes.map { ModeTab(it, it.toHumanString(), it.iconRes) }
		}
		chosen = mode
		times.update()
		transit = transitMinutes()

		val place = sheet.findViewById<ViewGroup>(R.id.app_modes)
		if (place.getChildAt(0)?.tag !== this) {
			place.removeAllViews()
			place.setPaddingRelative(0, 0, AndroidUtils.dpToPx(activity, OPTIONS_DP), 0)
			place.addView(ComposeView(activity).apply {
				tag = this@ModeTabs
				setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
				setContent { ModeTabsUi(this@ModeTabs) }
			}, MATCH_PARENT, MATCH_PARENT)
			clearAround(sheet)
		}
	}

	private fun clearAround(sheet: View) {
		sheet.findViewById<View>(R.id.app_modes_fold_container).visibility = View.GONE
		sheet.findViewById<ImageView>(R.id.app_modes_options).apply {
			setImageDrawable(app.uiUtilities.getThemedIcon(R.drawable.ic_action_settings_outlined))
			contentDescription = activity.getString(R.string.mine_way_options)
		}
		// The bar that tells how far the search for the route is lies at the foot of the row, and stays
		sheet.findViewById<View>(R.id.route_options_scroll_container).visibility = View.GONE
		sheet.findViewById<View>(R.id.map_options_route_button).visibility = View.GONE
		val row = sheet.findViewById<View>(R.id.map_route_options)
		row.layoutParams = row.layoutParams.apply { height = AndroidUtils.dpToPx(activity, PROGRESS_DP) }
	}

	/** What the tab says of the trip; null while that is not known. */
	fun timeBy(mode: ApplicationMode): String? {
		val seconds = if (mode.isDerivedRoutingFrom(ApplicationMode.PUBLIC_TRANSPORT)) transit?.let { it * 60 }
			else times.seconds[mode.stringKey]
		return seconds?.let { OsmAndFormatter.getFormattedDuration(it.toLong(), app) }
	}

	fun choose(mode: ApplicationMode) {
		if (mode != chosen) {
			// The tab at once: the route by it takes a moment
			chosen = mode
			onChoose.accept(mode)
		}
	}

	fun detach() = times.forget()

	private companion object {
		const val OPTIONS_DP = 48f
		const val PROGRESS_DP = 6f
	}
}
