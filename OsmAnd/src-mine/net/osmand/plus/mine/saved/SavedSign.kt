package net.osmand.plus.mine.saved

import android.content.Context
import androidx.annotation.ColorInt
import net.osmand.data.FavouritePoint
import net.osmand.data.SpecialPointType
import net.osmand.plus.R

/**
 * How a saved place looks, on the map and in lists: the colour of its sign, and the picture on it, by a word that the pictures of the kinds
 * of places go by. That word is OsmAnd's name of its icon, but home, work and the parked car have their own. The pale yellow that OsmAnd
 * gives a place without a colour is too light for a white picture: those three are blue then, and the others as dark as a star is.
 */
class SavedSign(context: Context, point: FavouritePoint, @ColorInt colour: Int) {

	@ColorInt
	val colour: Int = when {
		point.specialPointType == SpecialPointType.PARKING -> context.getColor(R.color.mine_accent_light)
		colour or OPAQUE != context.getColor(R.color.color_favorite) -> colour or OPAQUE
		point.isSpecialPoint -> context.getColor(R.color.mine_accent_light)
		else -> STAR
	}

	val picture: String = pictureOf(context, point)

	/** As the map has it beside the sign. */
	val name: String = if (point.specialPointType == SpecialPointType.PARKING) context.getString(R.string.mine_car) else point.getDisplayName(context)

	companion object {
		fun pictureOf(context: Context, point: FavouritePoint): String = when (point.specialPointType) {
			SpecialPointType.HOME -> "special_house"
			SpecialPointType.WORK -> "office"
			SpecialPointType.PARKING -> "parking"
			else -> point.getIconEntryName(context).removePrefix(OSMAND_PICTURE)
		}

		/** The colour of the places in the list of stars. */
		internal const val STAR = 0xFFE09B00.toInt()
		private const val OPAQUE = 0xFF shl 24
		private const val OSMAND_PICTURE = "mx_"
	}
}
