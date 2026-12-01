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
