package net.osmand.plus.mine.place

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.updateLayoutParams
import net.osmand.data.Amenity
import net.osmand.data.BaseDetailsObject
import net.osmand.data.FavouritePoint
import net.osmand.data.SpecialPointType
import net.osmand.plus.R
import net.osmand.plus.mapcontextmenu.MapContextMenu
import net.osmand.plus.mapcontextmenu.MenuController.MenuState
import net.osmand.plus.mapcontextmenu.controllers.MapDataMenuController
import net.osmand.plus.mapcontextmenu.other.ShareMenu
import net.osmand.plus.mine.location.OwnLocationController
import net.osmand.plus.mine.map.MapScreenPlugin
import net.osmand.plus.mine.map.MineTheme
import net.osmand.plus.mine.map.Pill
import net.osmand.plus.mine.map.RoundPill
import net.osmand.plus.mine.map.SheetButton
import net.osmand.plus.mine.parking.ParkingCard
import net.osmand.plus.mine.parking.ParkingCardUi
import net.osmand.plus.mine.parking.ParkingSpot
import net.osmand.plus.mine.transit.Departures
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.AndroidUtils

/** The buttons on the place sheet: round ones beside its name (save, share, close), and below it a row with directions, a trip there, its telephone, its website and more. */
class PlaceActions {

	/** [filled]: the first thing to do in the row, or what is on beside the name. */
	private class Action(@DrawableRes val iconId: Int, val title: String, val filled: Boolean = false,
		val isBusy: () -> Boolean = { false }, val run: () -> Unit)

	private var actions by mutableStateOf(emptyList<Action>())
	private var headActions by mutableStateOf(emptyList<Action>())
	private var night by mutableStateOf(false)
	private val departures = Departures()
	private val details = PlaceDetails()

	/** What there is to note down of the car, and for which one that is. */
	private var parking: Pair<Any, ParkingCard>? = null

	/** What there is to know of a pin, or of where the phone is. */
	private var spot: SpotCard? = null

	private var wasOnScreen = false

	/** The sheet is on the screen, for the first time or again. */
	fun onResume(menu: MapContextMenu) {
		if (wasOnScreen) {
			details.onResume()
			menu.updateMenuUI()
		}
		wasOnScreen = true
	}

	/** The sheet goes, and is there again at once where the phone is only turned. */
	fun onDestroyView(activity: Activity?) {
		if (activity?.isChangingConfigurations == true) {
			PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.keptParking = parking
		}
	}

	/** Called each time the sheet refreshes its buttons. */
	fun show(sheet: View, menu: MapContextMenu, nightMode: Boolean) {
		val container = sheet.findViewById<LinearLayout>(R.id.context_menu_buttons)
		val visible = menu.buttonsVisible()
		container.visibility = if (visible) View.VISIBLE else View.GONE
		night = nightMode
		if (visible) {
			actions = collect(sheet.context, menu, nightMode)
		}
		headActions = collectForHead(sheet.context, menu, nightMode, visible)
		// Over a page that is read there is a bar with the name, and the same buttons
		showHead(sheet.findViewById(R.id.mine_place_buttons))
		showHead(sheet.findViewById(R.id.mine_place_bar_buttons))
		showFoot(sheet.findViewById(R.id.mine_place_foot))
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
	}

	/** Its size is set, as that of the row is: the sheet measures the name beside it before the first composition. */
	private fun showHead(container: ViewGroup?) {
		container ?: return
		val side = AndroidUtils.dpToPx(container.context, HEAD_BUTTON_DP)
		val all = side * headActions.size
		if (container.childCount == 0) {
			container.addView(ComposeView(container.context).apply { setContent { HeadActions() } }, FrameLayout.LayoutParams(all, side))
		} else if (container.getChildAt(0).layoutParams.width != all) {
			container.getChildAt(0).updateLayoutParams { width = all }
		}
	}

	/** Those of the row once more, for when that is out of sight. */
	private fun showFoot(container: ViewGroup?) {
		if (container != null && container.childCount == 0) {
			// What is under it is not to get what a finger does there
			container.isClickable = true
			container.addView(ComposeView(container.context).apply { setContent { FootActions() } },
				FrameLayout.LayoutParams(MATCH_PARENT, AndroidUtils.dpToPx(container.context, SheetLook.FOOT_DP)))
		}
	}

