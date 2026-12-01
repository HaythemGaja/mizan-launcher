package com.nareshjagriya.tvtown;

import android.app.Application;
import android.content.Context;

/** Reads the content style and streaming country before any screen or service starts. */
public class TvTownApp extends Application {

    private static Context app;

    /** The app's context, for things that live outside any screen (Keys). */
    static Context context() {
        return app;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        app = this;
        Style.init(this);
        Lang.init(this);
        L10n.init(this);   // the chosen language's words (nothing to load for English)
        Frost.init(this);
        Lite.init(this);
        ServiceRepair.restore(this);   // the home helper, if a force stop switched it off
        freeOldLookups();
    }

    /**
     * tvtown-merge Phase 1: in the merged app Sreeb's .App is the Application class, so this
     * onCreate never runs. Sreeb's App.onCreate calls this instead, with its own application
     * context. It runs exactly the sequence above, but every step is isolated: a town init
     * failure is logged and the remaining steps still run, and the caller wraps the whole
     * call too — town state must never be able to break Sreeb's startup. ServiceRepair.restore
     * is a no-op unless the home helper was deliberately enabled before (its "wanted" memory
     * is only written by HomeKeyService itself), so wiring it does NOT enable HomeKeyService.
     */
    public static void initTown(Context ctx) {
        app = ctx;
        try { Style.init(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "Style.init: " + e); }
        try { Lang.init(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "Lang.init: " + e); }
        try { L10n.init(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "L10n.init: " + e); }
        try { Frost.init(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "Frost.init: " + e); }
        try { Lite.init(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "Lite.init: " + e); }
        try { ServiceRepair.restore(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "ServiceRepair.restore: " + e); }
        try { freeOldLookups(ctx); } catch (Throwable e) { android.util.Log.w("TVTown", "freeOldLookups: " + e); }
    }

    /** [freeOldLookups] against an arbitrary context (the merged app's), for initTown. */
    private static void freeOldLookups(Context ctx) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("home", Context.MODE_PRIVATE);
        if (p.getBoolean("lookups_on_drive", false)) return;
        p.edit().putBoolean("lookups_on_drive", true).apply();
        new Thread(() -> {
            java.io.File[] old = new java.io.File(ctx.getCacheDir(), "http").listFiles();
            if (old != null) for (java.io.File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }, "free").start();
    }

    /**
     * Once: song details, lyrics and singers' lookups are kept on the drive now, so the answers an earlier version
     * kept in the TV's memory go (anything else there, like TMDB answers, simply loads again).
     */
    private void freeOldLookups() {
        android.content.SharedPreferences p = getSharedPreferences("home", MODE_PRIVATE);
        if (p.getBoolean("lookups_on_drive", false)) return;
        p.edit().putBoolean("lookups_on_drive", true).apply();
        new Thread(() -> {
            java.io.File[] old = new java.io.File(getCacheDir(), "http").listFiles();
            if (old != null) for (java.io.File f : old) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }, "free").start();
    }
}
