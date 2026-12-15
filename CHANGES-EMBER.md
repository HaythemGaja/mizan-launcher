# Ember perfecting pass — mizan-launcher (Sreeb 4.0)

Fresh-eyes audit of the whole tree. Smallest correct fixes only.
No redesign, no new features. No row-order or visibility changes.
No signing keystore was added (the pinned release keystore is not
in this tree and was not touched). No emulator was started.
Nothing was committed.

Build environment used: Temurin JDK 17 (`/tmp/jdk17`), Android SDK
platform 34 + build-tools 34.0.0 (`~/Android/Sdk`), Gradle wrapper
8.7. Build was feasible on this machine and was run for real.

## Fixes applied

### 1. Wrong profile could be deleted, reset, switched to, or made Guest

- Where: `ui/SettingsActivity.kt` (profile picker flows).
- Mechanism: the Switch / Delete / Reset / Guest pickers listed
  profiles by display name and mapped the picked label back with
  `labels.indexOf(v)`. Two profiles can share one display name
  (custom names are free text), and a profile can even be named
  "None" — the Guest picker's no-guest entry. In both cases
  `indexOf` returns the first match, so tapping the second "Kids"
  deleted/reset/switched-to the first "Kids", and picking a
  profile named "None" cleared the Guest flag instead of setting
  it. Delete and Reset destroy real per-profile settings.
- Fix: new `profilePickerLabels()` helper. Duplicate names (and
  "None") gain a `(Profile N)` suffix so every label is unique
  and the index mapping is exact. All four flows use it.
- Test: none — the flow lives in the Activity layer, which the
  JVM unit harness cannot instantiate. Verified by compilation
  and lint only (see Unverified).

### 2. Poster art centre-cropped in the Compact home

- Where: `MainActivity.kt` (hero image and tile art).
- Mechanism: both used `CENTER_CROP`. Tile images and the hero
  image are 2:3 posters/icons; the tile art box (142dp x 105dp)
  and the hero are landscape, so posters lost their top and
  bottom. This broke the standing rule (poster cards portrait
  2:3, never centre-cropped) and the app's own `core/Artwork`
  rule, which had no caller in this screen. `PosterCards` and
  `IptvCards` already render `FIT_CENTER` since v3.7.
- Fix: both sites now `FIT_CENTER` (complete art, letterboxed
  on the existing panel/hero background). `core/TileLayout`'s
  stale CENTER_CROP comment corrected to match.
- Test: `artworkFitNeverCropsPortraitsIntoLandscapeFrames` pins
  the `Artwork` decision the renderers now follow. The Activity
  views themselves cannot be exercised on the JVM.

### 3. Future unlock stamps granted IPTV category grace forever

- Where: `core/IptvLocks.kt`, `stampValid`.
- Mechanism: with a positive grace window the test was
  `nowMs - stampMs < window`. A stamp dated in the future
  (device clock moved backwards) makes the difference negative,
  which is always "< window" — grace until the clock catches
  up plus the full window. `core/UnlockGrace.withinGrace`
  already rejects future stamps for the global gate; this
  per-category stamp did not.
- Fix: grace branch now also requires `nowMs >= stampMs`.
  Session mode ("every time", grace 0) unchanged.
- Test: `categoryStampRejectsFutureStamps` (in-window valid,
  exact-expiry invalid, future invalid at 5 and 30 minutes,
  session mode unchanged, decision through `isLocked`).

### 4. XML numeric character references above U+FFFF decoded to garbage

- Where: `core/IptvEpg.kt` (`xmlUnescape`), `core/Reddit.kt`
  (`RedditRss.xmlUnescape`).
- Mechanism: both appended `code.toChar()`, truncating the
  code point to 16 bits. `&#128512;` (an emoji in a programme
  or post title) became an unrelated CJK character; references
  above U+10FFFF or in the surrogate range produced lone
  surrogates instead of staying literal.
- Fix: valid scalar values (0..U+10FFFF excluding surrogates)
  decode with `appendCodePoint` / `Character.toChars`;
  anything else stays literal text (EPG) or the replacement
  character (Reddit RSS, its existing fallback).
- Test: `xmlNumericRefsDecodeAstralAndRejectInvalid`.

### 5. Streaming JSON accepted malformed and non-finite numbers

