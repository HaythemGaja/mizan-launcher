package com.mizan.launcher.data

import android.content.Intent
import android.view.KeyEvent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.core.IptvStore
import com.mizan.launcher.core.PlaylistEntry
import com.mizan.launcher.ui.SettingsActivity
import com.mizan.launcher.ui.PlayerActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class UpgradeAndPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx = instrumentation.targetContext

    @Test fun imports324ThenRejectsIncompleteRefresh() {
        val name = "migration-" + UUID.randomUUID() + ".db"
        val dir = File(ctx.cacheDir,name).apply { mkdirs() }
        val catalog = CatalogDatabase(ctx,name)
        try {
            fun channel(id:Long, title:String, group:String, url:String) =
                IptvLogic.LiveChannel(id,title,"",group,group,"","m3u",url,0,0)
            val channels = listOf(channel(1,"News","News","https://test.invalid/live/1.m3u8"),
                channel(2,"Moon","Movies","https://test.invalid/movie/2.mp4"),
                channel(3,"Harbor S02E03","Drama","https://test.invalid/series/3.mp4"))
            val live = File(dir,IptvStore.FILE_LIVE).apply { writeText(channels.joinToString("\n",transform=IptvStore::encodeLive)) }
            val vod = File(dir,IptvStore.FILE_VOD).apply { writeText("19|Old Movie||7|Films|mp4|8|2020\n") }
            val series = File(dir,IptvStore.FILE_SERIES).apply { writeText("55|Old Show||8|Shows|9|Plot|2021\n") }
            val cats = channels.map { IptvStore.CatCount(it.categoryId,it.categoryName,"m3u","live",1) } +
                listOf(IptvStore.CatCount("7","Films","xtream","vod",1),IptvStore.CatCount("8","Shows","xtream","series",1))
            val legacy = IptvStore.Index(987L,42,3,1,1,live.length(),vod.length(),series.length(),0,0,cats)
            catalog.importLegacy(dir,legacy)
            catalog.importLegacy(dir,legacy)
            val saved = catalog.index()!!
            assertEquals(1,saved.liveCount)
            assertEquals(2,saved.vodCount)
            assertEquals(2,saved.seriesCount)
            val old = IptvStore.decodeVod(catalog.find("vod",19)!!)!!
            assertEquals("xtream",old.source)
            val playlistMovie = catalog.page("vod",null,"moon",emptySet(),0,10).vods.single()
            assertEquals(channels[1].directUrl,IptvLogic.favOf(playlistMovie).directUrl)
            assertEquals(playlistMovie.key,PlaylistEntry.upgradeFavorite(IptvLogic.favOf(channels[1])).key)
            val show = catalog.page("series",null,"harbor",emptySet(),0,10).series.single()
            val ep = catalog.episodes(show).seasons.single().episodes.single()
            assertEquals(2,ep.season); assertEquals(3,ep.num); assertEquals(channels[2].directUrl,ep.directUrl)
            assertTrue(catalog.page("series",null,"harbor",setOf(show.catKey),0,10).series.isEmpty())
            val failed = runCatching { catalog.publish(legacy.copy(liveCount=4),live,vod,series) }
            assertTrue(failed.isFailure)
            assertEquals(saved,catalog.index())
            assertEquals(1,catalog.episodes(show).seasons.size)
        } finally { catalog.close(); ctx.deleteDatabase(name); dir.deleteRecursively() }
    }

    @Test fun importsEachProfileOnceAndPreservesAnEmptyList() {
        val name = "profile-" + UUID.randomUUID() + ".db"
        val sp = ctx.getSharedPreferences(name,0)
        val db = ProfileMediaStore(ctx,name)
        try {
            sp.edit().putString("p1.iptv_resume","first").putString("p2.iptv_resume","second").commit()
            assertEquals("first",db.read(1,"iptv_resume",sp))
            db.write(1,"iptv_resume","")
            assertEquals("",db.read(1,"iptv_resume",sp))
            assertEquals("second",db.read(2,"iptv_resume",sp))
        } finally { db.close(); ctx.deleteDatabase(name); ctx.deleteSharedPreferences(name) }
    }

    @Test fun favoritesAndResumeStayWithTheOriginalSource() {
        val name = "feed-" + UUID.randomUUID() + ".db"
        val sp = ctx.getSharedPreferences(name,0)
        val db = ProfileMediaStore(ctx,name)
        try {
            sp.edit().putString("p1.iptv_resume","first").commit()
            assertEquals("",db.readScoped(1,"","iptv_resume",sp))
            assertEquals("first",db.readScoped(1,"A","iptv_resume",sp))
            assertEquals("",db.readScoped(1,"B","iptv_resume",sp))
            db.writeScoped(1,"B","iptv_resume","other",sp)
            assertEquals("first",db.readScoped(1,"A","iptv_resume",sp))
            assertEquals("",db.readScoped(2,"A","iptv_resume",sp))
            val channel = IptvLogic.LiveChannel(42,"News","","1","News","","xtream","",0,0)
            val item = IptvLogic.favOf(channel)
            db.importFavorite(1,"A","legacy-key",item,sp)
            assertEquals(item.key,IptvLogic.decodeFavorites(db.readScoped(1,"A","iptv_favorites",sp)).single().key)
            db.writeScoped(1,"A","iptv_favorites","",sp)
            db.importFavorite(1,"A","legacy-key",item,sp)
            assertEquals("",db.readScoped(1,"A","iptv_favorites",sp))
        } finally { db.close(); ctx.deleteDatabase(name); ctx.deleteSharedPreferences(name) }
    }

    @Test fun settingsRemoteReturnsToTheSameIptvControl() {
        val intent = Intent(ctx,SettingsActivity::class.java).putExtra("category","iptv")
        ActivityScenario.launch<SettingsActivity>(intent).use { screen ->
            instrumentation.waitForIdleSync()
            var previous: Any? = null
            screen.onActivity { previous=it.currentFocus?.tag }
            assertNotNull(previous)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            instrumentation.waitForIdleSync()
            screen.onActivity { assertEquals("IPTV",it.currentFocus?.contentDescription?.toString()) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            instrumentation.waitForIdleSync()
            screen.onActivity { assertEquals(previous,it.currentFocus?.tag) }
            screen.recreate()
            instrumentation.waitForIdleSync()
            screen.onActivity { assertEquals(previous,it.currentFocus?.tag) }
        }
    }

    private fun video(root: View): PlayerView? {
        if(root is PlayerView) return root
        if(root is ViewGroup) for (i in 0 until root.childCount) video(root.getChildAt(i))?.let { return it }
        return null
    }

    @Test fun playerOpensMovieEpisodeAndChannelThroughActivityIntents() {
        val dir = File(ctx.cacheDir,"player-" + UUID.randomUUID()).apply { mkdirs() }
        val assets = instrumentation.context.assets
        try {
            for(f in assets.list("media").orEmpty()) assets.open("media/"+f).use { input ->
                File(dir,f).outputStream().use { input.copyTo(it) }
            }
            for((kind,fixture) in listOf("vod" to "movie.mp4","episode" to "show.mpd","live" to "live.m3u8")) {
                val item = PlayItem(kind,"m3u",UUID.randomUUID().toString(),fixture,directUrl=Uri.fromFile(File(dir,fixture)).toString())
                ActivityScenario.launch<PlayerActivity>(PlayerActivity.intent(ctx,item)).use { screen ->
                    val deadline = SystemClock.elapsedRealtime()+15000
                    var playing = false
                    while(!playing && SystemClock.elapsedRealtime() < deadline) {
                        screen.onActivity { actor ->
                            val engine=video(actor.window.decorView)?.player
                            engine?.playerError?.let { throw AssertionError(fixture,it) }
                            playing=engine!=null && engine.playbackState == Player.STATE_READY && engine.currentPosition > 0
                        }
                        if(!playing) SystemClock.sleep(100)
                    }
                    assertTrue("Playback did not advance for "+fixture,playing)
                }
            }
        } finally { dir.deleteRecursively() }
    }
}
