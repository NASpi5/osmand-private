# FORK.md

Private fork of OsmAnd, based on upstream branch r5.5. Not for distribution.

Remotes: origin = NASpi5/osmand-private (private), upstream = osmandapp/OsmAnd.
Upgrades: merge upstream/r5.6 and later release branches, never master.

## Files added (ours only, no merge risk)
| File | Purpose |
|---|---|
| CLAUDE.md | Project brief for Claude Code; imports AGENTS.md |
| FORK.md | This file |
| OsmAnd/mine.gradle | Our build customisations (see table below) |
| .github/workflows/mine-release.yml | Signed arm64 OpenGL release build, GitHub Release for Obtainium (manual or v* tag) |

## Upstream files touched
| File | Change | Why |
|---|---|---|
| OsmAnd/build.gradle | One line after `apply from: 'build-common.gradle'`: `apply from: 'mine.gradle'` | Hook for our build customisations |

## CI notes
- Signing: AGP injected signing properties from Actions secrets MINE_KEYSTORE_B64, MINE_KEYSTORE_PASSWORD, MINE_KEY_ALIAS. build.gradle's Jenkins signingConfig is untouched.
- versionCode: upstream versionCode * 1000 + run number, via APK_NUMBER_VERSION.
- Sibling checkouts use OSMAND_BRANCH in the workflow; bump it with each upstream release merge.

## mine.gradle contents
- merge*JniLibFolders / merge*NativeLibs depend on buildOsmAndCore and cleanupDuplicatesInCore. Upstream only hooks the core build to javaCompile, so a clean build packages the APK without libosmand.so.
