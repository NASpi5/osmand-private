package net.osmand.plus.mine.search

import android.os.SystemClock
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.osmand.PlatformUtil
import net.osmand.plus.mine.place.Wikipedia

/**
 * A small picture in the list for each museum, theatre or pub that has one, as in Google Maps. The map has the number of the
 * place at Wikidata, which has a picture for most of them: one question is enough for fifty. It goes out once such a place
 * is on the screen, if the photos of places are switched on.
 */
class FoundPhotos(private val wikipedia: Wikipedia) {

	/** The addresses of the pictures by the numbers of the places: empty where there is none, [COMING] while they are asked for. */
	private val addresses = mutableStateMapOf<String, String>()
	private val asking = Mutex()
	private var quietUntil = 0L

	/** Whether there is a picture of the place, or may be one in a moment. */
	fun mayHave(found: FoundPlace): Boolean = numberOf(found)?.let { addresses[it] }?.isNotEmpty() == true && wikipedia.isOn

	fun addressOf(found: FoundPlace): String? = numberOf(found)?.let { addresses[it] }?.takeIf { it.isNotEmpty() && it != COMING }

	/** The row of a place has come on the screen: asks for its picture, and for those of the places after it. */
	fun ask(scope: CoroutineScope, found: FoundPlace, places: List<FoundPlace>) {
		val number = numberOf(found) ?: return
		if (number in addresses || !wikipedia.isOn) {
			return
		}
		scope.launch {
			asking.withLock {
				// The row above it may have asked for it as well
				if (number !in addresses && SystemClock.elapsedRealtime() >= quietUntil) {
					ask(places.drop(places.indexOf(found).coerceAtLeast(0)).mapNotNull(::numberOf).filter { it !in addresses }.distinct()
						.take(MOST_AT_ONCE))
				}
			}
		}
	}

	private suspend fun ask(numbers: List<String>) {
		numbers.forEach { addresses[it] = COMING }
		try {
			val pictures = wikipedia.smallPhotos(numbers)
			if (pictures == null) {
				quietUntil = SystemClock.elapsedRealtime() + QUIET_MILLIS
			} else {
				numbers.forEach { addresses[it] = pictures[it].orEmpty() }
				LOG.info("Found list: ${pictures.size} pictures for ${numbers.size} places")
			}
		} finally {
			// Nothing has come, or the map was closed meanwhile
			numbers.forEach { if (addresses[it] == COMING) addresses.remove(it) }
		}
	}

	private fun numberOf(found: FoundPlace): String? = found.place.wikidata?.ifEmpty { null }

	private companion object {
		val LOG = PlatformUtil.getLog(FoundPhotos::class.java)
		const val COMING = "coming"
		/** Wikidata takes no more numbers in one question. */
		const val MOST_AT_ONCE = 50
		const val QUIET_MILLIS = 60_000L
	}
}
