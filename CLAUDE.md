@AGENTS.md

You're working on my fork of OsmAnd (Android) on NASPi5. Read this whole brief, then carry on with task 6 (tasks 0 to 4 are done).

## Goal
A personal maps app for my Pixel 10 (GrapheneOS, no Google Play services). Keep OsmAnd's offline OSM data and routing. Give it a UI as fluid as Google Maps and as close to its layout as possible, plus proper London transit. It's for me only.

Goal since 24 Dec 2026: a new map engine, as close as possible to Google Maps in fluidity, responsiveness and features. OsmAnd's OpenGL engine draws the map as pictures on the processor and cannot get there, so MapLibre Native draws the base map instead (task 6). OsmAnd's engine stays as a fallback behind a switch.

## Hard rules
- The repo is public since 24 Dec 2026: my decision, for free GitHub Actions minutes. Everything pushed is visible to anyone at once, so nothing personal goes into code, tests, commit messages or logs: no addresses, trips, names, keys or tokens; test places are public landmarks. Never push anywhere except origin (NASpi5/osmand-private). Never open PRs or issues upstream. The code is GPLv3 and OsmAnd's UI assets are CC-BY-NC-ND: add no more changed copies of OsmAnd's layouts or icons (res-mine holds 12 from before), restyle in code instead.
- Never run Gradle, Android or NDK builds on the Pi. My guard hook blocks them; don't work around it. All builds run in GitHub Actions. Locally, use fast checks only (git diff --check, XML validation, reading code).
- No new services or containers on the Pi for this project. Don't touch anything else on the Pi.
- Ask me before installing packages on the Pi, adding dependencies, changing repo settings or visibility, or doing anything irreversible (force-push, deleting branches, tags or releases).
- When you write to me: terse, cause before fix, no em dashes. The no-em-dash rule also applies to docs and UI text.

## Layout (OsmAnd's build expects sibling folders)
~/osmand-private/
  android/   this repo: OsmAnd at branch r5.5, remotes origin (private) and upstream (osmandapp/OsmAnd)
  resources/ core/ core-legacy/ build/ tools/ misc/   only checked out in CI, not needed on the Pi

## Verified facts about OsmAnd r5.5 (don't re-derive)
- Base on upstream branch r5.5, not master. On master, the prebuilt OpenGL core is a moving "master-snapshot" pulled from builder.osmand.net (see remoteAarSnapshot in OsmAnd/build.gradle). r5.5 pins it to "5.5". Upgrades mean merging upstream/r5.6 and later release branches, never master.
- One native piece compiles on every build: buildOsmAndCore runs OsmAnd/old-ndk-build.sh, which runs ndk-build against ../../core-legacy. GitHub's Ubuntu runners include the NDK. The script exits 0 quietly if the NDK is missing, so check that lib/arm64-v8a/ in the APK really contains both native cores.
- Use upstream's .github/workflows/build-debug-apk.yml as the reference. It checks out OsmAnd into android/ with resources, core, core-legacy, build, tools and misc as siblings, uses JDK 17, and appends org.gradle.jvmargs to gradle.properties at build time. resources, core, core-legacy and build have r5.5 branches. tools and misc don't, so use their default branch.
- Build variant: assembleAndroidFullOpenglArm64Release (flavour dimensions: version, coreversion, abi). Build arm64 only, since the Pixel 10 is arm64 and it saves Actions minutes.
- versionCode is 5550 on r5.5, and build.gradle reads the env vars APK_NUMBER_VERSION and APK_VERSION_SUFFIX. Each release needs a higher versionCode: use upstream versionCode * 1000 + run number.
- Release signing in build.gradle points at OsmAnd's Jenkins key. Use our own keystore from CI secrets. Try AGP's android.injected.signing.* properties before editing their signingConfigs.
- App identity: androidFull is net.osmand.plus "OsmAnd~", which clashes with F-Droid's OsmAnd~ on my phone, so ours needs its own applicationId. Version.isFreeVersion() applies download limits only to net.osmand and net.osmand.dev. Version.isDeveloperBuild() is true when the app name contains "~", and InAppPurchaseUtils then unlocks the Full, Maps+ and Pro features. So: own ID, and a name containing "~".
- The main AndroidManifest.xml hard-codes android:authorities="net.osmand.plus.fileprovider", while the code uses getPackageName() + ".fileprovider". With a new ID it must become ${applicationId}.fileprovider. Otherwise the install fails with a provider conflict against OsmAnd~, and sharing breaks.
- build-common.gradle adds play-services-location and the Play billing client. F-Droid strips both; use their recipe (fdroiddata, metadata/net.osmand.plus.yml) as the reference.
- Upstream ships AGENTS.md. Follow it except where this brief overrides it.

