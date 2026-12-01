package com.mizan.launcher.data

import android.app.Activity
import android.content.Context
import android.widget.Toast
import com.mizan.launcher.core.LibraryLogic
import com.mizan.launcher.core.TrackerLogic
import kotlin.concurrent.thread

/**
 * tvtown-merge Phase 2 (v3.24): the bridge from TV Town's
 * Cinematic Home (com.nareshjagriya.tvtown.HomeView, hosted by
 * ui/CinemaHomeActivity) to Sreeb's OWN library — the tracker
 * store the Watch/Clean homes render. Haythem's Phase 2
 * decision: Town home inside Sreeb, Sreeb features wired in.
 *
 * This class is the ONLY door from the Cinema home to the
 * library, the same shape as TownIptvBridge is for IPTV. It
 * builds nothing new and copies nothing:
 *  - rows read the worker-warmed TrackerClient memo and run
 *    the SAME filters MainActivity.prepareTrackerData runs
 *    (marked prune → filterUpNext / filterContinue → the
 *    Missed row's watched predicate over the marked set +
 *    the pending overlay → poster backfill from the poster
 *    cache → want-to-watch exclusion), so the Cinema shelves
 *    show exactly what the Watch home would show;
 *  - playback mirrors MainActivity.playUpNextItem /
 *    playMovieItem and the Continue card's twin resolution,
 *    through data/WatchPlay WITH the auto-mark token — a
 *    Sreeb item played from the Cinema home keeps its full
 *    tracker resume/mark semantics, unlike a Town title
 *    (TownIptvBridge deliberately attaches no token there);
 *  - any resolution failure fails open to the title's
 *    Details page, exactly as the Watch home does.
 *
 * The memo is read-only here: the marked prune is computed
 * locally and NOT written back (MainActivity's next build
 * persists it, as today). Fail-open throughout: no memo /
 * no match / a moved snapshot degrades to empty rows or the
 * Details page, never a crash.
 */
object TownLibraryBridge {

    const val KIND_CONTINUE = "continue"
    const val KIND_UPNEXT = "upnext"
    const val KIND_MISSED = "missed"

    /** One library card for a Town home shelf. */
    data class Card(
        val kind: String,          // KIND_CONTINUE / KIND_UPNEXT / KIND_MISSED
        val tmdbId: Long,
        val season: Int,           // episode coordinates for Up Next / Missed; 0 for Continue
        val episode: Int,
        val title: String,
        val line: String,          // the tracker's own sub line ("S2 E3 · Solo", "Next S1 E2"…)
        val overview: String,
        val image: String,         // wide picture URL (backdrop first), "" when none
        val poster: String,        // tall cover URL (poster first), "" when none
        val frac: Float            // Continue progress 0..1; -1 = no progress to show
    )

    /** The three Cinema shelves, in home order. */
    data class Rows(
        val cont: List<Card>,
        val upNext: List<Card>,
        val missed: List<Card>
    ) {
        companion object {
            val EMPTY = Rows(emptyList(), emptyList(), emptyList())
        }
    }

    private const val CAP_CONT = 15
    private const val CAP_ROW = 20

    // ------------------------------------------------------------ rows

    private fun tmdbUrl(path: String, size: String): String {
        val p = path.trim()
        if (p.isEmpty()) return ""
        if (p.startsWith("http://") || p.startsWith("https://")) return p
        return "https://image.tmdb.org/t/p/$size$p"
    }

    private fun upCard(kind: String, item: TrackerLogic.UpNextItem): Card = Card(
        kind = kind,
        tmdbId = item.tmdbId,
        season = item.season,
        episode = item.episode,
        title = item.title,
        line = item.sub.ifBlank { item.dateIso },
        overview = item.overview,
        image = tmdbUrl(item.backdrop.ifBlank { item.poster }, "w780"),
        poster = tmdbUrl(item.poster.ifBlank { item.backdrop }, "w500"),
        frac = -1f
    )

