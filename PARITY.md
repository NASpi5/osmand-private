# Parity with Google Maps

What Google Maps does that this app should do too. An item is ticked only with evidence that it works:

- `step: check` is a check of the Screenshots workflow (mine-test/steps.py), listed as PASS or FAIL in the run's checks.txt and summary. The run fails if one of them fails;
- `name.png` is a screenshot of that run;
- a commit stands where a screenshot cannot show the behaviour.

Ticked on 24 Dec 2026 from the Screenshots runs of build 51653375008 (commit b9ebaf2464): run 51655933358 did every regular step with the new map engine off, and all its 81 checks passed; the engine's items are from runs 51655880659 and 51655908056, the steps on the engine's map. Two items were ticked later that day from the runs of build 51662066186 (commit 3e2e15b59c): the saved places and TfL's colours, both from run 51664095275, steps on the engine's map; run 51664121793 did every regular step of that build with the engine off, and all its 81 checks passed. The lines on the dark map were ticked from run 51673178203 of build 51669400560, which is v5.5.0-59 (commit d418bfd833); of that build, run 51671515567 did every regular step with the engine off, and all its 81 checks passed. Since 25 Dec 2026 the new engine is the map from the first start: its first item and the gestures were ticked that day from the runs of build 51790238992, which is v5.5.0-83 (commit e4d1640d58). Run 51792321122 did every regular step on the engine's map, and all its 111 checks passed; run 51792333599 did the engine's further steps and run 51792345760 the old engine's, each with no check failed but the one that says not every step was run. Six more items were ticked that day from the runs of build 51834987285, which is v5.5.0-87 (commit 0a4358ee22): the numbers of the layers sheet, the pin on a leaning map, the arrows of one-way streets, the numbers of junctions, the summits and the search of an area after a zoom. Run 51836823747 did every regular step on the engine's map, and all its 113 checks passed; run 51836854645 did the engine's further steps and run 51836872504 the old engine's, each with no check failed but the one that says not every step was run. An item that is still open has no check that ran in them.

## Map
- [x] Search bar over the map, category chips below it, round buttons for layers, location and directions. `map: search bar`, `map: category chips`, `map: buttons for layers, location, directions and menu`, map.png
- [x] The map stays under the finger. `drag: the map stays under the finger`
- [x] The map glides on after a swipe and slows down like an Android list. `drag: the map glides on after the finger has left`, after-fling-settled.png, ce621e6a23, 4c00e34a27
- [x] Two fingers zoom in and out, a double tap zooms in. `zoom: two fingers apart zoom in`, `zoom: two fingers together zoom out`, `zoom: a double tap zooms in`, zoomed-in.png, zoomed-out.png, double-tap.png
- [x] No empty map where a swipe or a zoom ends: tiles stay in memory and the ring around the screen loads ahead. `drag: map drawn where it came to rest`, `zoom: map drawn close up`, `zoom: map drawn from further off`, 1daa378f9c, cb60f6abfb
- [x] Names and icons appear as their tiles arrive, not once the last tile is there. `map: labels placed while tiles still load`, 78b4b6b80d
- [ ] Moving the map does not wait for the app's other work: frames are requested on a thread of their own. 7a84e02910
- [x] The location button brings the map back to where I am. `drag: the location button brings the map back`, back-to-location.png
- [x] A long press drops a pin and opens its sheet, and the phone answers it with a tick. `dropped pin: a long press opens the sheet of that spot`, `dropped pin: a red pin where the finger was`, dropped-pin.png, 72f36bec8f
- [x] Dark map and panels with the phone's dark theme. `map: dark with the phone`, `map: light again`, map-night.png
- [x] Layers sheet with public transport, cycling and 3D buildings; Tube and rail lines in their own colours. `menu: layers sheet`, `menu: Tube and rail lines in their colours`, layers.png, transit-map.png
- [x] The round button in the search bar opens a card: saved places, offline maps, settings. `menu: menu card`, menu.png
- [x] Distances in miles and yards, speed in miles an hour. `place: distance in yards or miles`, `directions: distances in yards and miles`, `directions: speed in miles an hour`, df1d259c2c

