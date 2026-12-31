package net.osmand.plus.mine.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.plus.mine.directions.RouteStep
import net.osmand.plus.mine.traffic.Load
import net.osmand.router.TurnType

/** What the screen of a trip shows, read by its composables. */
class NavigationState {
	var shown by mutableStateOf(false)
	var night by mutableStateOf(false)

	/** Places along the route are looked at: their list lies where the rest of the trip stands. */
	var searching by mutableStateOf(false)

	// The next turn

	/** Another one with each route: the card then begins with the next turn again. */
	var route by mutableIntStateOf(0)
	var turn by mutableStateOf<TurnType?>(null)
	/** Which of the turns of the route it is. */
	var index by mutableIntStateOf(-1)
	/** No turn but the end of the way. */
	var isEnd by mutableStateOf(false)
	/** OsmAnd's lane values for the next turn, null when there are none or the turn is far. */
	var lanes by mutableStateOf<IntArray?>(null)
	var leftSide by mutableStateOf(false)
	var distance by mutableStateOf("")
	var street by mutableStateOf("")
	/** Why nobody can say how far it is to there: it is not known where the phone is, or there is no way from there yet. Null when it is known. */
	var waiting by mutableStateOf<String?>(null)
	/** What comes right after it. */
	var then by mutableStateOf<Then?>(null)

	/** A turn, or the end of the way if [turn] is null. */
	data class Then(val turn: TurnType?)

	/** The turns after the next one, and which of them somebody looks at. */
	var later by mutableStateOf(emptyList<RouteStep>())
	var looked by mutableStateOf<Int?>(null)

	// The rest of the trip

	var metresLeft by mutableIntStateOf(0)
	var timeLeft by mutableStateOf("")
	/** How full the way ahead is; null where nobody knows. */
	var load by mutableStateOf<Load?>(null)
	/** When one is there. Empty where nobody knows. */
	var arrival by mutableStateOf("")
	/** What stands under the time: how far it still is, and [arrival]. Or where a ride leads to. */
	var about by mutableStateOf("")
	/** The next stop on the way, by its name; that can be empty. Null without one. */
	var stop by mutableStateOf<String?>(null)
	var said by mutableStateOf(Said.ALL)

	/** The three ways to have the voice are there to choose from. */
	var choosingVoice by mutableStateOf(false)
	/** Whether the trip is to end, or only its next stop is to be left out. */
	var asking by mutableStateOf(false)
	/** The map is not with the phone: somebody has moved it, or it shows something. */
	var isAway by mutableStateOf(false)

	// The speed

	/** Current speed without its unit; empty on foot, and when the location has none. */
	var speed by mutableStateOf("")
	var speedUnit by mutableStateOf("")
	/** The road's limit without its unit; null when unknown, when there is none, and for all but cars. */
	var limit by mutableStateOf<String?>(null)
	var speeding by mutableStateOf(Speeding.NO)
	var americanSigns by mutableStateOf(false)

	/** Whether the limit is passed, and whether by much. */
	enum class Speeding { NO, SOME, MUCH }
}
