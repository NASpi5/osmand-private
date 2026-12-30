package net.osmand.plus.mine

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

/**
 * How long something stays that goes by itself, in milliseconds: [usual], or longer for who has told Android that they need more time to read or to act.
 * [hasButtons]: there is something to tap on it.
 */
fun timeToAct(context: Context, usual: Long, hasButtons: Boolean = true): Long {
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
		return usual
	}
	val content = AccessibilityManager.FLAG_CONTENT_TEXT or if (hasButtons) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
	return context.getSystemService(AccessibilityManager::class.java)?.getRecommendedTimeoutMillis(usual.toInt(), content)?.toLong() ?: usual
}