    /**
     * The Cinema shelves from the current memo, filtered
     * exactly as the Watch home filters them (see the class
     * doc). Empty when the memo has not landed yet — [warm]
     * kicks the same guarded warms MainActivity kicks, and
     * the host re-reads on landing. Main-thread safe: a memo
     * read plus list filters, the same work a home rebuild
     * does. Never blocks on the store.
     */
    @JvmStatic
    fun rows(ctx: Context): Rows {
        val appCtx = ctx.applicationContext
        return try {
            val snap = TrackerClient.memoOrNull() ?: return Rows.EMPTY
            val prefs = Prefs(appCtx)
            val marked = TrackerLogic.decodeMarked(prefs.trackerMarked)
            // Same prune as prepareTrackerData (computed, not
            // persisted — see the class doc).
            val pruneStamp =
                if (snap.storeFingerprint.isNotBlank()) Long.MAX_VALUE else snap.updated
            val liveMarked = TrackerLogic.pruneMarked(marked, snap.upNext, snap.movies, pruneStamp)
            var upNext = TrackerLogic.filterUpNext(snap.upNext, liveMarked)
            var cont = TrackerLogic.filterContinue(snap.cont, liveMarked)
            val markedKeys = liveMarked.map { it.key() }.toHashSet()
            val pending = LibraryLogic.decodePending(prefs.pendingOverlay)
            var missed = TrackerLogic.missedRow(
                snap.missed,
                { item ->
                    val key = TrackerLogic.markedKey(item.tmdbId, item.type, item.season, item.episode)
                    val epKey = LibraryLogic.epKey(item.season, item.episode)
                    val (adds, removes) = LibraryLogic.pendingWatchedFor(pending, item.tmdbId)
                    (key in markedKeys || epKey in adds) && epKey !in removes
                },
                java.time.LocalDate.now().toString()
            )
            val posterCache = try {
                TrackerClient.posterCache(appCtx)
            } catch (e: Exception) {
                emptyMap()
            }
            upNext = TrackerLogic.fillUpNextPosters(upNext, posterCache)
            cont = TrackerLogic.fillContinuePosters(cont, posterCache)
            missed = TrackerLogic.fillUpNextPosters(missed, posterCache)
            // Want-to-Watch shows leave the schedule rows, as
            // on the Watch home (planned, unstarted, no
            // Continue entry).
            val wantIds = TrackerLogic.wantToWatchIds(snap.tracked, cont.map { it.tmdbId }.toSet())
            upNext = TrackerLogic.withoutWantToWatch(upNext, wantIds)
            missed = TrackerLogic.withoutWantToWatch(missed, wantIds)
            Rows(
                cont = cont.take(CAP_CONT).map { item ->
                    Card(
                        kind = KIND_CONTINUE,
                        tmdbId = item.tmdbId,
                        season = 0,
                        episode = 0,
                        title = item.title,
                        line = item.sub,
                        overview = item.overview,
                        image = tmdbUrl(item.backdrop.ifBlank { item.poster }, "w780"),
                        poster = tmdbUrl(item.poster.ifBlank { item.backdrop }, "w500"),
                        frac = if (item.total > 0) {
                            item.watched.toFloat() / item.total.toFloat()
                        } else {
                            -1f
                        }
                    )
                },
                upNext = upNext.take(CAP_ROW).map { upCard(KIND_UPNEXT, it) },
                missed = missed.take(CAP_ROW).map { upCard(KIND_MISSED, it) }
            )
        } catch (e: Exception) {
            Rows.EMPTY
        }
    }

    // ------------------------------------------------------------ warming

    /**
     * Kick the guarded tracker warms when the memo is cold —
     * the same kicks MainActivity.prepareTrackerData makes —
     * and fire [onLanded] (on the main thread, via the warms'
     * own delivery) each time one lands, so the host can
     * re-read [rows]. Also kicks the visible-first match
     * recompute for the row titles once rows exist, so a
     * card's Play resolves through WatchPlay instead of
     * failing open to Details while the table is stale.
     */
    @JvmStatic
    fun warm(ctx: Context, onLanded: () -> Unit) {
        val appCtx = ctx.applicationContext
        try {
            if (TrackerClient.memoOrNull() == null && TrackerClient.hasStoredData(appCtx)) {
                TrackerClient.warmSlimAsync(appCtx) { onLanded() }
                TrackerClient.warmStoreMemoAsync(appCtx) { onLanded() }
            }
        } catch (e: Exception) {
            // Warming is an optimization; the shelves just stay empty.
        }
    }

    /** One visible-first match recompute for the given rows' titles, when the table needs it. */
    @JvmStatic
    fun kickMatches(ctx: Context, rows: Rows) {
        val appCtx = ctx.applicationContext
        thread(name = "mizan-town-lib-match") {
            try {
                val snap = TrackerClient.memoOrNull() ?: return@thread
                val titles = WatchPlay.trackerTitles(snap)
                if (titles.isNotEmpty() && WatchPlay.visibleNeedsMatch(appCtx, titles)) {
                    WatchPlay.kickVisibleRecompute(appCtx, titles)
                }
            } catch (e: Exception) {
                // Matches land from the cold chain too; a miss here only
                // means a card tap fails open to Details meanwhile.
            }
        }
    }

    // ------------------------------------------------------------ playback

