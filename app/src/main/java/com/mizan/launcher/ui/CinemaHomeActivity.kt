package com.mizan.launcher.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.mizan.launcher.core.HomeStyle
import com.mizan.launcher.core.RemoteProtocol
import com.mizan.launcher.core.Themes
import com.mizan.launcher.R
import com.mizan.launcher.data.Prefs
import com.mizan.launcher.data.StartupHealthStore
import com.mizan.launcher.data.TownGate
import com.mizan.launcher.data.TownIptvBridge
import com.mizan.launcher.data.TownLaunchGate
import com.mizan.launcher.data.TownLibraryBridge
import com.nareshjagriya.tvtown.HomeView
import kotlin.concurrent.thread

/**
 * tvtown-merge Phase 2 (v3.24): the Cinema home's host — TV
 * Town's own MainActivity (its proven HomeView hosting: the
 * Listener surface, the network/drive receivers, the minute
 * tick, the updater check), subclassed so Sreeb can wire its
 * features into the Town home without forking any of that.
 *
 * Why a subclass: HomeView's Listener is package-private to
 * the town code, so the ONLY way to host HomeView is through
 * town MainActivity — and subclassing inherits its hosting
 * wholesale instead of re-implementing (and drifting from)
 * it. This activity is NOT a HOME entry and never will be:
 * Sreeb's MainActivity stays the only HOME activity and
 * forwards here (its own task) when the effective style is
 * Cinema. When the style stops being Cinema (a switch in
 * Settings, safe mode, the safe shell), this host finishes
 * and the user lands back on Sreeb's MainActivity, which
 * builds the newly effective home.
 *
 * What the subclass changes, all of it Sreeb wiring:
 *  - app launches (dock + All Apps grid + search) pass
 *    through Sreeb's app-lock gate — the exact check and
 *    dialogs MainActivity.gateLockedApp uses;
 *  - the top bar's gear opens SREEb Settings, not Android's;
 *  - the dock is the ACTIVE Sreeb profile's favorites, in
 *    their saved order, then All apps (HomeView dock
 *    override);
 *  - the hero is fed from the IPTV library through
 *    TownIptvBridge rows (Play on it is bridged, as in
 *    Phase 1);
 *  - the covers' Down sequence gains Sreeb's own Continue /
 *    Up Next / Missed shelves through TownLibraryBridge, and
 *    playing one keeps full tracker semantics;
 *  - the dock's tile row gains Library and Live TV tiles
 *    opening Sreeb's LibraryActivity / IptvActivity.
 *
 * Town's per-profile data is NOT separated by Sreeb
 * profile: TV Town keeps one store of its own (its Continue
 * list, watchlist, carousel, Customize) shared by whoever
 * is signed in — only the Sreeb-fed surfaces above (dock
 * favorites, library shelves) follow the active profile,
 * because they read the profile-scoped Sreeb stores live.
 * That is stated, not faked: see MERGE_TVTOWN.md Phase 2.
 */
