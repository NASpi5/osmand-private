package net.osmand.plus.mine.place

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.plus.R
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mapcontextmenu.controllers.MapDataMenuController
import net.osmand.plus.mapcontextmenu.other.ShareMenu
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.transit.Departures
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.layers.PlaceDetailsObject

/** The row of buttons on the place sheet: directions, save, share, call, website, more. */
class PlaceActions {

	private class Action(@DrawableRes val iconId: Int, val title: String, val filled: Boolean = false,
		val isBusy: () -> Boolean = { false }, val run: () -> Unit)

	private var actions by mutableStateOf(emptyList<Action>())
	private var night by mutableStateOf(false)
	private val departures = Departures()
	private val details = PlaceDetails()

	/** Called each time the sheet refreshes its buttons. */
	fun show(sheet: View, menu: MapContextMenu, nightMode: Boolean) {
		val container = sheet.findViewById<LinearLayout>(R.id.context_menu_buttons)
		val visible = menu.buttonsVisible()
		container.visibility = if (visible) View.VISIBLE else View.GONE
		if (visible) {
			night = nightMode
			actions = collect(sheet.context, menu, nightMode)
		}
		if (container.childCount == 0) {
			// A fixed height, so the sheet measures right before the first composition
			val height = AndroidUtils.dpToPx(sheet.context, HEIGHT_DP)
			container.addView(ComposeView(sheet.context).apply { setContent { Actions() } },
				LinearLayout.LayoutParams(MATCH_PARENT, height))
		}
		if (menu.menuController !is MapDataMenuController) {
			// One of our buttons, in place of OsmAnd's on a line of its own. The sheet of a map to download keeps those
			sheet.findViewById<View>(R.id.download_buttons_container)?.visibility = View.GONE
		}
		PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.showPlaceTime(sheet, menu, nightMode)
		sheet.findViewById<View>(R.id.mine_place_close)?.apply {
			visibility = if (menu.isClosable) View.VISIBLE else View.GONE
			setOnClickListener { menu.close() }
		}
	}

	/**
	 * Called each time the sheet builds what is under its buttons: our details of a place, or OsmAnd's rows for all
	 * else, with live departures on top for London stations and stops.
	 */
	fun showDetails(bottom: ViewGroup, menu: MapContextMenu, nightMode: Boolean) {
		if (!details.show(bottom, menu, nightMode)) {
			menu.build(bottom)
		}
		departures.show(bottom, menu, nightMode)
	}

	/** Where the sheet goes back to before it closes. */
	val restState: Int
		get() = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.sheetRestState ?: MenuState.HEADER_ONLY

	/** Where the tip of the place's pin goes when the sheet reaches up to [edge]. OsmAnd puts it right at the edge of one that is up. */
	fun pinOver(edge: Int, otherwise: Int): Int =
		PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.pinOver(edge, otherwise) ?: otherwise

	/** What the line under a place's name says that it is. */
	fun kind(menu: MapContextMenu): String = details.kind(menu)

	/** What that line says after its kind. */
	fun street(menu: MapContextMenu): String = details.street(menu)

	/**
	 * Called when the sheet lays out its title: a London station or stop lists its lines there by name. False
	 * for other places, which keep OsmAnd's grid of routes.
	 */
	fun showLines(container: ViewGroup, menu: MapContextMenu, nightMode: Boolean): Boolean =
		departures.showLines(container, menu, nightMode)

