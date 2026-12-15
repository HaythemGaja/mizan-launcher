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

---

# Second fresh-eyes pass (appended)

Same rules as the first pass: smallest correct fixes, no
redesign, no new features, no row-order/visibility changes,
no commit/push, no emulator, no keystore added. The first
pass's fixes were read and not redone; everything below is
new. One first-pass fix (item 1, picker labels) turned out
to have a residual hole, closed as fix S1 below.

## Fixes applied (second pass)

### S1. Picker labels could still collide for names ending "(Profile N)"

- Where: `ui/SettingsActivity.kt` (`profilePickerLabels`),
  now delegating to new pure `core/ProfileNames.pickerLabels`.
- Mechanism: the first-pass helper suffixed duplicate names
  with `(Profile N)` once. A third profile literally named
  to match a generated suffix still collided: profiles
  "Kids", "Kids", "Kids (Profile 1)" produced two labels
  reading "Kids (Profile 1)", and `indexOf` mapped the tap
  back to the first — wrong profile switched/deleted/
  reset/Guest-flagged. Same shape with a profile named
  "None (Profile 1)" beside one named "None".
- Fix: the suffix loop now runs until the label is unused
  (appending `(Profile N)` again), so labels are unique for
  any name set. Extracted to `ProfileNames.pickerLabels`
  so the rule is JVM-testable; SettingsActivity delegates.
- Test: `pickerLabelsStayUniqueForCraftedNames`.

### S2. Home Movies/Series cards hardcoded the Xtream source and dropped direct URLs

- Where: `core/IptvLogic.kt`, `homeRows` and
  `homeRowsSliced` (Movies and Series card construction).
- Mechanism: both built cards with `SRC_XTREAM` and an
  empty direct URL regardless of the item. M3U movies and
  series (which carry `source = "m3u"` and a direct URL,
  see `core/PlaylistEntry`) handed to these compositions
  produced cards that would route playback to an Xtream
  URL built from a playlist-derived id — wrong source,
  unplayable. Favorites/Continue/Live cards already took
  the item's own source; Movies/Series were the odd ones.
  (Production's home currently slices directly in
  MainActivity and passes the item fields correctly, so
  this is a latent defect in the shared composition API
  the sim and future callers use — fixed at the API.)
- Fix: cards now carry `v.source`/`v.directUrl` and
  `s.source`/`s.directUrl`. The sim's frozen legacy copy
  (`sim/legacy/IptvLogic.kt`) was left as-is: its models
  predate the source/directUrl fields entirely (verified:
  mirroring the fix there does not compile), and it is a
  historical fixture, not production code.
- Test: `homeCardsKeepItemSourceAndDirectUrl` (both
  compositions, Movies and Series).

### S3. Streaming JSON accepted raw control characters its twin parser rejects

- Where: `core/IptvStream.kt`, `readString`.
- Mechanism: the class doc promises value semantics
  identical to `core/JsonMini`, and the ingest relies on
  the two paths never disagreeing. JsonMini rejects raw
  characters below U+0020 inside strings; the streaming
  reader appended them verbatim, so a panel document with
  a literal newline in a title ingested through the
  streaming path but failed the whole-document path.
- Fix: `readString` throws on `ch < 0x20`, like JsonMini.
  Escaped controls (`\n` etc.) are unaffected.
- Test: `streamingStringsRejectRawControlCharacters`
  (raw newline rejected; escaped `\n` still decodes).

### S4. Session-mode unlock stamps accepted future dates

- Where: `core/IptvLocks.kt`, `stampValid` (the
  "Every time" / grace-0 branch).
- Mechanism: the first pass closed the grace branch
  (future stamp → negative difference → forever valid).
  The session branch had the same hole in another shape:
  `stampMs >= sessionStartMs` alone validates. Unlock a
  category, move the device clock backwards, restart the
  app — the new session's start predates the old stamp,
  so the stamp validates in a session it was never
  minted in, with no pattern entry.
- Fix: session branch also requires `stampMs <= nowMs`
  (the same future-stamp rule `core/UnlockGrace` states).
  Legitimate in-session stamps are always ≤ now, so
  normal unlocks are unaffected.
- Test: `sessionStampRejectsFutureStamps`.

