package com.mizan.launcher.data

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.core.WatchMatch
import java.util.function.Consumer
import kotlin.concurrent.thread

/**
 * tvtown-merge Phase 1 (v3.23): the bridge from the imported TV
 * Town screens (com.nareshjagriya.tvtown) to Sreeb's OWN IPTV
 * library — Haythem's Phase 1 directive: Town content screens
 * draw from the IPTV catalogue and play through Sreeb's IPTV
 * player INSTEAD of Netflix / Prime Video / Hotstar deep links.
 *
 * This class is the ONLY door. It builds nothing new:
 *  - rows/search read the disk store through data/IptvClient
 *    slices (the same windows Watch/Live read);
 *  - title matching is core/WatchMatch.matchOneStreamed over
 *    data/IptvClient.keyFactory — the standing matcher
 *    (normalize = lowercase + strip non-[a-z0-9]; exact tier,
 *    then contains tier, shortest-first) on the streamed,
 *    key-only catalogue, exactly as Watch's visible recompute
 *    runs it;
 *  - playback is data/WatchPlay.playMovie / playEpisode — the
 *    same PlayItems, the same PlayerActivity launch, the same
 *    PlayQueue handling as a Watch play. No auto-mark token is
 *    ever attached (a Town play is not a tracker play).
 *
 * Threading mirrors the store's own rules: the *Blocking calls
 * scan store files and are WORKER THREADS ONLY; the *Async
 * calls hop worker → main and deliver there. Fail-open
 * throughout: no store / no match / a moved catalogue degrades
 * to empty rows or the caller's no-match path, never a crash.
 */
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

    private fun main() = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------ availability

    /** True when the IPTV store holds any movies or series at all. Any thread (index read). */
    @JvmStatic
    fun hasData(ctx: Context): Boolean {
        return try {
            val idx = IptvClient.storeIndex(ctx.applicationContext) ?: return false
            idx.hasData && (idx.vodCount > 0 || idx.seriesCount > 0)
        } catch (e: Exception) {
            false
        }
    }

    // ------------------------------------------------------------ rows (worker only)

    private fun vodRow(v: IptvLogic.VodItem) =
        Row(IptvLogic.KIND_VOD, v.id, v.name, v.icon, v.year, v.rating, v.categoryName, "")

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
        val cap = limit.coerceIn(1, 60)
        return try {
            when (which) {
                "recent-movies" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_VOD, limit = cap
                ).vods.map { vodRow(it) }
                "recent-series" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_SERIES, limit = cap
                ).series.map { seriesRow(it) }
                "top-movies" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_VOD, limit = TOP_WINDOW
                ).vods.sortedByDescending { ratingOf(it.rating) }
                    .take(cap).map { vodRow(it) }
                "top-series" -> IptvClient.sliceBlocking(
                    appCtx, IptvLogic.KIND_SERIES, limit = TOP_WINDOW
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
            (it.kind == IptvLogic.KIND_VOD || it.kind == IptvLogic.KIND_SERIES) &&
                it.name.lowercase().contains(w)
        }
    }

    private fun shelfName(cat: com.mizan.launcher.core.IptvStore.CatCount): String =
        cat.name + if (cat.kind == IptvLogic.KIND_VOD) " · Movies" else " · Series"

    /**
     * The names of the shelves [genreShelvesBlocking] would
     * return, in the same order — Discover names its shelves
     * before their loaders run. Any thread (index read).
     */
    @JvmStatic
    fun genreShelfNames(ctx: Context, word: String): List<String> {
        return try {
            val idx = IptvClient.storeIndex(ctx.applicationContext) ?: return emptyList()
            genreCats(idx, word).map { shelfName(it) }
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
            val cap = limitPerShelf.coerceIn(1, 40)
            val out = ArrayList<Shelf>()
            for (cat in genreCats(idx, word)) {
                val page = IptvClient.sliceBlocking(appCtx, cat.kind, catKey = cat.key, limit = cap)
                val rows = if (cat.kind == IptvLogic.KIND_VOD) {
                    page.vods.map { vodRow(it) }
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
        val cap = limit.coerceIn(1, 60)
        return try {
            val out = ArrayList<Shelf>()
            val vods = IptvClient.sliceBlocking(
                appCtx, IptvLogic.KIND_VOD, query = q, limit = cap
            ).vods.map { vodRow(it) }
            if (vods.isNotEmpty()) out.add(Shelf("Movies", vods))
            val series = IptvClient.sliceBlocking(
                appCtx, IptvLogic.KIND_SERIES, query = q, limit = cap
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
            val t = WatchMatch.TrackerTitle(0L, if (series) "tv" else "movie", name, year)
            WatchMatch.matchOneStreamed(t, IptvClient.keyFactory(appCtx, kind))?.iptvId ?: -1L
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
        val appCtx = activity.applicationContext
        thread(name = "mizan-town-play") {
            val vod = if (kind == IptvLogic.KIND_VOD) IptvClient.findVodBlocking(appCtx, id) else null
            val series = if (kind == IptvLogic.KIND_SERIES) IptvClient.findSeriesBlocking(appCtx, id) else null
            main().post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                when {
                    vod != null -> WatchPlay.playMovie(activity, vod, null)
                    series != null -> WatchPlay.playEpisode(
                        activity, series,
                        trackerTmdbId = 0L, season = 1, episode = 1,
                        trackerTitle = series.name, posterPath = "",
                        withToken = false
                    ) { try { onFail.run() } catch (e: Exception) { } }
                    else -> try { onFail.run() } catch (e: Exception) { }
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

    private const val TOP_WINDOW = 400
}
