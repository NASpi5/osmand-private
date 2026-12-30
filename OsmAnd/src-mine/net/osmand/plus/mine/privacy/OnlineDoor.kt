package net.osmand.plus.mine.privacy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import net.osmand.PlatformUtil
import net.osmand.osm.io.NetworkUtils
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mine.NO_NAME
import net.osmand.plus.mine.leastPatience
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.net.URLStreamHandlerFactory
import java.util.concurrent.CopyOnWriteArrayList

/** How the app goes online. */
enum class Door(val id: String) {
	/** As any app does: who is asked sees the phone's address. */
	OPEN("open"),
	/** Through Tor, which the app Orbot brings along: who is asked sees an address somewhere in the world. */
	TOR("tor"),
	/** Only while a VPN is on: who is asked sees that one's address. */
	VPN("vpn"),
	/** Not at all. */
	SHUT("shut")
}

/** Why nothing goes out just now. */
enum class NoWayOut { NO_TOR, NO_VPN, SHUT }

/** Nobody was asked: the app is not to go online as things are ([why]), or that service is switched off. */
class DoorShutException(why: NoWayOut?) : ConnectException("not to go online: ${why ?: "switched off"}")

/**
 * The one door by which all of the app goes online, OsmAnd's part of it as well. The page on privacy says how: as any app does, through Tor, only through a VPN, or not at
 * all. Tor and a VPN hide the phone's address on the internet, and nothing else: what a question says stays as it is.
 *
 * An app has two ways out, and this stands in both. Java's own connections begin at a [URL], and the door makes those ([createURLStreamHandler]), so it can give each
 * connection its proxy. To have a [ProxySelector] name one would not do: Android goes straight to the server when that proxy fails (RouteSelector.resetNextProxy).
 * The clients of OkHttp, MapLibre's and Picasso's among them, do ask a selector, and take its word for it. Where nothing is to go out they are sent to a port of this phone at
 * which nobody answers. With a VPN the whole app is bound to its network besides, so that nothing slips past it at the moment that it goes.
 *
 * What does not come by here: the phone's own download manager, which saves the pictures of OsmAnd's gallery, and web pages, in the browser or in the app. The page says so.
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

	/** Where Tor listens. */
	private val tor: InetSocketAddress = preferences.getString(TOR, null)?.let(::spotOf) ?: InetSocketAddress(LOCAL, TOR_PORT)

	private val listeners = CopyOnWriteArrayList<() -> Unit>()

	/** These lead to Android's own connections: they are made before the door is in place, and what is made from them stays what they are. */
	private val plain = listOf("http", "https").associateWith { URL("$it://localhost/") }

	/** What Android has there itself: it knows the proxy that a network asks for. */
	@Volatile
	private var system: ProxySelector? = ProxySelector.getDefault()

	/** Which way the clients of OkHttp go. Another one after each change. */
	@Volatile
	var selector: ProxySelector = Selector()
		private set

	@Volatile
	private var torSeen = true
	private var torSeenAt = 0L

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

	private fun settle() {
		if (chosen != Door.VPN) {
			bindTo(null)
		}
		torSeenAt = 0
		torSeen = true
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
		val now = ProxySelector.getDefault()
		if (now !is Selector) {
			system = now
			ProxySelector.setDefault(selector)
		}
	}

	/**
	 * Why nothing goes out just now, or null if the way is free. Looks for Tor and the VPN, which takes a moment. The main thread has none to spare: there the
	 * last look at Tor counts, and a question that finds nobody fails.
	 */
	fun whyShut(): NoWayOut? = whyShut(chosen)

	private fun whyShut(door: Door): NoWayOut? = when (door) {
		Door.OPEN -> null
		Door.TOR -> if (isTorThere()) null else NoWayOut.NO_TOR
		Door.VPN -> if (isVpnOn()) null else NoWayOut.NO_VPN
		Door.SHUT -> NoWayOut.SHUT
	}

	/** Something was wanted from online, and nobody was asked. */
	internal fun refuse(why: NoWayOut) {
		val now = SystemClock.elapsedRealtime()
		if (now - refusedAt > TELL_MILLIS || refusedAt == 0L) {
			refusedAt = now
			onRefused?.invoke(why)
		}
	}

	private fun isTorThere(): Boolean {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			return torSeen
		}
		synchronized(tor) {
			val now = SystemClock.elapsedRealtime()
			if (torSeenAt == 0L || now - torSeenAt > if (torSeen) TOR_KEPT_MILLIS else NO_TOR_KEPT_MILLIS) {
				torSeen = try {
					Socket(Proxy.NO_PROXY).use { it.connect(tor, LOOK_MILLIS) }
					true
				} catch (e: IOException) {
					false
				}
				torSeenAt = SystemClock.elapsedRealtime()
			}
			return torSeen
		}
	}

	/** Whether a VPN is on that this app goes by: one can leave apps out. */
	val hasVpn: Boolean get() = vpn() != null

	private fun vpn(): Network? = try {
		connectivity?.run { activeNetwork?.takeIf { getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true } }
	} catch (e: RuntimeException) {
		LOG.warn("Going online: the phone does not say whether a VPN is on", e)
		null
	}

	private fun isVpnOn(): Boolean = vpn()?.also(::bindTo) != null

	/** From then on nothing of the app goes any other way, and nothing goes at all once that network is gone. */
	private fun bindTo(network: Network?) {
		synchronized(lock) {
			val isMeant = if (network == null) chosen != Door.VPN else chosen == Door.VPN
			if (isMeant && connectivity != null && connectivity.boundNetworkForProcess != network) {
				connectivity.bindProcessToNetwork(network)
			}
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
			val door = chosen
			val why = whyShut(door)
			if (why != null) {
				refuse(why)
				throw DoorShutException(why)
			}
			sent.note(url)
			return when {
				door == Door.TOR -> same.openConnection(Proxy(Proxy.Type.SOCKS, tor))
				proxy != null -> same.openConnection(proxy)
				else -> same.openConnection()
			}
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
			val door = chosen
			val why = whyShut(door)
			if (why != null) {
				refuse(why)
				return listOf(DEAD_END)
			}
			sent.see(uri)
			return if (door == Door.TOR) listOf(Proxy(Proxy.Type.SOCKS, tor)) else system?.select(uri).orEmpty().ifEmpty { listOf(Proxy.NO_PROXY) }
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

		/** Another place where Tor listens, as "host:port". For whoever has told Orbot so, and for the tests. */
		private const val TOR = "tor"
		private const val LOCAL = "127.0.0.1"
		private const val TOR_PORT = 9050

		/** At this port nobody answers. */
		private val DEAD_END = Proxy(Proxy.Type.HTTP, InetSocketAddress(LOCAL, 9))

		/** On the phone itself somebody is there at once, or not at all. */
		private const val LOOK_MILLIS = 400
		private const val TOR_KEPT_MILLIS = 5000L
		private const val NO_TOR_KEPT_MILLIS = 1000L

		/** Tor needs so long at times until it has found a way. */
		private const val TOR_PATIENCE_MILLIS = 20_000
		private const val TELL_MILLIS = 5000L

		/** The phone talks to itself: that is not going online. */
		private fun isOnPhone(host: String?): Boolean = host == null || host.isEmpty() || host == "localhost" || host.startsWith("127.") || host == "[::1]" || host == "::1"

		private fun spotOf(text: String): InetSocketAddress? {
			val port = text.substringAfterLast(':', "").toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
			return InetSocketAddress(text.substringBeforeLast(':'), port)
		}
	}
}
