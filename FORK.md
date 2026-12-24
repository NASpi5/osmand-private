# FORK.md

Personal fork of OsmAnd, based on upstream branch r5.5. Public on GitHub since 24 Dec 2026, for free build minutes; it is one person's app, not a product.

Remotes: origin = NASpi5/osmand-private, upstream = osmandapp/OsmAnd.

Licences: OsmAnd's code is GPLv3 and its artwork (layouts, icons) is CC-BY-NC-ND 4.0, both (c) OsmAnd BV, see LICENSE. Our own code and files are GPLv3. The four layouts and four drawables in OsmAnd/res-mine that carry an upstream name are changed copies of OsmAnd's files. The new map engine is MapLibre Native (BSD-2-Clause, (c) MapLibre contributors). Its tiles and fonts come from OpenFreeMap (tiles.openfreemap.org, OpenMapTiles schema, data (c) OpenStreetMap contributors); the map names all three in its corner.
Upgrades: merge upstream/r5.6 and later release branches, never master.

## Files added (ours only, no merge risk)
| File | Purpose |
|---|---|
| CLAUDE.md | Project brief for Claude Code; imports AGENTS.md |
| FORK.md | This file |
| PARITY.md | What Google Maps does that this app should do too, each with the check or screenshot that shows it |
| OsmAnd/src-mine/ | Our sources for the androidFull flavour, including replacements for upstream classes that need Google libraries |
| OsmAnd/src-mine/net/osmand/plus/mine/map/ | Map screen: search bar, chips, round buttons, layers sheet, account menu card (Compose), as an OsmAnd plugin. The card's "All tools" row opens OsmAnd's own drawer |
| OsmAnd/src-mine/net/osmand/plus/mine/search/ | Search: our page (SearchPage, PlaceFinder), where Home and Work are set too, results on the map and "Search this area" (MapSearch), typo correction (SearchAssist). Chips and types get pins too (TypeFinder), not OsmAnd's category overlay, which comes after every map tile. SearchPinsLayer draws the pins: PinSpace gives each a name, a pin or a dot by the room there is, PinArt is their look |
| OsmAnd/src-mine/net/osmand/plus/mine/directions/ | Other routes in grey beside the one found, for car and bicycle (OtherRoutes, which asks OsmAnd's Java router for them once the route is there), and a tap that chooses one (OtherRoutesLayer) |
| OsmAnd/src-mine/net/osmand/plus/mine/navigation/ | Navigation: turn panel with lanes at the top, trip panel at the bottom, speed limit and speed above it |
| OsmAnd/src-mine/net/osmand/plus/mine/place/ | Place sheet: its buttons (PlaceActions), which rows it shows (PlaceRows), a top that always gets the height it needs (SheetLayout), and the place a shared link means (SharedPlace) |
| OsmAnd/src-mine/net/osmand/plus/mine/engine/ | The new map engine (see its section below): MapEngine turns it on and off and puts it into a map screen, EngineHost is MapLibre's map under OsmAnd's layers and keeps the two in step, EngineCamera turns OsmAnd's zoom, centre and angle into MapLibre's and back, EngineOverlays holds what our layers have on its map (pins, routes, journeys), EngineImages draws the signs its style asks for, EnginePlacesLayer opens the map's own places on a tap |
| mine-style/make_style.py | Writes the two styles of the new map engine, light and dark, in the colours of our OsmAnd style. Run it after a change and commit what it wrote |
| OsmAnd/res-mine/raw/mapsand_light.json, mapsand_dark.json | Those styles, as MapLibre reads them. Never edited by hand: the release workflow checks that they are what make_style.py writes. Upstream's OsmAnd/.gitignore leaves out every folder named raw, so a new file here needs `git add -f` |
| OsmAnd/src-mine/net/osmand/plus/mine/transit/ | London transit: TfL journey planner client (Tfl), the journeys card in the directions sheet, for now or for a time to leave or arrive at (TransitPlanner, TransitCardUi), the chosen journey on the map (TransitLayer), live departures on station and stop sheets (Departures) |
| OsmAnd/res-mine/values, mipmap | Colours, a few words ("Your location") and launcher icon that override upstream's under the same names (androidFull only) |
| OsmAnd/res-mine/layout | Copies of upstream layouts with the same ids, restyled: place sheet, directions sheet and its buttons, OsmAnd's search page. Compare with upstream's on every merge: an id that upstream adds must be added here |
| OsmAnd/res-mine/drawable* | Our shapes, plus upstream's sheet and button backgrounds and its pin of the open place (map_pin_context_menu, red like the search pins) restyled under the same names |
| OsmAnd/resources-mine/net/osmand/render/mapsand.render.xml | Our map style on top of default.render.xml: colours, fewer icons, which icons stay while search results are on the map, and plain train lines on the transit layer |
| OsmAnd/res/values/strings_mine.xml, colors_mine.xml | Our strings and colours |
| OsmAnd/mine.gradle | Our build customisations (see table below) |
| .github/workflows/mine-release.yml | Signed arm64 OpenGL release build, GitHub Release for Obtainium (manual or v* tag); first checks the map style with mine-test/check_style.py |
| .github/workflows/mine-shots.yml, mine-test/ | Screenshots of a release in an emulator (manual), with checks of what each step should show. The run fails if a check fails, a screenshot is missing, or the APK was built from other app code than the commit the run is on |
| .github/workflows/mine-core.yml, mine-core/patches/ | Our build of the native map engine (libOsmAndCoreWithJNI.so, arm64) from OsmAnd-core with our patches, published as prerelease engine-<run> (manual) |

## Upstream files touched
| File | Change | Why |
|---|---|---|
| OsmAnd/build.gradle | Last line: `apply from: 'mine.gradle'` | Hook for our build customisations. Last, so it overrides upstream's flavour settings |
| OsmAnd/AndroidManifest.xml | FileProvider authority is `${applicationId}.fileprovider` | Hard-coded net.osmand.plus clashes with OsmAnd~ and breaks sharing |
| OsmAnd/AndroidManifest-androidFull.xml | GeoIntentActivity also opens maps.app.goo.gl and goo.gl/maps links | Google Maps share links open in the app, not in the browser |
| OsmAnd/src/.../activities/search/GeoIntentActivity.java | A short Google Maps link is followed to its long form before parsing; a linked point opens close up, as the map's place of that name when there is one nearby (mine.place.SharedPlace, which also reads the name in a Google link) | The short link holds no coordinates; OsmAnd kept the last zoom, left out the name and showed a bare point |
| OsmAnd/res/xml/global_settings.xml | `location_source` hidden | Play services location is gone, so the choice does nothing |
| OsmAnd/src/.../plugins/PluginsHelper.java | One line registers MapScreenPlugin | Hook for our map screen |
| OsmAnd/src/.../maphudbuttons/MapButton.java | updateVisibility asks MapScreenPlugin whether it replaces the button | Hides OsmAnd's duplicate buttons; they return when the plugin is off |
| OsmAnd/src/.../views/OsmandMapTileView.java | No frame rate cap except in battery saving; tiles load on all cores but two. For the new map engine (all marked "Mapsand"): the field foreignEngine with setForeignEngine and hasForeignEngine; while it is set, drawOverMap leaves OsmAnd's own map away and gives the layers onPrepareBufferImage as with OpenGL, refreshBufferImage does nothing, refreshMap and a change of size tell the engine, touches go to onForeignTouchEvent (the engine moves the map; OsmAnd keeps taps, long presses, its layers' touches and the two-finger state behind the ruler and the compass), zoom has no steps; setPlaceFromEngine, setZoomFromEngine, setRotateFromEngine and notifyMapMovedByUser let the engine tell where fingers took its map | The core caps by sleeping on the GL thread and misses display frames; upstream uses half the cores. The engine draws the map in a view of its own and has the gestures, and OsmAnd's picture of where the map is must stay the same as the engine's |
| OsmAnd/src/.../views/layers/MapVectorLayer.java | Draws no map of OsmAnd's own while the new map engine is attached | Without OpenGL this layer renders OsmAnd's map on the processor, under a map nobody would see |
| OsmAnd/src/.../activities/MapActivity.java | onDestroy leaves the shared menus, layers and map view alone when a newer map activity has them | Android destroys a closed map seconds late. Back out of the app, then open a place: the old map's onDestroy cut the new one off from its sheet (no Directions button, dead actions) |
| OsmAnd/src/.../views/MapViewWithLayers.java | SYMBOLS_UPDATE_INTERVAL 2000 to 1200; onDestroy keeps the touch detectors of a newer map activity; setupRenderingView asks MapEngine.attach first and, when the new engine takes the map, sets up OsmAnd's layers view alone | Labels keep up with pans. 700 was too often: placing them is slow. The same late onDestroy made the new map ignore touch. The one place where OsmAnd chooses what draws its map |
| OsmAnd/src/.../core/android/MapRendererContext.java | No limit on parallel map reads when the thread setting is 0 (its default); setFewIcons | Upstream reads at most two tiles at a time; icons out of the way of search results |
| OsmAnd/src/.../mapcontextmenu/builders/AmenityUIHelper.java | Skips the rows that mine.place.PlaceRows hides (check date, level, source) | Mapping data, not facts about the place; Google Maps has no such rows |
| OsmAnd/src/.../mapcontextmenu/MapContextMenuFragment.java | Buttons come from our PlaceActions; PlaceActions adds live departures on top of the details, and for a London stop puts its lines by name (from TfL) in place of the grid of route badges. White status bar with dark icons over the full sheet | Google-style button row, line badges and departure board on the place sheet; OSM names train services by codes |
| OsmAnd/src/.../mapcontextmenu/controllers/AmenityMenuController.java | getTypeStr asks mine.place.placeKind | The map lists a place's kinds by letter: the British Museum was a "Historic building" |
| OsmAnd/src/.../routepreparationmenu/MapRouteInfoMenuFragment.java | Backgrounds of the top view and of the space below the cards; a tap beside the cards asks `MapScreenPlugin.takeRouteAt` before it closes the sheet | Rounded directions sheet, white down to its buttons; a tap on a grey route takes it (the sheet's view lies over the map, which never hears of that tap) |
| OsmAnd/src/.../routepreparationmenu/MapRouteInfoMenu.java | In public transport mode: MapScreenPlugin's TfL card replaces the route cards, getRouteRect fits the TfL journey, and "Show on map" lowers the sheet over it. The left button says "Stop" only on the way, "Cancel" before. A tap on public transport rebuilds the sheet | TfL journeys around London. With no route of OsmAnd's to come in, the sheet kept the last route's card unless that route was still being worked out |
| OsmAnd/src/.../routing/RoutingHelper.java | chooseRoute: takes another route while the trip is planned | A tap on a grey route makes it the route; only OsmAnd's own route calculation could set one |
| OsmAnd/src/.../routing/TransportRoutingHelper.java | No OsmAnd transport search when TfL covers both ends | TfL plans those trips; OsmAnd's search would only cost time and battery |
| OsmAnd/src/.../settings/enums/DrivingRegion.java | UK distances in miles and yards, not miles and metres | Google Maps and the road signs use yards; "0.2 mi" beside "270 m" read as two systems |
| OsmAnd/src/net/osmand/plus/OsmandApplication.java | getDrivingRegion knows the UK by miles and yards; useOpenGlRenderer is false while the new map engine is on | It looks regions up by their units, so after the change above a phone found in London kept the region of its language (feet). Everything in OsmAnd that asks this then takes the path it has for a map without OpenGL: layers draw on a canvas over the engine's map |
| OsmAnd/src/.../utils/UiUtilities.java | Status bar icons follow the map's night mode | The map runs under a transparent status bar |
| OsmAnd/src/.../mapwidgets/WidgetsVisibilityHelper.java | Top and bottom widgets, and OsmAnd's speedometer, hidden while our navigation panels show | Same information twice otherwise |
| OsmAnd/src/.../render/RendererRegistry.java | Registers the Mapsand style | Our map colours; MapScreenPlugin makes it the default |
| OsmAnd/src/.../search/dialogs/QuickSearchDialogFragment.java | Hooks: corrected query runs by itself, submitted search goes to the map, pins layer draws the results; status bar and toolbar colours | Typos and pins; its restyled layout |
| OsmAnd-java/src/.../search/core/spatial/SpatialTypoSuggestions.java | Words of 7+ letters may be two edits away | Typos like "restaraunt" |
| OsmAnd/src/.../layers/geometry/MultiColoringGeometryWayDrawer.java | Solid route line gets a darker edge | Google-style route line; upstream only edges gradient lines |
| OsmAnd/src/.../views/AnimateDraggingMapThread.java | Ease out instead of linear for moves and zooms; no jump when a move interrupts another one; a swipe glides on as far and as long as Android's own fling (mine.map.Glide), at the finger's speed, where OsmAnd capped it at 4000 px/s for under 0.7 s; a frame asked for every 5 ms while the user's swipe or zoom plays out (MapScreenPlugin sets 8 for the rest) | Smooth camera, and no braking as the finger leaves the map; asked for every 8 ms, frames fell out of step with a 120 Hz screen. Navigation-following stays linear |
| .github/workflows/gradle-wrapper-validation.yml | Runs only when the Gradle wrapper changes | Each push cost an Actions minute |

These hooks reference src-mine, so only the androidFull flavour compiles.

MapScreenPlugin also changes defaults from our side, with no upstream edit: the map style, and the map's day or night (OsmandSettings.DAYNIGHT_MODE), which follows the phone's theme.

## CI notes
- Signing: AGP injected signing properties from Actions secrets MINE_KEYSTORE_B64, MINE_KEYSTORE_PASSWORD, MINE_KEY_ALIAS. build.gradle's Jenkins signingConfig is untouched.
- TfL: optional Actions secret TFL_APP_KEY becomes the string resource mine_tfl_key (mine.gradle). Without it the app calls TfL anonymously (about 50 requests a minute).
- Engine CI builds SWIG 4.1.1 from source (cached): Ubuntu 24.04's SWIG 4.2.0 rejects OsmAnd-core's enum constants and writes no Java wrappers (swig#2796), and SWIG before 4.1 copies return values that OsmAnd's SingleSkImage can only move.
- versionCode: upstream versionCode * 1000 + run number, via APK_NUMBER_VERSION.
- protobuf 2.5.0 (native core) comes from protobuf's GitHub release with a pinned checksum: OsmAnd's mirror returns 404. Drop the step if upstream fixes it.
- Sibling checkouts use OSMAND_BRANCH in the workflow; bump it with each upstream release merge.
- Map engine: mine-core.yml builds OsmAnd-core at CORE_COMMIT, the commit the prebuilt OsmAndCore_android 5.5 AAR was built from (AAR of 2026-12-09), with NDK r28c like the prebuilt. The APK keeps the AAR's Java side and Qt libraries and swaps only libOsmAndCoreWithJNI.so, so the build checks that ours exports every JNI function of the prebuilt one and calls the same Java callbacks. mine-release.yml packages the engine named by ENGINE_TAG (empty: the prebuilt one) and checks its build ID in the APK. On an upstream bump: set CORE_COMMIT to the commit of the new AAR, check the patches still apply, rebuild the engine, then set ENGINE_TAG.
- mine-core/patches/0001-keep-and-preload-map-tiles.patch: upstream drops every map tile that leaves the screen and loads nothing ahead. The patch keeps up to 64 recently shown tiles (current zoom, 2 levels out, 1 in, within 4 tiles of the screen) and preloads one ring of tiles around the screen once every visible tile is drawn (before engine-5 the ring competed with the visible tiles: the request queue goes by distance from the centre; before engine-8 it went ahead of the visible tiles' names and icons, which the queue loads after all map tiles). The app can set MAPSAND_TILE_KEEP and MAPSAND_TILE_RING (0 disables) before the renderer starts.
- mine-core/patches/0002-named-markers-hide-map-labels.patch: markers with a name (our search pins) take part in the label overlap test, so the map's labels and icons under them are left out, as on Google Maps. Upstream draws both, one over the other.
- Compile only: mine-release.yml with compile=true compiles the app's Kotlin and Java and stops, without the legacy core and R8: some minutes instead of 25. Nothing on the Pi can compile the app.
- Styles: the job "style" of mine-release.yml checks that OsmAnd/res-mine/raw holds what mine-style/make_style.py writes, and validates both styles against the MapLibre style specification (its validator comes from npm, so the job has no secrets and no write access). The APK check wants lib/arm64-v8a/libmaplibre.so.
- mine-core/patches/0003-new-markers-show-whole.patch: a new marker's pin shows in the same frame as its name. The engine took the mark that lets a new marker show at once (updateAfterCreated) away at the first of its two orders, the name's, so pins came up to a second after their names.

## mine.gradle contents
- merge*JniLibFolders / merge*NativeLibs depend on buildOsmAndCore and cleanupDuplicatesInCore. Upstream only hooks the core build to javaCompile, so a clean build packages the APK without libosmand.so.
- Identity: applicationId net.osmand.mapsand, app name "Mapsand~".
- String resource mine_tfl_key from the TFL_APP_KEY environment variable (empty without it).
- jniLibs folder libs-mine for androidFull, where the release workflow puts our map engine.
- The new map engine's library, for androidFull only: org.maplibre.gl:android-sdk-opengl (MapLibre Native, OpenGL ES). It brings okhttp, timber, MapLibre's GeoJSON and gestures libraries, and a newer kotlin-stdlib than the compiler's (2.2 with 2.1.20, which reads it).
- Removes Play services, Play billing and Play in-app review from androidFull. Four upstream classes that need them are left out of compilation and replaced by src-mine (list `replacedByMine`). Other flavours are unaffected.

OpenGL (Version 2) needs no change: upstream already defaults to it on Android 9+ with a 64-bit core (OsmandSettings.USE_OPENGL_RENDER).

## New map engine (task 6)
Off unless its switch in the layers sheet is on (MapEngine.ON_AT_FIRST), until it has shown that it works on the phone.

- What draws what: MapLibre's MapView is the first child of MapViewWithLayers, a surface of its own under OsmAnd's layers view. It draws the base map from OpenFreeMap's vector tiles with our style, and also what our layers hand it through EngineOverlays (search pins, the other routes, the TfL journey), so those move with the map in the same frame. Everything else of OsmAnd's (route line, location, favourites, the open place's pin, tracks) is drawn by its layers on a canvas over the map, as OsmAnd does without OpenGL.
- Who moves the map: OsmAnd changes its own picture of the map (RotatedTileBox) and refreshes; EngineHost takes the engine's camera there at the next frame of the screen. Fingers move the engine's map directly; each camera change is written back into OsmAnd's picture at once, component by component, so what OsmAnd changed in the same moment (navigation moving the map under a pinch) is not lost.
- Zoom: MapLibre's zoom is OsmAnd's minus 1, plus log2(map density / pixel ratio). OsmAnd turns the map by an angle (-180 to 180), MapLibre names the direction that is up.
- Taps: OsmAnd's own lookup of what is under a tap finds nothing in a map it did not draw. EnginePlacesLayer asks MapLibre which place shows there and looks it up in OsmAnd's maps by OpenStreetMap id (OpenFreeMap's tiles carry it: id times ten, plus 1 node, 2 way, 3 relation) or by name; without an OsmAnd map of the area the place opens with what the tile tells.
- Switching: MapEngine.setOn does what OsmAnd's own renderer setting does (setupRenderingView). OsmAnd's OpenGL engine is still started with the app, so the way back works at once. If the app dies while the engine starts, the engine is off at the next start and says so once.
- Not there yet: the tiles and the fonts of names need a connection (what was seen is cached by MapLibre); areas saved for offline use; 3D buildings and tilt; the route line, the location and the open place's pin as MapLibre layers; Android Auto, where the car's screen gets OsmAnd's map without OpenGL while the engine is on.
- Logs: lines that begin "Map engine:" (tag net.osmand), without names or places: attached, map ready, style loaded, first frame, drawn in full, camera check (how many pixels the engine's map is off OsmAnd's), moved by hand, started well, and what went wrong.
