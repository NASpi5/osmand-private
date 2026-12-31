package net.osmand.plus.mine.tor

import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * A Tor that somebody else runs, at a place that the preferences name; the tests have one. It comes and goes without a word to the app, so it is looked for: before a question, unless that was done a moment
 * ago, and for a while where it was missed. That takes a moment, which the main thread does not have: there the last look counts. [onThere]: told on whatever thread once it is there again.
 */
class OtherTor(private val place: InetSocketAddress, private val onThere: () -> Unit) : TorWay {

	private val there = TorNews(TorStage.READY, port = place.port)

	override var news by mutableStateOf(there)
		private set

	@Volatile
	private var isChosen = false
	private var seenAt = 0L
	private val isLookingOut = AtomicBoolean()

	override fun spot(): InetSocketAddress? {
		if (Looper.myLooper() == Looper.getMainLooper()) want() else look()
		return place.takeIf { news === there }
	}

	override fun choose(isChosen: Boolean) {
		synchronized(this) {
			this.isChosen = isChosen
			seenAt = 0
			news = there
		}
	}

	override fun want() {
		if (news !== there) {
			lookOut()
		}
	}

	override fun renew() = want()

	@Synchronized
	private fun look() {
		if (seenAt == 0L || SystemClock.elapsedRealtime() - seenAt > if (news === there) KEPT_MILLIS else GONE_KEPT_MILLIS) {
			news = try {
				Socket(Proxy.NO_PROXY).use { it.connect(place, LOOK_MILLIS) }
				there
			} catch (e: IOException) {
				TorNews(TorStage.FAILED)
			}
			seenAt = SystemClock.elapsedRealtime()
		}
	}

	/** Until it is there. After ten minutes the next one who misses it begins anew. */
	private fun lookOut() {
		if (!isChosen || !isLookingOut.compareAndSet(false, true)) {
			return
		}
		thread(name = "mapsand-tor", isDaemon = true) {
			val began = SystemClock.elapsedRealtime()
			while (isChosen && spot() == null && SystemClock.elapsedRealtime() - began < LOOK_OUT_MILLIS) {
				Thread.sleep(LOOK_OUT_STEP_MILLIS)
			}
			isLookingOut.set(false)
			if (isChosen && news === there) {
				onThere()
			}
		}
	}

	private companion object {
		/** Near by somebody answers at once, or is not there. */
		const val LOOK_MILLIS = 400
		const val KEPT_MILLIS = 5000L
		const val GONE_KEPT_MILLIS = 1000L
		const val LOOK_OUT_MILLIS = 600_000L
		const val LOOK_OUT_STEP_MILLIS = 2000L
	}
}
