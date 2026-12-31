package net.osmand.plus.mine.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.osmand.plus.mine.search.Shortcut

/** What is known of where the phone is, and how the map goes with that. */
enum class MapLocation {
	/** Nothing: the button looks for it. */
	UNKNOWN,
	/** It was somewhere a while ago, where the grey dot is. */
	PAST,
	/** The map shows another place. */
	AWAY,
	/** The map is with the phone. */
	HERE,
	/** And turns with it. */
	TURNING
}

/** What the map screen shows, read by the composables. */
class MapScreenState {
	var night by mutableStateOf(false)
	var barVisible by mutableStateOf(false)
	var layersVisible by mutableStateOf(false)
	/** No sheet lies on the map. */
	var isBare by mutableStateOf(false)
	/** The map shows more than it does by itself: lines, traffic, pictures from above. */
	var hasLayer by mutableStateOf(false)
	/** While the map is not north up, or leans back: how far it is turned. */
	var compassVisible by mutableStateOf(false)
	var turn by mutableFloatStateOf(0f)
	var chipsVisible by mutableStateOf(false)

	/** Home or work, the first of the chips. */
	var ownPlace by mutableStateOf<Shortcut?>(null)

	/** How far down the screen the search bar and the chips reach, in pixels. Nothing is drawn by it. */
	var barFoot = 0
	var locationVisible by mutableStateOf(false)
	var directionsVisible by mutableStateOf(false)

	/** On a trip the search along its route has the place of the directions button, and all of the way that is left that of the location. */
	var routeSearchVisible by mutableStateOf(false)
	var wholeRouteVisible by mutableStateOf(false)
	var location by mutableStateOf(MapLocation.UNKNOWN)

	/** A word under the search bar, for a moment. */
	var notice by mutableStateOf<Notice?>(null)

	/** The name of the place whose sheet is open. */
	var placeTitle by mutableStateOf<String?>(null)

	/** That sheet is there in place of the one of the directions. */
	var isBeside by mutableStateOf(false)

	/** That of the list of saved places which is over the map. */
	var listTitle by mutableStateOf<String?>(null)

	// The search on the map
	var searchTitle by mutableStateOf<String?>(null)
	var areaOffered by mutableStateOf(false)
	var searchingArea by mutableStateOf(false)
}
