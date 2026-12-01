package com.mizan.launcher

import android.app.Application
import com.mizan.launcher.data.DiagLog
import com.mizan.launcher.data.IptvClient
import com.mizan.launcher.data.StartupHealthStore

/**
 * Process entry (v2.5, spec §25). Runs before ANY activity,
 * service or receiver in the process:
 *
 *  - installs the self-diagnostics (data/DiagLog: crash handler,
 *    main-thread watchdog, breadcrumbs), so even a freeze during
 *    the first activity's onCreate leaves evidence;
 *  - kicks the v2.4 legacy-prefs purge onto its background
 *    thread (data/IptvClient.ensureStore). The purge thread is
 *    also the process's first SharedPreferences touch, so the
 *    (possibly giant) pre-v2.4 prefs file is parsed and shrunk
 *    OFF the main thread instead of inside whichever activity
 *    happens to read a setting first.
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        // v2.8: the cold-start clock starts HERE, before anything
        // else — every startup milestone (and the diagnostics'
        // `startup:` line) is a delta from this moment.
        DiagLog.markStartupStart()
        DiagLog.install(this)
        // v3.0: begin this process's startup for the startup-
        // health machine (core/StartupHealth): the persisted
        // uncleared counter increments NOW (commit(), before any
        // composition can die), and the safe-shell decision for
        // this launch is fixed here — MainActivity reads it via
        // StartupHealthStore.safeShellArmed. Runs AFTER the crash
        // handler installs so a failure inside beginLaunch itself
        // is still evidence, never a silent death.
        StartupHealthStore.beginLaunch(this)
        // v2.8: start the SharedPreferences file load NOW. The
        // framework loads the (large — it carries the tracker
        // snapshot documents) prefs file on a background thread
        // from the first getSharedPreferences call, and every
        // getter blocks until it lands; touching it here lets the
        // load overlap process startup instead of MainActivity's
        // first read. No value is read — the touch is the point.
        try {
            getSharedPreferences("mizan_launcher", MODE_PRIVATE)
        } catch (e: Exception) {
            // A prefs hiccup must never block process start.
        }
        IptvClient.ensureStore(this)
        // v3.19: re-arm the phone-remote listener when it was
        // left enabled (MainActivity does the same on home
        // start; start() is idempotent).
        try {
            if (com.mizan.launcher.data.Prefs(this).remoteEnabled) {
                com.mizan.launcher.data.RemoteServer.start(this)
            }
        } catch (e: Exception) {
            // A listener failure must never break process start.
        }
        // tvtown-merge Phase 1 (v3.23): TV Town's application
        // inits (Style/Lang/L10n/Frost/Lite/ServiceRepair) —
        // TvTownApp is not the registered Application class in
        // the merged app, so its onCreate never runs and Sreeb
        // runs the same sequence through TvTownApp.initTown.
        // Fail-open, twice over: initTown isolates each step,
        // and this outer catch means even a linkage failure in
        // the town package can never break Sreeb's startup —
        // the town screens simply open unstyled/untranslated
        // rather than the launcher dying. Deliberately LAST in
        // onCreate: every Sreeb warm above is already done.
        try {
            com.nareshjagriya.tvtown.TvTownApp.initTown(this)
        } catch (e: Throwable) {
            DiagLog.note("tvtown init failed: ${e.javaClass.simpleName}")
        }
    }

    /**
     * v3.5 (spec §35): the death evidence tap. Application
     * implements ComponentCallbacks2, so the system delivers
     * memory-pressure warnings here BEFORE it kills the process.
     * Every warning is committed to the tiny death prefs with the
     * last startup stage + whether the first frame drew — the
     * next launch's `last death:` line reads it. No warning
     * before a kill is itself evidence: the line then says
     * "unknown" instead of inventing a cause.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        try {
            val stage = com.mizan.launcher.data.DiagLog.lastStage() ?: "unknown stage"
            val afterFirst = com.mizan.launcher.data.DiagLog.firstFrameRecorded()
            com.mizan.launcher.data.DeathStore.record(this, level, stage, afterFirst)
            DiagLog.note("trim: level=$level stage=$stage afterFirst=$afterFirst")
        } catch (e: Exception) {
            // Evidence only; never break the trim callback.
        }
    }
}
