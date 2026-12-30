package net.osmand.plus.mine.place

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import androidx.annotation.DrawableRes
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils

/**
 * The signs before OsmAnd's rows of all that the map knows about a place, which come after "More details", and those of what else can be done
 * with it, behind the button "More". OsmAnd's own are drawings in two tones. These are of the same hand as the rest of the sheet, and as the
 * signs on the map.
 */
class RowIcons(private val context: Context) {

	/** Null where OsmAnd's own is to stay, as the mark of Wikipedia or of Instagram does. */
	fun of(@DrawableRes icon: Int, isLight: Boolean): Drawable? = try {
		if (icon == 0) null else of(context.resources.getResourceEntryName(icon).removePrefix(MAP_ICON), isLight)
	} catch (e: Resources.NotFoundException) {
		null
	}

	/** By the name that OsmAnd has for its icon: "wheelchair_yes", "ic_action_time". */
	fun of(name: String, isLight: Boolean): Drawable? {
		val bare = ANSWERS.keys.firstOrNull { name.endsWith(it) }?.let { name.removeSuffix(it) } ?: name
		val line = lineFor(name) ?: LINES[bare]
		val glyph = if (line != null || name.startsWith(APP_ICON)) null
			else PlaceGlyphs.of(context).let { all -> GLYPHS[bare]?.let { all.named(it) } ?: all.of(name, bare) }
		val picture = if (glyph != null) InsetDrawable(glyph.asDrawable(), AndroidUtils.dpToPx(context, GLYPH_INSET_DP)) else {
			val id = line ?: ANSWERS.entries.firstOrNull { name.endsWith(it.key) }?.value ?: return null
			context.getDrawable(id)?.mutate() ?: return null
		}
		picture.setTint(context.getColor(if (isLight) R.color.mine_on_surface_variant_light else R.color.mine_on_surface_variant_dark))
		return picture
	}

	private fun lineFor(name: String): Int? = BEGINNINGS.entries.firstOrNull { name.startsWith(it.key) }?.value