### S5. Scheme-only server input became the configured host "http://http:"

- Where: `core/IptvLogic.kt`, `normalizeServer`.
- Mechanism: `trimEnd('/')` turned the input `"http://"`
  into `"http:"`; the scheme check then failed and the
  code prepended `"http://"`, yielding `"http://http:"` —
  a non-blank "server" that `Account.isConfigured`
  accepts, so the account read as configured against a
  garbage host and failed later with a network error
  instead of "not configured".
- Fix: trailing slashes are stripped without eating the
  `"://"` separator, and a bare scheme (`http:`, `https:`,
  `http://`, `https://`, `http:///`…) normalizes to `""`
  (not configured). Ordinary inputs keep their exact
  established shapes (the sim's normalization checks pass
  unchanged).
- Test: `normalizeServerRejectsSchemeOnlyInput`. The
  identical fix was mirrored into `sim/legacy/IptvLogic.kt`
  so the historical sim keeps testing the same rule.

### S6. Layout and Reddit-cache codecs lost values containing carriage returns

- Where: `core/LayoutStore.kt` (`LayoutCodec.esc/unesc`),
  `core/Reddit.kt` (`RedditCacheCodec.esc/unesc`).
- Mechanism: both escaped `%`, `|`, `,` and `\n` but not
  `\r`, while decode splits with `lines()` — which breaks
  on `\r` too. A folder name or post title containing a
  carriage return (reachable via backup import or API
  text) encoded raw, then decoded as two mangled lines:
  the folder/entry silently dropped on next load. This
  broke the codecs' own round-trip-exact contract
  (`core/IptvLogic.esc` already escapes `\r` as `%0D`).
- Fix: both now escape `\r` as `%0D` (decoded before
  `%25`, so a literal `%0D` in the source text still
  round-trips as text).
- Tests: `layoutCodecRoundTripsCarriageReturns`,
  `redditCacheRoundTripsCarriageReturns` (including the
  literal-`%0D` case).

### S7. Reddit RSS unescape missed hexadecimal character references

- Where: `core/Reddit.kt`, `RedditRss.xmlUnescape`.
- Mechanism: decimal references (`&#128512;`) decoded,
  but hexadecimal ones (`&#x1F600;`) were left literal —
  unlike `core/IptvEpg.xmlUnescape`, which handles both.
  A feed emitting hex references showed raw `&#x…;` text
  in post titles and thumbnail URLs.
- Fix: hex branch added with the same semantics (valid
  scalar → character; out-of-range/surrogate → replacement
  character, this parser's existing fallback).
- Test: `redditRssDecodesHexReferences`.

### S8. Weather widget truncated where the forecast screen rounds

- Where: `data/Weather.kt`, `fetch` (widget text).
- Mechanism: the widget built its temperature with
  `temp.toInt()` (truncation toward zero) while
  `ForecastLogic.tempText` rounds with `Math.round` — the
  same fetch read 1° apart on the two surfaces (72.9° →
  "72°F" widget vs "73°F" forecast; negatives drift the
  other way).
- Fix: widget text uses `Math.round(temp).toInt()`, the
  forecast screen's rule.
- Test: none — the line lives in the network fetch (data
  layer, org.json), outside the JVM harness. Verified by
  compilation and lint only.

## Tests added (second pass)

All in `LauncherRegressionTest.kt` (8 new tests, 23 → 31
in that class; suite total 29 → 37):

- `pickerLabelsStayUniqueForCraftedNames` (S1)
- `homeCardsKeepItemSourceAndDirectUrl` (S2)
- `streamingStringsRejectRawControlCharacters` (S3)
- `sessionStampRejectsFutureStamps` (S4)
- `normalizeServerRejectsSchemeOnlyInput` (S5)
- `layoutCodecRoundTripsCarriageReturns` (S6)
- `redditCacheRoundTripsCarriageReturns` (S6)
- `redditRssDecodesHexReferences` (S7)

S8 has no JVM-level harness (network/data layer), as does
the SettingsActivity delegation half of S1 (the label rule
itself is pinned through `ProfileNames`).

## Exact test and build results (second pass, this machine)

Baseline before these fixes, then after:

- `./gradlew --no-daemon :app:testDebugUnitTest`
  Before: **29 tests** (23 + 6), 0 failures.
  After: **37 tests** (31 + 6), 0 failures, 0 errors,
  0 skipped.
- `cd phone-remote && ./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
  After: BUILD SUCCESSFUL. RemoteRegressionTest **5 tests**,
  0 failures. Lint **0 errors**, 29 warnings. (Phone code
  unchanged this pass.)
- `./gradlew --no-daemon :app:lintDebug`
  After: BUILD SUCCESSFUL, **0 errors**, 255 warnings
  (identical warning count to the first pass).
- `./gradlew --no-daemon :app:assembleDebug`
  After: BUILD SUCCESSFUL, debug APK written (6,505,555
  bytes), default debug signing; no keystore in the tree.
- `python3 verification/run.py`
  After: 88 Android Java sources parsed, **105 focus and
  playlist assertions passed**, SQLite checks, manifest/
  resource checks and FFmpeg fixture decodes passed.
- Historical sim (`sim/run_sim.sh`): no `kotlinc` is on
  PATH here, so the suite was compiled and run manually
  with the Kotlin 1.9.24 embeddable compiler from the
  Gradle cache (same file list as `run_sim.sh`, run from
  the repo root, `TEST_LOG.md` restored byte-identical
  afterwards): **1122 passed, 150 failed, 1272 total**.
  Every failure is a stale source-text or version pin
  from the sim's v3.24 era (e.g. it expects version
  3.24/code 50; the tree is 4.0/51) — all checks touching
  this pass's files pass (`iptv: bare host gains http://…`,
  `reddit: cache round-trip`, the `streamArray` checks).
  See Found-not-fixed.

