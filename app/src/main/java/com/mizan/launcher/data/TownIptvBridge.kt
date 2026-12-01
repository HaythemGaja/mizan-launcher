package com.mizan.launcher.data

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.ui.IptvActivity
import com.mizan.launcher.ui.PlayerActivity
import java.util.function.Consumer
import kotlin.concurrent.thread

/** TV Town reads the active profile’s IPTV catalogue on a worker. */
object TownIptvBridge {

    /** One catalogue row for a Town screen: a VOD movie or a series, artwork included. */
    data class Row(
        val kind: String,          // IptvLogic.KIND_VOD or IptvLogic.KIND_SERIES
        val id: Long,
        val name: String,
        val image: String,         // the store's own icon/cover URL ("" when it has none)
        val year: Int,
        val rating: String,        // the store's rating text ("" when unrated)
        val category: String,
        val plot: String           // series only; "" for movies (the store keeps no VOD plot)
    )

    /** A named row of catalogue rows (one Discover shelf). */
    data class Shelf(val name: String, val rows: List<Row>)

    @JvmStatic fun groups(ctx:Context):List<String> {
        val blocked=IptvClient.hiddenCategories(ctx)
        return IptvClient.snapshot(ctx).allCats().filterNot { it.key in blocked }.map { it.name }.distinct().sorted()
    }

    private fun main() = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------ availability

    /** True when the IPTV store holds any movies or series at all. Any thread (index read). */
    @JvmStatic
    fun hasData(ctx: Context): Boolean {
        return try {
            val idx = IptvClient.storeIndex(ctx.applicationContext) ?: return false
            idx.hasData
        } catch (e: Exception) {
            false
        }
    }

    // ------------------------------------------------------------ rows (worker only)

    private fun vodRow(v: IptvLogic.VodItem) =
        Row(IptvLogic.KIND_VOD, v.id, v.name, v.icon, v.year, v.rating, v.categoryName, "")

    private fun liveRow(c: IptvLogic.LiveChannel) =
        Row("live:"+c.source, c.id, c.name, c.icon, 0, "", c.categoryName, "")

    private fun seriesRow(s: IptvLogic.SeriesItem) =
        Row(IptvLogic.KIND_SERIES, s.id, s.name, s.cover, s.year, s.rating, s.categoryName, s.plot)

    private fun ratingOf(r: String): Double = r.trim().toDoubleOrNull() ?: 0.0

