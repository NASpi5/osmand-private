package net.osmand.plus.mine.privacy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.RouteInfo
import android.os.Build
import android.os.SystemClock
import android.util.Patterns
import androidx.core.content.ContextCompat
import net.osmand.PlatformUtil
import net.osmand.osm.io.NetworkUtils
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.NO_NAME
import net.osmand.plus.mine.leastPatience
import net.osmand.plus.mine.tor.OtherTor
import net.osmand.plus.mine.tor.OwnTor
import net.osmand.plus.mine.tor.TorNews
import net.osmand.plus.mine.tor.TorStage
import net.osmand.plus.mine.tor.TorWay
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.net.URLStreamHandlerFactory
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** How the app goes online. */
enum class Door(val id: String) {
	/** As any app does: who is asked sees the phone's address. */
	OPEN("open"),
	/** Through Tor, which the app brings along ([OwnTor]): who is asked sees an address somewhere in the world. */
	TOR("tor"),
	/** Only while a VPN is on that takes all that goes out: who is asked sees that one's address. */
	VPN("vpn"),
	/** Not at all. */
	SHUT("shut")
}

/** Why nothing goes out just now. */
enum class NoWayOut {
	/** It could not be started. */
	NO_TOR,
	/** It is on its way. */
	TOR_STARTS,
	/** It does not get through. */
	TOR_STUCK,
	/** The phone has no network. Told only where the app is to go by Tor: else a question finds that out itself. */
	OFFLINE,
	NO_VPN,
	/** One is on, for the network at home or at work: what is not meant for there goes past it. */
	PART_VPN,
	SHUT
}

/** What the VPN does for this app that is on. */
enum class VpnCover {
	NONE,
	/** It takes some addresses only. */
	PART,
	/** It takes everything but the look-up of names, which the network that the phone is in does. */
	NO_NAMES,
	ALL
}

/** Nobody was asked: the app is not to go online as things are ([why]), or that service is switched off. */
class DoorShutException(why: NoWayOut?) : ConnectException("not to go online: ${why ?: "switched off"}")

/**
 * The one door by which all of the app goes online, OsmAnd's part of it as well. The page on privacy says how: as any app does, through Tor, only through a VPN, or not at
 * all. Tor and a VPN hide the phone's address on the internet, and nothing else: what a question says stays as it is.
 *
 * An app has two ways out, and this stands in both. Java's own connections begin at a [URL], and the door makes those ([createURLStreamHandler]), so it can give each
 * connection its proxy. To have a [ProxySelector] name one would not do: Android goes straight to the server when that proxy fails (RouteSelector.resetNextProxy).
 * The clients of OkHttp, MapLibre's and Picasso's among them, do ask a selector, and take its word for it. Where nothing is to go out they are sent to a port of this phone at
 * which nobody answers. With a VPN the whole app is bound to its network besides: once that is gone nothing goes out any more, but for the look-up of the name of a server that was
 * about to be asked at that very moment.
 *
 * What does not come by here: the phone's own download manager, which saves the pictures of OsmAnd's gallery, and web pages, in the browser or in the app. The page says so.
 * A part of OsmAnd that opens a connection of its own asks [mayConnect] first.
 *
 * It also keeps count of who was asked, and for what: see [SentLately].
 */
class OnlineDoor(private val app: OsmandApplication) : URLStreamHandlerFactory {

	private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
	private val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
	private val lock = Any()

	@Volatile
	private var chosen = Door.entries.find { it.id == preferences.getString(DOOR, null) } ?: Door.OPEN

	/** Who was asked since the app was started, and what the last questions were. */
	val sent = SentLately()

	private val listeners = CopyOnWriteArrayList<() -> Unit>()

	/** The app's own, unless the preferences name another one: that is for the tests. */
	private val tor: TorWay = preferences.getString(TOR, null)?.let(::spotOf)?.let { OtherTor(it, ::tellTor) } ?: OwnTor(app, preferences.getString(BEHIND, null), ::tellTor)

	/** How Tor is. Whoever draws it draws it anew once it is otherwise. */
	val torNews: TorNews get() = tor.news

	/** These lead to Android's own connections: they are made before the door is in place, and what is made from them stays what they are. */
	private val plain = listOf("http", "https").associateWith { URL("$it://localhost/") }

