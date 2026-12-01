package com.nareshjagriya.tvtown;

import com.mizan.launcher.R;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Home (HomeView). This activity launches what Home asks for: apps, titles on their service (deep link,
 * else the app, else the Play Store), trailers in the YouTube app, and the Random picks.
 */
public class MainActivity extends Activity implements HomeView.Listener {

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(Lang.wrap(base));   // the language chosen in Customize
    }

    /** Set when the home helper opened TV Town (so it is not taken as the viewer choosing TV Town again). */
    static final String EXTRA_FROM_HELPER = "from_helper";
    /** From the helper: Home was pressed (rather than Back out of an app). */
    static final String EXTRA_HOME_KEY = "home_key";
    /** From the helper: the mic button was pressed on TV Town. */
    static final String EXTRA_VOICE = "voice";
    private static final int ASK_VOICE = 7;
    /** From the helper: a coloured button, the Random pop-up to open (0 to 3). */
    static final String EXTRA_RANDOM = "random";
    /** From the phone remote: a place to open. */
    static final String EXTRA_PHONE = "phone", EXTRA_PHONE_WORDS = "phone_words";
    /** Screenshots (scripts/screenshots.sh): the screen to open, e.g. "surprise-me". */
    private boolean newIntent;   // onNewIntent came just before this onResume
    private static final long MINUTE_MS = 60_000L;
    private static final int ICON_DP = 84;

    private HomeView wheel;
    private float density;
    private final Random random = new Random();

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** At boot Wi-Fi often connects after Home is shown: refresh the Wi-Fi symbol then. */
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifi);
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifi);
        }
    };
    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            updateWifi();
            handler.postDelayed(this, MINUTE_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        density = getResources().getDisplayMetrics().density;
        wheel = findViewById(R.id.home);
        wheel.setListener(this);
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) cm.registerDefaultNetworkCallback(networkCallback);
        chosenFromAppList(getIntent());
        // A pen drive plugged in or taken out: the My Movies tile, and a note once the TV has read the drive.
        IntentFilter drives = new IntentFilter();
        drives.addAction(Intent.ACTION_MEDIA_MOUNTED);
        drives.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        drives.addAction(Intent.ACTION_MEDIA_REMOVED);
        drives.addAction(Intent.ACTION_MEDIA_EJECT);
        drives.addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED);
        drives.addDataScheme("file");
        Perms.listen(this, driveReceiver, drives);
        // Bing photos from the previous home screen are no longer used.
        new Thread(() -> deleteTree(new File(getFilesDir(), "walls")), "cleanup").start();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back out of an app straight into TV Town (it is the only home): the results it was played from, if any.
        if (!newIntent) wheel.returnToResults();
        newIntent = false;
        wheel.setApps(Apps.load(this, Math.round(ICON_DP * density)));
        wheel.requestFocus();
        wheel.setRunning(true);
        updateWifi();
        wheel.setDrive(MyMovies.driveMounted(this));
        handler.postDelayed(minuteTick, MINUTE_MS);
        if (getSharedPreferences("home", MODE_PRIVATE).getBoolean("welcomed", false)) {
            Perms.askOnce(this);
            if (!(this instanceof com.mizan.launcher.ui.CinemaHomeActivity)) Perms.askTvListings(this, false);   // without it Continue Watching can't see your apps
        }
        Updater.check(this, false, r -> {   // once a day; a new version is mentioned once
            if (r == null) return;
            android.content.SharedPreferences p = getSharedPreferences("home", MODE_PRIVATE);
            if (r.version.equals(p.getString("update_announced", ""))) return;
            p.edit().putString("update_announced", r.version).apply();
            handler.post(() -> Toast.makeText(this, getString(R.string.update_announce, r.version), Toast.LENGTH_LONG).show());
        });
    }

    private final BroadcastReceiver driveReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            boolean mounted = MyMovies.driveMounted(MainActivity.this);
            wheel.setDrive(mounted);
            if (!mounted || !Intent.ACTION_MEDIA_SCANNER_FINISHED.equals(intent.getAction())) return;
            if (!Perms.media(MainActivity.this)) {
                Toast.makeText(MainActivity.this, R.string.drive_found_plain, Toast.LENGTH_LONG).show();
                return;
            }
            new Thread(() -> {
                int n = MyMovies.scan(MainActivity.this).size();
                handler.post(() -> {
                    if (n > 0) Toast.makeText(MainActivity.this, getString(R.string.drive_found, n), Toast.LENGTH_LONG).show();
                });
            }, "drive").start();
        }
    };

    @Override
    public void onMyMovies() {
        open(new Intent(this, MyMoviesActivity.class), null);
    }

    @Override
    public void onResumeFilm(MyMovies.Video video, long fromMs, String title) {
        open(new Intent(this, MyMoviesActivity.class).putExtra(MyMoviesActivity.EXTRA_RESUME, video.key())
                .putExtra(MyMoviesActivity.EXTRA_FROM, fromMs).putExtra(MyMoviesActivity.EXTRA_TITLE, title), null);
    }

    @Override
    public void onMustWatch() {
        open(com.mizan.launcher.ui.IptvActivity.Companion.intent(this, "favorites", 0L), null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(minuteTick);
        wheel.setRunning(false);   // nothing moves while an app is open
    }

    @Override
    protected void onStop() {
        super.onStop();
        wheel.releaseImages();     // another app is in front: give its memory back
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) wheel.releaseImages();
        else if (level >= TRIM_MEMORY_RUNNING_LOW) ImageCache.trim();   // short of memory while TV Town is in front
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        newIntent = true;
        if (intent.getBooleanExtra(EXTRA_VOICE, false)) {
            onVoice();
            return;
        }
        String phone = intent.getStringExtra(EXTRA_PHONE);
        if (phone != null) {
            String words = intent.getStringExtra(EXTRA_PHONE_WORDS);
            if (phone.equals("search") && words != null && !words.trim().isEmpty()) {
                wheel.reset();
                TvKeyboard.page(this, words.trim(), wheel::requestFocus);
            } else wheel.fromPhone(phone);
            return;
        }
        int random = intent.getIntExtra(EXTRA_RANDOM, -1);
        boolean helper = intent.getBooleanExtra(EXTRA_FROM_HELPER, false);
        if (random >= 0) wheel.colourButton(random);                                     // a coloured button
        else if (helper && !intent.getBooleanExtra(EXTRA_HOME_KEY, false)) wheel.returnToResults();   // Back out of an app
        else {   // Home: close whatever is open, Search too
            TvKeyboard.closeIfOpen();
            wheel.reset();
        }
        chosenFromAppList(intent);
    }

    /** Opened from the TV's app list (e.g. the TV Town tile on Google TV): TV Town becomes the default home again. */
    private void chosenFromAppList(Intent intent) {
        if (intent == null || intent.getBooleanExtra(EXTRA_FROM_HELPER, false) || intent.getCategories() == null) return;
        boolean fromList = intent.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) || intent.hasCategory(Intent.CATEGORY_LAUNCHER);
        if (!fromList || HomeKeyService.tvTownIsHome(this)) return;
        HomeKeyService.setMode(this, HomeKeyService.TV_TOWN);
        Toast.makeText(this, HomeKeyService.enabled(this) ? R.string.tvtown_is_home_again : R.string.tvtown_home_needs_helper,
                Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) cm.unregisterNetworkCallback(networkCallback);
        unregisterReceiver(driveReceiver);
    }

    @Override
    public void onBackPressed() {
        wheel.back();   // Home screen: Back only closes things, never leaves
    }

    // ---- home ------------------------------------------------------------------------------------

    @Override
    public void onDiscover() {
        open(new Intent(this, DiscoverActivity.class), null);
    }

    /** Google's voice input (no microphone permission needed here); the words come back to onActivityResult. */
    @Override
    public void onVoice() {
        Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, Lang.speech())
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt))
                .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            startActivityForResult(i, ASK_VOICE);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != ASK_VOICE || resultCode != RESULT_OK || data == null) return;
        List<String> said = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        if (said == null || said.isEmpty() || said.get(0).trim().isEmpty()) return;
        List<Apps.App> apps = Apps.load(this, Math.round(ICON_DP * density));
        List<String> labels = new ArrayList<>();
        for (Apps.App a : apps) labels.add(a.label);
        Voice.Command c = Voice.parse(said.get(0), labels);
        Toast.makeText(this, "🎙  " + said.get(0), Toast.LENGTH_SHORT).show();
        switch (c.kind) {
            case Voice.APP:
                for (Apps.App a : apps) if (a.label.equals(c.text)) onOpenApp(a, null);
                break;
            case Voice.RANDOM:
                wheel.openRandom(Integer.parseInt(c.text));
                break;
            case Voice.YOUTUBE:
                openYouTube("https://www.youtube.com/results?search_query=" + Uri.encode(c.text));
                break;
            default:
                TvKeyboard.page(this, c.text, wheel::requestFocus);
        }
    }

    @Override
    public void onOpenApp(Apps.App app, Rect from) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setComponent(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        if (!open(i, from)) Toast.makeText(this, getString(R.string.cant_open, app.label), Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onAppInfo(Apps.App app) {
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)), null);
    }

    @Override
    public void onInput(Inputs.Source source) {
        open(new Intent(source.intent), null);
    }

    @Override
    public void onMessage(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onAccessibilitySettings() {
        open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), null);
    }

    /** Opens the TV's own home screen (Google TV), never its recovery or fallback screens; false if it is turned off. */
    @Override
    public boolean onOpenStockHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (android.content.pm.ResolveInfo ri : getPackageManager().queryIntentActivities(home, 0)) {
            if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName)) continue;
            if (HomeKeyService.isSafetyNet(ri.activityInfo.packageName, ri.activityInfo.name)) continue;
            if (ri.activityInfo.packageName.startsWith("com.nareshjagriya.tvtown")) continue;   // the other TV Town edition isn't the TV's own
            Intent i = new Intent(home).setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
            if (open(i, null)) return true;
        }
        return false;
    }

    /** A title's trailer in the YouTube app: the first one that still plays, else a YouTube search for it. */
    @Override
    public void onTrailer(Tmdb.Title t) {
        new Thread(() -> {
            Intent i = DeepLinks.trailer(this, t);
            handler.post(() -> open(i, null));
        }, "trailer").start();
    }

    /**
     * tvtown-merge Phase 1: Play — every Town surface funnels here (Home's hero, Surprise
     * Me's picks, Continue Watching) — resolves through Sreeb's IPTV library ONLY
     * (TownIptvBridge → the standing matcher → WatchPlay → Sreeb's player), per Haythem's
     * directive. The upstream body (the title's streaming service via DeepLinks/Wikidata,
     * with Stremio/Nuvio as the fallback) is gone: a title with no IPTV match says
     * "Not in your IPTV library" and offers no streaming app instead.
     */
    @Override
    public void onPlay(Tmdb.Title t) {
        Runnable noMatch = () ->
                Toast.makeText(this, L10n.t("Not in your IPTV library"), Toast.LENGTH_LONG).show();
        if (t.iptvId > 0) {   // the title IS a library item (Discover's IPTV rows): play it directly
            com.mizan.launcher.data.TownIptvBridge.playAsync(this, t.iptvKind, t.iptvId, noMatch);
        } else {
            com.mizan.launcher.data.TownIptvBridge.playByNameAsync(this, t.title, t.year, t.isSeries(), noMatch);
        }
    }

    @Override
    public void onWifi() {
        open(new Intent(Settings.ACTION_WIFI_SETTINGS), null);
    }

    @Override
    public void onSystemSettings() {
        open(new Intent(Settings.ACTION_SETTINGS), null);
    }

    /** A picture for a Random card, found off the main thread. */
    @Override
    public void onCardArt(int kind, Picks.Entry card, String language, java.util.function.Consumer<String> done) {
        artPool.execute(() -> {
            String url = CardArt.find(this, kind, card, language);
            handler.post(() -> done.accept(url));
        });
    }

    private final java.util.concurrent.ExecutorService artPool = Work.pool(3);

    // tvtown-merge: onSaveSearch / saveSearch (the YouTube save keyboard) went with YouTube downloads.

    @Override
    public void onSearchKeys() {
        TvKeyboard.page(this, null, wheel::requestFocus);
    }

    /** A one-line box with the TV's keyboard, and a QR code to type on a phone. */
    @Override
    public void onAskText(String title, String hint, java.util.function.Consumer<String> done) {
        TextBox.ask(this, title, hint, null, getString(R.string.add), done);
    }

    @Override
    public void onAskText(String title, String hint, String ok, java.util.function.Consumer<String> done) {
        TextBox.ask(this, title, hint, null, ok, done);
    }

    /**
     * Search: films and series (TMDB, else JustWatch) with the app each streams on, yours first, and their details;
     * then YouTube videos for the same words.
     */
    @Override
    public void onSearch(String query, java.util.function.Consumer<List<Object>> done) {
        new Thread(() -> {
            List<Object> result = new ArrayList<>();
            try { result.addAll(Catalog.search(this,query,1).titles); }
            catch (java.io.IOException ignored) {}
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) done.accept(result); });
        },"town-library-search").start();
    }

    /** My Mix, from a random song. */
    @Override
    public void onMyMix() {
        openYouTube(Picks.myMixUrl(random));
    }

    /** Random Music and Extras: about twelve songs, playlists or videos for a card, none shown before for it. */
    @Override
    public void onFindMusic(int kind, Picks.Entry card, List<String> ticked, List<String> shown, boolean playlists,
                            java.util.function.Consumer<List<Songs.Pick>> done) {
        new Thread(() -> {
            List<Songs.Pick> got = Songs.find(this, kind, card, ticked, shown, playlists, 12, random);
            for (int i = 0; i < Math.min(4, got.size()); i++) ImageCache.prefetch(got.get(i).thumb);
            handler.post(() -> done.accept(got));
        }, "random-music").start();
    }

    @Override
    public void onPlayMusic(Songs.Pick pick) {
        openYouTube(pick.url(random));
    }

    @Override
    public void onPeek(Songs.Pick pick, Runnable done) {
        new Thread(() -> {
            pick.includes = Songs.includes(pick.id);
            handler.post(done);
        }, "peek").start();
    }

    private void openYouTube(String url) {
        String yt = Services.YOUTUBE_PKG;
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(yt);
        if (i.resolveActivity(getPackageManager()) == null) i.setPackage(null);
        open(i, null);
    }

    /**
     * Tonight's three: random titles for a card of the picker from all your apps. Apps are weighted by how many
     * matching titles they have, pages are random across the whole list (up to 500 titles per app), and titles
     * already given for this exact choice, or hidden with Not for me, are skipped until the pool is used up. Titles
     * that open on their own page are preferred over ones that would only open the app.
     */
    @Override
    public void onPickTitles(int kind, Picks.Entry card, List<String> ticked, int count,
                             java.util.function.Consumer<List<Tmdb.Title>> done) {
        new Thread(() -> {
            String shelf = kind == Picks.MOVIE ? "recent-movies" : "recent-series";
            List<Tmdb.Title> titles = new ArrayList<>();
            String bag = Picks.bag(kind, card, ticked);
            List<com.mizan.launcher.data.TownIptvBridge.Row> candidates = new ArrayList<>();
            for (com.mizan.launcher.data.TownIptvBridge.Shelf group :
                    com.mizan.launcher.data.TownIptvBridge.genreShelvesBlocking(this, card.label, 40)) {
                for (com.mizan.launcher.data.TownIptvBridge.Row row : group.getRows()) {
                    if ((kind == Picks.MOVIE ? "vod" : "series").equals(row.getKind())) candidates.add(row);
                }
            }
            if (candidates.isEmpty()) candidates.addAll(com.mizan.launcher.data.TownIptvBridge.rowsBlocking(this,shelf,60));
            java.util.Collections.shuffle(candidates, random);
            java.util.Set<String> hidden = Picks.hidden(this);
            for (com.mizan.launcher.data.TownIptvBridge.Row row : candidates) {
                Tmdb.Title title = DiscoverActivity.toTitle(row);
                if (!hidden.contains(title.key())) titles.add(title);
                if (titles.size() >= count) break;
            }
            for (Tmdb.Title t : titles) Picks.markSeen(this,bag,t.key());
            runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) done.accept(titles); });
        }, "town-library-picks").start();
    }

    private boolean open(Intent i, Rect from) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (from != null) {
                View root = getWindow().getDecorView();
                startActivity(i, ActivityOptions.makeScaleUpAnimation(root, from.left, from.top,
                        from.width(), from.height()).toBundle());
            } else {
                startActivity(i);
            }
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            if (from == null) Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    /** The Wi-Fi symbol dims when the TV is offline. */
    private void updateWifi() {
        boolean online = false;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            online = cm != null && cm.getActiveNetwork() != null;
        } catch (Exception ignored) {
        }
        wheel.setOnline(online);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == Perms.ASK_TV_LISTINGS && wheel != null) wheel.findContinue();   // allowed: look again at once
    }
}
