# FORK.md

Private fork of OsmAnd, based on upstream branch r5.5. Not for distribution.

Remotes: origin = NASpi5/osmand-private (private), upstream = osmandapp/OsmAnd.
Upgrades: merge upstream/r5.6 and later release branches, never master.

## Files added (ours only, no merge risk)
| File | Purpose |
|---|---|
| CLAUDE.md | Project brief for Claude Code; imports AGENTS.md |
| FORK.md | This file |
| OsmAnd/src-mine/ | Our sources for the androidFull flavour, including replacements for upstream classes that need Google libraries |
| OsmAnd/src-mine/net/osmand/plus/mine/map/ | Map screen: search bar, chips, round buttons (Compose), as an OsmAnd plugin |
| OsmAnd/src-mine/net/osmand/plus/mine/search/ | Search: typo correction decisions, result pins layer |
| OsmAnd/res-mine/ | Colours and launcher icon that override upstream's under the same names (androidFull only) |
| OsmAnd/resources-mine/net/osmand/render/mapsand.render.xml | Our map style, colours only, on top of default.render.xml |
| OsmAnd/res/values/strings_mine.xml, colors_mine.xml | Our strings and colours |
| OsmAnd/mine.gradle | Our build customisations (see table below) |
| .github/workflows/mine-release.yml | Signed arm64 OpenGL release build, GitHub Release for Obtainium (manual or v* tag) |

## Upstream files touched
| File | Change | Why |
|---|---|---|
| OsmAnd/build.gradle | Last line: `apply from: 'mine.gradle'` | Hook for our build customisations. Last, so it overrides upstream's flavour settings |
| OsmAnd/AndroidManifest.xml | FileProvider authority is `${applicationId}.fileprovider` | Hard-coded net.osmand.plus clashes with OsmAnd~ and breaks sharing |
| OsmAnd/res/xml/global_settings.xml | `location_source` hidden | Play services location is gone, so the choice does nothing |
| OsmAnd/src/.../plugins/PluginsHelper.java | One line registers MapScreenPlugin | Hook for our map screen |
| OsmAnd/src/.../maphudbuttons/MapButton.java | updateVisibility asks MapScreenPlugin whether it replaces the button | Hides OsmAnd's duplicate buttons; they return when the plugin is off |
| OsmAnd/src/.../views/OsmandMapTileView.java | No frame rate cap except in battery saving; tiles load on all cores but two | The core caps by sleeping on the GL thread and misses display frames; upstream uses half the cores |
| OsmAnd/src/.../views/MapViewWithLayers.java | SYMBOLS_UPDATE_INTERVAL 2000 to 700 | Labels kept up during pans |
| OsmAnd/src/.../render/RendererRegistry.java | Registers the Mapsand style | Our map colours; MapScreenPlugin makes it the default |
| OsmAnd/src/.../search/dialogs/QuickSearchDialogFragment.java | Hooks: corrected query runs by itself, submitted search goes to the map, pins layer draws the results | Typos and pins |
| OsmAnd-java/src/.../search/core/spatial/SpatialTypoSuggestions.java | Words of 7+ letters may be two edits away | Typos like "restaraunt" |
| OsmAnd/src/.../views/AnimateDraggingMapThread.java | Ease out instead of linear for moves and zooms; no jump when a move interrupts another one | Smooth camera. Navigation-following stays linear |

These hooks reference src-mine, so only the androidFull flavour compiles.

## CI notes
- Signing: AGP injected signing properties from Actions secrets MINE_KEYSTORE_B64, MINE_KEYSTORE_PASSWORD, MINE_KEY_ALIAS. build.gradle's Jenkins signingConfig is untouched.
- versionCode: upstream versionCode * 1000 + run number, via APK_NUMBER_VERSION.
- protobuf 2.5.0 (native core) comes from protobuf's GitHub release with a pinned checksum: OsmAnd's mirror returns 404. Drop the step if upstream fixes it.
- Sibling checkouts use OSMAND_BRANCH in the workflow; bump it with each upstream release merge.

## mine.gradle contents
- merge*JniLibFolders / merge*NativeLibs depend on buildOsmAndCore and cleanupDuplicatesInCore. Upstream only hooks the core build to javaCompile, so a clean build packages the APK without libosmand.so.
- Identity: applicationId net.osmand.mapsand, app name "Mapsand~".
- Removes Play services, Play billing and Play in-app review from androidFull. Four upstream classes that need them are left out of compilation and replaced by src-mine (list `replacedByMine`). Other flavours are unaffected.

OpenGL (Version 2) needs no change: upstream already defaults to it on Android 9+ with a 64-bit core (OsmandSettings.USE_OPENGL_RENDER).
