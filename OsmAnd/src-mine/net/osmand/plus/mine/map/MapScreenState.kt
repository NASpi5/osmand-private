package net.osmand.plus.mine.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the map screen shows, read by the composables. */
class MapScreenState {
	var night by mutableStateOf(false)
	var barVisible by mutableStateOf(false)
	var layersVisible by mutableStateOf(false)
	var chipsVisible by mutableStateOf(false)

	/** How far down the screen the search bar and the chips reach, in pixels. Nothing is drawn by it. */
	var barFoot = 0
	var locationVisible by mutableStateOf(false)
	var directionsVisible by mutableStateOf(false)

	/** On a trip the search along its route has the place of the directions button, and all of the way that is left that of the location. */
	var routeSearchVisible by mutableStateOf(false)
	var wholeRouteVisible by mutableStateOf(false)
	/** Where the phone was, at least: the dot is on the map then, blue or grey. */
	var locationKnown by mutableStateOf(false)
	/** Where it is. */
	var locationCurrent by mutableStateOf(false)
	var followingLocation by mutableStateOf(false)
	var turnsWithPhone by mutableStateOf(false)

	/** A word under the search bar, for a moment. */
	var notice by mutableStateOf<Notice?>(null)

	/** The name of the place whose sheet is open. */
	var placeTitle by mutableStateOf<String?>(null)

	// The search on the map
	var searchTitle by mutableStateOf<String?>(null)
	var areaOffered by mutableStateOf(false)
	var searchingArea by mutableStateOf(false)
}