- Where: `core/IptvStream.kt`, `readNumber`.
- Mechanism: the token was handed straight to `toDouble()`, so
  `01`, `+1`, `1.`, `.5` parsed fine and `1e9999` became
  Infinity (then a saturated huge id downstream). The class
  doc promises value semantics identical to `core/JsonMini`,
  which rejects all of these. A malformed catalogue document
  must fail the endpoint and keep the old store, not ingest
  garbage.
- Fix: same grammar as JsonMini plus a finiteness check.
  Valid numbers decode identically.
- Test: `streamingNumbersMatchJsonMiniGrammar` rejects
  `01`, `+1`, `1.`, `.5`, `1e9999`, `--2`; accepts `-0.25e2`
  and `12` with exact values.

### 6. Subreddit validation accepted non-ASCII names

- Where: `core/Reddit.kt`, `isValidSubreddit`.
- Mechanism: `Char.isLetterOrDigit()` is Unicode-aware, so
  names like "café" or Arabic-Indic digits passed validation
  and were interpolated into a `reddit.com/r/<name>/...` URL
  that can never resolve.
- Fix: ASCII letters/digits/underscore only (Reddit's actual
  name rules).
- Test: `subredditNamesAreAsciiOnly`.

### 7. Four unguarded newer-API calls crashed on Android 8.0/8.1 TVs

- Where: `tvtown/HomeView.java` (`mediaAccess`),
  `tvtown/TvTools.java` (`seesPlaying`),
  `tvtown/NoirKit.java` (`face`), `tvtown/Theme.java` (`font`).
- Mechanism: minSdk is 26, but
  `NotificationManager.isNotificationListenerAccessGranted`
  needs API 27 and weighted `Typeface.create` needs API 28.
  All four call sites were unguarded, so on API 26 (and 27 for
  the typefaces) the Town home threw `NoSuchMethodError`.
  Lint reported them as NewApi errors.
- Fix: API guards with the pre-existing fallbacks — the
  `enabled_notification_listeners` secure setting on API 26
  (the same answer the API 27 call returns), and
  `Typeface.create("sans-serif", BOLD/NORMAL)` below API 28.
- Test: host verification compiles and parses all 88 Java
  sources; lint NewApi errors went from 4 to 0. Runtime on a
  real API 26 device is unverified (no emulator per orders).

### 8. Missing Spanish translations (lint errors)

- Where: new `res/values-es/strings.xml` (6 strings:
  `app_name`, `watcher_name`, `watcher_desc`,
  `launcher_access_name`, `launcher_access_desc`, `dream_desc`).
- Mechanism: `values/strings.xml` had no Spanish counterparts,
  failing lint's MissingTranslation check. Runtime already
  fell back to English; this completes the existing es locale
  (TV Town strings were already translated).
- Test: lint error count 10 -> 0; resource XML parsed by the
  host verification run.

### 9. Documentation corrections (no behavior change)

- `core/IptvEpg.inGuideWindow`: comment said retention was
  now-1h/+24h; the code keeps now-7d/+7d. Comment corrected.
- `phone-remote/PROTOCOL.md` and `core/RemoteProtocol` doc:
  `setStyle` was documented as `"clean"|"tv"|"watch"`; the
  handler accepts `"cinema"|"tv"|"clean"|"watch"` and stores
  clean/watch as Cinema (the phone client sends cinema/tv).
  Docs now say so.

## Tests added

All in `app/src/test/java/com/mizan/launcher/LauncherRegressionTest.kt`
(6 new tests, 17 -> 23 in that class):

- `categoryStampRejectsFutureStamps` (fix 3)
- `xmlNumericRefsDecodeAstralAndRejectInvalid` (fix 4)
- `streamingNumbersMatchJsonMiniGrammar` (fix 5)
- `subredditNamesAreAsciiOnly` (fix 6)
- `iptvSearchIsLocaleIndependent` (pins existing behavior:
  `IptvLogic.search` under tr-TR; passed before and after —
  Kotlin `lowercase()` is locale-invariant, so no fix needed)
- `artworkFitNeverCropsPortraitsIntoLandscapeFrames` (fix 2 rule)

Fixes 1 and 7 have no JVM-level harness (Activity views and
Android framework calls); they are pinned only by compilation,
the Java parse check, and lint. Fix 2's Activity views likewise.

## Exact test and build results (this machine)

Baseline before fixes, then after fixes:

- `./gradlew --no-daemon :app:testDebugUnitTest`
  Before: 23 tests (17 LauncherRegressionTest + 6
  SettingsRegressionTest), 0 failures.
  After: **29 tests** (23 + 6), 0 failures, 0 errors, 0 skipped.
