package net.osmand.plus.mine.privacy

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R

/** What is said where nobody could be reached. [usual]: for want of a connection. But it may be the [OnlineDoor] that lets nothing out. Where this is drawn it is drawn anew once Tor gets on. */
@StringRes
fun noConnectionText(context: Context, @StringRes usual: Int): Int = when ((context.applicationContext as OsmandApplication).onlineDoor.whyShut()) {
	null, NoWayOut.OFFLINE -> usual
	NoWayOut.NO_TOR -> R.string.mine_door_no_tor
	NoWayOut.TOR_STARTS -> R.string.mine_door_tor_starts
	NoWayOut.TOR_STUCK -> R.string.mine_door_tor_stuck
	NoWayOut.NO_VPN -> R.string.mine_door_no_vpn
	NoWayOut.PART_VPN -> R.string.mine_door_part_vpn
	NoWayOut.SHUT -> R.string.mine_door_shut
}
