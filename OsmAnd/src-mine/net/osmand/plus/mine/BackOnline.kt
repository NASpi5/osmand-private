package net.osmand.plus.mine

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication

/** Whether Android has reached the internet by the network that the phone is in, and the app may go there. Who does not answer then does not want to, or is not there. */
internal fun isSurelyOnline(app: OsmandApplication): Boolean {
	val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
	return try {
		connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.isGood == true && app.onlineDoor.whyShut() == null
	} catch (e: RuntimeException) {
		false
	}
}

/** Android has reached the internet by that network. Of a VPN it says so without a look, also where the VPN is up and the phone has no connection: that one needs a network under it. */
private val NetworkCapabilities.isGood: Boolean
	get() = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && (!hasTransport(NetworkCapabilities.TRANSPORT_VPN) || UNDER_A_VPN.any(::hasTransport))

private val UNDER_A_VPN = listOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_BLUETOOTH)

/**
 * Something could not be had because the phone, or this app, was offline. Once that is over [onBack] asks for it again: nobody has to tap for it. The phone's network
 * is watched only as long as something waits. For the UI thread.
 *
 * [screen]: what shows it. While that is not there nothing is asked for, but as soon as it is again. Null for what is wanted also then.
 */
class BackOnline(private val app: OsmandApplication, private val screen: Lifecycle?, private val onBack: () -> Unit) {

	private val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
	private var watch: Watch? = null

	/** It can be had again, but the screen was not there. */
	private var isDue = false

	private val onScreen = object : DefaultLifecycleObserver {
		override fun onStart(owner: LifecycleOwner) {
			if (isDue) {
				tell()
			}
		}
	}

	/** Whether something waits for that now. */
	fun follow(isWaiting: Boolean) {
		val before = watch
		if (connectivity == null || isWaiting == (before != null)) {
			return
		}
		isDue = false
		try {
			if (before == null) {
				val next = Watch()
				connectivity.registerDefaultNetworkCallback(next)
				watch = next
				app.onlineDoor.onChange(next.onDoor)
				screen?.addObserver(onScreen)
			} else {
				watch = null
				app.onlineDoor.forget(before.onDoor)
				screen?.removeObserver(onScreen)
				connectivity.unregisterNetworkCallback(before)
			}
		} catch (e: RuntimeException) {
			// Android allows an app only so many of them
			LOG.warn("The phone does not tell when it is online again", e)
		}
	}

	private fun tell() {
		isDue = screen != null && !screen.currentState.isAtLeast(Lifecycle.State.STARTED)
		if (!isDue) {
			LOG.info("Back online: what was missed is asked for again")
			onBack()
		}
	}

	private inner class Watch : ConnectivityManager.NetworkCallback() {

		/** What was asked for in vain with a connection that is good does not come by asking again. */
		@Volatile
		private var isGood = app.settings.isInternetConnectionAvailable(true)

		/** The app may go online now, or by another way. */
		val onDoor: () -> Unit = { look(app.settings.isInternetConnectionAvailable(true)) }

		override fun onLost(network: Network) = look(false)

		// Also told with every change of the signal
		override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) =
			look(capabilities.isGood && app.onlineDoor.whyShut() == null)

		// A VPN that takes everything by now, and took a part before
		override fun onLinkPropertiesChanged(network: Network, links: LinkProperties) = look(isSurelyOnline(app))

		private fun look(now: Boolean) {
			val isBack = now && !isGood
			isGood = now
			if (isBack) {
				app.runInUIThread {
					if (watch === this) {
						tell()
					}
				}
			}
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(BackOnline::class.java)
	}
}
