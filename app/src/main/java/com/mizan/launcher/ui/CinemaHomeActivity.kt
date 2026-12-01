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
import com.mizan.launcher.data.IptvClient
import com.mizan.launcher.data.IptvShelves
import com.mizan.launcher.data.PlayItem
import com.mizan.launcher.data.PlayQueue
import com.nareshjagriya.tvtown.HomeView
import kotlin.concurrent.thread

/** TV Town presentation of the active IPTV library and favorite apps. */
class CinemaHomeActivity : com.nareshjagriya.tvtown.MainActivity(),
    HomeView.SreebHost, HomeView.LaunchGate, TownLaunchGate {

    private val events=android.os.Handler(android.os.Looper.getMainLooper())
    private val cleared=Runnable { StartupHealthStore.markCleared(this) }
    private var visible=false
    private val onRemote: () -> Unit = { runOnUiThread { if (visible) refreshHome() } }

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
        visible=true
        TownGate.searchGate = this
        com.mizan.launcher.data.RemoteRefresh.onRefresh=onRemote
        refreshHome()
    }

    private fun refreshHome() {
        if(intent.getBooleanExtra("primary_home",false) && (sreebPrefs.safeMode || StartupHealthStore.safeShellArmed || sreebPrefs.homeStyle!="cinema")) {
            finish()
            return
        }
        if(sreebPrefs.remoteRefreshPending) {
            sreebPrefs.remoteRefreshPending=false
            if(IptvClient.anyConfigured(this)) IptvClient.refreshAsync(this,true) { runOnUiThread { if(visible && !IptvClient.isIngesting()) pushSreebHome() } }
        }
        pushSreebHome()
        homeView()?.post { com.mizan.launcher.data.DiagLog.recordFirstFrame(this) }
        events.removeCallbacks(cleared)
        events.postDelayed(cleared,10000)
    }

    override fun onPause() {
        visible=false
        events.removeCallbacks(cleared)
        if(com.mizan.launcher.data.RemoteRefresh.onRefresh === onRemote) com.mizan.launcher.data.RemoteRefresh.onRefresh=null
        generation++
        if (TownGate.searchGate === this) TownGate.searchGate = null
        super.onPause()
    }

    @Deprecated("TV remote back")
    override fun onBackPressed() {
        if (homeView()?.hasOpenLayer() == true || intent.getBooleanExtra("primary_home",false)) super.onBackPressed() else finish()
    }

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
        val profile=sreebPrefs.currentProfile
        val feed=sreebPrefs.mediaFeed()
        val token=++generation
        if (displayedProfile != profile || displayedFeed != feed) {
            mediaShelves=emptyMap()
            displayedFeed=feed
            wheel.setIptvShelves(linkedMapOf())
            wheel.setSreebCards(emptyList(),emptyList(),emptyList())
            wheel.setHeroRows(emptyList())
            displayedProfile=profile
        }
        thread(name="cinema-library") {
            val shelves=runCatching { IptvShelves.load(applicationContext) }.getOrDefault(emptyMap())
            val featured=(listOf("trendingmovies","trendingtv","foryou").flatMap { shelves[it].orEmpty() }
                .map { it.item }.filter { it.kind=="vod" || it.kind=="series" }.distinctBy { it.resumeKey }.take(20)).map {
                TownIptvBridge.Row(it.kind,it.id.toLong(),it.title,it.icon,0,"",it.meta,"")
            }
            val recent = listOf("recent-movies","recent-series","live").flatMap { TownIptvBridge.rowsBlocking(applicationContext,it,6) }
            val hero=(featured+recent).distinctBy { it.kind to it.id }.sortedBy { it.image.isBlank() }.take(24)
            runOnUiThread {
                if (isFinishing || isDestroyed || generation!=token || profile!=sreebPrefs.currentProfile || feed!=sreebPrefs.mediaFeed()) return@runOnUiThread
                mediaShelves=shelves
                fun cards(key:String)=shelves[key].orEmpty().mapIndexed { i,c ->
                    HomeView.SreebCard(key,i+1L,0,0,c.name,c.detail,"",c.item.icon,c.item.icon,c.progress)
                }
                wheel.setSreebCards(cards("continue"),cards("upnext"),cards("missed"))
                val pages=linkedMapOf<String,List<HomeView.SreebCard>>()
                val layout=sreebPrefs.layout
                for(key in com.mizan.launcher.core.RowOrder.normalize(layout.rowOrder)) {
                    val name=IptvShelves.labels[key] ?: continue
                    if(layout.isRowVisible(key) && cards(key).isNotEmpty()) pages[name]=cards(key)
                }
                wheel.setIptvShelves(pages)
                wheel.setHeroRows(hero)
                com.mizan.launcher.data.DiagLog.recordHomeComplete(this)
            }
        }
    }
    private var displayedFeed: String? = null
    private var displayedProfile=-1
    private var generation=0
    private var mediaShelves: Map<String,List<IptvShelves.Card>> = emptyMap()

    override fun onSreebPlay(kind: String, tmdbId: Long, season: Int, episode: Int) {
        mediaShelves[kind]?.getOrNull(tmdbId.toInt()-1)?.open(this)
    }

    override fun onSreebLibrary() {
        try {
            startActivity(IptvActivity.intent(this,IptvActivity.TAB_FAVORITES))
        } catch (e: Exception) {
            // No dead tile: say so rather than swallowing the tap.
            Toast.makeText(this, "Couldn't open your library", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSreebBrowse(tab:String) {
        if(tab=="setup") startActivity(Intent(this,SettingsActivity::class.java).putExtra("category","iptv"))
        else startActivity(IptvActivity.intent(this,tab))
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
    override fun onSreebSettings() {
        try {
            startActivity(Intent(this, SettingsActivity::class.java))
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn’t open Sreeb settings", Toast.LENGTH_SHORT).show()
        }
    }
}
