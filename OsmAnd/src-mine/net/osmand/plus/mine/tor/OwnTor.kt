package net.osmand.plus.mine.tor

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.Network
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import net.osmand.PlatformUtil
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * The app's own Tor. It runs only while the app is to go online by it and somebody has the app on the screen, and for some minutes after that, or after the last question or the last piece of a download that
 * came by it. Else there is none of it: no process, no port, and nothing that goes out.
 *
 * One thread looks after it from the start of its process ([TorProcess]) to the end, and is the only one to speak to it. Made on the main thread. [behind]: a SOCKS server that Tor's own connections are to go by,
 * for the tests. [onThere]: told on that thread once questions can go there again.
 */
class OwnTor(private val context: Context, private val behind: String?, private val onThere: () -> Unit) : TorWay {

	private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
	private val folder by lazy { TorFolder(context) }

	override var news by mutableStateOf(TorNews(TorStage.OFF))
		private set

	private var keeper: Thread? = null

	/** Rings when there is something new for that one. */
	private val bell = Semaphore(0)

	@Volatile
	private var isChosen = false

	@Volatile
	private var isOnScreen = false

	/** When somebody last had a use for it, and when the last question went there: by the phone's clock since it was started. */
	@Volatile
	private var usedAt = LONG_AGO

	@Volatile
	private var askedAt = LONG_AGO

	/** The one that the phone is in, or null. */
	@Volatile
	private var network: Network? = null

	/** Its connections are to be others. */
	private val isOld = AtomicBoolean()

	private val isWanted: Boolean get() = isChosen && (isOnScreen || SystemClock.elapsedRealtime() - usedAt < KEPT_MILLIS)