## New map engine
On from the first start; its switch in the layers sheet goes back to OsmAnd's own renderer. Its checks are those of a Screenshots run of all steps, which runs on its map from the first start on, and of two runs with steps asked for by name: the engine's further steps (leave, tilt, gestures, poi, areas, retry, transit early, rest, trip, junction), and "old engine" followed by the steps to run on OsmAnd's map. A run of chosen steps is marked failed, as every such run, and its checks.txt has the evidence.
- [x] MapLibre draws the map from vector tiles from the app's first start on, with no switch turned. Its switch in the layers sheet shows it on, and goes back to OsmAnd's own map at once and for the starts after. `first run: the new map engine has the map from the first start`, `engine: the engine starts with the app`, `engine: the engine gets through its start`, `engine: its switch in the layers sheet shows it on`, `engine: its map is drawn`, `old engine: the switch in the layers sheet turns the new engine off`, `old engine: the map changes hands at once`, `old engine: OsmAnd's own map is drawn after a new start, and the new engine stays off`, engine-switch.png, engine-map.png, old-engine-switch.png, old-engine-map.png
- [x] The engine's map is where OsmAnd has the map, to the pixel: what OsmAnd draws over it sits on it. `engine: its map is where OsmAnd has the map`, `engine: the location stays on the engine's map`
- [x] Fingers move the engine's map itself, with no detour through OsmAnd. `engine: the engine moves the map under the finger`, and the drag and zoom steps after it
- [x] The location, the pin of an open place, search pins, the route with its ends and the arrows at its turns are drawn by the engine with the map. `engine: the engine draws the location`, `dropped pin: the pin is the engine's`, `directions: the engine draws the route`, `directions: the engine draws where the route ends`, `directions: the engine draws the arrows at the turns`
- [x] The map is on the screen while the app still starts, with OsmAnd's layers over it, which take the fingers: the engine does not wait for OsmAnd's own maps and its OpenGL core. Step "engine": `engine: the engine's map does not wait for the app's start`
- [x] The map goes dark with the phone at once, also when nothing else refreshes it. Step "map" after "engine": `map: the engine's map goes dark with the phone at once`
- [x] While fingers move the map, OsmAnd's widgets and buttons are set some times a second and not at every frame, the terrain layer does not look for tiles it cannot have, and the regions of downloaded maps are sorted once and not at every frame: less work between two frames. Step "engine": `engine: OsmAnd's widgets are asked ten times a second at most`; the engine's log of costs has OsmAnd's layers at 1.2 ms a round in the middle of 33 moves (run 51693243439) where it had 2.3 ms (run 51682649476), the regions' layer at 0.1 ms at most where it had 3 to 10 ms
- [x] The same while OsmAnd moves the map itself (a trip that is followed, a flight to a place): its widgets and buttons are set some times a second, and once more after the map has stopped. Step "drag" after "engine": `drag: OsmAnd's widgets are asked ten times a second at most on the way back`
- [x] The layers sheet tells in numbers how smooth the engine's map was in the last move on this phone: its frames a second, those of the screen, and the longest a move waited for its frame. "Copy details" below it copies the same in full for tuning: the phone, its graphics chip, its screen and the last twelve moves, and nothing of where the map was. Step "engine": `engine: the layers sheet tells how the last move went`, `engine: the layers sheet copies the engine's numbers`, engine-move.png
- [x] While the map moves by hand, glides on or flies to a place, it asks the display for the most frames a second it has (120 on a Pixel), and for nothing at rest or while it only follows a trip. Step "drag" after "engine": `drag: the map asks the display for its most frames a second while it moves` (an emulator's display has 60 and no more: on the phone the "Last move" line of the layers sheet tells what came of it)
- [x] Saved places are part of the map: the engine draws their signs, so they stay on their places while fingers move it. Step "home" after "engine": `home: the engine draws the sign of the saved place`, home.png
- [x] The map's own places open on a tap. Step "poi": `poi: a tap on it opens that place`, `poi: the sheet has the place's name`, poi.png
- [x] The map glides on after a swipe as an Android list does, and OsmAnd's own moves of the map go a step a frame. `drag: the engine's map glides as a list does`, `drag: the engine moves the map back, a step a frame`
- [x] The map leans back with standing buildings while a trip is followed, and is level again after. `directions: the engine's map leans back to follow the trip`, `directions: the engine's map is level again`, navigation-later.png
- [x] Two fingers lean the map back and set it level, the compass sets it level too, and a long press on a leaning map drops its pin under the finger: a pin that stands upright and takes a tap on its head, which leaves the place's sheet open as in Google Maps. Step "tilt": `tilt: two fingers lean the map back`, `tilt: its pin is where the finger was`, `tilt: a tap on the head of its pin is a tap on the pin`, `tilt: and set it level again`, `tilt: a tap on the compass sets it level`, tilted.png, tilted-pin.png
- [x] One finger zooms too: after a tap, a drag down zooms in and a drag up zooms out, by a level for each 75 dp of the way, as MapLibre's map for iOS does (its map for Android gives a third of that). A tap with two fingers zooms out by a level. Two fingers that go round each other turn the map, as far one way round as the other; the compass shows then, and a tap on it sets north up again. Step "gestures": `gestures: a tap and a drag down with one finger zoom in, a level for each 75 dp`, `gestures: and a drag up zooms out as far`, `gestures: a tap with two fingers zooms out by a level`, `gestures: two fingers that go round each other turn the map`, `gestures: and the compass shows, which it does not while north is up`, `gestures: a tap on the compass sets north up again`, `gestures: and turn it as far the other way round`, one-finger.png, turned.png, turned-north.png
- [x] One-way streets carry small arrows along them from close up, as in Google Maps: not on motorways, not in tunnels, and under every name. Step "gestures": `gestures: one-way streets carry their arrows close up`, one-finger.png
- [x] The junctions of motorways and trunk roads carry their numbers, white on a dark sign, as the signs along the road do. Step "junction": `junction: motorway junctions carry their numbers`, junction.png
- [x] The summits of mountains carry a green sign and their name, the highest of each stretch of country from further out, and can be tapped like any place. Step "junction": `junction: mountain summits carry their sign`, `junction: a tap on a summit opens it`, peak.png
- [x] A finger that slides a little as it taps has tapped, as on any Android screen: under 8 dp of its way the map is not dragged, and a second tap that slides is still a double tap that zooms in. `gestures: a tap that slides a little does not drag the map`, `gestures: a double tap whose second tap slides a little zooms in all the same`
- [x] The map comes back as it was left, from the home screen and from a new start. Step "leave": `leave: the map is as it was left`, `leave: a start shows the map where it was left`
- [x] Public transport lines each in its own colour, from OsmAnd's maps, and single stops from close up only. Step "menu" after "engine": `menu: Tube and rail lines in their colours`, `menu: lines that OsmAnd's maps give a colour`, `menu: no crowd of single stops from this far`, transit-map.png
- [x] London's lines are in TfL's own colours, the Bakerloo line brown and the Piccadilly line dark blue. Step "menu" after "engine": `menu: London's lines in TfL's own colours`, transit-map.png
- [x] Lines that share rails lie side by side, as on a map of the Tube: the Circle line beside the District line, which hid it. Step "menu" after "engine": `menu: lines that share rails lie side by side`, transit-map.png
- [x] On the dark map the lines are where they were, the dark ones in a lighter colour. Step "menu" after "engine": `menu: the lines keep their colours on the dark map`, transit-night.png
- [x] Areas saved for use without a connection, from the menu, down to their streets. Step "areas": `areas: the area on the screen is saved`, `areas: the saved area shows its houses without a connection`, areas-saved.png, areas-offline.png
- [x] Where the map has a part that it cannot draw without a connection, the map screen says so under the search bar, and no longer once the connection is back. Step "areas": `areas: the map says that a part of it is missing without a connection`, `areas: and leaves the button for the layers free`, `areas: and no longer once the connection is back`, areas-missing.png
- [x] A part of the map whose tiles could not be fetched comes by itself once the connection works again, with no move of the map, and the map says so meanwhile. Step "retry" after "engine": `retry: a request that fails is made again`, `retry: the map says that a part of it is missing meanwhile`, `retry: which has no houses`, `retry: and gets them by itself once requests go through`, retry-through.png
- [ ] The signs of a town's places are ready before the map needs them: a start draws them ahead, on a thread of their own, so the first zoom into a town does not wait for them. Step "leave": `leave: a start draws the map's signs ahead of need`
- [ ] A frame of a town's map is some hundred drawings for the graphics chip, where the signs of a city centre alone were thousands. Step "drag" after "engine": `drag: a frame of a town's map is some hundred drawings`
- [ ] Two fingers zoom however slowly they go, and zoom and turn the map in one go. Step "gestures": `gestures: two fingers that go apart slowly zoom the map`, `gestures: two fingers zoom and turn the map in one go`, zoomed-and-turned.png
- [ ] On a trip the map goes after the location fix by fix, with no step that sprints, and turns with the way of travel. A trial drive, asked for in the layers sheet, shows it without leaving the room. Step "trip": `trip: the trial drive begins with the trip`, `trip: the map went after the location fix by fix`, `trip: no step of the map sprints`, `trip: the map turns with the way of travel`, `trip: the trial drive ends by itself`, trip.png, trip-later.png
- [ ] A trip tells what it cost: what the engine's frames took and how many took longer than a frame of the screen, and which of the app's threads were busy. The copied details carry it, so one drive with the phone says where a map that stutters loses its time. Step "trip": `trip: a trip tells what its frames cost and which threads were busy`
- [ ] A second tap on the location button turns the map with the phone and leans it back, a third sets it north up and level, and a drag ends it and leaves the map as it lies. Step "tilt": `tilt: a tap on the location button of a map at the location turns it with the phone`, `tilt: one more tap sets it north up and level`, `tilt: a drag ends the turning with the phone and leaves the map as it is`, with-phone.png
- [ ] During a trip the map keeps its lean while a finger looks around, the location's icon points up the screen while the map turns under it, and the zoom of the speed drifts to its new level. 4b0ae7652a, 85b2a6c7a0, f85fa76346
- [ ] A turn by two fingers ends where they leave the map, and with the compass the map follows the phone evenly. 5f0b5494d7, 930cfb2cdc
- [ ] A finger that stops the map as it glides or flies is no tap on what lies under it. a73705cd5a
- [ ] The compass answers a tap as the finger lifts. 717b285cc0
- [ ] The names of towns and countries answer a tap, and so do signs without a name. f186a85fc3
- [ ] A part of the map that waited for the connection comes as soon as the phone says that the connection works again. cd38558ab2

