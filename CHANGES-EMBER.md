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

---

# Targeted third pass (appended)

Themes only, per the Dec 15 plan: clean-checkout buildability,
README accuracy against the code, and security (exported
components, intent handling, credential storage). Pass 1+2
fixes were read and not redone. Same constraints: smallest
correct changes, no redesign or new features, no commit/push,
no emulator, no keystore added. Build environment this pass:
Temurin JDK 17.0.21.1 (`~/jdks/jdk17`), Android SDK platform
34 + build-tools 34.0.0 (`~/Android/Sdk`), Gradle wrapper 8.7.

## Fixes applied (third pass)

### T1. System backup carried every credential the app promises to keep on the TV

- Where: `app/src/main/AndroidManifest.xml` (`allowBackup="true"`
  with no backup rules), new `app/src/main/res/xml/backup_rules.xml`
  and `app/src/main/res/xml/data_extraction_rules.xml`;
  `phone-remote/app/src/main/AndroidManifest.xml` (no backup
  attributes at all), new
  `phone-remote/app/src/main/res/xml/backup_rules.xml` and
  `phone-remote/app/src/main/res/xml/data_extraction_rules.xml`;
  pins in `verification/run.py`.
- Mechanism: the app's own promises are explicit — Settings
  › IPTV tells the user the server/username/password are
  "stored only on this TV — never in backups, diagnostics or
  logs" (`ui/SettingsActivity.kt`), `data/Prefs.kt` states the
  same hard rule for the Xtream account, the M3U/EPG URLs, the
  arrow pattern and the phone-remote pairing code ("the only
  credential ... never in backups"), and the in-app Sreeb
  settings backup honours it with an allowlist export that
  omits all of them. But system backup bypassed all of that:
  with `allowBackup="true"` and no rules, Auto Backup (cloud),
  `adb backup` (pre-12) and Android 12+ device-to-device
  transfer include every private file, including
  `shared_prefs/mizan_launcher.xml` (`iptv_pass` in plain text,
  `iptv_m3u_url`/`iptv_epg_url` which may embed credentials,
  `arrow_pin`, `phone_remote_code`), `shared_prefs/keys.xml`
  (the TMDB key, `tvtown/Keys.java`), `shared_prefs/remote_key.xml`
  (the RSA private key the phone remote uses, PKCS8 in plain
  text, `tvtown/RemoteKeys.java`), and both databases
  (`iptv-library.db`, `iptv-profiles.db` — M3U direct URLs and
  favorites carrying stream URLs, which `data/Prefs.kt`
  likewise keeps out of backups). The phone companion stored
  its pairing code the same way (`sreeb_remote.xml`) with
  backup left at the platform default. Any of these channels
  uploads or copies the credentials off the device the user
  was promised they never leave.
- Fix: launcher keeps `allowBackup="true"` for harmless
  settings but excludes the three credential prefs files and
  both databases (including `-wal`/`-shm`/`-journal` sidecars)
  in both rule formats: `fullBackupContent` for Android 11
  and below, `dataExtractionRules` for Android 12+ with the
  same excludes under both `cloud-backup` and
  `device-transfer` (on API 31+, `allowBackup` governs only
  cloud backup; transfers are governed by the rules file).
  The phone app sets `allowBackup="false"`, adds both rule
  attributes, and excludes `sreeb_remote.xml` everywhere.
  Catalogues re-download after a restore, so excluding the
  databases loses nothing that cannot be rebuilt; the in-app
  Sreeb and TV Town backup exports are file-based and
  unaffected.
- Test: new assertions in `verification/run.py` — manifest
  attributes present in both apps, and every credential store
  excluded in the pre-12 rules and in both API-31+ sections.
  Before the fix the new block fails at the first manifest
  assertion (`AssertionError: launcher_app.get(...fullBackupContent...)`);
  after it, the script prints "Backup rules exclude credential
  stores passed". The built APKs were also inspected with
  `aapt2`: both rule XML files are packaged, the manifest
  carries `fullBackupContent`/`dataExtractionRules` (launcher)
  and `allowBackup=false` (phone), and the launcher's
  exported-component count is unchanged at 9. Actual Auto
  Backup / transfer behaviour on a device was not exercised
  (no emulator per orders) — see Unverified.

### T2. A signing keystore placed for the README build could be committed by accident

- Where: `.gitignore`.
- Mechanism: the README's in-place-update instructions have
  the user point `MIZAN_KEYSTORE` at the original signing key,
  typically a file dropped in the checkout (`release.jks`,
  `mizan.keystore`). `.gitignore` covered only the
  `.keystores/` directory, so such a file at the root (or in
  `phone-remote/`, whose env vars are `SREEBREMOTE_*`) showed
  as an ordinary untracked file and a `git add -A` would
  commit the signing key to a public repo. Reproduced in a
  scratch git repo with this `.gitignore`: `mizan-release.jks`
  and `release.keystore` were untracked and
  `git check-ignore` matched nothing.
- Fix: added `*.keystore`, `*.jks` and `*.p12` (slash-less
  patterns, so they apply at every depth, including
  `phone-remote/`).
- Test: same scratch repo after the fix — both files are
  ignored at the root and in a subdirectory
  (`sub/phone.jks` matched by the `*.jks` line).

### T3. README's verification command failed without `java` on PATH

- Where: `README.md`, "Build and verify".
- Mechanism: `verification/run.py` invokes bare `javac`/`java`
  (lines 15–18), so it needs a JDK's `bin` on PATH — a setup
  where only `JAVA_HOME` is set (common with version-manager
  JDK installs) fails with a `FileNotFoundError: 'java'`
  traceback. Reproduced exactly that way on a clean copy.
  The README presented the command bare while stating the
  JDK requirement only for the Gradle commands above it.
- Fix: the sentence now reads "`python3 verification/run.py`
  (needs JDK 17 `java` and `javac` on PATH) runs host checks …".
  No script change: the script already pins JDK 17+ itself,
  supports its optional FFmpeg step, and `os.chdir(root)`
  makes it runnable from any directory as its docstring says.
- Test: none (documentation). Verified by the reproduction
  above and by the script's green runs with JDK 17 on PATH.

## README accuracy — checked, no change needed

Every other load-bearing README claim was traced to code:

- Version 4.0 / code 51 / `com.mizan.launcher` match
  `app/build.gradle.kts`; signing env var names match the
  build files; Gradle 8.7 wrapper, JDK 17 and platform 34
  match the wrapper properties and `compileSdk`. The debug
  APK path exists in a clean build.
- Settings paths are real: **Settings › IPTV** (server,
  username, password, M3U + XMLTV URLs, **Refresh now**),
  **Sort sections** (move/hide over the shared row order,
  which includes the IPTV shelf keys — `CinemaHomeActivity`
  renders shelves in that order and honours visibility), and
  **Look & wallpaper › Home style** (Compact TV / TV Town
  Cinema; unset defaults to Cinema, an explicit Compact TV
  choice survives upgrade — `data/Prefs.kt`, `core/HomeStyle`).
- The shelf table matches `data/IptvShelves.load` line by
  line: provider chart categories (`trending|popular|…`)
  followed by the profile's 7-day plays (`plays` table,
  session primary key + `INSERT OR IGNORE` = once per
  playback session), the browse-catalogue card when a new
  library has no chart and no plays, resume-backed Continue
  watching, Up Next recorded at episode end / 95% position,
  For You from watched/saved categories with a
  ratings-then-catalogue-order fallback, Want to Watch from
  the shared favorites list, Missed restricted to
  `hasArchive` channels inside their archive window, and
  This week cards offering "Tune to channel" or the
  programme guide.
