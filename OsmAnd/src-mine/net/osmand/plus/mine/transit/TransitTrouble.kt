package net.osmand.plus.mine.transit

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.mine.directions.RouteTrouble
import net.osmand.plus.mine.isShutOut
import net.osmand.plus.mine.isTooSlow
import net.osmand.plus.mine.privacy.noConnectionText

/** Why a service has not told what it was asked for, with a button that asks it again. [failed]: what is to be read if it answered, but not with that. */
internal fun sourceTrouble(context: Context, error: Throwable, @StringRes failed: Int, retry: () -> Unit): RouteTrouble {
	val isSilent = error.isTooSlow || error.isShutOut(context.applicationContext as OsmandApplication)
	val title = when {
		error is KeyRefusedException -> R.string.mine_rail_refused
		error is AddressRefusedException -> R.string.mine_turned_away
		isSilent -> R.string.mine_transit_busy
		error !is SourceException -> noConnectionText(context, R.string.mine_transit_offline)
		error.isBusy -> R.string.mine_transit_busy
		else -> failed
	}
	val about = when {
		error is KeyRefusedException -> R.string.mine_rail_refused_about
		error is AddressRefusedException -> R.string.mine_turned_away_about
		error !is SourceException && !isSilent -> if (title == R.string.mine_transit_offline) R.string.mine_transit_offline_about else R.string.mine_door_about
		else -> R.string.mine_transit_busy_about
	}
	return RouteTrouble(context.getString(title), context.getString(about),
		context.getString(R.string.mine_transit_retry), R.drawable.mine_ic_refresh, act = retry)
}