	private fun collect(context: Context, menu: MapContextMenu, nightMode: Boolean): List<Action> = buildList {
		val place = menu.`object`
		// A saved place has the telephone number and the website of what stands there
		val amenity = place as? Amenity ?: (place as? BaseDetailsObject)?.syntheticAmenity
			?: if (place is FavouritePoint) menu.menuController?.builder?.amenity else null
		val main = menu.mainActionButtonController
		if (main != null && menu.navigateButtonVisible()) {
			val screen = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)
			// On a trip a place is a stop on the way before it is another end of it
			val onTrip = screen?.isNavigating == true
			if (screen != null && onTrip) {
				add(Action(R.drawable.ic_action_plus, context.getString(R.string.mine_add_stop), true) { screen.addStop(menu) })
			}
			add(Action(R.drawable.ic_action_gdirections_dark, context.getString(R.string.mine_directions), !onTrip) {
				if (screen != null) screen.openDirectionsTo(menu) { main.buttonPressed() } else main.buttonPressed()
			})
			if (screen != null && !onTrip && screen.canStart) {
				add(Action(R.drawable.ic_action_start_navigation, context.getString(R.string.shared_string_control_start),
					isBusy = { screen.isStarting }) { screen.startTo(menu) })
			}
		}
		val saved = place is FavouritePoint || (place as? PlaceDetailsObject)?.favouritePoint != null
		add(Action(
			if (saved) R.drawable.ic_action_bookmark_filled else R.drawable.ic_action_bookmark,
			context.getString(if (saved) R.string.mine_saved else R.string.mine_save)) {
			if (PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.savePlace(menu, nightMode) != true) {
				menu.buttonFavoritePressed()
			}
		})
		val phone = amenity?.phone?.split(';', ',')?.first()?.trim()
		if (!phone.isNullOrEmpty()) {
			add(Action(R.drawable.ic_action_call_dark, context.getString(R.string.mine_call)) { dial(context, phone) })
		}
		val site = amenity?.site?.split(';')?.first()?.trim()
		if (!site.isNullOrEmpty()) {
			val url = if (site.contains("://")) site else "https://$site"
			add(Action(R.drawable.ic_action_world_globe, context.getString(R.string.mine_website)) {
				AndroidUtils.openUrl(context, Uri.parse(url), nightMode)
			})
		}
		add(Action(R.drawable.ic_action_gshare_dark, context.getString(R.string.mine_share)) {
			menu.buttonSharePressed()
		})
		// Where the phone has no map of its own: routes there need one. While it loads, a bar shows how far it is
		val download = menu.leftDownloadButtonController.takeIf { menu.menuController !is MapDataMenuController }
		if (download != null && download.visible && menu.titleProgressController?.visible != true) {
			add(Action(R.drawable.ic_action_import, context.getString(R.string.mine_download_map)) { download.buttonPressed() })
		}
		add(Action(R.drawable.ic_overflow_menu_white, context.getString(R.string.mine_more)) {
			val adapter = menu.getActionsContextMenuAdapter(false)
			menu.showAdditionalActionsFragment(adapter, menu.getContextMenuItemClickListener(adapter))
		})
	}

	@Composable
	private fun Actions() {
		MineTheme(night) {
			Row(
				modifier = Modifier
					.fillMaxHeight()
					.horizontalScroll(rememberScrollState())
					.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
				horizontalArrangement = Arrangement.spacedBy(8.dp)
			) {
				actions.forEach { Pill(it) }
			}
		}
	}

	@Composable
	private fun Pill(action: Action) {
		val colors = MaterialTheme.colorScheme
		val foreground = if (action.filled) colors.onPrimary else colors.primary
		Surface(onClick = action.run, shape = CircleShape,
			color = if (action.filled) colors.primary else colors.secondaryContainer) {
			Row(Modifier.height(40.dp).padding(start = 14.dp, end = 18.dp),
				verticalAlignment = Alignment.CenterVertically) {
				if (action.isBusy()) {
					CircularProgressIndicator(Modifier.size(18.dp), color = foreground, strokeWidth = 2.dp)
				} else {
					Icon(painterResource(action.iconId), null, Modifier.size(18.dp), tint = foreground)
				}
				Spacer(Modifier.width(8.dp))
				Text(action.title, color = foreground, style = MaterialTheme.typography.labelLarge, maxLines = 1)
			}
		}
	}

	private companion object {
		const val HEIGHT_DP = 56f
	}
}

/** The number in the phone's own dialler; copied where there is none. */
internal fun dial(context: Context, phone: String) {
	try {
		context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)))
	} catch (e: ActivityNotFoundException) {
		ShareMenu.copyToClipboardWithToast(context, phone, false)
	}
}