    /**
     * One named catalogue window. [which] is "recent-movies",
     * "recent-series", "top-movies" or "top-series" (anything
     * else = empty). "Recent" is the store's own order (the
     * first window of the kind file — no ingest timestamp is
     * kept per item); "top" rates a bounded window by the
     * store's rating, best first. WORKER THREADS ONLY.
     */
    @JvmStatic
    fun rowsBlocking(ctx: Context, which: String, limit: Int): List<Row> {
        val appCtx = ctx.applicationContext
        val blocked = IptvClient.hiddenCategories(appCtx)
        val cap = limit.coerceIn(1, 60)
        return try {
            when (which) {
                "trending-movies", "trending-series" -> IptvShelves.trending(appCtx,
                    if(which=="trending-movies") "vod" else "series",blocked,System.currentTimeMillis()).take(cap).map {
                    val p=it.item
                    Row(p.kind,p.id.toLong(),p.title,p.icon,0,"",p.meta,it.detail)
                }
                "for-you" -> IptvShelves.load(appCtx)["foryou"].orEmpty().take(cap).map {
                    val p=it.item
                    Row(if(p.kind=="live") "live:"+p.source else p.kind,p.id.toLong(),p.title,p.icon,0,"",p.meta,it.detail)
                }
                "live" -> IptvClient.sliceBlocking(appCtx, "live", excludeCats = blocked, limit = cap).live.map { liveRow(it) }
                "recent-movies" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_VOD, excludeCats = blocked, limit = cap
                ).vods.map { vodRow(it) }
                "recent-series" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_SERIES, excludeCats = blocked, limit = cap
                ).series.map { seriesRow(it) }
                "top-movies" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_VOD, excludeCats = blocked, limit = TOP_WINDOW
                ).vods.sortedByDescending { ratingOf(it.rating) }
                    .take(cap).map { vodRow(it) }
                "top-series" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_SERIES, excludeCats = blocked, limit = TOP_WINDOW
                ).series.sortedByDescending { ratingOf(it.rating) }
                    .take(cap).map { seriesRow(it) }
                else -> emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** The store categories a genre word selects, in index order (VOD + series kinds only). */
    private fun genreCats(
        idx: com.mizan.launcher.core.IptvStore.Index, word: String
    ): List<com.mizan.launcher.core.IptvStore.CatCount> {
        val w = word.trim().lowercase()
        if (w.isEmpty()) return emptyList()
        return idx.cats.filter {
            it.name.lowercase().contains(w)
        }
    }

    private fun shelfName(cat: com.mizan.launcher.core.IptvStore.CatCount): String =
        cat.name + when(cat.kind) { "vod" -> " · Movies"; "live" -> " · Live TV"; else -> " · Series" }

    /**
     * The names of the shelves [genreShelvesBlocking] would
     * return, in the same order — Discover names its shelves
     * before their loaders run. Any thread (index read).
     */
    @JvmStatic
    fun genreShelfNames(ctx: Context, word: String): List<String> {
        return try {
            val idx = IptvClient.storeIndex(ctx.applicationContext) ?: return emptyList()
            val blocked = IptvClient.hiddenCategories(ctx)
            genreCats(idx, word).filterNot { it.key in blocked }.map { shelfName(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Genre shelves for one Discover genre kind: the store
     * categories whose NAME carries the genre word (the
     * provider's own grouping — "Action", "Comedy"…), one shelf
     * per matching category, movies and series apart. Empty
     * when the provider names no such category. WORKER ONLY.
     */
    @JvmStatic
    fun genreShelvesBlocking(ctx: Context, word: String, limitPerShelf: Int): List<Shelf> {
        val appCtx = ctx.applicationContext
        if (word.trim().isEmpty()) return emptyList()
        return try {
            val idx = IptvClient.storeIndex(appCtx) ?: return emptyList()
            val blocked = IptvClient.hiddenCategories(appCtx)
            val cap = limitPerShelf.coerceIn(1, 40)
            val out = ArrayList<Shelf>()
            for (cat in genreCats(idx, word)) {
                val page = IptvClient.sliceBlocking(appCtx, cat.kind, catKey = cat.key, excludeCats = blocked, limit = cap)
                val rows = if (cat.kind == IptvLogic.KIND_VOD) {
                    page.vods.map { vodRow(it) }
                } else if(cat.kind=="live") {
                    page.live.map { liveRow(it) }
                } else {
                    page.series.map { seriesRow(it) }
                }
                if (rows.isNotEmpty()) out.add(Shelf(shelfName(cat), rows))
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Free-text search over the store's VOD + series names
     * (the store scan's own name-contains query), as a Movies
     * shelf and a Series shelf. WORKER THREADS ONLY.
     */
    @JvmStatic
    fun searchShelvesBlocking(ctx: Context, query: String, limit: Int): List<Shelf> {
        val appCtx = ctx.applicationContext
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val blocked = IptvClient.hiddenCategories(appCtx)
        val cap = limit.coerceIn(1, 60)
        return try {
            val out = ArrayList<Shelf>()
            val vods = IptvClient.sliceBlocking(
                appCtx, IptvLogic.KIND_VOD, query = q, excludeCats = blocked, limit = cap
            ).vods.map { vodRow(it) }
            val live = IptvClient.sliceBlocking(appCtx, "live", query = q, excludeCats = blocked, limit = cap).live.map { liveRow(it) }
            if (live.isNotEmpty()) out.add(Shelf("Live TV", live))
            if (vods.isNotEmpty()) out.add(Shelf("Movies", vods))
            val series = IptvClient.sliceBlocking(
                appCtx, IptvLogic.KIND_SERIES, query = q, excludeCats = blocked, limit = cap
            ).series.map { seriesRow(it) }
            if (series.isNotEmpty()) out.add(Shelf("Series", series))
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ------------------------------------------------------------ matching (worker only)

    /**
     * The standing matcher over the streamed catalogue: the
     * IPTV id of [name]'s best match, or -1 when nothing in
     * the library matches. WORKER THREADS ONLY (streams a
     * store file, exact pass then contains pass).
     */
    @JvmStatic
    fun matchBlocking(ctx: Context, name: String, year: Int, series: Boolean): Long {
        val appCtx = ctx.applicationContext
        return try {
            val kind = if (series) IptvLogic.KIND_SERIES else IptvLogic.KIND_VOD
            val matches = IptvClient.sliceBlocking(appCtx, kind, query=name, excludeCats=IptvClient.hiddenCategories(appCtx), limit=128)
            val rows = if (series) matches.series.map { seriesRow(it) } else matches.vods.map { vodRow(it) }
            rows.firstOrNull { it.name.equals(name, true) && (year == 0 || it.year == year) }?.id
                ?: rows.firstOrNull { it.name.equals(name, true) }?.id ?: -1L
        } catch (e: Exception) {
            -1L
        }
    }

    /** [matchBlocking] on a worker; [done] receives the id (or -1) on the main thread. */
    @JvmStatic
    fun matchAsync(ctx: Context, name: String, year: Int, series: Boolean, done: Consumer<Long>) {
        val appCtx = ctx.applicationContext
        thread(name = "mizan-town-match") {
            val id = matchBlocking(appCtx, name, year, series)
            main().post {
                try { done.accept(id) } catch (e: Exception) {
                    // A dead caller's update must never kill the poster.
                }
            }
        }
    }

    // ------------------------------------------------------------ playback

    /**
     * Play one store item (by kind + id) through Sreeb's IPTV
     * player, the Watch way: a movie via WatchPlay.playMovie;
     * a series via WatchPlay.playEpisode at S1 E1 with NO
     * auto-mark token (a Town play never touches the tracker).
     * Resolution happens on a worker; the launch on the main
     * thread. [onFail] (main thread) = the item is gone from
     * the store, or the episode could not be resolved.
     */
    @JvmStatic
    fun playAsync(activity: Activity, kind: String, id: Long, onFail: Runnable) {
        val prefs = Prefs(activity)
        val profile = prefs.currentProfile
        val feed = prefs.mediaFeed()
        val appCtx = activity.applicationContext
        thread(name = "mizan-town-play") {
            val target = runCatching {
                val blocked = IptvClient.hiddenCategories(appCtx)
                when {
                    kind == "series" -> IptvClient.findSeriesBlocking(appCtx,id)?.takeIf { it.catKey !in blocked }?.let {
                        IptvActivity.intent(activity,IptvActivity.TAB_SERIES,it.id)
                    }
                    kind == "vod" -> IptvClient.findVodBlocking(appCtx,id)?.takeIf { it.catKey !in blocked }?.let { m ->
                        PlayerActivity.intent(activity,PlayItem(kind,m.source,m.id.toString(),m.name,m.icon,m.categoryName,m.ext,m.catKey,m.directUrl))
                    }
                    kind.startsWith("live:") -> IptvClient.findLiveBlocking(appCtx,kind.substringAfter(':'),id)?.takeIf { it.catKey !in blocked }?.let { c ->
                        PlayerActivity.intent(activity,PlayItem("live",c.source,c.id.toString(),c.name,c.icon,c.categoryName,
                            catKey=c.catKey,directUrl=c.directUrl,tvArchive=c.tvArchive,epgId=c.epgId))
                    }
                    else -> null
                }
            }.getOrNull()
            main().post {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    if (target == null || profile != prefs.currentProfile || feed != prefs.mediaFeed()) onFail.run()
                    else if (kind == "series") activity.startActivity(target)
                    else IptvShelves.play(activity,PlayerActivity.itemFrom(target))
                }
            }
        }
    }

    /**
     * Match a title name against the library and play the
     * match; [onNoMatch] (main thread) when the library holds
     * nothing for it — the caller says "Not in your IPTV
     * library" there, and offers nothing else.
     */
    @JvmStatic
    fun playByNameAsync(
        activity: Activity, name: String, year: Int, series: Boolean, onNoMatch: Runnable
    ) {
        val appCtx = activity.applicationContext
        thread(name = "mizan-town-play-by-name") {
            val id = matchBlocking(appCtx, name, year, series)
            main().post {
                if (id < 0L) {
                    try { onNoMatch.run() } catch (e: Exception) { }
                } else {
                    playAsync(
                        activity,
                        if (series) IptvLogic.KIND_SERIES else IptvLogic.KIND_VOD,
                        id, onNoMatch
                    )
                }
            }
        }
    }

    private fun favorite(ctx: Context, kind: String, id: Long): IptvLogic.FavEntry? = when {
        kind == "vod" -> IptvClient.findVodBlocking(ctx,id)?.let(IptvLogic::favOf)
        kind == "series" -> IptvClient.findSeriesBlocking(ctx,id)?.let(IptvLogic::favOf)
        kind.startsWith("live:") -> IptvClient.findLiveBlocking(ctx,kind.substringAfter(':'),id)?.let(IptvLogic::favOf)
        else -> null
    }

    private var importedGeneration: Pair<String,Long>? = null

    /** The old TV Town list was shared by the household. Import it once into its first profile. */
    @Synchronized internal fun importTownList(ctx: Context, index: com.mizan.launcher.core.IptvStore.Index?) {
        if (index == null || !index.hasData || index.fingerprint != IptvClient.fingerprint(ctx)) return
        val prefs = Prefs(ctx)
        val owner = prefs.profileSet.minOrNull() ?: return
        if (prefs.currentProfile != owner) return
        val feed = prefs.mediaFeed()
        val generation = feed to index.fetchedAt
        if (feed.isEmpty() || importedGeneration == generation) return
        val entries = ctx.getSharedPreferences("library",Context.MODE_PRIVATE).all
        val db = ProfileMediaStore.get(ctx)
        for ((key,value) in entries) {
            val old = (value as? String)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: continue
            if (old.optInt("status") != 1 || key != old.optString("key")) continue
            val title = old.optString("title").trim()
            if (title.isEmpty()) continue
            val series = old.optString("type") == "tv"
            val kind = if (series) "series" else "vod"
            val prefix = if (series) "jw:is" else "jw:iv"
            val year = old.optInt("year")
            val exactId = if (key.startsWith(prefix)) key.removePrefix(prefix).toLongOrNull() else null
            val existing = exactId?.let { favorite(ctx,kind,it) }?.takeIf { it.name.equals(title,true) }
            val item = existing ?: run {
                val page = IptvClient.sliceBlocking(ctx,kind,query=title,limit=128)
                val matches = if (series) page.series.filter { it.name.equals(title,true) && (year==0 || it.year==0 || it.year==year) }.map { IptvLogic.favOf(it) }
                    else page.vods.filter { it.name.equals(title,true) && (year==0 || it.year==0 || it.year==year) }.map { IptvLogic.favOf(it) }
                matches.singleOrNull()
            } ?: continue
            if (prefs.mediaFeed() != feed) return
            db.importFavorite(owner,feed,key,item,prefs.sp)
        }
        importedGeneration = generation
    }

    @JvmStatic fun favorites(ctx: Context): List<Row> {
        val hidden = IptvClient.hiddenCategories(ctx)
        return Prefs(ctx).iptvFavoriteList().filterNot { it.catKey in hidden }.mapNotNull { f ->
            val id = f.id.toLongOrNull() ?: return@mapNotNull null
            Row(if(f.kind == "live") "live:"+f.source else f.kind,id,f.name,f.icon,0,"","","")
        }
    }

    @JvmStatic fun hasFavorite(ctx: Context, kind: String, id: Long) =
        favorites(ctx).any { it.kind == kind && it.id == id }

    @JvmStatic fun toggleFavorite(activity: Activity, kind: String, id: Long, done: Runnable) {
        val prefs = Prefs(activity)
        val profile = prefs.currentProfile
        thread(name="town-favorite") {
            val f = runCatching { favorite(activity,kind,id) }.getOrNull()
            main().post {
                if (!activity.isFinishing && !activity.isDestroyed && prefs.currentProfile == profile &&
                    f != null && f.catKey !in IptvClient.hiddenCategories(activity)) {
                    prefs.setIptvFavoriteList(IptvLogic.toggleFavorite(prefs.iptvFavoriteList(),f))
                }
                done.run()
            }
        }
    }

    private const val TOP_WINDOW = 400
}