## Found, not fixed (second pass)

- **The historical sim is stale against this tree**:
  150 of its 1272 checks fail, each pinning literal
  source text (`contains("…")` on activity sources) or
  the old version numbers, in code restructured since
  the sim was frozen at v3.24. Mechanism: the production
  code moved on (renamed helpers, re-wired home builders,
  version 4.0/51) and the pins were never updated.
  Updating ~150 pins is a sim rewrite, not a smallest
  change; the behavior checks that still bind pass. The
  first pass did not run the sim and did not report this.
- **First-pass findings still stand, not redone**:
  M3U live ids still use 32-bit `url.hashCode()`
  (needs a favorite-identity migration); `IptvStore.scan`
  slice totals can overstate on the legacy path only;
  `HomeStyle.isClean/isWatch/isIptv` are dead code; TV
  Town hero art still centre-crops posters to 16:9 as
  upstream backdrop treatment.
- **`IptvStore.findVod/findSeries` match by id alone**
  (no source), unlike `findLive`. Checked and left:
  M3U ids from `PlaylistMedia.id` always carry bit 62
  (range 2^62..2^63−1) while Xtream ids are small
  panel-assigned integers, so a cross-source collision
  needs a panel id ≥ 2^62 — not reachable in practice.
- **`IptvEpg.parseXmltvTime` validates day as 1..31 for
  every month** (Feb 31 rolls into March through the
  civil-date math) and does not bound the offset hours.
  Left: the parser is deliberately tolerant, and a panel
  serving impossible dates already yields approximate
  guide times; tightening admission could drop otherwise
  usable listings. Noted for whoever next touches EPG.
- **`ForecastLogic.hourOfDay` does not range-check
  0..23**: a malformed API hour (e.g. "25") renders as
  "25:00"/"1 PM". Display-only, fail-open, data comes
  from Open-Meteo arrays built by `data/Weather`. Left.

## Unverified, plainly (second pass)

- `:app:connectedDebugAndroidTest` was **not run** —
  starting an emulator remains out of bounds.
- S1's SettingsActivity delegation and S8 (weather
  widget rounding) rest on compilation and lint only;
  S1's label rule itself is unit-pinned, S8 has no
  harness (network fetch).
- The sim was run through a hand-built compiler shim
  (no `kotlinc` on PATH); its 150 failures are the
  pre-existing stale pins documented above, not
  regressions from this pass — every check binding to
  code touched here passes.
- Nothing was committed or pushed; there is still no
  git checkout in this tree. All changes are plain files.