	/**
	 * Called each time the sheet builds what is under its buttons: our details of a place, or OsmAnd's rows for all
	 * else, with live departures on top for London stations and stops. Of the car, how long it may stand there and a note. Of a dropped pin its code and its coordinates.
	 */
	fun showDetails(bottom: ViewGroup, menu: MapContextMenu, nightMode: Boolean) {
		if (isParkedCar(menu)) {
			showParking(bottom, menu, nightMode)
			return
		}
		if (!details.show(bottom, menu, nightMode)) {
			showSpot(bottom, menu, nightMode)
			menu.build(bottom)
		}
		departures.show(bottom, menu, nightMode)
	}

	private fun isParkedCar(menu: MapContextMenu): Boolean = (menu.`object` as? FavouritePoint)?.specialPointType == SpecialPointType.PARKING

	private fun showParking(bottom: ViewGroup, menu: MapContextMenu, nightMode: Boolean) {
		val activity = menu.mapActivity ?: return
		val spot = ParkingSpot(activity.app)
		// The sheet builds itself anew now and then, and is another one once the phone was turned: a question that is open stays
		val which = menu.latLon to spot.since
		val plugin = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)
		val card = (parking ?: plugin?.keptParking)?.takeIf { it.first == which }?.second ?: ParkingCard(spot, menu)
		parking = which to card
		plugin?.keptParking = null
		bottom.addView(ComposeView(activity).apply { setContent { MineTheme(nightMode) { ParkingCardUi(card) } } }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
	}

	private fun showSpot(bottom: ViewGroup, menu: MapContextMenu, nightMode: Boolean) {
		val activity = menu.mapActivity ?: return
		val at = menu.latLon ?: return
		val screen = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java) ?: return
		val isPin = menu.menuController is PinController
		if (!isPin && menu.menuController !is OwnLocationController) {
			return
		}
		val card = spot?.takeIf { it.at == at && it.isPin == isPin } ?: SpotCard(activity.app, at, isPin).also { spot = it }
		val measure: (() -> Unit)? = if (screen.canMeasure) ({ screen.measureFrom(menu) }) else null
		// The row over it has that for where the phone is
		val park: (() -> Unit)? = if (isPin) ({ screen.parkAt(at) }) else null
		bottom.addView(ComposeView(activity).apply { setContent { MineTheme(nightMode) { SpotCardUi(card, measure, park) } } }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
	}

	/** Where the sheet goes back to before it closes. */
	val restState: Int
		get() = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.sheetRestState ?: MenuState.HEADER_ONLY

	/** Another sheet lies over this one and has the map: that is not to go back to the place meanwhile. */
	val isCovered: Boolean
		get() = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.isPlaceCovered == true

	/** Where the tip of the place's pin goes when the sheet reaches up to [edge]. OsmAnd puts it right at the edge of one that is up. */
	fun pinOver(edge: Int, otherwise: Int): Int =
		PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.pinOver(edge, otherwise) ?: otherwise

	/** What the line under a place's name says that it is. */
	fun kind(menu: MapContextMenu): String = details.kind(menu)

	/** What that line says after its kind. */
	fun street(menu: MapContextMenu): String = details.street(menu)

	/** What it says of a saved place. False for all others. */
	fun showList(line: TextView, menu: MapContextMenu): Boolean = details.showList(line, menu)

	/** Whether the place is open, and until when, in the line under that one. */
	fun hours(menu: MapContextMenu): CharSequence? = details.hours(menu)

	/**
	 * Called when the sheet lays out its title: a London station or stop lists its lines there by name. False
	 * for other places, which keep OsmAnd's grid of routes.
	 */
	fun showLines(container: ViewGroup, menu: MapContextMenu, nightMode: Boolean): Boolean =
		departures.showLines(container, menu, nightMode)

