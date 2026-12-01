package com.mizan.launcher.core

object HomeStyle {
    const val TV = "tv"
    const val CINEMA = "cinema"
    const val WATCH = "watch"
    const val CLEAN = "clean"
    const val IPTV = "iptv"
    val VALUES = listOf(TV, CINEMA)
    fun normalize(raw: String?): String = when (raw) {
        CINEMA, "tracker", WATCH, CLEAN, IPTV -> CINEMA
        else -> TV
    }
    fun isCinema(style: String) = normalize(style) == CINEMA
    fun isIptv(style: String) = style == IPTV
    fun isClean(style: String) = style == CLEAN
    fun isWatch(style: String) = style == WATCH
}
