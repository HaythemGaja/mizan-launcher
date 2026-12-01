package com.mizan.launcher.data

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.core.PlayerLogic
import com.mizan.launcher.ui.IptvActivity
import com.mizan.launcher.ui.IptvGuideActivity
import com.mizan.launcher.ui.PlayerActivity
import android.content.Intent
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

/** All discovery routes use provider IDs, the current account and the profile's category locks. */
object IptvShelves {
    val labels = linkedMapOf("continue" to "Continue watching","upnext" to "Up Next",
        "trendingmovies" to "Trending movies","trendingtv" to "Trending TV shows",
        "foryou" to "For You","wanttowatch" to "Want to Watch","missed" to "Missed · Catch-up TV",
        "schedule" to "This week on live TV")

    data class Card(val item:PlayItem, val detail:String, val progress:Float = -1f, val programme:String = "") {
        val key get() = item.resumeKey + "|" + item.shiftStartMs
        val name get() = programme.ifBlank { item.title }
        fun open(activity:Activity) {
            if(item.kind=="browse") {
                activity.startActivity(IptvActivity.intent(activity,item.id))
                return
            }
            if (item.catKey in IptvClient.hiddenCategories(activity)) {
                Toast.makeText(activity,"Unlock this category in the IPTV library",Toast.LENGTH_SHORT).show()
                return
            }
            if (programme.isNotBlank()) {
                AlertDialog.Builder(activity).setTitle(programme).setMessage(detail)
                    .setPositiveButton("Tune to channel") { _,_ -> play(activity,item) }
                    .setNeutralButton("Programme guide") { _,_ -> activity.startActivity(Intent(activity,IptvGuideActivity::class.java)) }
                    .setNegativeButton("Back",null).show()
            } else if(item.kind == "series") activity.startActivity(IptvActivity.intent(activity,IptvActivity.TAB_SERIES,item.id.toLong()))
            else play(activity,item)
        }
    }

    private fun movie(m:IptvLogic.VodItem) = PlayItem("vod",m.source,m.id.toString(),m.name,m.icon,m.categoryName,m.ext,m.catKey,m.directUrl)
    private fun show(s:IptvLogic.SeriesItem) = PlayItem("series",s.source,s.id.toString(),s.name,s.cover,s.categoryName,catKey=s.catKey,seriesId=s.id)
    private fun live(c:IptvLogic.LiveChannel) = PlayItem("live",c.source,c.id.toString(),c.name,c.icon,c.categoryName,catKey=c.catKey,
        directUrl=c.directUrl,tvArchive=c.tvArchive,epgId=c.epgId)

    private fun fromId(ctx:Context,kind:String,id:Long,source:String):PlayItem? = when(kind) {
        "vod" -> IptvClient.findVodBlocking(ctx,id)?.let(::movie)
        "series" -> IptvClient.findSeriesBlocking(ctx,id)?.let(::show)
        "live" -> IptvClient.findLiveBlocking(ctx,source,id)?.let(::live)
        else -> null
    }?.takeIf { it.source == source }

    fun play(activity:Activity,item:PlayItem) {
        if(item.kind!="live" && (item.kind!="episode" || item.seriesId<=0L)) {
            PlayQueue.set(listOf(item),0)
            activity.startActivity(PlayerActivity.intent(activity,item))
            return
        }
        val profile = Prefs(activity).currentProfile
        val feed = Prefs(activity).mediaFeed()
        thread(name="iptv-play-queue") {
            val siblings = runCatching {
                if (item.kind == "live") IptvClient.liveNeighbors(activity,item).map(::live)
                else IptvClient.findSeriesBlocking(activity,item.seriesId)?.let { IptvClient.cachedEpisodes(activity,it) }.orEmpty()
            }.getOrDefault(emptyList())
            activity.runOnUiThread {
                if(activity.isDestroyed || activity.isFinishing || profile!=Prefs(activity).currentProfile || feed!=Prefs(activity).mediaFeed()) return@runOnUiThread
                val index=siblings.indexOfFirst { it.resumeKey==item.resumeKey }
                if(index>=0) PlayQueue.set(siblings,index) else PlayQueue.set(listOf(item),0)
                activity.startActivity(PlayerActivity.intent(activity,item))
            }
        }
    }

    private fun page(ctx:Context, kind:String, category:String?, blocked:Set<String>, limit:Int):List<Pair<PlayItem,Double>> {
        val p=IptvClient.sliceBlocking(ctx,kind,catKey=category,excludeCats=blocked,limit=limit)
        return when(kind) {
            "series" -> p.series.map { show(it) to (it.rating.toDoubleOrNull() ?: 0.0) }
            "vod" -> p.vods.map { movie(it) to (it.rating.toDoubleOrNull() ?: 0.0) }
            else -> p.live.map { live(it) to 0.0 }
        }
    }