class CinemaHomeActivity : com.nareshjagriya.tvtown.MainActivity(),
    HomeView.SreebHost, HomeView.LaunchGate, TownLaunchGate {

    private val sreebPrefs: Prefs by lazy { Prefs(this) }

    private fun homeView(): HomeView? = try {
        findViewById(R.id.home)
    } catch (e: Exception) {
        null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Register the Sreeb wiring on Town's home view. Every
        // registration is opt-in: without them HomeView behaves
        // exactly as upstream.
        try {
            homeView()?.let { wheel ->
                wheel.setSreebHost(this)
                wheel.setLaunchGate(this)
                wheel.setSreebTiles(true)
            }
        } catch (e: Exception) {
            // Wiring must never block the home itself.
        }
    }

    override fun onResume() {
        super.onResume()
        // The style moved on (Settings switch, safe mode, safe
        // shell): leave, revealing Sreeb's MainActivity, which
        // builds the effective home. Checked AFTER super so the
        // town lifecycle stays paired.
        if (!stillCinema()) {
            finish()
            return
        }
        TownGate.searchGate = this
        pushSreebHome()
    }

    override fun onPause() {
        if (TownGate.searchGate === this) TownGate.searchGate = null
        super.onPause()
    }

    /** The effective-style rule, identical to MainActivity.homeStyleKey: safe anything forces TV. */
    private fun stillCinema(): Boolean {
        return try {
            val p = sreebPrefs
            !p.safeMode && !StartupHealthStore.safeShellArmed && HomeStyle.isCinema(p.homeStyle)
        } catch (e: Exception) {
            false
        }
    }

    // ------------------------------------------------------------ Sreeb wiring pushes

    private fun pushSreebHome() {
        val wheel = homeView() ?: return
        // Dock: the active profile's favorites, in Sreeb's saved
        // order, then the app grid entry. Read live on every
        // resume, so a profile switch or a favorites edit in
        // Sreeb's own homes is reflected here.
        try {
            val favs = sreebPrefs.layout.favorites.filter { it.isNotBlank() }
            wheel.setDockOrder(favs + listOf("allapps"))
        } catch (e: Exception) {
            // The dock keeps Town's own order rather than failing.
        }
        pushCards()
        // A cold memo warms exactly as the Watch home warms it;
        // each landing re-pushes the shelves.
        TownLibraryBridge.warm(this) {
            runOnUiThread { if (!isFinishing && !isDestroyed) pushCards() }
        }
        pushHero()
    }

    private fun pushCards() {
        val wheel = homeView() ?: return
        try {
            val rows = TownLibraryBridge.rows(this)
            wheel.setSreebCards(
                rows.cont.map { it.toHomeCard() },
                rows.upNext.map { it.toHomeCard() },
                rows.missed.map { it.toHomeCard() }
            )
            TownLibraryBridge.kickMatches(this, rows)
        } catch (e: Exception) {
            // Shelves stay as they were; the home never fails over rows.
        }
    }

    private fun TownLibraryBridge.Card.toHomeCard(): HomeView.SreebCard =
        HomeView.SreebCard(kind, tmdbId, season, episode, title, line, overview, image, poster, frac)

    /** The hero feed: the IPTV library's recent + top rows, worker thread (store slices). */
    private fun pushHero() {
        val appCtx = applicationContext
        thread(name = "mizan-cinema-hero") {
            val rows = try {
                val out = ArrayList<TownIptvBridge.Row>()
                out.addAll(TownIptvBridge.rowsBlocking(appCtx, "recent-movies", 10))
                out.addAll(TownIptvBridge.rowsBlocking(appCtx, "recent-series", 10))
                out.addAll(TownIptvBridge.rowsBlocking(appCtx, "top-movies", 6))
                out.addAll(TownIptvBridge.rowsBlocking(appCtx, "top-series", 6))
                out
            } catch (e: Exception) {
                emptyList()
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) homeView()?.setHeroRows(rows)
            }
        }
    }

    // ------------------------------------------------------------ HomeView.SreebHost

    /** A Sreeb shelf card: play through the library bridge, WITH tracker semantics. */
    override fun onSreebPlay(kind: String, tmdbId: Long, season: Int, episode: Int) {
        TownLibraryBridge.play(this, kind, tmdbId, season, episode)
    }

    override fun onSreebLibrary() {
        try {
            startActivity(Intent(this, LibraryActivity::class.java))
        } catch (e: Exception) {
            // No dead tile: say so rather than swallowing the tap.
            Toast.makeText(this, "Couldn't open your library", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSreebLive() {
        try {
            startActivity(Intent(this, IptvActivity::class.java))
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't open Live TV", Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------ the app-lock gate

    /**
     * HomeView.LaunchGate + TownLaunchGate (the search page's
     * gate, via the TownGate holder): Sreeb's app lock,
     * the same funnel MainActivity.gateLockedApp is — the
     * membership + suspension check (RemoteProtocol over
     * Prefs.lockedApps / remoteAppLockEnabled), the fail-open
     * pattern SETUP when a locked app is met before any
     * pattern exists (the launcher never locks Haythem out of
     * his own TV), the unlock-grace window, and the shared
     * ArrowPinDialog prompts with the same attempt counter.
     */
    override fun check(pkg: String, label: String, proceed: Runnable) {
        val onPass = { proceed.run() }
        try {
            val p = sreebPrefs
            if (!RemoteProtocol.appRequiresPrompt(p.lockedApps.contains(pkg), p.remoteAppLockEnabled)) {
                onPass()
                return
            }
            if (p.arrowPin.isEmpty()) {
                ArrowPinDialog.showSetup(
                    activity = this,
                    title = "Set an arrow pattern to lock $label",
                    accent = accentColor(),
                    onDone = { seq ->
                        p.arrowPin = seq
                        Toast.makeText(this, "Arrow lock set", Toast.LENGTH_SHORT).show()
                        onPass()
                    }
                )
                return
            }
            if (p.withinUnlockGrace()) {
                onPass()
                return
            }
            ArrowPinDialog.showUnlock(
                activity = this,
                title = "$label is locked",
                accent = accentColor(),
                storedEncoded = p.arrowPin,
                onSuccess = {
                    p.stampUnlock()
                    onPass()
                },
                onWrongAttempt = { p.arrowAttempts = p.arrowAttempts + 1 }
            )
        } catch (e: Exception) {
            // A gate failure must never strand the user outside his own apps.
            onPass()
        }
    }

    /** The profile theme's accent, as the Sreeb homes resolve it for the same dialog. */
    private fun accentColor(): Int = try {
        Themes.preset(sreebPrefs.themeId).accent
    } catch (e: Exception) {
        0xFF8FE6FF.toInt()
    }

    // ------------------------------------------------------------ town listener overrides

    /** The top bar's gear is Sreeb Settings in the Cinema home (Android's stays one page deeper, inside it). */
    override fun onSystemSettings() {
        try {
            startActivity(Intent(this, SettingsActivity::class.java))
        } catch (e: Exception) {
            super.onSystemSettings()
        }
    }
}
