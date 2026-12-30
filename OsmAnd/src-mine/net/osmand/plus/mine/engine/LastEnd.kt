package net.osmand.plus.mine.engine

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import net.osmand.PlatformUtil

/** How the last run of the app came to its end. Android keeps that from version 11 on. */
internal class LastEnd(private val context: Context) {

	/**
	 * It came from outside, and after the moment [since]: by hand, with an update, for want of memory, or the app ended itself to start afresh. What
	 * is left is a crash or a freeze, or nobody knows, as when the phone itself went off.
	 */
	fun isFromOutside(since: Long): Boolean {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
			return false
		}
		val last = try {
			context.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(null, 0, 1)?.firstOrNull()
		} catch (e: RuntimeException) {
			LOG.warn("Map engine: Android does not tell how the app ended", e)
			null
		} ?: return false
		return last.timestamp >= since && last.reason in FROM_OUTSIDE
	}

	private companion object {
		val LOG = PlatformUtil.getLog(LastEnd::class.java)
		val FROM_OUTSIDE = setOf(ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_LOW_MEMORY,
			ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_PERMISSION_CHANGE, ApplicationExitInfo.REASON_DEPENDENCY_DIED, ApplicationExitInfo.REASON_OTHER,
			ApplicationExitInfo.REASON_FREEZER, ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE, ApplicationExitInfo.REASON_PACKAGE_UPDATED)
	}
}