    /**
     * Play one Cinema shelf card with FULL tracker semantics
     * (see the class doc). [kind] is one of the KIND_*
     * constants; [season]/[episode] are the card's own
     * coordinates for Up Next / Missed (the snapshot item is
     * re-found by id + coordinates, so a stale card can never
     * play a different episode than the one it showed).
     * Continue cards resolve through their Up Next twin (the
     * Watch home's own rule) or, for movies, the movie play
     * path. Everything fails open to Details.
     */
    @JvmStatic
    fun play(activity: Activity, kind: String, tmdbId: Long, season: Int, episode: Int) {
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            val snap = TrackerClient.memoOrNull() ?: TrackerClient.cached(activity)
            when (kind) {
                KIND_CONTINUE -> {
                    val item = snap.cont.firstOrNull { it.tmdbId == tmdbId }
                    when {
                        item == null -> details(activity, tmdbId, "tv", "", "")
                        item.type == "movie" -> playMovie(activity, snap, tmdbId, item.title, item.poster)
                        else -> {
                            val twin = snap.upNext.firstOrNull { it.tmdbId == tmdbId }
                            if (twin != null) {
                                playEpisode(activity, twin, inSnapshot = true)
                            } else {
                                details(activity, tmdbId, item.type, item.title, item.poster)
                            }
                        }
                    }
                }
                KIND_UPNEXT, KIND_MISSED -> {
                    val pool = if (kind == KIND_UPNEXT) snap.upNext else snap.missed
                    val item = pool.firstOrNull {
                        it.tmdbId == tmdbId && it.season == season && it.episode == episode
                    } ?: (snap.upNext + snap.missed).firstOrNull { it.tmdbId == tmdbId }
                    if (item != null) {
                        playEpisode(activity, item, inSnapshot = true)
                    } else {
                        details(activity, tmdbId, "tv", "", "")
                    }
                }
                else -> details(activity, tmdbId, "tv", "", "")
            }
        } catch (e: Exception) {
            // A dead end is the only unforgivable outcome; Details is the floor.
            try {
                details(activity, tmdbId, "tv", "", "")
            } catch (e2: Exception) {
                // The activity is gone; nothing left to open.
            }
        }
    }

    /** MainActivity.playUpNextItem, token included: match → resolve → play, else Details. */
    private fun playEpisode(activity: Activity, item: TrackerLogic.UpNextItem, inSnapshot: Boolean) {
        val match = WatchPlay.cachedMatches(activity)["tv|${item.tmdbId}"]
        if (match == null) {
            details(activity, item.tmdbId, item.type, item.title, item.poster)
            return
        }
        WatchPlay.resolveSeries(activity, match) { series ->
            if (activity.isFinishing || activity.isDestroyed) return@resolveSeries
            if (series == null) {
                details(activity, item.tmdbId, item.type, item.title, item.poster)
                return@resolveSeries
            }
            WatchPlay.playEpisode(
                activity, series, item.tmdbId, item.season, item.episode,
                item.title, item.poster, withToken = inSnapshot
            ) {
                if (activity.isFinishing || activity.isDestroyed) return@playEpisode
                Toast.makeText(
                    activity, "That episode isn't on your IPTV — showing details instead",
                    Toast.LENGTH_LONG
                ).show()
                details(activity, item.tmdbId, item.type, item.title, item.poster)
            }
        }
    }

    /** MainActivity.playMovieItem, token included: match → resolve → play, else Details. */
    private fun playMovie(
        activity: Activity,
        snap: TrackerClient.Snapshots,
        tmdbId: Long,
        title: String,
        poster: String
    ) {
        val movie = snap.movies.firstOrNull { it.tmdbId == tmdbId }
        if (movie == null) {
            details(activity, tmdbId, "movie", title, poster)
            return
        }
        val match = WatchPlay.cachedMatches(activity)["movie|$tmdbId"]
        if (match == null) {
            details(activity, tmdbId, "movie", movie.title, movie.poster)
            return
        }
        // The movie came from the snapshot, so the token always applies.
        val token = WatchPlay.Token(tmdbId, "movie", 0, 0)
        WatchPlay.resolveVod(activity, match) { vod ->
            if (activity.isFinishing || activity.isDestroyed) return@resolveVod
            if (vod == null) {
                details(activity, tmdbId, "movie", movie.title, movie.poster)
                return@resolveVod
            }
            WatchPlay.playMovie(activity, vod, token)
        }
    }

    private fun details(activity: Activity, tmdbId: Long, type: String, title: String, poster: String) {
        if (tmdbId <= 0L) return
        try {
            activity.startActivity(TrackerActions.detailsIntent(activity, tmdbId, type, title, poster))
        } catch (e: Exception) {
            // Fail-open floor reached; nothing more to try.
        }
    }
}
