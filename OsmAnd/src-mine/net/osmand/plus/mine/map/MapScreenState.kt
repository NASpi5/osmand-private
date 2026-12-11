package net.osmand.plus.mine.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the map screen shows. Written by [MapScreen], read by the composables. */
class MapScreenState {
	var night by mutableStateOf(false)
	var barVisible by mutableStateOf(false)
	var chipsVisible by mutableStateOf(false)
	var locationVisible by mutableStateOf(false)
	var directionsVisible by mutableStateOf(false)
	var locationKnown by mutableStateOf(false)
	var followingLocation by mutableStateOf(false)
	var category by mutableStateOf<MapCategory?>(null)
}