	/** What Android has there itself: it knows the proxy that a network asks for. */
	@Volatile
	private var system: ProxySelector? = ProxySelector.getDefault()

	/** Which way the clients of OkHttp go. Another one after each change. */
	@Volatile
	var selector: ProxySelector = Selector()
		private set

	/** Connections that go or went by the way chosen now, as long as somebody still has them. */
	private val handedOut: MutableSet<URLConnection> = Collections.newSetFromMap(WeakHashMap())

	@Volatile
	private var refusedAt = 0L

	/** Told, on whatever thread, when something was not asked because of the door: every few seconds at most. */
	@Volatile
	var onRefused: ((NoWayOut) -> Unit)? = null

	var door: Door
		get() = chosen
		set(value) {
			synchronized(lock) {
				if (chosen == value) {
					return
				}
				chosen = value
				preferences.edit().putString(DOOR, value.id).apply()
				settle()
				setOsmAndProxy()
			}
			LOG.info("Going online: ${value.id}")
			breakOff()
			listeners.forEach { it() }
		}

	val isOpen: Boolean get() = chosen == Door.OPEN

	/** Once, as the first thing the app does: whoever makes a connection before is not seen. */
	fun install() {
		// Android would tell every server that is not told otherwise which phone this is, and which release of Android it has
		System.setProperty("http.agent", NO_NAME)
		// Android has another one put there with each change of the network's proxy
		val watch = object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) = keepPlace()
		}
		ContextCompat.registerReceiver(app, watch, IntentFilter(android.net.Proxy.PROXY_CHANGE_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
		synchronized(lock) { settle() }
		try {
			URL.setURLStreamHandlerFactory(this)
		} catch (e: Error) {
			// There can be one only, and none is known that the app would bring along
			LOG.error("Going online: somebody else has the door", e)
		}
	}

	fun onChange(listener: () -> Unit) {
		listeners.add(listener)
	}

	fun forget(listener: () -> Unit) {
		listeners.remove(listener)
	}

	/** What is under way by the way of before, such as the download of a map: whoever wants the rest of it asks again, and that goes by the new way. */
	private fun breakOff() {
		val old = synchronized(handedOut) { handedOut.toList().also { handedOut.clear() } }
		if (old.isNotEmpty()) {
			thread(name = "mapsand-door", isDaemon = true) {
				// One that is about to begin cannot be broken off yet
				for (pause in BREAK_OFF_MILLIS) {
					Thread.sleep(pause)
					old.forEach { (it as? HttpURLConnection)?.disconnect() }
				}
			}
		}
	}

	private fun settle() {
		if (chosen != Door.VPN) {
			bindTo(null)
		}
		tor.choose(chosen == Door.TOR)
		leastPatience = if (chosen == Door.TOR) TOR_PATIENCE_MILLIS else 0
		selector = Selector()
		ProxySelector.setDefault(selector)
	}

	/** OsmAnd's settings can name a proxy, and some of its questions go there without coming by here. At the start OsmAnd itself does this. */
	private fun setOsmAndProxy() {
		if (chosen != Door.OPEN) {
			NetworkUtils.setProxy(null, 0)
		} else if (app.settings.isProxyEnabled) {
			NetworkUtils.setProxy(app.settings.PROXY_HOST.get(), app.settings.PROXY_PORT.get())
		}
	}

	private fun keepPlace() {
		if (ProxySelector.getDefault() !== selector) {
			synchronized(lock) {
				ProxySelector.getDefault().takeIf { it !is Selector }?.let { system = it }
				ProxySelector.setDefault(selector)
			}
		}
	}

	/** Why nothing goes out just now, or null if the way is free. */
	fun whyShut(): NoWayOut? = way().why

	/** The way of a question by the [door]: none for the reason [why], to [tor], or as any other. */
	private class Way(val door: Door, val why: NoWayOut? = null, val tor: InetSocketAddress? = null)

	private fun way(): Way {
		val door = chosen
		return when (door) {
			Door.OPEN -> Way(door)
			Door.TOR -> tor.spot()?.let { Way(door, tor = it) } ?: Way(door, whyNoTor())
			Door.VPN -> Way(door, whyNoVpn())
			Door.SHUT -> Way(door, NoWayOut.SHUT)
		}
	}

	/** Whether a part of OsmAnd may open a connection of its own to [host], which this door knows nothing of. What stands in the same network as the phone is not online. */
	fun mayConnect(host: String): Boolean = isNearby(host) || chosen == Door.OPEN || chosen == Door.VPN && whyShut() == null

	/** Something was wanted from online, and nobody was asked. */
	internal fun refuse(why: NoWayOut) {
		val now = SystemClock.elapsedRealtime()
		if (now - refusedAt > TELL_MILLIS || refusedAt == 0L) {
			refusedAt = now
			onRefused?.invoke(why)
		}
		if (chosen == Door.TOR) {
			tor.want()
		}
	}

	private fun whyNoTor(): NoWayOut = when (tor.news.stage) {
		TorStage.FAILED -> NoWayOut.NO_TOR
		TorStage.STUCK -> NoWayOut.TOR_STUCK
		TorStage.OFFLINE -> NoWayOut.OFFLINE
		// It may have come in this very moment
		TorStage.OFF, TorStage.CONNECTS, TorStage.READY -> NoWayOut.TOR_STARTS
	}

	/** Those who wait for a connection may ask again. */
	private fun tellTor() {
		if (chosen == Door.TOR) {
			LOG.info("Going online: Tor is there")
			listeners.forEach { it() }
		}
	}

	/** Every service sees another address from now on. If Tor does not run: another try. */
	fun renewTor() = tor.renew()

	/** What the VPN takes that is on. */
	val vpnCover: VpnCover get() = vpn()?.let(::coverOf) ?: VpnCover.NONE

	/**
	 * A VPN need not take everything: one for the network at home or at work takes what is meant for there, and Android sends the rest past it, also what an app asks that is bound to
	 * it (netd, RouteController). So it has to have a way to anywhere. Where it has none at all for one of the two kinds of addresses Android puts one in that leads nowhere.
	 */
	private fun coverOf(network: Network): VpnCover {
		val links = ask { getLinkProperties(network) } ?: return VpnCover.NONE
		return when {
			!ANYWHERE.all { takes(links.routes, it) } -> VpnCover.PART
			links.dnsServers.isEmpty() -> VpnCover.NO_NAMES
			else -> VpnCover.ALL
		}
	}

	private fun takes(routes: List<RouteInfo>, address: InetAddress): Boolean {
		val route = routes.filter { it.matches(address) }.maxByOrNull { it.destination.prefixLength } ?: return false
		// Such a one says what the VPN is to leave out
		return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || route.type != RouteInfo.RTN_THROW
	}

	/** The one that this app goes by: one can leave apps out. */
	private fun vpn(): Network? = ask { activeNetwork?.takeIf { getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true } }

	private fun <T> ask(what: ConnectivityManager.() -> T?): T? = try {
		connectivity?.what()
	} catch (e: RuntimeException) {
		LOG.warn("Going online: the phone does not say whether a VPN is on", e)
		null
	}

	private fun whyNoVpn(): NoWayOut? {
		val network = vpn() ?: return NoWayOut.NO_VPN
		return when (coverOf(network)) {
			VpnCover.NONE -> NoWayOut.NO_VPN
			VpnCover.PART -> NoWayOut.PART_VPN
			// It may have gone in the meantime
			else -> if (bindTo(network)) null else NoWayOut.NO_VPN
		}
	}

	/** From then on nothing of the app goes any other way, and nothing goes at all once that network is gone. False if that could not be had. */
	private fun bindTo(network: Network?): Boolean {
		synchronized(lock) {
			val isMeant = if (network == null) chosen != Door.VPN else chosen == Door.VPN
			if (!isMeant || connectivity == null) {
				return false
			}
			if (connectivity.boundNetworkForProcess != network) {
				connectivity.bindProcessToNetwork(network)
				// By that Android puts its own selector there, and whatever client is made next would keep that one
				keepPlace()
			}
			return connectivity.boundNetworkForProcess == network
		}
	}

	override fun createURLStreamHandler(protocol: String): URLStreamHandler? = plain[protocol]?.let { Handler(it) }

	/** Makes the connections to all servers of one kind. [own]: leads to Android's. */
	private inner class Handler(private val own: URL) : URLStreamHandler() {
		override fun openConnection(url: URL): URLConnection = open(url, null)
		override fun openConnection(url: URL, proxy: Proxy): URLConnection = open(url, proxy)
		override fun getDefaultPort(): Int = own.defaultPort

		/** [proxy]: the one that OsmAnd's settings name. */
		private fun open(url: URL, proxy: Proxy?): URLConnection {
			keepPlace()
			val same = URL(own, url.toExternalForm())
			if (isOnPhone(url.host)) {
				return if (proxy == null) same.openConnection() else same.openConnection(proxy)
			}
			val way = way()
			if (way.why != null) {
				refuse(way.why)
				throw DoorShutException(way.why)
			}
			sent.note(url)
			val connection = when {
				way.tor != null -> same.openConnection(Proxy(Proxy.Type.SOCKS, way.tor))
				proxy != null -> same.openConnection(proxy)
				else -> same.openConnection()
			}
			synchronized(handedOut) { handedOut.add(connection) }
			if (way.tor != null) {
				tor.want()
			}
			if (chosen != way.door) {
				// Another way was chosen at this very moment, and those of before are broken off already
				throw DoorShutException(whyShut())
			}
			return connection
		}
	}

	/**
	 * OkHttp uses an open connection again for a question that has the same selector. None from before a change is to be used again, so a selector is no longer
	 * like itself once there is another: a client that has kept it makes a new connection for each question from then on.
	 */
	private inner class Selector : ProxySelector() {

		override fun select(uri: URI?): List<Proxy> {
			val host = uri?.host ?: return listOf(Proxy.NO_PROXY)
			if (isOnPhone(host)) {
				return listOf(Proxy.NO_PROXY)
			}
			val way = way()
			if (way.why != null) {
				refuse(way.why)
				return listOf(DEAD_END)
			}
			sent.see(uri)
			if (way.tor != null) {
				tor.want()
				return listOf(Proxy(Proxy.Type.SOCKS, way.tor))
			}
			return system?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
		}

		override fun connectFailed(uri: URI?, address: SocketAddress?, failure: IOException?) {
			if (chosen == Door.OPEN && uri != null && address != null && failure != null) {
				system?.connectFailed(uri, address, failure)
			}
		}

		override fun equals(other: Any?): Boolean = other === this && this === selector

		override fun hashCode(): Int = System.identityHashCode(this)
	}

	companion object {
		private val LOG = PlatformUtil.getLog(OnlineDoor::class.java)

		const val PREFERENCES = "mapsand_privacy"
		private const val DOOR = "door"

		/** For the tests, both as "host:port": another Tor that the app is to go by instead of its own, and a SOCKS server that its own one is to go by. */
		private const val TOR = "tor"
		private const val BEHIND = "behind"

		/** At this port nobody answers. */
		private val DEAD_END = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9))

		/** Tor needs so long at times until it has found a way. */
		private const val TOR_PATIENCE_MILLIS = 20_000
		private const val TELL_MILLIS = 5000L

		private val BREAK_OFF_MILLIS = longArrayOf(0, 500, 3000)

		/** Addresses from all over the internet, in both of its kinds. They are only held against the routes of a VPN: nobody is asked there. */
		private val ANYWHERE: List<InetAddress> by lazy {
			listOf("5.0.0.1", "34.0.0.1", "51.0.0.1", "88.0.0.1", "104.0.0.1", "151.0.0.1", "185.0.0.1", "212.0.0.1", "2001:4860::1", "2606:4700::1", "2a01:4f8::1")
				.map(InetAddress::getByName)
		}

		/** The phone talks to itself: that is not going online. */
		private fun isOnPhone(host: String?): Boolean = host == null || host.isEmpty() || host == "localhost" || host.startsWith("127.") || host == "[::1]" || host == "::1"

		/** An address of the network at home or on a boat. A name is none: to look it up is a question already. */
		private fun isNearby(host: String): Boolean = isOnPhone(host) || Patterns.IP_ADDRESS.matcher(host).matches() &&
			InetAddress.getByName(host).run { isSiteLocalAddress || isLinkLocalAddress }

		private fun spotOf(text: String): InetSocketAddress? {
			val port = text.substringAfterLast(':', "").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
			return InetSocketAddress(text.substringBeforeLast(':'), port)
		}
	}
}
