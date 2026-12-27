package net.osmand.plus.mine.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.PlatformUtil
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity

/**
 * The search by voice, for a phone with an app that writes down what is said. Google's does, and there are some that
 * need no connection. That app listens; this one only gets the words.
 */
class VoiceSearch(private val activity: MapActivity, private val onHeard: (String) -> Unit) {

	/** Whether the phone has such an app. The microphone is not on the screen without one. */
	var isThere by mutableStateOf(false)
		private set

	private val question: Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
		.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
		.putExtra(RecognizerIntent.EXTRA_PROMPT, activity.getString(R.string.mine_search_here))
	private var launcher: ActivityResultLauncher<Intent>? = null

	fun attach() {
		launcher = activity.activityResultRegistry.register(KEY, ActivityResultContracts.StartActivityForResult()) { answer ->
			val words = answer.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
			if (answer.resultCode == Activity.RESULT_OK && !words.isNullOrEmpty()) {
				LOG.info("Voice search: ${words.length} letters heard")
				onHeard(words)
			}
		}
		isThere = question.resolveActivity(activity.packageManager) != null
	}

	fun detach() {
		launcher?.unregister()
		launcher = null
	}

	fun listen() {
		try {
			launcher?.launch(question)
		} catch (e: ActivityNotFoundException) {
			isThere = false
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(VoiceSearch::class.java)
		const val KEY = "mapsand_voice"
	}
}
