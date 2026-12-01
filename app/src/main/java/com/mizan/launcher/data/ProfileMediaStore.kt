package com.mizan.launcher.data

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Import the original per-profile codecs on first access, including intentionally empty lists. */
internal class ProfileMediaStore internal constructor(ctx: Context, name: String = "iptv-profiles.db") : SQLiteOpenHelper(ctx, name, null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE plays (profile INTEGER NOT NULL, feed TEXT NOT NULL, session TEXT PRIMARY KEY, kind TEXT NOT NULL, source TEXT NOT NULL, sid TEXT NOT NULL, category TEXT NOT NULL, at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX plays_period ON plays(profile,feed,kind,at)")
        db.execSQL("CREATE TABLE following (profile INTEGER NOT NULL, feed TEXT NOT NULL, series INTEGER NOT NULL, episode TEXT NOT NULL, category TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(profile,feed,series))")
        db.execSQL("CREATE TABLE imported_favorite (legacy TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE profile_media (profile INTEGER NOT NULL, kind TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(profile,kind))")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { error("Unsupported profile database version") }

    @Synchronized fun read(profile: Int, kind: String, legacy: SharedPreferences): String {
        val db = writableDatabase
        db.rawQuery("SELECT payload FROM profile_media WHERE profile=? AND kind=?", arrayOf(profile.toString(), kind)).use {
            if (it.moveToFirst()) return it.getString(0)
        }
        val value = PrefsSafe.str(legacy, "p$profile.$kind", "")
        write(profile, kind, value)
        return value
    }

    @Synchronized fun write(profile: Int, kind: String, value: String) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO profile_media(profile,kind,payload) VALUES(?,?,?)",
            arrayOf(profile, kind, value))
    }

    private fun payload(profile: Int, key: String): String? =
        readableDatabase.rawQuery("SELECT payload FROM profile_media WHERE profile=? AND kind=?",
            arrayOf(profile.toString(),key)).use { if (it.moveToFirst()) it.getString(0) else null }

    @Synchronized fun readScoped(profile: Int, feed: String, kind: String, legacy: SharedPreferences): String {
        if (feed.isEmpty()) return ""
        val key = "$kind@$feed"
        payload(profile,key)?.let { return it }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ownerKey = "$kind@legacy-owner"
            val owner = payload(profile,ownerKey)
            val value = if (owner == null || owner == feed) read(profile,kind,legacy) else ""
            if (owner == null) write(profile,ownerKey,feed)
            write(profile,key,value)
            db.setTransactionSuccessful()
            return value
        } finally { db.endTransaction() }
    }

    @Synchronized fun writeScoped(profile: Int, feed: String, kind: String, value: String, legacy: SharedPreferences) {
        if (feed.isEmpty()) return
        readScoped(profile,feed,kind,legacy)
        write(profile,"$kind@$feed",value)
    }

    @Synchronized fun importFavorite(profile: Int, feed: String, oldKey: String, item: com.mizan.launcher.core.IptvLogic.FavEntry, legacy: SharedPreferences) {
        if (feed.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val inserted = db.compileStatement("INSERT OR IGNORE INTO imported_favorite(legacy) VALUES(?)").use {
                it.bindString(1,oldKey)
                it.executeInsert()
            }
            if (inserted != -1L) {
                val existing = com.mizan.launcher.core.IptvLogic.decodeFavorites(readScoped(profile,feed,"iptv_favorites",legacy))
                    .map { com.mizan.launcher.core.PlaylistEntry.upgradeFavorite(it) }
                val merged = (existing + item).distinctBy { it.key }
                writeScoped(profile,feed,"iptv_favorites",com.mizan.launcher.core.IptvLogic.encodeFavorites(merged),legacy)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    data class Ranked(val id: Long, val source: String, val count: Int, val cat: String)
    data class Next(val series: Long,val id: String,val category: String)

    @Synchronized fun played(profile:Int, feed:String, session:String, p:PlayItem, now:Long) {
        val kind = if (p.kind == "episode") "series" else p.kind
        if(kind !in listOf("vod","series","live") || p.catKey.isEmpty()) return
        if(kind == "series" && p.seriesId <= 0) return
        val id = if(kind == "series") p.seriesId.toString() else p.id
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM plays WHERE at<?",arrayOf(now-7*86400000L))
            db.execSQL("INSERT OR IGNORE INTO plays(profile,feed,session,kind,source,sid,category,at) VALUES(?,?,?,?,?,?,?,?)",
                arrayOf(profile,feed,session,kind,p.source,id,p.catKey,now))
            if(p.kind == "episode") db.delete("following","profile=? AND feed=? AND series=? AND episode=?",
                arrayOf(profile.toString(),feed,p.seriesId.toString(),p.id))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun trending(profile:Int,feed:String,kind:String,now:Long):List<Ranked> =
        readableDatabase.rawQuery("SELECT sid,source,count(*),category FROM plays WHERE profile=? AND feed=? AND kind=? AND at>=? GROUP BY source,sid,category ORDER BY count(*) DESC,max(at) DESC,sid LIMIT 80",
            arrayOf(profile.toString(),feed,kind,(now-7*86400000L).toString())).use { cursor ->
            buildList { while(cursor.moveToNext()) add(Ranked(cursor.getLong(0),cursor.getString(1),cursor.getInt(2),cursor.getString(3))) }
        }

    @Synchronized fun next(profile:Int,feed:String,series:Long,category:String,id:String?,now:Long) {
        if (id == null) writableDatabase.delete("following","profile=? AND feed=? AND series=?",
            arrayOf(profile.toString(),feed,series.toString()))
        else writableDatabase.execSQL("INSERT OR REPLACE INTO following(profile,feed,series,episode,category,at) VALUES(?,?,?,?,?,?)",
            arrayOf(profile,feed,series,id,category,now))
    }
    fun nextEpisodes(profile:Int,feed:String):List<Next> =
        readableDatabase.rawQuery("SELECT series,episode,category FROM following WHERE profile=? AND feed=? ORDER BY at DESC LIMIT 40",
            arrayOf(profile.toString(),feed)).use { cursor ->
            buildList { while(cursor.moveToNext()) add(Next(cursor.getLong(0),cursor.getString(1),cursor.getString(2))) }
        }

    @Synchronized fun reset(profile: Int) {
        val db=writableDatabase
        db.beginTransaction()
        try {
            for(table in listOf("profile_media","plays","following")) db.delete(table,"profile=?",arrayOf(profile.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    companion object {
        @Volatile private var instance: ProfileMediaStore? = null
        fun get(ctx: Context): ProfileMediaStore = instance ?: synchronized(this) {
            instance ?: ProfileMediaStore(ctx.applicationContext).also { instance = it }
        }
    }
}