- Player claims match `ui/PlayerActivity.kt`: Media3
  HLS/DASH, seek increments and seekable-only resume,
  previous/next within the play queue, track and subtitle
  selection, playback speed, aspect ratio, retry.
- Playlist claims match `core/PlaylistMedia.java` (episode
  `SxxExx` grouping; movie-vs-live from group names and
  stream paths). Search does span live, movies and series
  (`ui/IptvActivity` search tab).
- Upgrade section: legacy catalogue import, per-profile
  positions/favorites association and rollback-on-incomplete
  refresh are what the instrumented
  `UpgradeAndPlaybackTest` exercises; the TV Town
  Want-to-Watch import (`data/TownIptvBridge.importTownList`)
  does target the lowest-numbered profile, only when that
  profile's home opens, by IPTV id or unique title+year
  match, leaving unmatched titles in the legacy list.
- `verification/run.py` output lines match the README
  description (settings focus / playlist, SQLite, components
  and resource XML, FFmpeg fixtures when installed), and
  `.github/workflows/android.yml` does include both the
  Gradle build and the emulator job as described. `sim/`
  and the root TEST_LOG files are indeed historical (pass 2
  found the sim's pins stale against this tree; unchanged).

## Clean-checkout buildability — no defect found

A tar copy of the tree excluding `.gradle/`, every `build/`
and `local.properties` was built before any fix and again
after, with `JAVA_HOME` = Temurin 17.0.21.1 and
`ANDROID_HOME` = `~/Android/Sdk`: `:app:testDebugUnitTest
:app:lintDebug :app:assembleDebug` and the same three tasks
in `phone-remote/` both reach BUILD SUCCESSFUL, as does
`python3 verification/run.py`. The wrappers are present and
executable in both projects, signing is opt-in via env vars
(debug builds need no keystore), and the root `.gitignore`
patterns (`build/`, `.gradle/`, `local.properties`, `*.apk`)
match at every depth, so build output stays out of a fresh
checkout's commits. Caveat: this machine's `~/.gradle`
dependency cache was warm, so a fully cold machine's first
download from google()/mavenCentral() was not exercised —
that path is plain repo configuration, unchanged here.

## Security — audited, no other reachable defect found

- Exported components: the built launcher APK exports
  exactly the 9 components the source manifest declares, all
  correctly guarded — `MainActivity` (HOME/LAUNCHER, ignores
  intent extras), both notification-listener services, both
  dream services and three accessibility services (each
  behind its `BIND_*` permission),
  and `BootReceiver`. Every other activity is
  `exported="false"`; all extra-readers (`PlayerActivity`,
  `IptvActivity`, `SettingsActivity`, town `TitleActivity`)
  sit behind that. No content providers exist. The phone
  APK exports only its launcher activity.
- Intent handling: dynamic receivers listen only to system
  broadcasts (`SCREEN_ON/OFF`, `CLOSE_SYSTEM_DIALOGS`, drive
  mounts — protected actions other apps cannot forge, even
  though `Perms.listen` registers them `RECEIVER_EXPORTED`).
  The updater's `Result` receiver is non-exported and fed by
  an explicit `PendingIntent` with `FLAG_MUTABLE` only
  because `PackageInstaller` must fill the status extras —
  the standard pattern. "Play in…" hands a credential-bearing
  Xtream URL only to the player the user explicitly picks in
  the dialog, by documented design (`ui/PlayIn.kt`), and
  never logs it. No WebView exists in the app.
- Credential handling besides T1: diagnostics redaction
  (`core/Diag.kt`) strips credential URLs wholesale; remote
  `status` replies expose only style/theme ids, lock flags
  and a title count (`core/RemoteProtocol.kt`); all three accessibility
  configs set `canRetrieveWindowContent="false"`; the TMDB
  key in this merge is typed on the TV keyboard only.

## Found, not fixed (third pass)

- **`BootReceiver` is `exported="true"`** and checks the
  action in code, so another installed app can send it an
  explicit intent with action `BOOT_COMPLETED` and trigger
  its (harmless) work: warm the app-list cache, stamp
  `last_boot_at`, best-effort home launch. Mechanism checked:
  no data is read out and nothing privileged happens beyond
  what any app can already do with a HOME intent. Left:
  flipping to `exported="false"` changes boot-delivery
  behaviour across OEMs for negligible gain.
- **TV Town's in-app backup exports the TMDB key** in plain
  JSON (`tvtown/Backup.java` FILES includes `keys`) to the
  user's drive or Downloads. It is the upstream feature,
  documented in its own header ("and the keys you added"),
  runs only when the user explicitly chooses Backup, and is
  separate from Sreeb's allowlist settings backup (which
  excludes it, matching T1's promise). Left as the documented
  upstream behaviour; noted so nobody mistakes it for the
  system-backup channel fixed in T1.
- **Cleartext traffic stays on** in both apps
  (`usesCleartextTraffic="true"`, deliberate and documented
  in both manifests): Xtream/M3U/EPG endpoints and the LAN
  remote listener are plain HTTP by protocol. This is the
  accepted design tradeoff of the app, not a regression;
  credentials still never enter logs, diagnostics, intents
  (user-picked hand-off excepted) or — after T1 — backups.
- **Credentials remain plain text in MODE_PRIVATE
  preferences** on the device (IPTV password, pairing code,
  TMDB key, ADB private key). That is Android's app-private
  storage; encrypting it would mean a new dependency and a
  migration on TV hardware, and the reachable exfiltration
  channel (system backup/transfer) is the one closed by T1.
  Pass 1+2 findings otherwise stand as recorded there
  (M3U live 32-bit ids, stale sim pins, dead
  `HomeStyle.isClean/isWatch/isIptv`, TV Town hero cropping).

## Exact test and build results (third pass, this machine)

Baseline clean-copy build (before fixes), then after:

- Clean copy, `./gradlew --no-daemon :app:testDebugUnitTest
  :app:lintDebug :app:assembleDebug` — before: BUILD
  SUCCESSFUL (2m 41s); after (fixed files synced in, build
  dirs removed): BUILD SUCCESSFUL (18s, cache-assisted).
- Clean copy, `cd phone-remote && ./gradlew --no-daemon
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
  — before: BUILD SUCCESSFUL (53s); after: BUILD SUCCESSFUL
  (41s).
- Main tree, launcher gates after fixes: BUILD SUCCESSFUL;
  unit tests **37** (31 LauncherRegressionTest + 6
  SettingsRegressionTest), 0 failures/errors/skipped (counts
  read from the JUnit XML reports; no JVM tests added this
  pass — the new pins live in `verification/run.py`);
  lint **0 errors**, 255 warnings (identical to pass 1+2);
  debug APK 6,974,102 bytes, default debug signing.
- Main tree, phone-remote gates after fixes: BUILD
  SUCCESSFUL; RemoteRegressionTest **5 tests**, 0 failures;
  lint **0 errors**, 29 warnings (a transient 30th warning
  from the first form of T1 — missing pre-12
  `fullBackupContent` — was closed by adding the phone
  `backup_rules.xml`, returning to the pass-2 count);
  debug APK 817,837 bytes.
- `python3 verification/run.py` (JDK 17 on PATH): 88 Android
  Java sources parsed, **105 focus and playlist assertions
  passed**, SQLite checks passed, component registrations
  and resource XML passed, **backup-rule exclusions passed**
  (new; failed on the pre-fix tree as recorded under T1),
  MP4/HLS/DASH fixtures decoded with FFmpeg. Without `java`
  on PATH the script dies with `FileNotFoundError` before
  any check runs — the failure behind T3.
- `aapt2` on the built APKs: launcher `allowBackup=true`
  with `fullBackupContent`/`dataExtractionRules` resource
  ids present and both rule files packaged with the full
  exclude lists; phone `allowBackup=false` with both rule
  files packaged; launcher exported=true count 9 (unchanged).
- `.gitignore` scratch-repo check: before, `*.jks`/`*.keystore`
  files untracked and unignored; after, ignored at root and
  in subdirectories.

## Unverified, plainly (third pass)

- `:app:connectedDebugAndroidTest` was **not run** —
  starting an emulator remains out of bounds. The
  instrumented migration/playback/settings-focus suite is
  therefore unverified here, as before.
- T1's runtime effect (Auto Backup, `adb backup`, and
  device-to-device transfer actually honouring the new
  rules on a TV/phone) was not exercised on a device; the
  evidence is the packaged rules, the manifest attributes
  in the built APKs, lint, and the `verification/run.py`
  assertions. The rules' semantics follow the platform
  contract quoted by lint itself (API 31+: `allowBackup`
  governs cloud backup only, transfers follow
  `dataExtractionRules`).
- A fully cold Gradle build (empty dependency cache,
  wrapper distribution download) was not exercised; the
  clean-copy builds shared this machine's `~/.gradle`
  caches. The wrapper downloaded/worked here in pass 1+2
  on this machine class; CI (`setup-gradle` 8.7) covers the
  cold path.
- The historical sim was not re-run this pass (out of the
  targeted themes; pass 2 recorded its 150 stale pins).
- Nothing was committed or pushed; there is still no git
  checkout in this tree. All changes are plain files.

---

# Fourth pass — performance on 32-bit TV hardware + D-pad focus (appended)

Themes only, per the Dec 15 plan bar: measurable waste on
32-bit TV hardware, and unreachable or invisible D-pad
controls a user could actually hit. Pass 1–3 fixes were read
and not redone. Same constraints: smallest correct changes,
no redesign or new features, no layout/content changes, no
commit/push, no emulator, no keystore added. TV-safety
re-checked: nothing here touches any disable/kill path, and
`launcherx` (plus gms/Play/Settings/System UI) remains
covered by `core/NeverList` and `tvtown/Cleanup.KEEP`
exactly as pass 1 verified. Build environment this pass:
Temurin JDK 17.0.21.1 (`~/jdks/jdk17`), Android SDK platform
34 (`~/Android/Sdk`), Gradle wrapper 8.7.

## Fixes applied (fourth pass)

### P4-1. My Movies redrew the whole screen 30 times a second, settled or not

- Where: `tvtown/MyMoviesView.java`, `doFrame`.
- Mechanism: the frame callback invalidated unconditionally
  every second vsync (30 fps) for as long as the view ran —
  no moving check, no idle pause, no pacing, and no
  RenderNode section caching (unlike its sibling `HomeView`,
  which gates on `moving(now)`, paces slow TVs down, halves
  the rate in Lite, caches sections, and pauses after five
  idle minutes). Every settled frame re-ran the full custom
  `onDraw`: backdrop, grid cards (including the focused
  card's shadow-layer blur), plates and menus. On 32-bit TV
  hardware that is thirty full canvas draws a second-budget
  spent on a still screen, competing with the navigation
  animations themselves.
- Fix: `doFrame` still steps the backdrop every frame, but
  invalidates at 30 fps only while something is travelling
  (new `moving(now)`: ArtStage fade, plate glide, grid-scroll
  glide, shelf glide — the selection glide already redraws
  itself via `postInvalidateOnAnimation`). Settled, it
  redraws every eighth vsync (~7 fps, Home's idle-timer
  pace): the backdrop's slow drift and 2.5 s scene fade
  still step smoothly, keypress-driven state changes land
  within one 33 ms frame tick, and moving animations are
  byte-for-byte the old path.
- Test: none possible at JVM level — this is an Android
  custom View with no harness (same limitation as pass 1
  fix 7). Pinned by full compilation, lint, and the
  `verification/run.py` Java parse (88 sources). Visual
  smoothness at the settled rate is unverified on a device
  (see Unverified).

### P4-2. Watch-next pictures decoded at full size, and the OOM escaped the catch

- Where: `tvtown/TvTools.java`, `read` (used by
  `keepPicture` for Watch Next thumbnail/poster URIs from
  other apps, via `HomeView`'s watch-next rows).
- Mechanism: `BitmapFactory.decodeStream(source)` decoded
  the ENTIRE source bitmap and scaled to 960 px only
  afterwards, so peak memory was the full-size bitmap plus
  the scaled copy held together (a 4000×4000 poster peaks
  at ~64 MB + ~3.7 MB). Worse, the surrounding
  `catch (Exception)` cannot catch `OutOfMemoryError` (an
  `Error`), so a large enough app-published poster crashed
  the process instead of failing open to "no picture".
  Every other decode in the merged tree is already bounded
  (Kotlin `data/DecodeBounds`, two-pass in `ImageCache`);
  this was the one unbounded path a user could hit.
- Fix: same bounded shape as the rest of the app — stream
  bytes capped at 8 MB (the `ArtworkImages` limit), bounds
  pass, then a sampled decode landing at most 960 px wide
  (power-of-two sample, so a >960 px source may land
  between 481–960 px instead of exactly 960; imperceptible
  at card sizes, and the peak is now the ≤960 px bitmap
  alone). The catch also covers `OutOfMemoryError`, so any
  residual allocation failure reads as no-picture, as
  before for ordinary failures.
- Test: none at JVM level (framework decode, no harness).
  Pinned by compilation, lint, and the verification parse.
  Runtime on a device with a huge Watch Next poster is
  unverified (no emulator per orders).

### P4-3. Search's "Search IPTV library" row had the weakest focus signal in the app

- Where: `ui/SearchActivity.kt`, `rebuildResultsInner`
  (the results' first row when a query is typed).
- Mechanism: this was the only clickable control in the
  Kotlin UI built as a stock `android.widget.Button` with
  no `Ui.focusLift`: its focused indication was the
  Material theme's subtle button tint alone. It is also
  the row focus lands on first (D-pad DOWN from the
  keyboard's bottom row focuses `resultRows[0]`), i.e. the
  control most likely to be the focused one is the one
  whose focus is hardest to see from the couch. Every
  sibling (chips, header buttons, keys, cards, settings
  rows) uses the shared treatment — accent stroke at
  `Design.FOCUS_STROKE_DP`, lift tint, scale — precisely so
  focus reads at distance (`ui/Ui.kt`).
- Fix: the Button now carries `Ui.tileBackground(accent,
  false, 10)` plus `Ui.focusLift(this, accent, 10)` and an
  explicit white text colour (so it stays readable on the
  translucent tile background). Widget, text, click action
  and focus order are unchanged; only the focus rendering
  joins the shared treatment.
- Test: none at JVM level (Activity view). Pinned by
  compilation and lint. Appearance on a device unverified.

## Audit coverage — checked, no defect found

Focus visibility/reachability (D-pad):

- Compact home (`MainActivity`): every tile/nav/hero is
  bound focusable with a 3dp accent stroke + tint on focus;
  the explicit `nextFocus*` graph reaches every row
  (nav RIGHT → hero, row left-edge → nav, up/down clamped
  into shorter rows); initial/restored focus is requested
  on both the cold shell and the warmed rebuild.
- Poster/IPTV cards (`PosterCards`, `IptvCards`): focusable
  frames with `focusLift`; IPTV cards add a white focus
  border over the art. Title/meta below the card are
  non-focusable by design (the frame is the control).
- Settings (`SettingsActivity` + `core/SettingsDpad`):
  every detail control is built by `row()`/`toggleRow()`,
  both of which register into `detailFocusable` while
  building — there is no other clickable factory in the
  file (verified by grepping every `setOnClickListener` /
  `isFocusable` site). The pure routing table is
  host-tested (105 assertions, green). Rows scroll into
  view on focus; search button, nav rows and switch rows
  all carry visible focus styles.
- All Apps / Guide / IPTV browser: initial focus and
  rebuild-restore are explicit (`focusFirstTile`,
  tag-restore, first-card/first-row fallback); episode and
  guide rows swap to the focused tile background; chips
  distinguish selected (accent stroke at rest) from focused
  (stroke + scale).
- Search / Keyboard / PIN dialogs: keyboard↔results
  boundary handoffs are intercepted both ways with a
  remembered key; `KeyboardDialog` keys and Done use
  `focusLift` and initial focus is posted on show;
  `ArrowPinDialog` has a focusable anchor plus a dialog
  key listener that consumes every direction (BACK cancels).
- Player (`PlayerActivity`): controller buttons are
  Media3's own; the custom "Playback options" view is
  focusable with `focusLift` while the controller shows,
  and the same options dialog is reachable regardless via
  MENU and long-press OK — no focus state can strand it.
- Forecast: deliberately no focusable children; D-pad
  scrolls the page manually, BACK leaves. Nothing to reach.
- TV Town custom views (`HomeView`, `DiscoverActivity`,
  `TitleActivity`, `CleanupActivity`, `ControlCenter`,
  `SportsActivity`, `MyMoviesView`): every screen is
  key-driven with drawn selections (plates/rings), and the
  zone transitions checked (Discover rail/bar/rows,
  ControlCenter tile grid + category exit, MyMovies
  bar/grid/buttons/menus, Title rating mode) each have a
  BACK/LEFT/UP exit — no dead-end zone found. No Java view
  uses `setOnClickListener` (all custom-drawn), so there is
  no touch-only control hiding in the Town UI.

Performance (32-bit), checked and already disciplined:

- Image memory: `TmdbImages` (24 MB BYTE-bounded LRU,
  sampled decode ≤512/1024 px, 2-thread pool, 6 MB download
  cap), `DecodeBounds` two-pass everywhere in Kotlin
  (AccentUtil, ArtworkImages 8 MB cap, Bing/Reddit
  fetchers), Town `ImageCache` (heap-fraction LRU 1/16–1/8,
  RGB_565 sampled decode, 100 MB disk cap with LRU trim),
  `Net.get` 6 MB response cap. The two exceptions are
  P4-2 (fixed) and dead `LiveTv.loadLogo` (below).
- Frame loops: `HomeView` (moving-gated, pace-halving,
  Lite, RenderNode section signatures, 5-minute idle
  pause), `TvTownDream.ClockView` (invalidate throttled to
  ~1 fps settled / 20 fps during fades), Sports refresh
  30 s, Discover settle debounce 260 ms. `MyMoviesView`
  was the outlier (P4-1).
- Background work: DiagLog watchdog sleeps 2 s and posts a
  beat; `HomeKeyService` guard is bounded (700 ms × 12);
  `WatcherService` is event-driven with 2 s→30 s backoff;
  player checkpoint every 5 s writes a capped resume list
  (`RESUME_CAP`); IPTV browsing pages at `GRID_CAP`=200
  per slice with a 1000-card render cap; `snapshot()` loads
  categories only, never the catalogue.

## Found, not fixed (fourth pass)

- **`data/LiveTv.loadLogo` decodes unbounded** (full
  `decodeStream`, per-logo `thread {}`, cache capped by
  entry count 32, not bytes) — the same defect class as
  P4-2. Left: it has no caller anywhere in the tree
  (verified by grep over all sources), so no user can hit
  it; deleting or bounding dead code is cleanup, not a
  fix, and stays out of this pass's bar. Noted for whoever
  next wires channel logos.
- **`HomeView`'s settled cadence still steps at 60/30 fps**
  until the 5-minute idle pause, and its `animTick`
  redraws every 140 ms while running. Left: the draws are
  mostly cached RenderNode composites, `step()` when
  settled is trivial arithmetic plus a hero compare, and
  the idle pause bounds the cost — while tightening the
  gate risks freezing the info/all-apps fades, which
  `moving()` does not cover and which this 140 ms tick
  currently drives. The cure needs a device to validate;
  not attempted blind.
- **IPTV catalogue renders up to 1000 live card views**
  (~7 views each) inside a ScrollView and rebuilds all of
  them on every page append. Left: bitmaps stay bounded
  (24 MB LRU) and the 1000 cap is deliberate with a
  "Showing the first N" message; lowering the cap changes
  visible content, and incremental-append is a
  rebuild-architecture change, not a smallest fix.
- **Search: typing with a physical keyboard while focus
  is in the results destroys the focused view**
  (results rebuild on each character). Left: the remote-only
  path never sends those keys while browsing results, and
  one D-pad press re-acquires focus afterwards; fixing it
  means focus-restore bookkeeping in the rebuild, not a
  smallest change.
- Pass 1–3 findings otherwise stand as recorded there
  (M3U live 32-bit ids, stale sim pins, dead
  `HomeStyle.isClean/isWatch/isIptv`, TV Town hero
  cropping, `IptvStore.scan` legacy totals, EPG day
  validation, forecast hour range).

## Exact test and build results (fourth pass, this machine)

State before these fixes was pass 3's recorded tree
(37 JVM tests green); no JVM tests were added this pass —
the three fixes live in Android-framework code with no
JVM harness (custom View frame loop, BitmapFactory decode,
Activity view), so they are pinned by compilation, lint,
and the verification parse, exactly as pass 1's fixes 1/7.

- `./gradlew --no-daemon :app:testDebugUnitTest
  :app:lintDebug :app:assembleDebug` — BUILD SUCCESSFUL
  (2m). Unit tests **37** (31 LauncherRegressionTest + 6
  SettingsRegressionTest), 0 failures, 0 errors, 0 skipped
  (read from the JUnit XML reports). Lint **0 errors**,
  255 warnings (identical to passes 1–3). Debug APK
  7,564,208 bytes, default debug signing; no keystore in
  the tree.
- `cd phone-remote && ./gradlew --no-daemon
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
  — BUILD SUCCESSFUL. RemoteRegressionTest **5 tests**,
  0 failures. (Phone code unchanged this pass.)
- `python3 verification/run.py` (JDK 17 on PATH): 88
  Android Java sources parsed, **105 focus and playlist
  assertions passed**, SQLite checks passed, component
  registrations and resource XML passed, backup-rule
  exclusions passed, MP4/HLS/DASH fixtures decoded with
  FFmpeg. (First attempt died on a transient /tmp disk
  quota shared with parallel lanes; the immediate retry
  was green with no tree changes between attempts.)

## Unverified, plainly (fourth pass)

- `:app:connectedDebugAndroidTest` was **not run** —
  starting an emulator remains out of bounds.
- P4-1's settled-rate smoothness (backdrop drift/fade at
  ~7 fps), P4-2's sampled-decode rendering for a huge
  Watch Next poster, and P4-3's Button appearance have no
  execution evidence beyond compilation, lint, and Java
  parsing. No device or emulator was available or permitted.
- Nothing was committed or pushed; there is still no git
  checkout in this tree. All changes are plain files
  (`tvtown/MyMoviesView.java`, `tvtown/TvTools.java`,
  `ui/SearchActivity.kt`, this file).
