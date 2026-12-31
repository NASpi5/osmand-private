package net.osmand.plus.mine.tor

import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Process
import net.osmand.PlatformUtil
import org.torproject.jni.TorService
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tor, in a process of its own (the manifest says so) where nothing else runs. That process lives for one run: Tor cannot run twice in the same one
 * (github.com/guardianproject/tor-android/issues/207), and should it go down it does not take the app with it. The app starts it by binding to it, and speaks to it by Tor's own
 * control socket: see [OwnTor].
 */
class TorProcess : Service() {

	private val thread = Thread(::runTor, "tor")

	override fun onCreate() {
		super.onCreate()
		// Android makes another process as long as the app is bound to this
		if (hasRun.compareAndSet(false, true)) thread.start() else end()
	}

	override fun onBind(intent: Intent?): IBinder = Binder()

	/** The app has let go of it, or is gone itself. Tor knows by then, and writes down what it has learnt. */
	override fun onDestroy() {
		super.onDestroy()
		thread.join(LAST_MILLIS)
		end()
	}

	private fun runTor() {
		try {
			System.loadLibrary("tor")
			val tor = TorService()
			if (tor.createTorConfiguration() && tor.mainConfigurationSetCommandLine(arrayOf("tor", "-f", TorFolder(this).settings.path))) {
				LOG.info("Tor: has ended, with ${tor.runMain()}")
			}
		} catch (e: LinkageError) {
			LOG.error("Tor: does not run on this phone", e)
		} finally {
			end()
		}
	}

	private fun end() = Process.killProcess(Process.myPid())

	companion object {
		private val LOG = PlatformUtil.getLog(TorProcess::class.java)
		private const val LAST_MILLIS = 3000L

		private val hasRun = AtomicBoolean()

		/** Whether this process is that one: the app itself is not to be set up in it. */
		@JvmStatic
		fun isThisOne(): Boolean {
			val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Application.getProcessName() else File("/proc/self/cmdline").readText().substringBefore('\u0000')
			return name.endsWith(":tor")
		}
	}
}
