package com.mizan.launcher.data

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.core.IptvStore
import java.io.File
import java.util.Locale

/** One transaction publishes the rows and index together. Existing 3.24 files are imported on a worker. */
internal class CatalogDatabase internal constructor(ctx: Context, name: String = "iptv-library.db") : SQLiteOpenHelper(ctx, name, null, 1) {
    init { setWriteAheadLoggingEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE media (seq INTEGER PRIMARY KEY, kind TEXT NOT NULL, source TEXT NOT NULL, sid INTEGER NOT NULL, category TEXT NOT NULL, name TEXT NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX media_page ON media(kind,seq)")
        db.execSQL("CREATE INDEX media_category ON media(kind,category,seq)")
        db.execSQL("CREATE INDEX media_lookup ON media(kind,source,sid)")
        db.execSQL("CREATE TABLE episode (series INTEGER NOT NULL, id TEXT NOT NULL, season INTEGER NOT NULL, number INTEGER NOT NULL, title TEXT NOT NULL, url TEXT NOT NULL, PRIMARY KEY(series,id))")
        db.execSQL("CREATE INDEX episodes_by_season ON episode(series,season,number)")
        db.execSQL("CREATE TABLE state (id INTEGER PRIMARY KEY CHECK(id=1), catalog TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) { error("Unsupported catalogue version") }
    private data class Published(val text: String?, val index: IptvStore.Index?)
    private val indexLock = Any()
    @Volatile private var published: Published? = null
    private fun current(): Published = published ?: synchronized(indexLock) {
        published ?: readableDatabase.rawQuery("SELECT catalog FROM state WHERE id=1", null).use { cursor ->
            val text = if (cursor.moveToFirst()) cursor.getString(0) else null
            Published(text, IptvStore.decodeIndex(text)).also { published = it }
        }
    }
    fun state() = current().text
    fun index() = current().index

    @Synchronized fun importLegacy(dir: File, idx: IptvStore.Index) {
        if (state() != null) return
        publish(idx, File(dir,IptvStore.FILE_LIVE),File(dir,IptvStore.FILE_VOD),File(dir,IptvStore.FILE_SERIES), legacyPlaylist=true)
    }
    @Synchronized fun clear() {
        val db=writableDatabase
        db.beginTransaction()
        try {
            db.delete("episode",null,null)
            db.delete("media",null,null)
            db.execSQL("INSERT OR REPLACE INTO state(id,catalog) VALUES(1,'')")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        synchronized(indexLock) { published = Published("", null) }
    }
    @Synchronized fun publish(idx: IptvStore.Index, live: File, vod: File, series: File, episodes: File? = null, legacyPlaylist: Boolean = false) {
        val db = writableDatabase
        var result = idx
        val categories = idx.cats.associateBy { it.key }.toMutableMap()
        val shows = mutableSetOf<Long>()
        fun adjust(c: IptvLogic.Category, delta: Int) {
            val old = categories[c.key] ?: IptvStore.CatCount(c.id,c.name,c.source,c.kind,0)
            categories[c.key] = old.copy(count=old.count+delta)
        }
        db.beginTransaction()
        try {
            db.delete("episode",null,null)
            db.delete("media",null,null)
            db.compileStatement("INSERT INTO media(kind,source,sid,category,name,payload) VALUES(?,?,?,?,?,?)").use { insert ->
                fun add(kind: String, source: String, id: Long, cat: String, name: String, payload: String) {
                    insert.bindString(1,kind); insert.bindString(2,source); insert.bindLong(3,id)
                    insert.bindString(4,cat); insert.bindString(5,name.lowercase(Locale.ROOT)); insert.bindString(6,payload)
                    insert.executeInsert()
                }
                fun copy(file: File, expected: Int, consume: (String) -> Unit) {
                    if (!file.exists() && expected == 0) return
                    var count=0
                    file.forEachLine { if (it.isNotBlank()) { consume(it); count++ } }
                    check(count == expected) { "Incomplete catalogue" }
                }
                copy(live,idx.liveCount) { line ->
                    val c = requireNotNull(IptvStore.decodeLive(line))
                    val entry = if (legacyPlaylist && c.source == "m3u") com.mizan.launcher.core.PlaylistEntry(c) else null
                    val oldCat = IptvLogic.Category(c.categoryId,c.categoryName,c.source,"live")
                    when (entry?.kind) {
                        "vod" -> {
                            val m = entry.movie()
                            adjust(oldCat,-1)
                            adjust(oldCat.copy(kind="vod"),1)
                            result = result.copy(liveCount=result.liveCount-1,vodCount=result.vodCount+1)
                            add("vod",m.source,m.id,m.catKey,m.name,IptvStore.encodeVod(m))
                        }
                        "episode" -> {
                            val show = entry.series()
                            adjust(oldCat,-1)
                            result = result.copy(liveCount=result.liveCount-1)
                            if (shows.add(show.id)) {
                                adjust(oldCat.copy(kind="series"),1)
                                result = result.copy(seriesCount=result.seriesCount+1)
                                add("series",show.source,show.id,show.catKey,show.name,IptvStore.encodeSeries(show))
                            }
                            db.execSQL("INSERT OR REPLACE INTO episode VALUES(?,?,?,?,?,?)", entry.episodeFields().toTypedArray())
                        }
                        else -> add("live",c.source,c.id,c.catKey,c.name,line)
                    }
                }
                copy(vod,idx.vodCount) { line -> val m=requireNotNull(IptvStore.decodeVod(line)); add("vod",m.source,m.id,m.catKey,m.name,line) }
                copy(series,idx.seriesCount) { line -> val s=requireNotNull(IptvStore.decodeSeries(line)); add("series",s.source,s.id,s.catKey,s.name,line) }
            }
            if (episodes != null && episodes.isFile) db.compileStatement("INSERT OR REPLACE INTO episode VALUES(?,?,?,?,?,?)").use { insert ->
                episodes.forEachLine { line ->
                    val f=line.split('|').map(IptvLogic::unesc)
                    check(f.size==6)
                    insert.bindLong(1,f[0].toLong()); insert.bindString(2,f[1]); insert.bindLong(3,f[2].toLong())
                    insert.bindLong(4,f[3].toLong()); insert.bindString(5,f[4]); insert.bindString(6,f[5]); insert.executeInsert()
                }
            }
            if (legacyPlaylist) result = result.copy(cats=categories.values.filterNot { it.source == "m3u" && it.count == 0 })
            db.execSQL("INSERT OR REPLACE INTO state(id,catalog) VALUES(1,?)",arrayOf(IptvStore.encodeIndex(result)))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        synchronized(indexLock) { published = Published(IptvStore.encodeIndex(result), result) }
    }

    @Synchronized fun page(kind: String, category: String?, query: String?, excluded: Set<String>, offset: Int, limit: Int): IptvClient.SlicePage {
        val args=mutableListOf(kind)
        val where=buildString {
            append("kind=?")
            if(category!=null) { append(" AND category=?"); args.add(category) }
            if(!query.isNullOrBlank()) { append(" AND instr(name,?) > 0"); args.add(query.trim().lowercase(Locale.ROOT)) }
            if(excluded.isNotEmpty()) append(excluded.joinToString(",", " AND category NOT IN (", ")") { DatabaseUtils.sqlEscapeString(it) })
        }
        val db=readableDatabase
        val total=DatabaseUtils.longForQuery(db,"SELECT count(*) FROM media WHERE "+where,args.toTypedArray()).toInt()
        val lines=db.rawQuery("SELECT payload FROM media WHERE "+where+" ORDER BY seq LIMIT ? OFFSET ?",
            (args+listOf(limit.coerceAtLeast(0).toString(),offset.coerceAtLeast(0).toString())).toTypedArray()).use { c ->
            buildList { while(c.moveToNext()) add(c.getString(0)) }
        }
        return when(kind) {
            "vod" -> IptvClient.SlicePage(kind,vods=lines.mapNotNull(IptvStore::decodeVod),total=total)
            "series" -> IptvClient.SlicePage(kind,series=lines.mapNotNull(IptvStore::decodeSeries),total=total)
            else -> IptvClient.SlicePage(kind,live=lines.mapNotNull(IptvStore::decodeLive),total=total)
        }
    }
    fun liveNeighbors(channel: PlayItem): List<IptvLogic.LiveChannel> {
        val db = readableDatabase
        val seq = db.rawQuery("SELECT seq FROM media WHERE kind='live' AND source=? AND sid=? AND category=? ORDER BY seq LIMIT 1",
            arrayOf(channel.source,channel.id,channel.catKey)).use { if (it.moveToFirst()) it.getLong(0) else return emptyList() }
        val args = arrayOf(channel.catKey,seq.toString())
        fun rows(order: String): List<IptvLogic.LiveChannel> =
            db.rawQuery("SELECT payload FROM media WHERE kind='live' AND category=? AND seq"+order,args).use { c ->
                buildList { while (c.moveToNext()) IptvStore.decodeLive(c.getString(0))?.let { add(it) } }
            }
        return rows("<? ORDER BY seq DESC LIMIT 100").asReversed() + rows(">=? ORDER BY seq LIMIT 101")
    }

    fun episodes(series: IptvLogic.SeriesItem): IptvLogic.SeriesInfo {
        val items = readableDatabase.rawQuery("SELECT id,title,season,number,url FROM episode WHERE series=? ORDER BY season,number,title",
            arrayOf(series.id.toString())).use { c ->
            buildList { while(c.moveToNext()) add(IptvLogic.Episode(c.getString(0),c.getString(1),c.getInt(2),c.getInt(3),"",0,c.getString(4))) }
        }
        return IptvLogic.SeriesInfo(series.id,series.name,series.cover,series.plot,items.groupBy { it.season }.map { (n, eps) -> IptvLogic.Season(n,eps) })
    }
    fun find(kind: String, id: Long, source: String? = null): String? {
        val args=mutableListOf(kind,id.toString())
        val filter=if(source!=null) { args.add(source); " AND source=?" } else ""
        return readableDatabase.rawQuery("SELECT payload FROM media WHERE kind=? AND sid=?"+filter+" ORDER BY seq LIMIT 1",args.toTypedArray()).use {
            if(it.moveToFirst()) it.getString(0) else null
        }
    }
    companion object {
        @Volatile private var instance: CatalogDatabase? = null
        fun get(ctx: Context): CatalogDatabase = instance ?: synchronized(this) {
            instance ?: CatalogDatabase(ctx.applicationContext).also { instance=it }
        }
    }
}