	init {
		ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onStart(owner: LifecycleOwner) {
				isOnScreen = true
				call()
			}

			override fun onStop(owner: LifecycleOwner) {
				usedAt = SystemClock.elapsedRealtime()
				isOnScreen = false
			}
		})
	}

	override fun spot(): InetSocketAddress? = news.port.takeIf { it != 0 }?.let { InetSocketAddress(LOCAL, it) }

	override fun choose(isChosen: Boolean) {
		this.isChosen = isChosen
		call()
	}

	override fun want() {
		val now = SystemClock.elapsedRealtime()
		usedAt = now
		askedAt = now
		if (news.stage == TorStage.OFF) {
			call()
		}
	}

	override fun renew() {
		isOld.set(true)
		call()
	}

	/** There is something new: for the one who looks after it, or for somebody who begins with that. */
	private fun call() {
		synchronized(this) {
			if (keeper == null && isWanted) {
				keeper = thread(name = "mapsand-tor", isDaemon = true, block = ::keep)
			}
		}
		bell.release()
	}

	private fun keep() {
		var goes = 0
		while (true) {
			synchronized(this) {
				if (!isWanted || goes == MOST_GOES) {
					tell(TorNews(if (isWanted) TorStage.FAILED else TorStage.OFF))
					keeper = null
					return
				}
			}
			val from = SystemClock.elapsedRealtime()
			try {
				live()
				goes = 0
			} catch (e: IOException) {
				LOG.warn("Tor: has gone down", e)
				goes = if (SystemClock.elapsedRealtime() - from > LONG_LIFE_MILLIS) 1 else goes + 1
				rest(goes * PAUSE_MILLIS)
			}
		}
	}

	/** One run of it, from the start of its process to the end of that. */
	@Throws(IOException::class)
	private fun live() {
		tell(TorNews(TorStage.CONNECTS, 0))
		folder.prepare(Process.myPid(), behind)
		val watch = watchNetwork()
		val process = TorLink(context)
		try {
			process.start()
			connect().use {
				val control = TorControl(it.inputStream, it.outputStream)
				Run(control, watch != null).keep()
				tell(TorNews(TorStage.OFF))
				// Android would put another process in the place of one that ends while it is wanted
				process.leave()
				control.tell("SIGNAL SHUTDOWN")
			}
		} finally {
			// Nobody is to go there from here on
			tell(TorNews(if (isWanted) TorStage.CONNECTS else TorStage.OFF))
			if (watch != null) {
				connectivity?.unregisterNetworkCallback(watch)
			}
			process.leave()
			process.awaitEnd()
		}
	}

	/** The line to it, once it is up. */
	@Throws(IOException::class)
	private fun connect(): LocalSocket {
		val address = LocalSocketAddress(folder.socket.path, LocalSocketAddress.Namespace.FILESYSTEM)
		val from = SystemClock.elapsedRealtime()
		while (true) {
			val socket = LocalSocket()
			try {
				socket.connect(address)
				socket.soTimeout = ANSWER_MILLIS
				return socket
			} catch (e: IOException) {
				socket.close()
				if (!isWanted || SystemClock.elapsedRealtime() - from > START_MILLIS) {
					throw e
				}
			}
			Thread.sleep(START_STEP_MILLIS)
		}
	}

	/** Null if the phone does not tell of it: then it is asked each time. */
	private fun watchNetwork(): ConnectivityManager.NetworkCallback? {
		network = networkNow()
		val watch = object : ConnectivityManager.NetworkCallback() {
			override fun onAvailable(network: Network) = set(network)
			override fun onLost(network: Network) = set(null)

			private fun set(now: Network?) {
				network = now
				bell.release()
			}
		}
		return try {
			connectivity?.registerDefaultNetworkCallback(watch)
			watch
		} catch (e: RuntimeException) {
			// Android allows an app only so many of them
			LOG.warn("Tor: the phone does not tell of its network", e)
			null
		}
	}

	private fun networkNow(): Network? = try {
		connectivity?.activeNetwork
	} catch (e: RuntimeException) {
		null
	}

	private fun tell(next: TorNews) {
		val before = news
		if (next == before) {
			return
		}
		news = next
		if (next.stage != before.stage) {
			LOG.info("Tor: ${next.stage.name.lowercase()}")
		}
		if (next.port != 0 && before.port == 0) {
			onThere()
		}
	}

	/** For so long, or until the bell rings. After a sleep, of the phone or only of the app in the background, all connections are old ones. */
	private fun rest(millis: Long) {
		val from = SystemClock.elapsedRealtime()
		bell.tryAcquire(millis, TimeUnit.MILLISECONDS)
		if (SystemClock.elapsedRealtime() - from - millis > OLD_MILLIS) {
			isOld.set(true)
			// Where somebody has the app on the screen again that is told in a moment. Tor need not end before that
			val awake = SystemClock.elapsedRealtime()
			while (!isOnScreen && SystemClock.elapsedRealtime() - awake < WAKE_UP_MILLIS) {
				Thread.sleep(START_STEP_MILLIS)
			}
		}
		bell.drainPermits()
	}

	/** A Tor that runs, and what was seen of it last. [isTold]: of another network the phone tells by itself. */
	private inner class Run(private val control: TorControl, private val isTold: Boolean) {

		/** The network that it goes by; null while it has none. */
		private var taken: Network? = null

		/** When it began with the connections that it has, and when it last got on. */
		private var begunAt = 0L
		private var movedAt = 0L

		/** So many bytes have come by it. */
		private var read = 0L

		/** Until nobody has a use for it any more. */
		@Throws(IOException::class)
		fun keep() {
			control.tell("AUTHENTICATE")
			// From here on it ends with the app
			control.tell("TAKEOWNERSHIP")
			while (isWanted) {
				goOnline()
				look()
				rest(when {
					taken == null || !isOnScreen && news.stage == TorStage.READY -> LONG_STEP_MILLIS
					news.stage == TorStage.READY -> STEP_MILLIS
					else -> SHORT_STEP_MILLIS
				})
			}
		}

		/** By the network that the phone is in. Where that is another one by now, or what there is of connections is old, Tor lets go of all of them and begins anew. */
		private fun goOnline() {
			if (!isTold) {
				network = networkNow()
			}
			val now = network
			val isAnew = isOld.getAndSet(false)
			if (taken != null && (taken != now || isAnew)) {
				// Before it lets go of its port as well
				tell(TorNews(if (now == null) TorStage.OFFLINE else TorStage.CONNECTS))
				control.tell("SETCONF DisableNetwork=1")
				taken = null
			}
			if (taken == null && now != null) {
				control.tell("SETCONF DisableNetwork=0")
				taken = now
				begunAt = SystemClock.elapsedRealtime()
				movedAt = begunAt
			}
		}

		private fun look() {
			if (taken == null) {
				tell(TorNews(TorStage.OFFLINE))
				return
			}
			val told = control.ask(TOR_PHASE, TOR_LISTENERS, TOR_CIRCUIT, TOR_READ)
			val now = SystemClock.elapsedRealtime()
			val next = torNewsOf(told, askedAt > begunAt, now - movedAt > LATE_MILLIS)
			if (next.stage == TorStage.READY || next.percent != news.percent) {
				movedAt = now
			}
			if (next.stage == TorStage.READY && news.stage != TorStage.READY) {
				LOG.info("Tor: there after ${now - begunAt} ms")
			}
			tell(next)
			val sum = told[TOR_READ]?.toLongOrNull() ?: 0
			if (sum - read > BUSY_BYTES) {
				// The download of a map is one question that takes its time
				usedAt = now
			}
			read = sum
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(OwnTor::class.java)

		const val LOCAL = "127.0.0.1"
		const val LONG_AGO = Long.MIN_VALUE / 2

		/** For so long after the last one who had a use for it. */
		const val KEPT_MILLIS = 300_000L

		/** Its process is to be up by then, and to answer. */
		const val START_MILLIS = 20_000L
		const val START_STEP_MILLIS = 50L
		const val ANSWER_MILLIS = 10_000

		/** Goes one after the other that did not last, until it is left at that. */
		const val MOST_GOES = 3
		const val LONG_LIFE_MILLIS = 60_000L
		const val PAUSE_MILLIS = 1000L

		/** So often one looks how it is: while it is on its way, and else. */
		const val SHORT_STEP_MILLIS = 300L
		const val STEP_MILLIS = 5000L
		const val LONG_STEP_MILLIS = 30_000L

		/** It has not got on for so long. */
		const val LATE_MILLIS = 60_000L

		/** After a sleep of that length. The one who has the app on the screen again is there by then. */
		const val OLD_MILLIS = 180_000L
		const val WAKE_UP_MILLIS = 2000L

		/** More than comes from one look to the next if nobody asks for anything. */
		const val BUSY_BYTES = 20_000L
	}
}

/** Tor's process: it is there as long as the app is bound to it. */
private class TorLink(private val context: Context) : ServiceConnection {

	private var isBound = false

	@Volatile
	private var process: IBinder? = null

	@Throws(IOException::class)
	fun start() {
		isBound = true
		if (!context.bindService(Intent(context, TorProcess::class.java), this, Context.BIND_AUTO_CREATE)) {
			throw IOException("Android makes no process for it")
		}
	}

	fun leave() {
		if (isBound) {
			isBound = false
			context.unbindService(this)
		}
	}

	override fun onServiceConnected(name: ComponentName, service: IBinder) {
		process = service
	}

	override fun onServiceDisconnected(name: ComponentName) = Unit

	/** Two at a time cannot have the same folder. */
	fun awaitEnd() {
		val from = SystemClock.elapsedRealtime()
		while (process?.pingBinder() == true && SystemClock.elapsedRealtime() - from < END_MILLIS) {
			Thread.sleep(STEP_MILLIS)
		}
	}

	private companion object {
		const val END_MILLIS = 5000L
		const val STEP_MILLIS = 50L
	}
}
