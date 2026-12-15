# Sreeb 4.0 for Android TV

Sreeb opens on the original TV Town carousel, with artwork, title pages and a poster wheel drawn by TV Town. The home reads the movies, series and live channels in your IPTV account. Use the D-pad to select a title, OK to open it, and Back to return to the previous screen.

## Connect a library

1. Open **Settings › IPTV**. Enter an Xtream server, username and password, or enter an M3U playlist URL. Both sources can be used together.
2. For a playlist, add the XMLTV programme-guide URL if your provider supplies one. Choose **Refresh now** and wait for the movie, series and channel counts to appear.
3. Return home. Open **Movies**, **TV Shows** or **Live TV** to browse. Search looks across all three. Select a show to choose its season and episode. On playlists, episode names such as `Harbor S02E03` group episodes into seasons. Provider groups and stream paths help distinguish movies from live channels.

**Settings › Sort sections** controls the order and visibility of the home shelves. **Settings › Look & wallpaper › Home style** switches between TV Town Cinema and Compact TV. New profiles use Cinema. An explicit Compact TV selection carries over on upgrade.

## Home shelves

| Shelf | Where the titles come from |
| --- | --- |
| Trending movies and TV shows | Chart categories supplied by the provider, followed by the active profile’s most-played titles over the past seven days. Each playback session counts once. On a new library with no chart, the shelf opens the catalogue until viewing starts. |
| Continue watching | Unfinished IPTV movies and episodes with a saved playback position. Select a card to resume. |
| Up Next | The next available episode in the current series when the previous one finishes or reaches the credits threshold. |
| For You | Titles in categories you watch or save. On a new profile the shelf uses provider ratings and catalogue order. |
| Want to Watch | Movies, shows and channels saved to IPTV favorites. The title page and IPTV browser use the same list. |
| Missed · Catch-up TV | Recent listings for visible live channels with a supported replay stream. |
| This week on live TV | Upcoming programmes from the guide. A programme card can open its channel or the guide. |

The player uses AndroidX Media3 for movies, episodes and channels, including HLS and DASH. Its TV controls offer seeking on supported streams, track and subtitle selection, playback speed, aspect ratio, previous/next within a queue and retry. Availability of tracks, replay, artwork and guide listings depends on the provider. Local viewing activity supplies the shelves. The dedicated tracker has been removed.

## Upgrade from the merged 3.24 launcher

The application ID remains `com.mizan.launcher`. Version 4.0 uses version code 51. An in-place Android update requires the certificate used to sign the installed application. Keep the existing install and its data. If you only have a new debug key, use a separate test device or emulator for that build.

The first library load imports the old on-device catalogue into SQLite. It reclassifies legacy playlist entries, keeps matching favorites, and copies each profile’s saved IPTV positions. After migration, playback history and favorites are associated with both the profile and its configured IPTV sources. An interrupted database refresh rolls back. Launcher settings and the phone-remote companion retain their existing formats.

TV Town’s older Want to Watch list was shared across the household. Matching entries import into the lowest-numbered existing profile when its home opens. The migration uses the IPTV identity or a unique title match and the available year. Titles absent from the connected catalogue stay in the legacy data. Removing a migrated favorite keeps it removed.

## Build and verify

Use JDK 17, Android SDK platform 34 and Gradle 8.7 (included wrapper). From the project root:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. For an in-place update, provide `MIZAN_KEYSTORE`, `MIZAN_STOREPASS`, `MIZAN_KEY_ALIAS` and `MIZAN_KEYPASS` for the original signing key before building. The optional companion is a separate Gradle project under `phone-remote/`.

`python3 verification/run.py` (needs JDK 17 `java` and `javac` on PATH) runs host checks for settings focus, playlist classification, database transactions, chart ranking, next episodes, Android component registration and Java source syntax. With FFmpeg installed, it also decodes the bundled MP4, HLS and DASH fixtures. The Android instrumentation suite exercises the real player with those fixtures, legacy migration, source isolation and settings focus restoration. The workflow in `.github/workflows/android.yml` includes a build and an emulator run. The files under `sim/` and the root TEST_LOG files describe historical versions.