	private fun collectForHead(context: Context, menu: MapContextMenu, nightMode: Boolean, isPlace: Boolean): List<Action> = buildList {
		// The car is kept already, and in no list
		if (isPlace && !isParkedCar(menu)) {
			val isSaved = details.savedOf(menu) != null
			add(Action(if (isSaved) R.drawable.mine_ic_bookmark_full else R.drawable.mine_ic_bookmark, context.getString(if (isSaved) R.string.mine_saved else R.string.mine_save), isSaved) {
				if (PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)?.savePlace(menu, nightMode) != true) {
					menu.buttonFavoritePressed()
				}
			})
		}
		if (isPlace) {
			add(Action(R.drawable.mine_ic_share, context.getString(R.string.mine_share)) { menu.buttonSharePressed() })
		}
		if (menu.isClosable) {
			add(Action(R.drawable.mine_ic_close, context.getString(R.string.mine_close)) { menu.close() })
		}
	}

	private fun collect(context: Context, menu: MapContextMenu, nightMode: Boolean): List<Action> = buildList {
		val place = menu.`object`
		// A saved place has the telephone number and the website of what stands there
		val amenity = place as? Amenity ?: (place as? BaseDetailsObject)?.syntheticAmenity
			?: if (place is FavouritePoint) menu.menuController?.builder?.amenity else null
		val main = menu.mainActionButtonController
		val screen = PluginsHelper.getActivePlugin(MapScreenPlugin::class.java)
		val isCar = isParkedCar(menu)
		if (screen != null && menu.pointDescription?.isMyLocation == true) {
			// Nobody has to be led there
			add(Action(R.drawable.mine_ic_parking, context.getString(R.string.mine_parking_here), true) { screen.parkHere(menu) })
			if (screen.canBeHome) {
				add(Action(R.drawable.mine_ic_home, context.getString(R.string.mine_home_here)) { screen.setHome(menu) })
			}
		} else if (main != null && menu.navigateButtonVisible()) {
			// On a trip a place is a stop on the way before it is another end of it, and where one is planned
			val isStop = screen?.takesStop(menu) == true
			if (screen != null && isStop) {
				add(Action(R.drawable.mine_ic_plus, context.getString(R.string.mine_add_stop), true) { screen.addStop(menu) })
			}
			add(Action(R.drawable.mine_ic_directions, context.getString(R.string.mine_directions), !isStop) {
				if (screen != null) screen.openDirectionsTo(menu) { main.buttonPressed() } else main.buttonPressed()
			})
			if (screen != null && !isStop && !isCar && screen.canStartTo(menu)) {
				add(Action(R.drawable.mine_ic_start, context.getString(R.string.shared_string_control_start),
					isBusy = { screen.isStartingTo(menu) }) { screen.startTo(menu) })
			}
			if (screen != null && isCar) {
				add(Action(R.drawable.mine_ic_delete, context.getString(R.string.mine_parking_clear)) { screen.forgetCar() })
			}
		}
		val phone = amenity?.phone?.split(';', ',')?.first()?.trim()
		if (!phone.isNullOrEmpty()) {
			add(Action(R.drawable.mine_ic_call, context.getString(R.string.mine_call)) { dial(context, phone) })
		}
		val site = amenity?.site?.split(';')?.first()?.trim()
		if (!site.isNullOrEmpty()) {
			val url = if (site.contains("://")) site else "https://$site"
			add(Action(R.drawable.mine_ic_globe, context.getString(R.string.mine_website)) {
				AndroidUtils.openUrl(context, Uri.parse(url), nightMode)
			})
		}
		// Where the phone has no map of its own: routes there need one. While it loads, a bar shows how far it is
		val download = menu.leftDownloadButtonController.takeIf { menu.menuController !is MapDataMenuController }
		if (download != null && download.visible && menu.titleProgressController?.visible != true) {
			add(Action(R.drawable.mine_ic_download, context.getString(R.string.mine_download_map)) { download.buttonPressed() })
		}
		add(Action(R.drawable.mine_ic_more, context.getString(R.string.mine_more)) {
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
				actions.forEach { Pill(it.iconId, it.title, it.filled, it.isBusy(), it.run) }
			}
		}
	}

	/** As in Google Maps: of the first one only its sign. */
	@Composable
	private fun FootActions() {
		MineTheme(night) {
			Column {
				HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
				Row(
					modifier = Modifier
						.fillMaxHeight()
						.horizontalScroll(rememberScrollState())
						.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 12.dp),
					horizontalArrangement = Arrangement.spacedBy(8.dp)
				) {
					actions.forEach { if (it.filled) RoundPill(it.iconId, it.title, it.run) else Pill(it.iconId, it.title, false, it.isBusy(), it.run) }
				}
			}
		}
	}

	@Composable
	private fun HeadActions() {
		MineTheme(night) {
			Row { headActions.forEach { SheetButton(it.iconId, it.title, it.run, it.filled) } }
		}
	}

	private companion object {
		const val HEIGHT_DP = 56f
		/** With what a finger needs around it. */
		const val HEAD_BUTTON_DP = 48f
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