## Merge-friendly rules (keep r5.6+ merges painless)
- Put new code in our own package (e.g. net.osmand.plus.mine.*), in Kotlin, with new UI in Compose and Material 3. Use OsmAnd's plugin system (OsmandPlugin: layers, widgets, menus) where it fits, and keep MapActivity edits to small hooks.
- Put our strings, colours and dimens in our own resource files (e.g. res/values/strings_mine.xml), not at the top of strings.xml as AGENTS.md asks. Upstream edits that spot constantly, so it would conflict on every merge.
- Put build customisations in a new file (e.g. OsmAnd/mine.gradle), applied by one line in OsmAnd/build.gradle.
- Keep FORK.md listing every upstream file we touched and why.
- Commit and push to origin at the end of each task. This overrides AGENTS.md's no-commit rule for this repo.

## Tasks
Do one at a time. After each one: stop, report what changed and how you verified it, list the outstanding tasks (including anything I must do by hand), and wait for my go.

0. If ~/osmand-private/android doesn't exist, create it: clone upstream r5.5 into it, rename origin to upstream, create branch main, then run: gh repo create NASpi5/osmand-private --private --source=. --remote=origin --push (the history is about 1.4 GiB, under GitHub's 2 GB push limit). Then save this brief as CLAUDE.md at the repo root with "@AGENTS.md" as its first line, add FORK.md, commit and push.
1. CI. Add a workflow that builds the unmodified app (assembleAndroidFullOpenglArm64Release):
   - triggered manually and on v* tags only (private repo, limited Actions minutes), with a Gradle cache;
   - release-signed with a new keystore kept in Actions secrets, never committed (tell me what to save in Vaultwarden);
   - versionCode as above;
   - APK attached to a GitHub Release so Obtainium can pick it up.
   Check ~/naspify/.github/workflows first and reuse its signing, release and failure-email approach. Done when a run succeeds and the APK has both native cores. Tell me if Obtainium's GitHub token needs this repo added.
2. Identity and de-Googling. Ask me for the app name (with "~") and the ID. Apply them, plus the fileprovider fix, so it installs beside F-Droid's OsmAnd~. Remove play-services-location and the billing client from our variant (Android location API only), using F-Droid's recipe as reference. Make the OpenGL engine (Version 2) the default. Done when I've installed it via Obtainium and map downloads and sharing work.
3. Google-style UI: floating search bar, category chips, a draggable bottom sheet for place details, a directions sheet with mode tabs and route cards, smooth camera animations. Same patterns as Google Maps, but our own icons, colours and type, with no Google assets or branding. Keep OsmAnd's existing screens reachable from a menu. Propose the design and the hook points before building.
4. London transit: the TfL Unified API (journey planner and live arrivals) for bus, Tube, Overground, Elizabeth line and DLR, called directly from the app with no server. Store the key as an Actions secret; ask me for it.
5. Upstream bump once r5.6 exists: merge upstream/r5.6, switch the CI checkouts to r5.6, rebuild.
6. New map engine (24 Dec 2026). MapLibre Native (GPU vector renderer, BSD, no Google code) draws the base map and owns the gestures; OsmAnd keeps search, routing, navigation and our screens. Vector tiles come from OpenFreeMap (OpenMapTiles schema, free, no key), cached on the phone, with areas saved for offline use. Our own map style in Google-like colours, light and dark. Pins, route lines and the location marker move to MapLibre layers so they stay glued to the map. A switch keeps OsmAnd's engine available. I chose this over strictly offline tiles made from OsmAnd's maps and over more patches to OsmAnd's engine.
