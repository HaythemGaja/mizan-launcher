package com.mizan.launcher.core;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** IPTV playlists do not have a mandatory type field. Prefer explicit episode labels and provider paths. */
public final class PlaylistMedia {
    private static final Pattern EP = Pattern.compile("(?i)^(.+?)[ ._\\-–|]+(?:s(\\d{1,3})[ ._-]*e(\\d{1,4})|(\\d{1,3})x(\\d{1,4}))(?:\\b|_)(.*)$");
    private static final Pattern MOVIE_GROUP = Pattern.compile("(?iu)(?:^|[\\s|:_-])(vod|movies?|films?|cinema|أفلام|افلام)(?:$|[\\s|:_-])");
    public final String kind, show;
    public final int season, episode;
    private PlaylistMedia(String kind, String show, int season, int episode) {
        this.kind=kind; this.show=show; this.season=season; this.episode=episode;
    }
    public static PlaylistMedia classify(String title, String group, String url) {
        String path;
        try { path = URI.create(url).getPath().toLowerCase(Locale.ROOT); }
        catch (RuntimeException ex) { path = ""; }
        Matcher m = EP.matcher(title);
        if (m.matches() && !path.contains("/live/")) {
            return new PlaylistMedia("episode", m.group(1).trim(),
                Integer.parseInt(m.group(2) != null ? m.group(2) : m.group(4)),
                Integer.parseInt(m.group(3) != null ? m.group(3) : m.group(5)));
        }
        if (path.contains("/series/")) return new PlaylistMedia("episode", title, 1, 1);
        boolean movie = !path.contains("/live/") && (path.contains("/movie/") || path.matches(".*\\.(mp4|mkv|avi|mov|webm|m4v)$") || MOVIE_GROUP.matcher(group).find());
        return new PlaylistMedia(movie ? "vod" : "live", "", 0, 0);
    }
    public static long id(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            long n=0;
            for(int i=0; i<8; i++) n=(n<<8) | (hash[i]&255);
            return (n & 0x3fffffffffffffffL) | 0x4000000000000000L;
        } catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