## Search
- [x] Before anything is typed: Home, Work and the places looked at before. `home: home and work on the search page`, `search: places looked at before`, search-empty.png
- [x] Home and Work are set by choosing a place, then one tap opens them. `home: the place chosen is home`, `home: Home opens its place`, home.png
- [x] Results while typing, also for a misspelt name. `search: a misspelt name finds the places`, search-typo.png
- [x] The search key puts the places on the map as pins with names; the map's own labels make room for them. `search: pins with names on the map`, `search: pins still there with the map's labels`, search-pins-later.png, fbba2f8e31
- [x] "Search this area" once the map has moved, by a drag or by a zoom. `search: offer to search this area`, `search: pins of this area`, `chip: a zoom by hand offers to search the new area`, search-area.png
- [x] Back from the map finds the list as it was; the cross clears the pins. `search: back to the list of results as it was`, `search: pins cleared`, search-again.png, search-cleared.png
- [x] An address, or a place's full name, opens the place itself at once. `address: its place opens at once`, address-place.png
- [x] A chip shows the places of its kind in view. `chip: pins on the cafes in view`, chip.png
- [x] A tap on a pin opens its place. `chip: a tap on a pin opens its place`, chip-place.png

## Place sheet
- [x] Name, kind, opening hours, distance, and buttons for directions, saving, website and sharing. `place: its opening hours`, `place: buttons for directions, saving, website and sharing`, place.png
- [x] The sheet comes up with the finger and shows more. `place: the sheet comes up with the finger`, `place: more about the place`, place-full.png
- [x] A red pin marks the open place. `address: a red pin on it`, address-place.png
- [x] A station's sheet has its lines, live departures and Directions. `station: the station's lines`, `station: live departures`, `station: Directions on the station's sheet`, station-sheet.png, departures.png

## Directions and navigation
- [x] Tabs for driving, cycling, walking and public transport; a card with the route's time, distance and arrival. `directions: modes: driving, cycling, walking, public transport`, `directions: the route's time and distance`, directions.png
- [x] The route is drawn on the map above the sheet. `directions: the route on the map`, directions.png
- [x] Other routes in grey beside the best one, by car and bicycle; a tap on one takes it. `other routes: grey routes beside the best one`, `other routes: a tap on a grey route takes it`, other-routes.png, other-route-taken.png
- [x] Start leads into navigation: next turn and its street at the top; time left, distance and arrival at the bottom; speed. `directions: navigation starts`, `directions: next turn and its street, time left and arrival`, `directions: the route ahead on the map`, navigation.png
- [x] Directions to another place while a route is planned open the directions to that place, and ask nothing. `transit early: Directions asks nothing about a route planned before` (a chosen-steps run, after `transit`)
- [x] Stop leads back to the map and its search bar. `directions: navigation stops, the search bar is back`, navigation-stopped.png