    fun trending(ctx:Context,kind:String,blocked:Set<String>,now:Long):List<Card> {
        val cats=IptvClient.snapshot(ctx).categories(kind).filterNot { it.key in blocked }
        val chart=cats.filter { Regex("(?iu)trending|popular|most.?watched|top.?10|الأكثر مشاهدة").containsMatchIn(it.name) }
            .take(3).flatMap { cat -> page(ctx,kind,cat.key,blocked,12).map { Card(it.first,"Provider chart · "+cat.name) } }
        val p=Prefs(ctx)
        val ranked=ProfileMediaStore.get(ctx).trending(p.currentProfile,p.mediaFeed(),kind,now)
            .filterNot { it.cat in blocked }.mapNotNull { stat -> fromId(ctx,kind,stat.id,stat.source)?.takeIf { it.catKey !in blocked }?.let {
                Card(it,"This profile · "+stat.count+" plays in 7 days")
            } }
        return (chart+ranked).distinctBy { it.item.resumeKey }.take(12)
    }

    fun load(ctx:Context):Map<String,List<Card>> {
        val prefs=Prefs(ctx)
        val snap=IptvClient.readySnapshot(ctx)
        if(snap.index?.hasData!=true) return emptyMap()
        TownIptvBridge.importTownList(ctx,snap.index)
        val profile=prefs.currentProfile
        val feed=prefs.mediaFeed()
        val blocked=IptvClient.hiddenCategories(ctx)
        val now=System.currentTimeMillis()
        val state=ProfileMediaStore.get(ctx)
        val allowed=snap.allCats().filterNot { it.key in blocked }.map { it.key }.toSet()
        val resume=prefs.iptvResumeList().filter { it.catKey in allowed && IptvLogic.resumeFor(listOf(it),it.key)!=null }
            .take(12).map { r -> Card(PlayItem(r.kind,r.key.substringBefore(':'),r.id,r.title,r.icon,r.meta,r.ext,r.catKey,r.directUrl,r.seriesId),
                "Resume at "+PlayerLogic.formatClock(r.posMs),r.progress) }
        val saved=prefs.iptvFavoriteList().filter { it.catKey in allowed }.mapNotNull { f ->
            f.id.toLongOrNull()?.let { fromId(ctx,f.kind,it,f.source) }?.takeIf { it.catKey in allowed }?.let { Card(it,it.meta) }
        }
        val next=state.nextEpisodes(profile,feed).filter { it.category in allowed }.mapNotNull { n ->
            IptvClient.findSeriesBlocking(ctx,n.series)?.takeIf { it.catKey in allowed }?.let { s ->
                IptvClient.cachedEpisodes(ctx,s).find { it.id==n.id }?.let { Card(it,it.meta) }
            }
        }.take(12)
        val result=linkedMapOf("continue" to resume,"upnext" to next,"wanttowatch" to saved.take(16))
        result["trendingmovies"]=trending(ctx,"vod",blocked,now)
        result["trendingtv"]=trending(ctx,"series",blocked,now)
        for ((shelf,kind) in listOf("trendingmovies" to "vod", "trendingtv" to "series")) {
            if (result[shelf].isNullOrEmpty() && page(ctx,kind,null,blocked,1).isNotEmpty()) {
                val tab=if(kind=="vod") IptvActivity.TAB_MOVIES else IptvActivity.TAB_SERIES
                val title=if(kind=="vod") "Browse movies" else "Browse TV shows"
                result[shelf]=listOf(Card(PlayItem("browse","",tab,title),"Play titles to start your 7-day chart"))
            }
        }
        val seen=(resume+saved+next).map { it.item.resumeKey }.toSet()
        val seeds=(resume+saved+next).map { it.item.catKey } +
            listOf("vod","series","live").flatMap { kind -> state.trending(profile,feed,kind,now).filter { it.cat in allowed }.map { it.cat } }
        val byCategory=snap.allCats().associateBy { it.key }
        val recommendations=seeds.distinct().take(8).flatMap { key ->
            val cat=byCategory[key]
            if(cat==null) emptyList() else page(ctx,cat.kind,key,blocked,24).filterNot { it.first.resumeKey in seen }
                .sortedByDescending { it.second }.take(3).map { Card(it.first,"Because you watch "+cat.name) }
        }.distinctBy { it.item.resumeKey }.take(12)
        result["foryou"]=recommendations.ifEmpty {
            (page(ctx,"vod",null,blocked,120)+page(ctx,"series",null,blocked,120)).sortedByDescending { it.second }
                .filterNot { it.first.resumeKey in seen }.take(12).map { Card(it.first,if(it.second>0) "Provider rating · "+it.second else "From your library") }
        }
        if (result["foryou"].isNullOrEmpty()) result["foryou"]=page(ctx,"live",null,blocked,12).map {
            Card(it.first,"From your IPTV channels")
        }
        val channels=(saved.filter { it.item.kind=="live" }.mapNotNull { IptvClient.findLiveBlocking(ctx,it.item.source,it.item.id.toLong()) }+
            IptvClient.sliceBlocking(ctx,"live",excludeCats=blocked,limit=300).live).distinctBy { it.key }
        val (past,future)=IptvClient.nearbyProgrammes(ctx,channels,now)
        val fmt=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT)
        result["missed"]=past.map { Card(it,it.meta+" · "+fmt.format(Date(it.shiftStartMs))) }
        result["schedule"]=future.map { Card(it,it.title+" · "+fmt.format(Date(it.shiftStartMs)),programme=it.meta) }
        return result
    }
}