	private companion object {
		const val MAP_ICON = "mx_"
		const val APP_ICON = "ic_"
		/** An outline fills less of its square than a line icon does. */
		const val GLYPH_INSET_DP = 3f

		/** What stands for a yes and for a no where there is no picture of the thing. */
		val ANSWERS = mapOf("_yes" to R.drawable.mine_ic_check, "_no" to R.drawable.mine_ic_close)

		val BEGINNINGS = mapOf(
			"wheelchair" to R.drawable.mine_ic_wheelchair,
			"toilets" to R.drawable.mine_ic_toilets,
			"amenity_toilets" to R.drawable.mine_ic_toilets,
			"payment" to R.drawable.mine_ic_cash,
			"ic_action_internet_access_fee" to R.drawable.mine_ic_cash,
			"ic_action_cuisine" to R.drawable.mine_ic_restaurant,
			"ic_action_time" to R.drawable.mine_ic_clock,
			"ic_action_opening_hour" to R.drawable.mine_ic_clock,
			"ic_action_call" to R.drawable.mine_ic_call,
			"ic_action_phone" to R.drawable.mine_ic_call,
			"ic_world_globe" to R.drawable.mine_ic_globe,
			"ic_action_map_language" to R.drawable.mine_ic_globe,
			"ic_action_photo" to R.drawable.mine_ic_photo,
			"ic_action_note" to R.drawable.mine_ic_note,
			"ic_action_read_text" to R.drawable.mine_ic_note,
			"ic_action_info" to R.drawable.mine_ic_info,
			"ic_action_data" to R.drawable.mine_ic_info,
			"ic_action_gps_info" to R.drawable.mine_ic_info,
			"ic_action_poi_brand" to R.drawable.mine_ic_work,
			"ic_action_poi_name" to R.drawable.mine_ic_home,
			"ic_action_building" to R.drawable.mine_ic_home,
			"ic_action_folder" to R.drawable.mine_ic_folder,
			"ic_action_popular_places" to R.drawable.mine_ic_museum,
			"ic_action_pin_location" to R.drawable.mine_ic_pin,
			"ic_action_get_my_location" to R.drawable.mine_ic_pin,
			"ic_action_location" to R.drawable.mine_ic_pin,
			"ic_action_polygom" to R.drawable.mine_ic_ruler,
			"ic_action_marker" to R.drawable.mine_ic_flag,
			"ic_action_street_name" to R.drawable.mine_ic_route,
			"ic_action_altitude" to R.drawable.mine_ic_up,
			"access_" to R.drawable.mine_ic_person,
			// Behind "More"
			"ic_action_gshare" to R.drawable.mine_ic_share,
			"ic_action_route_direction_from_here" to R.drawable.mine_ic_from,
			"ic_action_search" to R.drawable.mine_ic_search,
			"ic_action_edit" to R.drawable.mine_ic_edit,
			"ic_action_gnew_label" to R.drawable.mine_ic_bookmark,
			"ic_action_ruler" to R.drawable.mine_ic_ruler,
			"ic_action_alert" to R.drawable.mine_ic_alert,
			"ic_action_parking" to R.drawable.mine_ic_parking,
			"ic_action_refresh" to R.drawable.mine_ic_refresh,
			"ic_action_import" to R.drawable.mine_ic_download,
			"ic_show_on_map" to R.drawable.mine_ic_map,
			"ic_action_micro" to R.drawable.mine_ic_microphone,
			"ic_action_plus" to R.drawable.mine_ic_plus,
			"ic_action_delete" to R.drawable.mine_ic_delete)

		val LINES = mapOf(
			"fee" to R.drawable.mine_ic_cash,
			"charge" to R.drawable.mine_ic_cash,
			"atm" to R.drawable.mine_ic_cash,
			"cuisine" to R.drawable.mine_ic_restaurant,
			"sustenance" to R.drawable.mine_ic_restaurant,
			"hazard" to R.drawable.mine_ic_alert,
			"routes" to R.drawable.mine_ic_route,
			"travel" to R.drawable.mine_ic_globe,
			"start_date" to R.drawable.mine_ic_history,
			"historic" to R.drawable.mine_ic_history,
			"foot" to R.drawable.mine_ic_walk,
			"male" to R.drawable.mine_ic_person,
			"female" to R.drawable.mine_ic_person,
			"supervised" to R.drawable.mine_ic_person,
			"architect_name" to R.drawable.mine_ic_person,
			"height" to R.drawable.mine_ic_ruler,
			"width" to R.drawable.mine_ic_ruler)

		/** By the names of [PlaceGlyphs]. */
		val GLYPHS = mapOf("email" to "post", "ele" to "mountain", "outdoor_seating" to "picnic", "delivery" to "truck", "hgv" to "truck", "backrest" to "bench",
			"motorcar" to "car", "mofa" to "motorcycle", "smoking" to "pipe", "covered" to "shelter", "drinking_water" to "water_tap", "dispensing" to "pharmacy",
			"tourism" to "camera", "leisure" to "theatre", "entertainment" to "theatre", "shop" to "shop", "transportation" to "bus", "education" to "school",
			"administrative" to "town_hall", "healthcare" to "hospital", "office" to "briefcase", "sport" to "ball", "service" to "tools", "finance" to "bank",
			"natural" to "tree", "man_made" to "industry", "emergency" to "defibrillator", "seamark" to "boat", "military" to "shield", "s_bahn" to "train",
			"activities_trekking" to "walker", "activities_mountain_bike" to "bicycle", "routes_foot" to "walker", "routes_cycling" to "bicycle",
			"routes_driving" to "car", "routes_motorcycling" to "motorcycle", "routes_winter_sport" to "skiing", "routes_water_sport" to "kayak",
			"routes_air_sports" to "plane")
	}
}
