package com.mizan.launcher.core

import java.util.Locale

/** Convert an EXTINF entry to the same identities during legacy import and online refresh. */
class PlaylistEntry(private val channel: IptvLogic.LiveChannel) {
    private val media = PlaylistMedia.classify(channel.name, channel.categoryName, channel.directUrl)
    val kind: String get() = media.kind
    private val id by lazy { PlaylistMedia.id(channel.directUrl) }
    private val showId by lazy { PlaylistMedia.id(channel.categoryId + "|" + media.show.lowercase(Locale.ROOT)) }

    fun movie() = IptvLogic.VodItem(id,channel.name,channel.icon,channel.categoryId,channel.categoryName,
        "","",source=IptvLogic.SRC_M3U,directUrl=channel.directUrl)
    fun series() = IptvLogic.SeriesItem(showId,media.show,channel.icon,channel.categoryId,channel.categoryName,
        "","",source=IptvLogic.SRC_M3U)
    fun episodeFields() = listOf(showId.toString(),id.toString(),media.season.toString(),media.episode.toString(),channel.name,channel.directUrl)

    companion object {
        fun upgradeFavorite(f: IptvLogic.FavEntry): IptvLogic.FavEntry {
            if (f.source != "m3u" || f.kind != "live" || f.directUrl.isBlank()) return f
            val group = f.catKey.removePrefix("m3u:live:")
            val c = IptvLogic.LiveChannel(f.id.toLongOrNull() ?: 0L,f.name,f.icon,group,group,"","m3u",f.directUrl,0,0)
            val entry = PlaylistEntry(c)
            return when(entry.kind) {
                "vod" -> IptvLogic.favOf(entry.movie())
                "episode" -> IptvLogic.favOf(entry.series())
                else -> f
            }
        }
    }
}
