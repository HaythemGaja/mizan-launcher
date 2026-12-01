# TV Town → Sreeb merge spec (Haythem's picks, 2026-11-30)

Base: this repo, branch `tvtown-merge` off `update` @ 7181708 (Sreeb v3.22, vc48, com.mizan.launcher, pinned key ca1ba017…).
Source being ported: TV Town Launcher v1.3 (GPL-3.0), clone at ~/workspace/audits/tv-town-src @ b266351.
Full audit: ~/workspace/your_files/TV-Town-Code-Audit-and-Sreeb-Merge-Plan-2026-11-30.md
Ported-feature verification skill applies: provenance (named base files present in the build), exact inventory, creation paths, D-pad reachability, sim green before any "shipped" claim. Prior APK (Sreeb-v3.22.apk) stays as rollback.

## Haythem's picks — IN
- 1 Cinematic Home, 2 Continue Watching (TV Town's row, on its home), 3 My Watchlist, 4 Glass dock + top bar
- 5 Universal search
- 6 Movie moods, 7 Series moods, 8 Music moods (Surprise Me picks — these play via apps/YouTube, NOT the My Music library), 9 Extras, 10 Tick what you like, 11 Title page
- 12 My Movies library, 13 Film page (incl. file rename/move/copy/delete)
- IPTV: Sreeb's own IPTV (Watch/Live) stays untouched — explicitly included by Haythem in the order.
- 18 Discover, 19 Control Center, 20 Speed Up Your TV, 21 Lite mode, 22 Live Sports, 23 Full scorecards
- 30 LocalSend receive, 31 Home helper (TV Town's accessibility service — evaluate against Sreeb's existing LauncherService; do not ship two watchers doing the same job without a stated reason), 32 Self-updater **repointed to HaythemGaja/mizan-launcher** (never upstream), 33 Backup/restore (unify with Sreeb's backup in Phase 4; TV Town's own Backup may ride along until then), 34 Icon packs, 35 Weather (Open-Meteo), 36 Screensavers

## OUT (do not port)
- 14–17 My Music library, karaoke lyrics, background music service, visualizers
- 24–27 Phone remote, phone typing, phone game controller, phone voice search (Sreeb's own remote stays)
- 28 YouTube downloads (YtSaver, NewPipeExtractor, Mp3Lame — also drops the jitpack dependency)
- 29 Share phone↔TV files (PhoneFiles) — only LocalSend (30) comes in
- Upstream donation link (paypal.me/jagriya), upstream updater target, TV Town branding/app name

## Haythem's Phase 1 directive (2026-11-30 22:28 EST): IPTV library, not streaming apps
Town screens must use **Sreeb's IPTV library** as their content/playback backbone **instead of Netflix, Prime Video, Hotstar etc.**:
- Discover rows, Surprise Me picks, universal search and title pages draw from the IPTV catalog (Xtream/M3U store already in Sreeb: VOD + series + live) — not per-streaming-app rows, not JustWatch "where to stream".
- A title's **Play** plays from the IPTV library through Sreeb's existing IPTV player, matched with Sreeb's standing matcher (normalize = lowercase + strip non-[a-z0-9]; exact tier, then contains tier, shortest-first; episodes via episode_num; `possible` on ambiguity). TMDB stays as metadata/artwork enrichment only (Sreeb already has its own key + disk cache).
- No deep links into Netflix/Prime/Hotstar as the primary action anywhere in the merged Town screens; OpenIn/streaming-app rows are removed or demoted to nothing. If a title has no IPTV match, the title page says so plainly instead of offering a streaming app.
- Implementation: a bridge from Sreeb's existing IPTV store/matcher/player (Watch/Live code) exposed to the town package. Never build a second IPTV stack, never copy the catalog.

## Haythem's Phase 2 decision (2026-12-01 06:13 EST): Town home inside Sreeb
Confirmed via options widget: **TV Town's Cinematic Home becomes the MAIN home of the merged app**, with Sreeb's features wired into it. NOT a separate TV Town fork. Implementation shape:
- New home style stored key `cinema` (following the `clean` precedent), added alongside TV/Watch/Clean in the style picker; a one-time migration on first v3.24 launch switches the active profile's style to `cinema` so his TV lands on it; TV/Watch/Clean remain selectable in Settings. **Safe mode still forces TV style** (standing rule, do not break).
- Host Town's HomeView from a Sreeb-side host (the Phase 1 host-activity pattern), implementing HomeView's listener contract with Sreeb bridges — do not give town MainActivity HOME/LEANBACK intent filters; Sreeb's MainActivity stays the home entry and routes to the Cinema host when the style is `cinema`.
- Wire into Town home: hero + rows fed by TownIptvBridge (IPTV library) AND Sreeb's own Continue Watching / Up Next / Missed data (from Sreeb's library + resume stores — read-only bridges, no data copying); dock = active profile's Sreeb favorites first, then apps; entries from Town home to Sreeb Library, Watch/Live (IPTV), and Sreeb Settings; **Sreeb's app-lock gate must run before Town home launches any locked app** (reuse Sreeb's existing lock check/dialog, do not invent a second lock); Town universal search includes IPTV results via the bridge; Surprise Me reachable from Town home with bridge Play (candidate generation may stay TMDB for now — report it).
- Anything not wired in this phase must be listed in the Phase 2 record as pending, not silently absent.

## Rules
- Where an OUT module is load-bearing for an IN feature, keep the minimal supporting code and record it here; where an IN screen links to an OUT feature, remove that entry point only.
- Overlaps (2/3 vs Sreeb Up Next/Library, 18 vs Sreeb TMDB discovery, 33 vs Sreeb backup): both live side by side in different homes/screens for now; no silent data mixing.
- GPL-3.0: carry TV Town's LICENSE + THIRD_PARTY_NOTICES into the repo; merged Sreeb is GPL-3.0 from the first merged build.
- Versioning continues Sreeb's line: first merged build vc49+, same pinned keystore, installs over v3.22.
- Phases: 0 = import + compile dormant + sim green. 1 = entry points from Sreeb (Town screens). 2 = Cinematic Home as a Sreeb home style. 3 = sports/scorecards + LocalSend + screensavers polish. 4 = settings/backup unification.

## Baseline (verified 2026-11-30, unmodified v3.22 source in this worktree)
- Sim: 1271/1271 PASS (RESULT line in TEST_LOG.md).
- Build recipe (the wrapper download fails on this VM — use the local Gradle binary):
  `export JAVA_HOME=~/workspace/.tools/jdk-17.0.11+9; export PATH=$JAVA_HOME/bin:$PATH; export ANDROID_HOME=~/workspace/.android-sdk; export ANDROID_SDK_ROOT=$ANDROID_HOME; export _JAVA_OPTIONS="-Djava.net.preferIPv4Stack=true"; export GRADLE_USER_HOME=~/workspace/.gradle/mizan-launcher-update; export MIZAN_KEYSTORE=/home/hatch/workspace/.keystores/mizanlauncher-debug.keystore; ~/workspace/.tools/gradle-8.7/bin/gradle :app:assembleDebug --offline`
- Without MIZAN_KEYSTORE the build signs with a fallback key (14dbc15f…) — always set it. With it: BUILD SUCCESSFUL, signer cert ca1ba0177e4f1736cee1064e5078be384f9c2ab02dadade3cfa5843fd69122f8 = the pinned Sreeb key, matching shipped v3.22.
- Sim needs `KOTLINC=~/workspace/.tools/kotlin-1.9.24/kotlinc/bin/kotlinc` and must run from the repo root.

## Phase 0 entanglement notes (reference scan of the TV Town clone, 2026-11-30)
- `Songs` is shared plumbing (referenced by HomeView, Picks, RandomSheet, MyMovies, LocalSend, CardArt) — keep as supporting code even though My Music is out.
- `RemoteKeys` is shared (ControlCenter, Screensavers, TvShell, KeyHelper) — keep.
- `YtSaver` is referenced by HomeView, MyMovies/MyMoviesView, HomeKeyService and SaveNote (the red-button "save what's playing" flow) — since downloads (28) are out, remove those entry points; keep SaveNote only if it has a non-download use, else drop both.
- `PhoneLink/PhoneKeyboard/PhoneRemote/PhonePane` are referenced from HomeView, TvKeyboard, Features, HomeKeyService — remove the phone entry points from IN screens; check whether LocalSend needs any PhoneLink plumbing before dropping it (PhoneFiles, which is out, is referenced by LocalSend — keep only the minimal receive-side support LocalSend needs).
- `MyMusic/MusicPlayer` are referenced by HomeView and MainActivity (the on-Home now-playing music strip) — cut those entry points with the My Music import.
- `Voice` hits in Cleanup/MainActivity look like word collisions, verify during import.

## Phase 0 record (done 2026-11-30, compile-level only — nothing user-facing changed)

**Result:** `:app:assembleDebug --offline` (spec recipe, MIZAN_KEYSTORE set) = **BUILD SUCCESSFUL**; APK 2,602,249 bytes; signer cert **ca1ba0177e4f1736cee1064e5078be384f9c2ab02dadade3cfa5843fd69122f8** (the pinned Sreeb key, exact match); sim from the repo root = **1271 passed, 0 failed, 1271 total** (no sim checks added or edited); versionCode 48 / versionName 3.22 unchanged. The packaged manifest contains all 12 town components below and the dex contains the town classes.

**Imported — 85 of TV Town's 106 Java files**, verbatim except for the edits listed below, package `com.nareshjagriya.tvtown` kept, into `app/src/main/java/com/nareshjagriya/tvtown/`:
AdbLink, AppLinks, Apps, ArtBackdrop, ArtStage, Awards, Backup, CardArt, Catalog, Cleanup, CleanupActivity, ComingUp, ControlCenter, Cricket, DeepLinks, DiscoverActivity, DiscoverKinds, DriveStore, Features, FileOps, Frost, GlassBackdrop, GlassKit, GlassSheet, HomeKeyService, HomeView, IconPacks, ImageCache, Inputs, JustWatch, KeyHelper, Keys, L10n, Lang, Library, LineIcon, Lite, LocalSend, MainActivity, MediaWatch, MoodArt, MustWatchActivity, MustWatchView, MyMovies, MyMoviesActivity, MyMoviesView, Net, NoirKit, OpenIn, Perms, PhoneFiles, Picks, RandomSheet, RemoteKeys, Scenes, Scores, Screensavers, SearchBox, SearchMatch, ServiceRepair, Services, Songs, SportsActivity, StreamRadar, Style, Tags, TextBox, TextSprite, Theme, TitleActivity, Tmdb, Topics, Tracks, TvKeyboard, TvShell, TvTools, TvTownApp, TvTownDream, Updater, Voice, Watched, Weather, WheelArt, Work.
Plus `PhoneFiles` kept **whole** as supporting plumbing: LocalSend's receive path uses its `cleanName` / `isMedia` / `receive`; its phone Files-tab entry points lived in PhoneLink (excluded), so the class is dormant plumbing, not a shipped feature-29 surface.

**Excluded — 21 files:** MyMusic, MyMusicActivity, MyMusicView, MusicPlayer, MusicService, MusicEffects, Lyrics (14–17); PhoneKeyboard, PhoneLink, PhonePane, PhoneRemote (24–27); YtSaver, Mp3Lame (28); Treat (the donation pane — it held both the paypal.me/jagriya link and the UPI id; its HomeView settings section and MainActivity's `Treat.maybeNudge` went with it); SaveFolderActivity and SaveNote (downloads-only plumbing — see below); ArtistPhotos, SongInfo, SongMatch (referenced only by the excluded My Music screens); **Subtitles and Roman — referenced by nothing at all in v1.3** (dead upstream code; My Movies' subtitle handling lives in FileOps/MyMovies, not in Subtitles.java).

**Resources imported:** layouts `activity_main`, `activity_must_watch`, `activity_my_movies`; `xml/home_key_service.xml`; town strings as `values/strings_town.xml` (315 of 316) and `values-es/strings_town.xml` (314); town theme as `values/themes_town.xml`; assets `fonts/Poppins-Medium.ttf`, `fonts/Poppins-SemiBold.ttf`, `fonts/OFL-poppins.txt`, `lang/es.json`.
**Collisions:** exactly one — string `app_name` (Sreeb "Sreeb" vs town "TV Town Launcher"). Town's was dropped from both strings files, so town code reading `R.string.app_name` gets "Sreeb" (the desired branding). No style, layout or xml collisions (Sreeb had no `layout/` dir; xml names are distinct). Sreeb's own values files were not edited — town values live in separate `*_town.xml` files.
**Skipped resources:** `drawable-nodpi/banner.webp` + `ic_launcher.webp` (names collide with Sreeb's banner/launcher resources and no imported code references them), `xml/network_security_config.xml` (unreferenced; Sreeb uses `usesCleartextTraffic`), `assets/phone_remote.html` (phone remote, OUT), `jniLibs/libtvtownmp3.so` (Mp3Lame only, OUT).
**R / BuildConfig:** AGP generates both only for `com.mizan.launcher`, so `import com.mizan.launcher.R;` / `import com.mizan.launcher.BuildConfig;` were added to the 19 imported files that use them unqualified.

**Manifest delta** (all additions commented in situ): permissions CHANGE_WIFI_MULTICAST_STATE, READ_EXTERNAL_STORAGE, MANAGE_EXTERNAL_STORAGE, READ_MEDIA_VIDEO, READ_MEDIA_IMAGES, READ_MEDIA_AUDIO + POST_NOTIFICATIONS (see below), WAKE_LOCK, BLUETOOTH / BLUETOOTH_ADMIN (maxSdk 30) / BLUETOOTH_CONNECT, READ_EPG_DATA, WRITE_SECURE_SETTINGS, REQUEST_INSTALL_PACKAGES. Deliberately NOT added: RECORD_AUDIO, FOREGROUND_SERVICE(_MEDIA_PLAYBACK), MODIFY_AUDIO_SETTINGS (My Music only). **READ_MEDIA_AUDIO + POST_NOTIFICATIONS note:** town `Perms.media()` — My Movies' permission gate — demands all three READ_MEDIA_* on API 33+ and reports "no permission" unless every one is granted, and `Perms.askOnce` asks for POST_NOTIFICATIONS; both are declared so the kept-verbatim gates work as written.
Queries added: packages com.stremio.one, com.nuvio.tv, app.wuplay.androidtv; intents ACTION_SEARCH, GLOBAL_SEARCH, the three icon-pack theme actions, VIEW https, VIEW market, MAIN+HOME.
Components registered (12): activities MainActivity, DiscoverActivity, CleanupActivity, SportsActivity, TitleActivity, MyMoviesActivity, MustWatchActivity (all `exported=false`, theme `@style/Theme.TvTown` each — Sreeb's app theme stays Theme.Mizan); services TvTownDream, MediaWatch, HomeKeyService; receivers `Updater$Result`, `ServiceRepair$Starter`. **Dormancy:** town MainActivity carries **no** HOME/LEANBACK intent filters (upstream had both — deliberately not carried); nothing in Sreeb's UI references any town component. **TvTownApp is NOT registered** as the Application class (Sreeb's `.App` stays); the class rides along unregistered. HomeKeyService is registered but NOT enabled — Sreeb's LauncherService/WatcherService remain the only watchers (Phase 1 must decide the feature-31 overlap before enabling it).

**Dependency delta:** `androidx.annotation:annotation:1.3.0` added (the version in the offline cache; upstream pins 1.8.0, but the imported code uses only @Nullable/@NonNull — 47 imports — which 1.3.0 covers). BuildConfig generation enabled with `TMDB_API_KEY=""` (upstream's "public build" behaviour: town Keys falls back to the user-typed key). **No zxing** (its only user was PhoneKeyboard — OUT; it is also absent from the offline cache), **no NewPipeExtractor, no jitpack repository, no coreLibraryDesugaring** (no desugar-requiring APIs anywhere in the imported set — verified by grep for List.of/Map.of/java.time/streams/Optional/isBlank).

**Entry points removed / stubbed in imported IN files** (each marked `tvtown-merge:` in situ):
- *HomeView:* My Music dock tile never shown (`tilesOn`); now-playing song pill gone (songLayout/drawSong deleted, `songBar` stays null, NAV_SONG deselects); Continue Listening gone (listening/suggestion/listenList/listenShown deleted; glassListAll is watching-only; listAllKey/listAllSelect song paths removed); every My Music action (glassSelect NOWP/RANDOM, select() T_MUSIC/NOWP, openSide 4/SIDE_NOW, colourButton green, drawTabs playing bars) now opens the music app via the existing `openMusicApp()`; media-key forwarding to the built-in player deleted; the saver's colour-button interception (press + held = save search) deleted — colour buttons go straight to colourButton; Customize loses the My Music / Phone remote / Save-from-YouTube toggles, the whole Treat section, and the "Connect my phone" + "Save songs/videos to" rows (section renamed "Phone and downloads" → "Files"); `topAction("phone")` and `openPhonePopup` deleted and "phone" removed from TOP_CHOICES; `openKeySetup` no longer sets PhoneKeyboard.note; save-folder value/change cases rerouted to FileOps (rows gone, change is a no-op); Listener callbacks `onMyMusic` / `onMusicPlayer` / `onSaveSearch` removed from the interface.
- *MainActivity:* MyMusic.warmUp calls, MusicPlayer.driveRemoved, Treat.maybeNudge, the onMyMusic/onMusicPlayer overrides, and onSaveSearch/saveSearch (the YouTube save keyboard) deleted.
- *HomeKeyService:* the entire "save what's playing" apparatus deleted (SaveNote card, OK-twice quick-save, offerSave/tipOnce, askSave/redPressed/pasteLink/openPhone/phoneConnected/saveFromPhone/saveNowFromPhone/startSaveNow/offer/offerTyped/save/saverKey, the YouTube playback callback in watchSessions); PhoneLink start/stop deleted; filterKeys now keys off colourKeys only. Kept intact: the home-watching core, the Watched noter (Continue Watching), sleepNow/globalAction for ControlCenter.
- *TvKeyboard:* drive-music indexing (songs/singers/albums/folders) deleted; Hit.song, SONG art/picture paths deleted; SONG/SINGER/ALBUM/FOLDER route cases deleted (fall through to Discover); the YouTube-only mode (`youtube()` + the searchOnline branch + the empty-list hint) deleted; phone typing deleted wholesale (PhoneKeyboard field, QR/mini bitmaps, startPhone/showPhone/hidePhone/stopPhone/drawMini/drawPhone, the onAttachedToWindow offer, K_PHONE grid cell → wide K_SPACE, K_PHONE press/word cases, BACK-closes-QR branch, place() QR width). The K_PHONE *draw* branches (tile wash, icon name, colour) remain but are unreachable — the grid never contains K_PHONE.
- *Features:* the PHONE toggle no longer starts/stops PhoneLink in `set()` (flag kept; its Customize row is gone, as are the MUSIC and YT_SAVE rows).

**Helpers carried over instead of the OUT classes** (provenance comments in situ): `FileOps.saveFolder / setSaveFolder / inside / biggestDrive` ← YtSaver.folder/setFolder/inside + SaveFolderActivity.drive (used by MyMovies, PhoneFiles, HomeView values); `MyMoviesView.textKey` ← MyMusicView.textKey (the only MyMusicView use in My Movies); `TvKeyboard.searchableApps / searchApp / tvApps / hidden / view` ← PhoneRemote, copied unchanged (Search's "Search in <app>" rows; HomeView's Continue-open fallback now calls TvKeyboard.searchApp); `TvKeyboard.clock` ← YtSaver.clock; `MyMoviesView.savedItem` inlines YtSaver.picture's one-line prefs read.

**Updater / branding:** `Updater.REPO` = `HaythemGaja/mizan-launcher` (was NareshJagriya/tv-town-launcher). The paypal.me/jagriya link existed only in the excluded Treat pane; the only remaining "PayPal" text anywhere imported is one translation string in `assets/lang/es.json` for that removed pane (no link). Full de-branding of town strings/comments is a later phase, not Phase 0.

**Entanglement notes vs the pre-import scan — what turned out different:**
- `Voice` is NOT a word collision: it is the on-TV voice-command parser, used by MainActivity.onVoice (mic key on Home). Kept; it has nothing to do with the phone voice feature (27).
- `Subtitles` is referenced by nothing in v1.3 (the scan showed no pullers and a full-text search confirms it) — excluded as dead code rather than kept for feature 13.
- `SaveFolderActivity` is downloads-only: its sole starter was HomeView's save-folder rows and its sole consumer YtSaver. LocalSend does not use it (it uses DriveStore/PhoneFiles) — excluded, and FileOps absorbed the two folder helpers.
- `HomeView` listAll==2 is an upstream inconsistency: the field comment says "2 New this week" and select()'s NEW case sets it, but glassListAll/listAllKey/listAllSelect all treat 2 as the Continue Listening pop-up. Neutralized: the listening pop-up is gone (glassListAll closes any non-1 list) and select()'s NEW "View all" now opens Discover instead of setting listAll=2.
- `Perms.media()`'s all-three-media gate (above) forced READ_MEDIA_AUDIO into the manifest despite My Music being out.

**Phase 1 must handle (Phase 0 deliberately did not):** TvTownApp.onCreate's inits (Style, Lang, L10n, Frost, Lite, ServiceRepair.restore) never run while Sreeb's `.App` is the Application class — town state must be initialized before any town screen opens; the HomeKeyService-vs-LauncherService decision (feature 31); entry points from Sreeb's UI; town MainActivity intent filters if it is ever to be launched by the system.

## Phase 1 record (done 2026-11-30, build-verified only — on-TV pass is Haythem's)

**Result:** `:app:assembleDebug --offline` (spec recipe, MIZAN_KEYSTORE set) = **BUILD SUCCESSFUL**; APK 2,598,155 bytes (copied to ~/workspace/your_files/Sreeb-v3.23.apk, SHA-256 b02484924f429c007ccc9fbf697ba97ebd828b1c64e2475b7bf94d33a5b7a0bc); signer cert **ca1ba0177e4f1736cee1064e5078be384f9c2ab02dadade3cfa5843fd69122f8** (exact match, verified on the packaged APK); versionCode **49** / versionName **3.23** (aapt-verified; installs over v3.22). Sim from the repo root = **1271 passed, 0 failed, 1271 total**. The only sim edits are the two documented version pins (v25src + v31src) re-pinned 3.22/48 → 3.23/49 with the file's own "Re-pinned in v3.23 (intentional version bump…)" comment convention — the same re-pin every prior bump in this repo carries; no check was weakened and no other check changed. SettingsActivity's VERSION_FALLBACK went 3.22 → 3.23 in step (its own comment requires it).

**1. Init wiring (fail-open).** TvTownApp gained a public static `initTown(Context)` (marked tvtown-merge) that sets the class's static app context and runs TvTownApp.onCreate's exact sequence — Style.init, Lang.init, L10n.init, Frost.init, Lite.init, ServiceRepair.restore, plus the freeOldLookups one-time cache migration re-implemented against the passed context. Each step sits in its own try/catch(Throwable) with a Log.w, so one bad init cannot skip the rest. Sreeb's `App.onCreate` calls it LAST (after every Sreeb warm), wrapped in its own try/catch(Throwable) that only DiagLog.notes the failure — town init can never crash or block Sreeb startup. TvTownApp is still NOT the registered Application class. **HomeKeyService stays disabled**: nothing enables it, and ServiceRepair.restore is a no-op unless WRITE_SECURE_SETTINGS is granted AND the helper's own "wanted" memory exists — that memory is only written by HomeKeyService having run, so wiring restore does not enable the helper. Sreeb's LauncherService/WatcherService remain the only watchers (feature-31 decision for Phase 1: Sreeb's watchers win; town's helper stays registered-but-off).

**2. Entry points — Settings → "TV Town" category** (id `tvtown`, inserted after IPTV in the category list, glyph 🏙, description, SettingsSearch entry, and a `buildDetail` branch — the same declarations every other category uses; rows are the standard `row()` controls, so they are D-pad focusable with focus memory like all Settings rows, and Back returns through the normal Settings back path). Rows:
- **Discover** → town DiscoverActivity; **My Movies** → MyMoviesActivity; **Sports** → SportsActivity; **Speed Up TV** → CleanupActivity (all plain startActivity via a fail-open `openTown` helper).
- **Control Center** → new **TownControlCenterActivity** (town package): ControlCenter is an overlay View (`ControlCenter.open`), not an activity, so the host gives it a window and answers its five Actions with merged-app equivalents, reusing the card and its Tiles code untouched: sound → the TV's sound settings (upstream: its Bluetooth-speakers page); inputs → a system picker dialog over the same `Inputs.list` data (upstream draws the list inside HomeView); sports → SportsActivity; setUpHome → Android's accessibility settings; stockHome → HomeKeyService.setMode(STOCK) + the HOME intent. Back closes the card, which finishes the host.
- **Receive files (LocalSend)** → new **TownLocalSendActivity**: LocalSend's screen upstream is a Customize-sheet section, but the receiver is the self-contained LocalSend engine, so the host shows that section's own words (the LocalSend alias, the two how-to notes, the live status line fed by LocalSend.start's status consumer) and runs the engine while open; onDestroy stops it, as upstream's sheet-close does.
- **Check for updates** → `Updater.check(this, true, …)` against **HaythemGaja/mizan-launcher** (Phase 0 repoint); the result posts back on the UI thread, toasts "Update vX available" / "You're up to date", and a found release is kept so the row's next tap calls `Updater.install` (which itself opens the unknown-sources switch when needed). To make this callable cross-package, `Updater`, `Updater.Release` (+ its fields), `check` and `install` were made public (marked tvtown-merge); nothing else about the updater changed.
Both host activities are registered in the manifest `exported=false`, Theme.TvTown, landscape — alongside the Phase 0 components.

**3. The IPTV bridge — `data/TownIptvBridge.kt`** (new, the only door from town code to Sreeb IPTV; nothing in Sreeb's store/matcher/player changed, and Watch/Live surfaces are untouched). It reuses: `IptvClient.storeIndex / sliceBlocking / findVodBlocking / findSeriesBlocking / keyFactory`, `IptvStore.Index` categories, `WatchMatch.matchOneStreamed` (the standing matcher over the streamed key-only catalogue — the same call Watch's visible recompute makes), and `WatchPlay.playMovie / playEpisode` (the same PlayItems, PlayQueue handling and PlayerActivity launch as a Watch play; **no auto-mark token is ever attached** — a Town play never touches the tracker; series play S1 E1). API (all @JvmStatic; *Blocking = worker threads only, *Async deliver on main):
- `hasData(ctx)` — the store holds any VOD/series (index read, any thread).
- `rowsBlocking(ctx, which, limit)` — "recent-movies" / "recent-series" (the store's own first window; no per-item ingest timestamp exists) and "top-movies" / "top-series" (a bounded 400-item window sorted by the store's rating, best first) as `Row(kind, id, name, image, year, rating, category, plot)`.
- `genreShelfNames(ctx, word)` + `genreShelvesBlocking(ctx, word, limitPerShelf)` — shelves from the store categories whose NAME carries the genre word (the provider's own grouping), VOD and series apart.
- `searchShelvesBlocking(ctx, query, limit)` — the store scan's name-contains query as a Movies shelf + a Series shelf.
- `matchBlocking / matchAsync(ctx, name, year, series)` — the matcher's IPTV id or -1.
- `playAsync(activity, kind, id, onFail)` — resolve the store item on a worker, play on main.
- `playByNameAsync(activity, name, year, series, onNoMatch)` — match, then playAsync.

**4. Town-side edits (each marked `tvtown-merge:` in situ):**
- `Tmdb.Title`: two new fields, `iptvId` / `iptvKind` — set only on titles that ARE store items.
- `DiscoverActivity`: when the bridge has data — (a) search (RESULTS) runs `searchShelvesBlocking` and groups Movies/Series (never per-app); (b) every other kind except COMING_UP builds IPTV shelves via `buildIptv` (genre kinds: one shelf per matching store category, whole-library shelves as the fallback; "for you" kinds: Movies/Series in your library + Top rated movies/series), converted with `toTitle` (store art as posterUrl/backdropUrl, store rating, series plot as overview, and a per-item Library key `jw:iv<id>` / `jw:is<id>` — unique per store item and in Library.Entry's valid "jw:" shape, so My List/Watched on the title page work per item). The per-streaming-app shelf loop and `becauseYouWatched` are skipped in that mode. **Fallback, labelled:** when the store is EMPTY (no IPTV data at all), Discover keeps its upstream TMDB rows/search exactly as Phase 0 imported them — Haythem's directive governs what the merged screens use, and with no library there is nothing to draw from; the moment the store has data, TMDB rows are gone from Discover.
- `TitleActivity`: the where-to-watch load is gone — `where` stays empty for good, so the streaming-apps row (row 0) never renders and its press path is dead. Play state is now the bridge's: a store-item title starts matched (iptvId); a TMDB title starts "Checking your library…" and `load()` resolves it with `matchAsync`. The Play button reads **Play** / **Checking your library…** / **Not in your IPTV library**, is always the hero button and always D-pad reachable; pressing it when matched calls `TownIptvBridge.playAsync` (→ Sreeb's player), and when not matched toasts "Not in your IPTV library" — no streaming app is offered anywhere on the page. The Activity's `play()` / `playIn()` (DeepLinks/OpenIn play paths) were deleted. TMDB still enriches the page (details, logo, cast) — metadata only, per the directive. Trailer / My List / Watched / Rate are unchanged.
- `MainActivity.onPlay` (the funnel every Town play goes through — Home hero, Surprise Me picks via RandomSheet.Listener.open, Continue Watching): body replaced — store-item titles play via `playAsync`, TMDB titles via `playByNameAsync`, and no-match toasts "Not in your IPTV library". The DeepLinks-plan / where-to-watch / OpenIn-fallback body is deleted.
- `TvTownApp`: the `initTown` shim above. `Updater`: the visibility changes above.

**5. What remains TMDB-driven (reported precisely, per the phase brief):**
- **Surprise Me candidate generation** — `MainActivity.onPickTitles` (mood picks) and `onSearch` still draw candidates from TMDB/Catalog (with where-to-watch annotations); only their PLAY resolves through the bridge. Those generators belong to the town Home surface, which Phase 2 brings in as a home style — rewiring their candidate pools to the IPTV catalogue belongs with that phase. Music/Extras picks are untouched (they never played through streaming apps).
- **Discover's COMING_UP kind** — keeps its upstream calendar loaders (your town-Library shows' next episodes + TMDB upcoming); it has no IPTV-catalogue analogue and is not a per-streaming-app row set.
- **Discover with an empty IPTV store** — the TMDB fallback described above.
- Title-page Trailer (YouTube via DeepLinks) — a trailer is metadata, not a Play path; unchanged.

**Open issues / not done in Phase 1:** town MainActivity (Cinematic Home) is still never launched — Phase 2 makes it a Sreeb home style, and Surprise Me / universal search become reachable surfaces then (in Phase 1 the town search pop-up is only reachable from town Home). Series play from Town always starts at S1 E1 (no tracker link from Town titles yet). The Control Center host's Sound tile opens system sound settings rather than upstream's Bluetooth-speakers page, and its Inputs tile uses a system dialog rather than HomeView's drawn list. Everything is build-verified only; D-pad reachability of the new Settings rows follows from the shared row() machinery but has not been exercised on a device.

## Phase 2 record — v3.24 / vc50 (built 2026-12-01, build-verified only)

**Shipped: Sreeb v3.24** (versionCode 50, `~/workspace/your_files/Sreeb-v3.24.apk`, 2,617,735 B,
SHA-256 181a18100ef17b076b86e15dad2850d1e00cc6a0a195aaf8e1aa177d246c1273, signer cert
ca1ba0177e4f1736cee1064e5078be384f9c2ab02dadade3cfa5843fd69122f8 — the pinned key, re-verified
from the built APK; package com.mizan.launcher, vc50/vn "3.24" read back from the APK).
Sim: **1273/1273 PASS** (RESULT line confirmed; baseline was 1271 — see the sim note in §6).
Gradle build green with the spec recipe (MIZAN_KEYSTORE set, local Gradle 8.7, offline).
**Not installed on any device; nothing here is on-device verified.** Haythem's on-TV pass is
the live test, as with every phase.

**1. The Cinema style (plumbing follows the existing machinery exactly).**
`core/HomeStyle`: new const `CINEMA = "cinema"`, `normalize` branch, `isCinema()`, and VALUES
gains it last — picker order TV / Watch / Clean / Cinema. Storage is the existing per-profile
Prefs.homeStyle (key `p<profile>.home_style`, reads/writes through the codec, unchanged).
Settings: `pickHomeStyle` lists Cinema with its own label; `homeStyleLabel` names it; the
style-specific pages treat it like Clean (the fixed-layout pattern): Sort-sections shows a
Cinema note instead of controls, Home-screen-rows hides the TV row list behind a note,
Status-bar carries the "draws its own top bar" note, and the Library-sections info names
Cinema's shelves. Switching back to TV/Watch/Clean is the same picker write as always — the
Cinema host notices on its next resume and leaves (see §2). **One-time migration:** in
MainActivity.onCreate, directly after the v3.19 one-shot and in the same try/catch shape —
if the new global flag `Prefs.cinemaDefaultApplied324` (key `cinema_default_v324`, same
store as `clean_default_v319`) is unset, the ACTIVE profile's style is set to `cinema` and
the flag is set. A later deliberate switch is never overridden. **Safe mode:** the forward
(§2) checks the same inputs as `homeStyleKey()` — `prefs.safeMode || safeShell` — before
the style, so safe mode / safe shell force the TV home in MainActivity exactly as before
and Cinema is never entered; the host also re-checks the same rule on every resume and
finishes itself if safe mode was armed while it was up.

**2. Hosting — a Sreeb-side subclass of Town's own MainActivity.**
New `ui/CinemaHomeActivity.kt` **extends `com.nareshjagriya.tvtown.MainActivity`** and is
registered in the manifest `exported=false`, Theme.TvTown, landscape, singleTask, its own
`taskAffinity="com.mizan.launcher.cinema"`, **no intent filters at all**. Why this shape:
- HomeView's `Listener` is package-private to the town code, so the only way to host
  HomeView is through town MainActivity. Subclassing inherits its proven hosting wholesale
  (listener surface, network/drive receivers, minute tick, updater check, focus handling)
  instead of re-implementing — and drifting from — it. The Phase 1 host pattern (a fresh
  Sreeb activity implementing the listener) is not available here for the same reason
  `Apps` is package-private.
- Sreeb's MainActivity remains the ONLY HOME entry (its filters are untouched; town
  MainActivity's manifest entry is byte-identical to Phase 0/1 — no HOME/LEANBACK filters,
  verified in the built APK's manifest, where CinemaHomeActivity likewise has no filter).
  When the effective style is Cinema, MainActivity **forwards**: `forwardToCinemaIfNeeded()`
  runs at the end of onCreate (instead of `rebuild()`) and at the head of onResume
  (covering Home pressed while the host is up — singleTask delivers onResume — and
  returning from Settings after switching TO Cinema). MainActivity is NOT finished: it
  stays alive in its own task beneath, so when the host finishes (style changed away,
  safe mode armed) the user lands back on MainActivity, whose resume builds the newly
  effective home. The separate taskAffinity keeps MainActivity's `clearTaskOnLaunch`
  from ever finishing the host.
- Startup health is preserved: on the onCreate forward, MainActivity calls its own
  `onStartupRenderCompleted()` before returning, arming the same survival clear (the
  runnable rides the still-living MainActivity's handler; a process death inside the
  window still counts, and two uncleared deaths still arm the safe shell — which then
  blocks the forward, breaking any theoretical Cinema crash loop onto the TV home).
  The survival runnable also kicks the cold chain as usual; its landing callback does
  not rebuild MainActivity for Cinema (not a tracker-family/clean style), and the
  library bridge kicks the warms it needs itself (§3).
- The watcher is package-level (`WatcherService` compares package names), so the host
  counts as Sreeb foreground; its relaunch target is MainActivity, which forwards.
- **D-pad:** cold start lands on Town's dock row (HomeView's initial row), and the whole
  Town graph is reachable from there — Up to the hero buttons, Up again to the top bar
  (Search, the two chosen buttons, Customize), Right at the dock's end onto the tile row
  (Surprise Me / My Movies / Discover / Library / Live TV), Down from the dock into the
  covers sequence (§3), the All Apps grid from the dock's last slot. No new focus traps
  were introduced: the new shelves mirror Continue's key handling exactly (clamp at both
  ends, Up returns to the dock, Down advances a page).
- **Back:** unchanged Town behaviour — `wheel.back()` unwinds Town's own overlays
  (sheets, pickers, All Apps, info) and at the root does nothing, as a home screen's Back
  should; it can never finish the host into a void, because MainActivity is beneath it
  in its own task regardless.

**3. Sreeb features wired into the Town home** (all town-side edits marked
`tvtown-merge:`; every Sreeb surface is opt-in — with no host registered, HomeView and
TvKeyboard behave exactly as upstream):
- **Library rows — new bridge `data/TownLibraryBridge.kt`** (the only town→library door,
  mirroring TownIptvBridge's role for IPTV). `rows()` reads the worker-warmed
  TrackerClient memo and runs the SAME filters `MainActivity.prepareTrackerData` runs:
  marked prune (computed, not written back — MainActivity's next build persists it, as
  today) → filterUpNext / filterContinue → the Missed row with the marked-set +
  pending-overlay watched predicate → poster-cache backfill → want-to-watch exclusion.
  Caps: Continue 15 (Town's own cap), Up Next / Missed 20. `warm()` makes the same
  guarded warmSlim/warmStore kicks prepareTrackerData makes and re-delivers on landing;
  `kickMatches()` runs WatchPlay's visible-first recompute for the snapshot's titles
  when the match table needs it.
- **Shelves in Town home** (HomeView): the host pushes the bridge rows via
  `setSreebCards(...)` on every resume and on each warm landing. Sreeb **Continue** cards
  ride at the end of Town's Continue page (they are NOT in Town's `conts` store —
  saveConts / cont_hidden / the town pane actions never see them; OK and hold-OK on one
  short-circuit `openContDetails` to a play). **Up Next** and **Missed** are their own
  shelf pages (new Rows SUPNEXT / MISSED) in the covers' Down sequence:
  Continue → Up Next → Missed → My Watchlist → dock, empty pages skipped, with page
  dots, count pill, info panel (`shelved()` branches: the card's own art and words, no
  by-name art lookup, hint "OK to play") and Continue-identical key handling.
  **Playing a Sreeb card goes through `TownLibraryBridge.play`** — MainActivity's own
  play semantics mirrored: Continue resolves via its Up Next twin (movies via the movie
  path), Up Next/Missed re-find the snapshot item by id + episode coordinates, then
  WatchPlay resolve + play **WITH the auto-mark token** (`withToken = inSnapshot`), so
  resume/mark behaviour is Sreeb's, unlike Town titles (Phase 1's bridge attaches no
  token). Any failure fails open to the title's Details page, with the same toast the
  Watch home shows. Town home no longer shows only Town's watched-store data.
- **Hero:** the host feeds `HomeView.setHeroRows(...)` with TownIptvBridge rows
  (recent-movies 10 + recent-series 10 + top-movies 6 + top-series 6, worker thread).
  Rows cross as the bridge's public `Row` type and are converted inside the town
  package through `DiscoverActivity.toTitle` — which was moved from the private `Page`
  class up to DiscoverActivity and made public for exactly this (Page's own calls
  resolve unchanged), so a store item looks identical on every Town surface. `feed()`
  prefers the host feed while set; `freshCentre()` reads through `feed()`. Hero Play
  is Town's existing `onPlay` funnel — bridged since Phase 1.
- **Dock:** `setDockOrder(...)` — the ACTIVE profile's `Prefs.layout.favorites`, in
  Sreeb's saved order, then `"allapps"`. While set, `order()` returns it verbatim
  (Town's Customize keeps writing its carousel pref underneath; the override
  supersedes it in Cinema mode — recorded here so the behaviour is not a surprise),
  buildItems' fill-with-other-apps is skipped, and the glass dock's app cap rises
  5 → 8 (the dock's cell width already shrinks to fit). Favorites for uninstalled
  apps drop out through Town's own makeItem, as upstream. All favorites past the
  eighth remain reachable through All Apps.
- **App-lock gate:** every app launch out of HomeView (dock select and the All Apps
  grid — the only two `listener.onOpenApp` call sites) now funnels through a new
  `HomeView.openApp(...)`, which consults a host-registered `HomeView.LaunchGate`
  first. The host's gate is Sreeb's exact funnel (the `gateLockedApp` logic):
  RemoteProtocol.appRequiresPrompt over Prefs.lockedApps / remoteAppLockEnabled →
  fail-open ArrowPinDialog SETUP when no pattern exists (never locks him out) →
  unlock-grace window → ArrowPinDialog.showUnlock with stampUnlock on success and
  the shared attempt counter. The search page's app picks (APP / IN_APP hits, and the
  small keyboard's) pass the same gate via the `data/TownGate` holder (TvKeyboard is
  package-private and builds its own views, so the gate is registered in the holder
  while the host is in front, and unregistered on pause; null = upstream behaviour).
- **Entries:** two new dock tiles (ids 4/5 in Town's tile tables — glyphs LIST / TV,
  labels "Library" / "Live TV"), shown only while a host sets `setSreebTiles(true)`:
  Library → Sreeb's LibraryActivity, Live TV → IptvActivity (Watch → Live's surface),
  via `HomeView.SreebHost`. The top bar's gear (slot 3's default "settings" button)
  is overridden in the host to open **Sreeb Settings** (Android's settings remain
  reachable from inside Sreeb Settings and via the Wi-Fi/Bluetooth top buttons).
  Town's own Search and Surprise Me entries are untouched.
- **Search:** the universal search page (TvKeyboard.page) gains an **IPTV library
  section**: in page mode, `searchOnline` also runs `TownIptvBridge.searchShelvesBlocking`
  (cap 6) and the hits merge as their own contiguous block ahead of the TMDB streaming
  titles (a library hit also suppresses its TMDB twin), labelled "Your IPTV library ·
  Movie/Series · year", with their own places-row chip ("IPTV library", place 5 — the
  places row auto-fits its font). Picking one plays it through
  `TownIptvBridge.playAsync` by store id; a vanished item toasts "That title is no
  longer in your IPTV library".
- **Surprise Me:** reachable as before (dock tile + the Random pop-up); Play was
  bridged in Phase 1. **Candidate generation remains TMDB** (`onPickTitles` /
  `onSearch`) — stated plainly, per the Phase 1 record; only Play resolves through
  the library.
- **Profiles:** the dock favorites and the library shelves follow the ACTIVE Sreeb
  profile because they read the profile-scoped Sreeb stores live on every resume.
  **TV Town's own data is NOT separated per Sreeb profile** — Town keeps one store
  (its Continue list, watchlist, carousel, Customize settings) shared by whoever is
  using the TV. That is stated, not faked; making Town's store per-profile would
  mean forking its persistence, which Phase 2 does not do.

**4. Version + sim.** versionCode 50 / versionName "3.24"; SettingsActivity
VERSION_FALLBACK bumped to "3.24" (as Phase 1 did). Sim edits, all disclosed:
the two version-pin checks re-pinned 3.23/49 → 3.24/50 with the convention's comment
trail; the four `HomeStyle.VALUES` inventory checks re-pinned to
`listOf("tv", "watch", "clean", "cinema")` with "v3.24 RE-PINNED" comments — the same
treatment v3.18 gave them when Clean joined (the checks still assert the exact list);
and two ADDITIVE checks (the Cinema codec; a source check that the migration, the
forward, the picker entry and the new files are wired). No other sim edits; no check
was weakened or removed. 1271 → 1273 checks, all passing.

**5. What is NOT wired yet (honest list).**
- Surprise Me candidate generation is still TMDB (see §3) — only its Play is bridged.
- Town's own Continue cards that resume INTO a streaming app are not app-lock gated
  (they are content resumes, not app launches; Sreeb's own Continue cards are likewise
  ungated in Sreeb's homes). Dock, All Apps grid and search app launches ARE gated.
- Town's per-profile data separation does not exist (§3, Profiles).
- The Cinema home does not render Sreeb's For You / Trending / Coming Soon — Town
  home has no shelves for them; Discover (Phase 1) remains the Town surface for
  discovery, fed by the IPTV library.
- Series played from a Sreeb shelf play the exact episode the card names, with the
  tracker token — but Town-title series play (Phase 1 bridge) still starts at S1 E1;
  unchanged.
- The cold chain's landing does not re-push Cinema's shelves (the bridge's own warm
  callbacks do); a match table that lands late means an early card tap can fail open
  to Details until the next resume re-push — same fail-open the Watch home has.
- HomeKeyService (Town's home-button helper) remains disabled, as in Phase 0/1;
  Sreeb's MainActivity is the HOME entry, so it is not needed.
- Everything is build-verified only: D-pad reachability of the new shelves/tiles is
  by construction (they mirror Continue's handling and Town's tile row), not by a
  device pass.
