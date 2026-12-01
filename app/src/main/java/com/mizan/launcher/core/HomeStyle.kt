package com.mizan.launcher.core

/**
 * Home style codec (v1.7, extended v1.8, reworked v2.2, v3.8) — pure
 * decisions, no Android imports.
 *
 * Every profile picks one home style: TV (the original rows home),
 * IPTV (the v2.2 Xtream/M3U view, spec §20) or Watch (v2.3, spec
 * §21 — the tracked-library composition with the IPTV engine
 * linked in, so matched titles play in place). The style is stored
 * per profile as a short string key; this object is the single
 * codec — Prefs reads and writes go through [normalize], so a
 * stored value can never select a renderer that does not exist.
 * The style changes PRESENTATION + COMPOSITION ONLY: the
 * underlying data (favorites, folders, allAppsOrder, locks) and
 * every menu, gate and move session are shared between the
 * styles.
 *
 * v2.2 REMOVED the iPad style (Haythem's verdict: "it is bad"). The
 * stored value "ipad" now decodes to [TV] like any other unknown
 * value, so profiles saved with iPad open in the TV style with no
 * migration step and no data loss — the iPad style never owned any
 * layout data of its own; it rendered the same favorites/folders.
 *
 * v3.8 REMOVED the Tracker-only style (Haythem 2026-10-25: the
 * Tracker view and the Watch view are exactly the same — keep
 * Watch only). The stored value "tracker" now decodes to [WATCH],
 * so profiles saved with Tracker open in the Watch style with no
 * migration step and no data loss — Watch renders the same
 * library sections (hero, Up Next, Missed, Continue, Trending,
 * For You) plus the IPTV match/play layer, which is a strict
 * superset of what the Tracker view showed. The old Tracker
 * predicate is gone: any call site that branched on the
 * Tracker style now branches on Watch, and the Tracker style
 * name must never appear in the picker, the diagnostics
 * home-style label, or a rendered home.
 *
 * v3.9 REMOVED the IPTV home style (Haythem 2026-10-25:
 * "merge iptv home view with watch home view under live,
 * keep watch, remove iptv view"). The stored value "iptv"
 * now decodes to [WATCH] the same way, so profiles saved
 * with IPTV open in Watch with no migration step and no
 * data loss — and the IPTV browser itself is NOT deleted:
 * Watch's new Live tab opens IptvActivity (Live channels
 * plus its Movies/Series/Guide/Favorites/Search tabs,
 * locks, PiP, catch-up), so a migrated profile loses no
 * IPTV feature, only the IPTV-as-home layout. The IPTV
 * const stays for the dead-via-dispatch fallback code
 * (buildIptvHome etc.) and SectionGuard's crash-fallback
 * mapping — see spec §39. Final styles: TV / Watch.
 *
 * v3.18 ADDED the Clean Tracker style (Haythem 2026-10-31:
 * "build it as sreeb update, i want full tracker as look
 * with the same clean your tv style"). The stored key is
 * "clean" — deliberately NOT "tracker": v3.8 migrates a
 * stored "tracker" to Watch, and reusing that key would
 * resurrect migrated profiles into a different home.
 * Clean renders the tracker library in a FIXED layout
 * (core/CleanHome) with minimal chrome and no settings-
 * driven order — the TV/Watch settings stores are never
 * read by this home, so switching styles loses nothing
 * and the complicated settings simply don't apply here.
 *
 * v3.24 ADDED the Cinema style (tvtown-merge Phase 2 —
 * Haythem 2026-12-01: TV Town's Cinematic Home becomes the
 * main home inside Sreeb, Sreeb features wired in). The
 * stored key is "cinema". The renderer is TV Town's
 * HomeView, hosted by ui/CinemaHomeActivity; Sreeb's
 * MainActivity stays the only HOME entry and forwards to
 * the host when the effective style is Cinema (safe mode /
 * safe shell still force TV before the forward is even
 * considered — see MainActivity.homeStyleKey). Like Clean,
 * Cinema reads none of the TV/Watch home-layout stores:
 * its dock comes from the active profile's favorites
 * (shared store, read live) and its rows from the shared
 * library/IPTV stores via the town bridges, so switching
 * styles loses nothing.
 */
object HomeStyle {

    const val TV = "tv"
    const val IPTV = "iptv"
    const val WATCH = "watch"
    const val CLEAN = "clean"
    const val CINEMA = "cinema"

    /** Picker order: TV first (the fallback), then Watch, then Clean Tracker, then Cinema. */
    val VALUES: List<String> = listOf(TV, WATCH, CLEAN, CINEMA)

    /**
     * The codec: the exact "watch" key selects Watch; the
     * removed "tracker" and "iptv" keys migrate to Watch;
     * the exact "clean" key selects Clean Tracker; the
     * exact "cinema" key selects Cinema (v3.24);
     * EVERYTHING else — missing, empty, garbled, "TV" in the
     * wrong case, an old backup, and the removed "ipad" — is
     * TV.
     */
    fun normalize(raw: String?): String = when (raw) {
        "tracker" -> WATCH
        "iptv" -> WATCH
        WATCH -> WATCH
        CLEAN -> CLEAN
        CINEMA -> CINEMA
        else -> TV
    }

    fun isIptv(style: String): Boolean = style == IPTV

    fun isWatch(style: String): Boolean = style == WATCH

    fun isClean(style: String): Boolean = style == CLEAN

    fun isCinema(style: String): Boolean = style == CINEMA
}