- `cd phone-remote && ./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
  After: BUILD SUCCESSFUL. RemoteRegressionTest **5 tests**,
  0 failures. Lint **0 errors**, 29 warnings.
- `./gradlew --no-daemon :app:lintDebug`
  Before: FAILED, **10 errors**, 255 warnings (4 NewApi in
  town Java, 6 MissingTranslation).
  After: BUILD SUCCESSFUL, **0 errors**, 255 warnings.
- `./gradlew --no-daemon :app:assembleDebug`
  After: BUILD SUCCESSFUL, debug APK written (6,505,521 bytes).
  Built with the default debug signing; the pinned release
  keystore env vars were not set and no keystore exists in
  the tree.
- `python3 verification/run.py`
  Before and after: 88 Android Java sources parsed,
  **105 focus and playlist assertions passed**, SQLite
  schema/lookup/lock/profile/source/chart/next-episode/
  rollback passed, Android component registrations and
  resource XML passed, MP4/HLS/DASH fixtures decoded
  with FFmpeg.

Kotlin compile warnings unchanged in kind (pre-existing
unused-parameter and deprecation warnings); no new warnings
from the changed files beyond the pre-existing ones.

## Found, not fixed

- **M3U live channel ids use 32-bit `url.hashCode()`**
  (`core/IptvLogic.kt`, `IptvM3uStream.feed`). Two different
  playlist URLs can share an id (birthday bound: likely
  somewhere past ~50k channels, possible well before).
  Mechanism if it happens: both rows are stored (the media
  table has no unique constraint on kind/source/sid, so
  nothing is overwritten), browsing still shows both, but
  id-based lookups (`findLiveBlocking`, favorites, resume)
  resolve to the first row, so a favorite can open the wrong
  channel. M3U movies/episodes already use SHA-256 ids via
  `PlaylistMedia.id`. Not fixed here: switching live ids to
  the SHA-256 scheme changes persisted favorite identity for
  every existing M3U live favorite (the stored key embeds
  the old id; toggling would duplicate instead of remove),
  which needs a deliberate migration, not a smallest change.
  Favorite playback itself survives while the stored
  direct URL is intact.
- **TV Town hero art centre-crops to 16:9** (`ArtStage.cover`,
  `HomeView.coverImage`/`heroPicture`). Portrait posters used
  as hero art are cropped (and in the full-screen path,
  stretched) into the landscape backdrop. Left alone: this
  is upstream TV Town backdrop treatment, not the portrait
  poster-card surface the 2:3 rule governs, and changing it
  would redesign the Cinema home. The Kotlin poster cards
  (`PosterCards`, `IptvCards`, guide, Compact home after
  fix 2) all render complete.
- **`HomeStyle.isClean/isWatch/isIptv` are dead**: `normalize`
  never returns `clean`/`watch`/`iptv`, and nothing calls
  them. Harmless; removing public core functions was out of
  scope for a smallest-change pass.
- **`IptvStore.scan` slice totals** can overstate when
  excluded categories are passed with a known total (the
  doc says excluded scans count fully; the code returns the
  index total). Production reads go through
  `CatalogDatabase.page`, which counts with the same WHERE
  clause, so this affects only the legacy scan path. Left
  as documented behavior there; noted for whoever next
  touches the store.
- **TV-safety re-checked, no change needed**: nothing in the
  tree disables `launcherx`, `gms`, Play (`com.android.vending`),
  Settings, or System UI. `core/NeverList` (Speed Up) covers
  all five plus setup/Bluetooth/self; `tvtown/Cleanup.KEEP`
  covers them for close-apps; `Cleanup.SAFE`/`MAYBE` (the only
  packages `pm disable-user` can touch) contain none of them,
  and the disable path re-checks `cleanName` plus the
  TV-needs-it flag before every shell command.
  `killBackgroundProcesses` paths exclude system apps and
  self. Verified by reading every disable/kill call site.

## Unverified, plainly

- `:app:connectedDebugAndroidTest` was **not run** — starting
  an emulator was explicitly out of bounds for this pass.
  The migration/playback/settings-focus instrumented suite
  is therefore unverified here, as it was before.
- Fixes 1 and 2 (Activity view behavior) and fix 7 (API
  26/27 runtime paths) have no execution evidence beyond
  compilation, Java parsing, and lint. No device or emulator
  was available or permitted.
- Nothing was committed or pushed; there is no git checkout
  in this tree to commit to. All changes are plain files.