## Public transport
- [x] Journeys with their times, walks and lines, from TfL. `transit: TfL's journeys with their times`, `transit: the lines to take`, transit.png
- [x] Leave now, depart at or arrive by a time. `transit: leave now, depart at or arrive by`, `transit: journeys that arrive by the chosen time`, transit-time.png, transit-arrive.png
- [x] A journey opens into its legs: walk, line, direction, stops. `transit: a journey opens into its legs`, transit-legs.png
- [x] The journey is drawn on the map in its lines' colours. `transit: its lines show on the map`, transit-on-map.png

## Shared links
- [x] geo: links open on their spot, or as the place they name. `geo link: the map of the link`, `place: a shared place opens as the map's own place`, geo.png, place.png
- [x] Google Maps links open as the place, long ones and short ones (goo.gl/maps, maps.app.goo.gl). `google link: a Google Maps link opens the museum`, `google link: a short Google Maps link opens its place`, google-link.png, google-short-link.png, f4d71c9f05
- [ ] A link opens its place while the app is not running too, as soon as the maps are open and not after the whole of the app's start. `google link: a link opens its place with the app not running`, google-link-cold.png

## Deferred
- Photos, reviews, popular times and Street View: Google's own data, with no open source for it.
- Live traffic on the map and in driving times: the same, and routes are worked out on the phone without a connection.
- 120 frames a second on the Pixel: the emulator draws in software, at about one frame a second, so only the phone can show it.
