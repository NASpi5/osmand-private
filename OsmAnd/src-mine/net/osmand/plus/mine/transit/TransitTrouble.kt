package net.osmand.plus.mine.transit

import android.content.Context
import androidx.annotation.StringRes
import java.net.SocketTimeoutException
import net.osmand.plus.R
import net.osmand.plus.mine.directions.RouteTrouble

/** Why a service has not told what it was asked for, with a button that asks it again. [failed]: what is to be read if it answered, but not with that. */
internal fun sourceTrouble(context: Context, error: Throwable, @StringRes failed: Int, retry: () -> Unit): RouteTrouble {
	val title = when {
		error is KeyRefusedException -> R.string.mine_rail_refused
		error.isTooSlow -> R.string.mine_transit_busy
		error !is SourceException -> R.string.mine_transit_offline
		error.isBusy -> R.string.mine_transit_busy
		else -> failed
	}
	val about = when {
		error is KeyRefusedException -> R.string.mine_rail_refused_about
		error !is SourceException && !error.isTooSlow -> R.string.mine_transit_offline_about
		else -> R.string.mine_transit_busy_about
	}
	return RouteTrouble(context.getString(title), context.getString(about),
		context.getString(R.string.mine_transit_retry), R.drawable.mine_ic_refresh, act = retry)
}

/** It was reached, and has not got to the end of a long trip in time. */
private val Throwable.isTooSlow: Boolean get() = this is SocketTimeoutException && "connect" !in message.orEmpty()
