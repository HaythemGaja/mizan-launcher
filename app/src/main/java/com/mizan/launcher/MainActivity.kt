package com.mizan.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import com.mizan.launcher.core.*
import com.mizan.launcher.data.*
import com.mizan.launcher.ui.*
import java.util.concurrent.Executors

/** Native TV home. Every media tile is backed by the active IPTV source or a local resume entry. */
class MainActivity : Activity() {
    private data class Tile(val key: String, val name: String, val sub: String = "",
        val image: String = "", val icon: android.graphics.drawable.Drawable? = null, val open: () -> Unit)
    private val prefs by lazy { Prefs(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val buttons = linkedMapOf<String, View>()
    private lateinit var rail: LinearLayout
    private lateinit var body: LinearLayout
    private var rows = LinkedHashMap<String, List<Tile>>()
    private var focusKey = "home"
    private var generation = 0
    private var active = false
    private var wallpaper: android.graphics.Bitmap? = null
    private var wallpaperKey = ""
    private var accent = 0xff84dfd7.toInt()
    private val clearStartup = Runnable { StartupHealthStore.markCleared(this) }
    private val refreshRemote: () -> Unit = { runOnUiThread { if (active) reload() } }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        focusKey = state?.getString("focus") ?: "home"
        RemoteRefresh.onRefresh = refreshRemote
    }
    override fun onResume() {
        super.onResume()
        active = true
        RemoteRefresh.onRefresh = refreshRemote
        prefs.sp.edit().putLong("own_foreground_at", System.currentTimeMillis()).apply()
        if (!safe() && prefs.homeStyle==HomeStyle.CINEMA) {
            startActivity(Intent(this,CinemaHomeActivity::class.java).putExtra("primary_home",true))
            return
        }
        reload()
    }
    override fun onPause() {
        active = false
        generation++
        main.removeCallbacks(clearStartup)
        super.onPause()
    }
    override fun onDestroy() {
        if (RemoteRefresh.onRefresh === refreshRemote) RemoteRefresh.onRefresh = null
        worker.shutdownNow()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
    override fun onConfigurationChanged(config: Configuration) { super.onConfigurationChanged(config); if (active) reload() }
    override fun onSaveInstanceState(state: Bundle) { super.onSaveInstanceState(state); state.putString("focus", focusKey) }
    override fun onNewIntent(value: Intent) { super.onNewIntent(value); setIntent(value); focusKey = "home"; buttons["home"]?.requestFocus() }
    @Deprecated("Android TV remote")
    override fun onBackPressed() {
        buttons["home"]?.requestFocus()
        if (::body.isInitialized) (body.parent as? ScrollView)?.smoothScrollTo(0, 0)
    }
    override fun onKeyDown(key: Int, event: KeyEvent): Boolean {
        if (key == KeyEvent.KEYCODE_SEARCH) { if (event.repeatCount == 0) open(SearchActivity::class.java); return true }
        return super.onKeyDown(key, event)
    }
    private fun open(cls: Class<*>) = startActivity(Intent(this, cls))
    private fun browse(tab: String) = startActivity(IptvActivity.intent(this, tab))
    private fun settings(category: String? = null) {
        startActivity(Intent(this, SettingsActivity::class.java).apply { if (category != null) putExtra("category", category) })
    }
    private fun dp(v: Int) = Ui.dp(this, v)
    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(if (bold) -1 else 0xffc4cfd6.toInt())
        if (bold) setTypeface(typeface, Typeface.BOLD)
        maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
    }
    private fun panel(a: Int, b: Int, radius: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(a, b)).apply { cornerRadius = dp(radius).toFloat() }
    private fun bind(view: View, tile: Tile) {
        buttons[tile.key] = view
        view.id = View.generateViewId()
        view.isFocusable = true; view.isClickable = true
        view.contentDescription = listOf(tile.name, tile.sub).filter { it.isNotBlank() }.joinToString(", ")
        view.setOnClickListener { tile.open() }
        val original = view.background
        view.setOnFocusChangeListener { v, selected ->
            v.foreground = if (selected) GradientDrawable().apply {
                setColor(0x0878e6df); setStroke(dp(3), accent); cornerRadius = dp(13).toFloat()
            } else null
            if (selected) focusKey = tile.key
            v.background = original
        }
    }
    private fun safe() = prefs.safeMode || StartupHealthStore.safeShellArmed
    private fun reload() {
        if (prefs.remoteRefreshPending) {
            prefs.remoteRefreshPending=false
            if(IptvClient.anyConfigured(this)) IptvClient.refreshAsync(this,true) { runOnUiThread { if(active && !IptvClient.isIngesting()) reload() } }
        }
        val token = ++generation
        val profile = prefs.currentProfile
        // Build an immediately usable shell before opening the catalogue or scanning apps.
        rows = LinkedHashMap()
        val restore = focusKey
        render(restore)
        val wallKey = "$profile|${prefs.wallpaperKind}|${prefs.wallpaperValue}|${prefs.weatherData}"
        val previousWallpaper = if (wallKey == wallpaperKey) wallpaper else null
        worker.execute {
            val art = if (safe()) null else previousWallpaper ?: when (prefs.wallpaperKind) {
                "image", "reddit", "weather" -> AccentUtil.wallpaperBitmap(this,prefs)
                "bing" -> AccentUtil.loadImageFile(prefs.wallpaperValue)
                else -> null
            }
            val data = try { loadRows() } catch (e: Exception) {
                Prefs.noteError(this, "homeLibrary", e)
                LinkedHashMap<String, List<Tile>>()
            }
            runOnUiThread {
                if (!active || isDestroyed || token != generation || prefs.currentProfile != profile) return@runOnUiThread
                val target = if (focusKey == "home" && restore !in buttons) restore else focusKey
                wallpaper = art
                wallpaperKey = wallKey
                rows = data
                render(target)
                main.removeCallbacks(clearStartup)
                main.postDelayed(clearStartup, if (StartupHealthStore.safeShellArmed) 0L else 10000L)
            }
        }
    }
    private fun render(restore: String) {
        buttons.clear()
        val preset = Themes.preset(prefs.themeId)
        accent = prefs.accentOverride.takeIf { preset.dynamic && it != 0 } ?: preset.accent
        val root = LinearLayout(this)
        root.background = when (prefs.wallpaperKind) {
            "solid" -> android.graphics.drawable.ColorDrawable(prefs.wallpaperValue.toIntOrNull() ?: preset.bgTop)
            "gradient" -> Themes.gradient(prefs.wallpaperValue).let { panel(it.top,it.bottom,0) }
            else -> wallpaper?.takeIf { wallpaperKey.startsWith("${prefs.currentProfile}|") && !safe() }
                ?.let { android.graphics.drawable.BitmapDrawable(resources,it) } ?: panel(preset.bgTop,preset.bgBottom,0)
        }
        root.isBaselineAligned = false
        val compact = resources.configuration.screenWidthDp < 650
        rail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(12), dp(10), dp(12)) }
        rail.addView(text("Sreeb", if (compact) 21f else 28f, true).apply { setPadding(dp(8),0,0,dp(12)) })
        val navScroll = ScrollView(this).apply { isFocusable = false; isVerticalScrollBarEnabled = false; addView(rail) }
        navScroll.setBackgroundColor(if(prefs.glassLook) 0xb5101c24.toInt() else 0xff101c24.toInt())
        root.addView(navScroll, LinearLayout.LayoutParams(dp(if (compact) 102 else 145), -1))
        val destinations = listOf(
            Tile("home","Home") { buttons["feature"]?.requestFocus() },
            Tile("live","Live TV") { browse(IptvActivity.TAB_LIVE) },
            Tile("movies","Movies") { browse(IptvActivity.TAB_MOVIES) },
            Tile("series","TV shows") { browse(IptvActivity.TAB_SERIES) },
            Tile("guide_nav","Programme guide") { open(IptvGuideActivity::class.java) },
            Tile("library","My library") { browse(IptvActivity.TAB_FAVORITES) },
            Tile("apps","Apps") { open(AllAppsActivity::class.java) },
            Tile("search","Search") { open(SearchActivity::class.java) },
            Tile("town","TV Town") { open(CinemaHomeActivity::class.java) },
            Tile("settings","Settings") { settings() }
        )
        for (t in destinations) {
            val v = text(t.name, if (compact) 14f else 16f, true)
            v.gravity = Gravity.CENTER_VERTICAL
            v.setPadding(dp(10),0,0,0)
            v.background = panel(0x14000000,0x08000000,12)
            rail.addView(v, LinearLayout.LayoutParams(-1,dp(43)).apply { bottomMargin=dp(3) })
            bind(v,t)
        }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(15),dp(20),dp(28)) }
        val scroller = ScrollView(this).apply { isFocusable = false; addView(body) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column,LinearLayout.LayoutParams(0,-1,1f))
        val config = prefs.layout.statusBar
        if (config.showBar) {
            val header = LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(8),dp(4),dp(8),dp(4)) }
            val alpha = if (config.opacity == "solid") 255 else 155
            if (config.background != "transparent") header.setBackgroundColor(
                (if(config.background == "black") 0 else preset.bgTop and 0x00ffffff) or (alpha shl 24))
            if(config.showTileProfile) header.addView(text(prefs.profileDisplayName(prefs.currentProfile),16f*config.textScale(),true))
            header.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
            val info = mutableListOf<String>()
            if(config.showWeather && prefs.cachedWeather.isNotBlank()) info.add(prefs.cachedWeather)
            if(config.showNetwork) {
                val net = getSystemService(android.net.ConnectivityManager::class.java)
                info.add(if(net?.activeNetwork != null) "Online" else "Offline")
            }
            if(config.showBluetooth) {
                val enabled = runCatching { getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()
                if(enabled == true) info.add("Bluetooth")
            }
            header.addView(text(info.joinToString(" · "),13f*config.textScale()))
            val format = listOfNotNull(config.datePattern().takeIf { config.showDate },config.clockPattern().takeIf { config.showClock }).joinToString("   ")
            if(format.isNotEmpty()) header.addView(TextClock(this).apply {
                format12Hour=format; format24Hour=format; textSize=16f*config.textScale(); setTextColor(-1); setPadding(dp(10),0,0,0)
            })
            if(prefs.stickyStatusBar) column.addView(header) else body.addView(header)
        }
        column.addView(scroller,LinearLayout.LayoutParams(-1,0,1f))
        val featured = rows["Continue watching"]?.firstOrNull() ?: rows["Movies"]?.firstOrNull() ?: rows["TV shows"]?.firstOrNull() ?: rows["Live TV"]?.firstOrNull()
        val lead = featured ?: if (IptvClient.anyConfigured(this)) Tile("guide","Live TV guide","Open programme guide") { open(IptvGuideActivity::class.java) }
            else Tile("setup","Connect your IPTV library","Set up Xtream or an M3U playlist") { settings("iptv") }
        val hero = FrameLayout(this)
        hero.background = panel(0xff265666.toInt(),0xff172732.toInt(),14)
        Ui.roundClip(hero,14,this)
        if (lead.image.isNotBlank()) {
            // Poster art renders COMPLETE, never centre-cropped (the
            // v3.7 PosterCards rule): a 2:3 poster in this landscape
            // hero would otherwise lose its top and bottom.
            val iv = ImageView(this).apply { scaleType=ImageView.ScaleType.FIT_CENTER }
            hero.addView(iv,FrameLayout.LayoutParams(-1,-1)); TmdbImages.load(lead.image,iv,960)
        }
        val label = LinearLayout(this).apply {
            gravity=Gravity.BOTTOM; orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(12),dp(18),dp(14))
            background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0xdd101b26.toInt(),0x18101b26))
        }
        label.addView(text(lead.name,if(compact) 23f else 30f,true))
        if (lead.sub.isNotBlank()) label.addView(text(lead.sub,15f))
        hero.addView(label,FrameLayout.LayoutParams(-1,-1))
        body.addView(hero,LinearLayout.LayoutParams(-1,dp(if (prefs.homeStyle == HomeStyle.TV || safe()) 106 else 176)).apply {topMargin=dp(12)})
        bind(hero,lead.copy(key="feature"))
        val lines = mutableListOf<List<View>>(listOf(hero))
        for ((name,tiles) in rows) {
            if (tiles.isEmpty()) continue
            body.addView(text(name,19f,true).apply {setPadding(0,dp(16),0,dp(5))})
            val line = LinearLayout(this)
            val h = HorizontalScrollView(this).apply { isFocusable=false; isHorizontalScrollBarEnabled=false; addView(line) }
            body.addView(h)
            val views = mutableListOf<View>()
            for (t in tiles) {
                val tile = LinearLayout(this).apply {
                    orientation=LinearLayout.VERTICAL; setPadding(dp(7),dp(7),dp(7),dp(7))
                    background=panel(0xff273c49.toInt(),0xff1b2934.toInt(),12)
                }
                if (t.icon != null || t.image.isNotBlank()) {
                    val art = ImageView(this)
                    // Never centre-crop poster art (v3.7 rule): the
                    // tile's landscape art box would cut a 2:3 poster.
                    art.scaleType=ImageView.ScaleType.FIT_CENTER
                    tile.addView(art,LinearLayout.LayoutParams(-1,dp(if(t.icon!=null) 44 else 105)))
                    if(t.icon!=null) art.setImageDrawable(t.icon) else TmdbImages.load(t.image,art,400)
                }
                tile.gravity=Gravity.CENTER_VERTICAL
                tile.addView(text(t.name,15f,true))
                if(t.sub.isNotBlank()) tile.addView(text(t.sub,12f))
                bind(tile,t)
                line.addView(tile,LinearLayout.LayoutParams(dp(if(compact) 112 else 142),-1).apply {rightMargin=dp(7)})
                views.add(tile)
            }
            lines.add(views)
        }
        val nav = destinations.map { buttons.getValue(it.key) }
        nav.forEachIndexed { i,v ->
            v.nextFocusUpId=nav[(i-1).coerceAtLeast(0)].id; v.nextFocusDownId=nav[(i+1).coerceAtMost(nav.lastIndex)].id
            v.nextFocusRightId=hero.id; v.nextFocusLeftId=v.id
        }
        lines.forEachIndexed { r,line -> line.forEachIndexed { c,v ->
            v.nextFocusLeftId=(line.getOrNull(c-1) ?: nav.first()).id
            v.nextFocusRightId=(line.getOrNull(c+1) ?: v).id
            val up=lines.getOrNull(r-1); val down=lines.getOrNull(r+1)
            v.nextFocusUpId=(up?.get(c.coerceAtMost(up.lastIndex)) ?: v).id
            v.nextFocusDownId=(down?.get(c.coerceAtMost(down.lastIndex)) ?: v).id
        } }
        setContentView(root)
        root.post { DiagLog.recordFirstFrame(this); if(rows.isNotEmpty()) DiagLog.recordHomeComplete(this) }
        val selected = buttons[restore] ?: nav.first()
        selected.requestFocus()
    }

    private fun loadRows(): LinkedHashMap<String,List<Tile>> {
        val layout = prefs.layout
        val all = AppLoader.loadApps(packageManager,packageName)
        AppCache.cached = all
        val byPkg = all.associateBy { it.pkg }
        val out = linkedMapOf<String,List<Tile>>()
        val snap = IptvClient.snapshot(this)
        val blocked = IptvLocks.hiddenKeys(snap.allCats(),IptvLocks.decodeKeys(prefs.iptvLockedCats),
            IptvLocks.decodeStamps(prefs.iptvCatUnlockStamps),prefs.unlockGraceMinutes,System.currentTimeMillis(),
            IptvClient.sessionStartMs,prefs.arrowPin.isNotEmpty())
        val safe = safe()
        if (!safe) {
            for ((key,cards) in IptvShelves.load(this)) {
                val title=IptvShelves.labels[key] ?: continue
                out[title]=cards.map { c -> Tile(key+":"+c.key,c.name,c.detail,c.item.icon) { c.open(this) } }
            }

        }
        fun app(t: AppEntry, group: String) = Tile(group+t.pkg,t.label,icon=t.icon) { launch(t) }
        out["Recent apps"] = RecentsStore.decode(prefs.recents).mapNotNull { byPkg[it.pkg] }.filterNot { it.pkg in layout.hidden }.map { app(it,"recent:") }
        if (!safe && layout.isRowVisible("mostused")) {
            val stats = MostUsed.topStats(this,all.associate { it.pkg to it.label })
            out["Most used"] = MostUsedLogic.topUsed(stats,byPkg.keys,layout.hidden).mapNotNull { byPkg[it.pkg] }.map { app(it,"most:") }
        }
        if (!safe && layout.isRowVisible("inputs")) out["Inputs"] = TvData.listInputs(this).map { input ->
            Tile("input:"+input.id,TvData.inputLabel(this,input)) {
                if(!TvData.launchInput(this,input)) Toast.makeText(this,"Input unavailable",Toast.LENGTH_SHORT).show()
            }
        }
        if (!safe && layout.isRowVisible("nowplaying")) out["Now playing"] = NowPlayingData.activeCards(this).filterNot { it.card.pkg in layout.hidden }.map { live ->
            Tile("media:"+live.card.pkg,live.card.title,live.card.artist) {
                val controls = live.controller.transportControls
                val actions = linkedMapOf<String,()->Unit>()
                if(live.card.canToggle) actions[if(live.card.playing) "Pause" else "Play"] = { if(live.card.playing) controls.pause() else controls.play() }
                if(live.card.canNext) actions["Next"] = { controls.skipToNext() }
                if(live.card.canPrev) actions["Previous"] = { controls.skipToPrevious() }
                byPkg[live.card.pkg]?.let { entry -> actions["Open app"] = { launch(entry) } }
                AlertDialog.Builder(this).setTitle(live.card.title).setItems(actions.keys.toTypedArray()) { _,i -> actions.values.elementAt(i)() }
                    .setNegativeButton("Back",null).show()
            }
        }
        if (layout.isRowVisible("favorites")) out["Favorite apps"] = layout.favorites.filterNot { it in layout.hidden }.mapNotNull { byPkg[it] }.take(20).map { app(it,"fav:") }
        if (!safe) {
            val movies = IptvClient.sliceBlocking(this,IptvLogic.KIND_VOD,excludeCats=blocked,limit=12).vods
            out["Movies"] = movies.map { m ->
                Tile(m.key,m.name,m.categoryName,m.icon) { play(PlayItem(IptvLogic.KIND_VOD,m.source,m.id.toString(),m.name,m.icon,ext=m.ext,catKey=m.catKey,directUrl=m.directUrl)) }
            }
            out["TV shows"] = IptvClient.sliceBlocking(this,IptvLogic.KIND_SERIES,excludeCats=blocked,limit=12).series.map { s ->
                Tile(s.key,s.name,s.categoryName,s.cover) { startActivity(IptvActivity.intent(this,IptvActivity.TAB_SERIES,s.id)) }
            }
            val live = IptvClient.sliceBlocking(this,IptvLogic.KIND_LIVE,excludeCats=blocked,limit=12).live.map { c ->
                PlayItem(IptvLogic.KIND_LIVE,c.source,c.id.toString(),c.name,c.icon,c.categoryName,
                    catKey=c.catKey,directUrl=c.directUrl,tvArchive=c.tvArchive,epgId=c.epgId)
            }
            out["Live TV"] = live.mapIndexed { i,c -> Tile(c.resumeKey,c.title,c.meta,c.icon) {
                PlayQueue.set(live,i); startActivity(PlayerActivity.intent(this,c))
            } }
        }
        if (layout.isRowVisible("folders")) {
            val nested=layout.folders.flatMap { it.subFolderIds }.toSet()
            out["Folders"]=layout.folders.filterNot { it.id in nested }.map { f -> Tile("folder:"+f.id,f.name) { folder(f,layout,byPkg) } }
        }
        if (layout.isRowVisible("apps")) {
            val visible = FolderLogic.allAppsVisible(all.map { it.pkg },layout.hidden,layout.folders).toSet()
            out["Apps"] = all.filter { it.pkg in visible }.take(20).map { app(it,"app:") }
        }
        val names = mapOf("favorites" to "Favorite apps","recents" to "Recent apps","mostused" to "Most used",
            "folders" to "Folders","nowplaying" to "Now playing","continue" to "Continue watching","inputs" to "Inputs",
            "livetv" to "Live TV","movies" to "Movies","series" to "TV shows","apps" to "Apps") + IptvShelves.labels
        val ordered = linkedMapOf<String,List<Tile>>()
        val sb = layout.statusBar
        if(sb.showBar && sb.showQuickTiles) {
            val quick = mutableListOf<Tile>()
            fun system(label:String, action:String) { quick.add(Tile("quick:"+label,label) {
                try { startActivity(Intent(action)) } catch (e:android.content.ActivityNotFoundException) {
                    startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                }
            }) }
            if(sb.showTileWifi) system("Wi-Fi",android.provider.Settings.ACTION_WIFI_SETTINGS)
            if(sb.showTileBluetooth) system("Bluetooth",android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            if(sb.showTileSound) system("Sound",android.provider.Settings.ACTION_SOUND_SETTINGS)
            if(sb.showTilePicture) system("Display",android.provider.Settings.ACTION_DISPLAY_SETTINGS)
            if(sb.showWeather) quick.add(Tile("quick:forecast","Forecast") { open(ForecastActivity::class.java) })
            if(sb.showTileSearch) quick.add(Tile("quick:search","Search") { open(SearchActivity::class.java) })
            if(sb.showTileAllApps) quick.add(Tile("quick:apps","Apps") { open(AllAppsActivity::class.java) })
            if(sb.showTileSettings) quick.add(Tile("quick:settings","Settings") { settings() })
            if(sb.showTileProfile) quick.add(Tile("quick:profile","Profiles") { settings("lockprofiles") })
            ordered["Quick settings"] = quick
        }
        for (key in RowOrder.normalize(layout.rowOrder)) {
            val name = names[key] ?: continue
            if(layout.isRowVisible(key)) out[name]?.let { ordered[name] = it }
        }
        return ordered
    }
    private fun play(p: PlayItem) {
        PlayQueue.set(listOf(p),0)
        startActivity(PlayerActivity.intent(this,p))
    }
    private fun gate(locked: Boolean, label: String, enter: () -> Unit) {
        if (!locked) { enter(); return }
        if (prefs.arrowPin.isEmpty()) {
            ArrowPinDialog.showSetup(this,"Set a pattern for "+label,accent,onDone={ prefs.arrowPin=it; enter() })
        } else PatternGate.run(this,prefs,accent,label+" is locked",enter)
    }
    private fun launch(app: AppEntry) = gate(prefs.remoteAppLockEnabled && app.pkg in prefs.lockedApps,app.label) {
        val i=AppLoader.launchIntent(packageManager,app.pkg)
        if(i==null) Toast.makeText(this,"App unavailable",Toast.LENGTH_SHORT).show()
        else try { startActivity(i); prefs.recordLaunch(app.pkg) } catch(e:android.content.ActivityNotFoundException) { reload() }
    }
    private fun folder(f: Folder, layout: LayoutData, apps: Map<String,AppEntry>) {
        gate(f.locked && prefs.remoteFolderLockEnabled,f.name) {
            val entries=f.entries.mapNotNull { e -> when(e) {
                is FolderEntry.App -> apps[e.pkg]?.let { a -> Tile(a.pkg,a.label) { launch(a) } }
                is FolderEntry.FolderRef -> layout.folders.find { it.id==e.folderId }?.let { child -> Tile(child.id,child.name) { folder(child,layout,apps) } }
            } }
            AlertDialog.Builder(this).setTitle(f.name).setItems(entries.map { it.name }.toTypedArray()) { _,i -> entries[i].open() }
                .setNegativeButton("Back",null).show()
        }
    }
    object AppCache {
        @Volatile var cached: List<AppEntry> = emptyList()
        fun get(activity: Activity): List<AppEntry> = cached
    }
}
