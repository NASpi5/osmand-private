package net.osmand.plus.mine.tor

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.IOException

/**
 * Where the app's own Tor has its things, for nobody else and not in Android's backups. What it has learnt of its network stays: the next start is quick by that, and the first relay on each of its ways
 * stays the same one, which is what keeps it safe.
 */
class TorFolder(context: Context) {

	private val all = File(context.noBackupFilesDir, "tor")
	private val data = File(all, "data")
	private val control = File(all, "control")

	/** What Tor reads as it starts. */
	val settings = File(all, "torrc")

	/** Where it is told what to do. */
	val socket = File(control, "socket")

	/** Before each start. [owner]: the process that it ends with. [behind]: a SOCKS server that all of its own connections are to go by, for the tests. */
	@Throws(IOException::class)
	fun prepare(owner: Int, behind: String?) {
		for (folder in listOf(all, data, control)) {
			folder.mkdirs()
			try {
				// Tor opens no socket in a folder that others may look into
				Os.chmod(folder.path, OsConstants.S_IRWXU)
			} catch (e: ErrnoException) {
				throw IOException(e)
			}
		}
		// Of a Tor that did not get to clear up
		socket.delete()
		settings.writeText(torSettings(data.path, socket.path, owner, behind))
	}
}
