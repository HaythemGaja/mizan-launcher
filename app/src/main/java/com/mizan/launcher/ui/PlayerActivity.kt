package com.mizan.launcher.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.mizan.launcher.core.IptvEpg
import com.mizan.launcher.core.IptvLogic
import com.mizan.launcher.core.PlayerLogic
import com.mizan.launcher.data.IptvClient
import com.mizan.launcher.data.PlayItem
import com.mizan.launcher.data.PlayQueue
import com.mizan.launcher.data.Prefs

@android.annotation.SuppressLint("UnsafeOptInUsageError")
class PlayerActivity : Activity() {
    companion object {
        private const val X_KIND = "kind"
        private const val X_SOURCE = "source"
        private const val X_ID = "id"
        private const val X_TITLE = "title"
        private const val X_ICON = "icon"
        private const val X_META = "meta"
        private const val X_EXT = "ext"
        private const val X_CATKEY = "catkey"
        private const val X_DIRECT = "direct"
        private const val X_SERIES = "series_id"
        private const val X_SHIFT_START = "shift_start"
        private const val X_SHIFT_DUR = "shift_dur"
        private const val X_ARCHIVE = "tv_archive"
        private const val X_EPGID = "epg_id"
        /** Launch intent for one item; the zap queue is set separately via PlayQueue. */
        fun intent(ctx: Context, item: PlayItem): Intent {
            val i = Intent(ctx, PlayerActivity::class.java)
            i.putExtra(X_KIND, item.kind)
            i.putExtra(X_SOURCE, item.source)
            i.putExtra(X_ID, item.id)
            i.putExtra(X_TITLE, item.title)
            i.putExtra(X_ICON, item.icon)
            i.putExtra(X_META, item.meta)
            i.putExtra(X_EXT, item.ext)
            i.putExtra(X_CATKEY, item.catKey)
            i.putExtra(X_DIRECT, item.directUrl)
            i.putExtra(X_SERIES, item.seriesId)
            i.putExtra(X_SHIFT_START, item.shiftStartMs)
            i.putExtra(X_SHIFT_DUR, item.shiftDurationMin)
            i.putExtra(X_ARCHIVE, item.tvArchive)
            i.putExtra(X_EPGID, item.epgId)
            return i
        }

        fun itemFrom(intent: Intent): PlayItem = PlayItem(
            kind = intent.getStringExtra(X_KIND) ?: IptvLogic.KIND_LIVE,
            source = intent.getStringExtra(X_SOURCE) ?: IptvLogic.SRC_XTREAM,
            id = intent.getStringExtra(X_ID) ?: "",
            title = intent.getStringExtra(X_TITLE) ?: "",
            icon = intent.getStringExtra(X_ICON) ?: "",
            meta = intent.getStringExtra(X_META) ?: "",
            ext = intent.getStringExtra(X_EXT) ?: "",
            catKey = intent.getStringExtra(X_CATKEY) ?: "",
            directUrl = intent.getStringExtra(X_DIRECT) ?: "",
            seriesId = intent.getLongExtra(X_SERIES, 0L),
            shiftStartMs = intent.getLongExtra(X_SHIFT_START, 0L),
            shiftDurationMin = intent.getIntExtra(X_SHIFT_DUR, 0),
            tvArchive = intent.getIntExtra(X_ARCHIVE, 0),
            epgId = intent.getStringExtra(X_EPGID) ?: "",
        )
    }

    private lateinit var prefs: Prefs
    private lateinit var video: PlayerView
    private lateinit var more: TextView
    private lateinit var item: PlayItem
    private var engine: ExoPlayer? = null
    private var position = 0L
    private var shouldPlay = true
    private var streamType: String? = null
    private var speed = 1f
    private var session = java.util.UUID.randomUUID().toString()
    private var sessionRecorded = false
    private var nextRecorded = false
    private var feed = ""
    private var completed = false
    private var profile = 1
    private var dialog: AlertDialog? = null
    private var buttonDown = false
    private var longPress = false
    private val handler = Handler(Looper.getMainLooper())
    private val checkpoint = object : Runnable {
        override fun run() {
            remember()
            handler.postDelayed(this, 5000)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = Prefs(this)
        profile = state?.getInt("profile") ?: prefs.currentProfile
        item = itemFrom(state?.getParcelable<Intent>("item") ?: intent)
        feed = state?.getString("source") ?: prefs.mediaFeed()
        session = state?.getString("session") ?: session
        sessionRecorded = state?.getBoolean("started") == true
        nextRecorded = state?.getBoolean("advanced") == true
        position = state?.getLong("position") ?: resumePosition()
        streamType = state?.getString("streamType")
        speed = state?.getFloat("speed") ?: 1f
        shouldPlay = state?.getBoolean("play") ?: true
        val root = FrameLayout(this)
        root.setBackgroundColor(android.graphics.Color.BLACK)
        video = PlayerView(this).apply {
            controllerShowTimeoutMs = 5000
            setShowSubtitleButton(true)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setShowNextButton(false)
            setShowPreviousButton(false)
        }
        root.addView(video, FrameLayout.LayoutParams(-1, -1))
        more = TextView(this).apply {
            text = "Playback options"
            setTextColor(-1)
            setPadding(dp(16), dp(9), dp(16), dp(9))
            textSize = 16f
            isFocusable = true
            isClickable = true
            background = Ui.tileBackground(0xff74dfdc.toInt(), false, 12, context)
            Ui.focusLift(this, 0xff74dfdc.toInt(), 12)
            setOnClickListener { options() }
        }
        root.addView(more, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(18)
            rightMargin = dp(24)
        })
        video.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
            more.visibility = if (isInPictureInPictureMode) View.GONE else it
        })
        setContentView(root)
        video.requestFocus()
        aspect()
    }

    private fun dp(value: Int) = Ui.dp(this, value)
    private fun resumePosition() = if (item.seekable)
        IptvLogic.resumeFor(prefs.iptvResumeList(), item.resumeKey)?.posMs ?: 0L else 0L

    override fun onStart() {
        super.onStart()
        if (profile != prefs.currentProfile || feed != prefs.mediaFeed()) { finish(); return }
        val player = ExoPlayer.Builder(this).setSeekBackIncrementMs(10000)
            .setSeekForwardIncrementMs(30000).build()
        engine = player
        video.player = player
        player.setAudioAttributes(AudioAttributes.DEFAULT, true)
        player.setHandleAudioBecomingNoisy(true)
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (player !== engine || player.currentMediaItem?.mediaId != item.resumeKey) return
                if (state == Player.STATE_ENDED && profile == prefs.currentProfile && feed == prefs.mediaFeed()) {
                    recordNext()
                    completed = true
                    position = 0
                    prefs.setIptvResumeList(prefs.iptvResumeList().filterNot { it.key == item.resumeKey })
                    video.showController()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                video.keepScreenOn = isPlaying
                if (isPlaying && !sessionRecorded && profile == prefs.currentProfile && feed == prefs.mediaFeed()) {
                    com.mizan.launcher.data.ProfileMediaStore.get(this@PlayerActivity).played(profile,feed,session,item,System.currentTimeMillis())
                    sessionRecorded = true
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (player === engine) playbackError()
            }
        })
        load()
        handler.postDelayed(checkpoint, 5000)
    }

    private fun load() {
        val player = engine ?: return
        if (item.catKey in IptvClient.hiddenCategories(this)) {
            engine?.stop()
            Toast.makeText(this, "Unlock this category in the IPTV library", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val url = IptvClient.playUrl(this, item)
        if (url.isNullOrBlank()) { playbackError(); return }
        title = item.title
        completed = false
        val media = MediaItem.Builder().setMediaId(item.resumeKey).setUri(url).setMimeType(streamType)
            .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(item.title).build()).build()
        player.setMediaItem(media, if (item.seekable && position > 0) position else C.TIME_UNSET)
        player.setPlaybackSpeed(speed)
        player.playWhenReady = shouldPlay
        player.prepare()
    }

    private fun recordNext() {
        if (nextRecorded || item.kind != "episode" || item.seriesId <= 0 || profile != prefs.currentProfile) return
        if (feed != prefs.mediaFeed()) return
        val queue = PlayQueue.items
        val at = queue.indexOfFirst { it.resumeKey == item.resumeKey && it.seriesId == item.seriesId }
        val next = queue.getOrNull(at+1)?.takeIf { at>=0 && it.seriesId==item.seriesId }?.id
        if (at >= 0) {
            com.mizan.launcher.data.ProfileMediaStore.get(this).next(profile,feed,item.seriesId,item.catKey,next,System.currentTimeMillis())
            nextRecorded = true
        }
    }

    private fun remember() {
        val player = engine ?: return
        if (profile != prefs.currentProfile || feed != prefs.mediaFeed() || !item.seekable || item.kind == IptvClient.KIND_SHIFT ||
            player.currentMediaItem?.mediaId != item.resumeKey || player.playbackState != Player.STATE_READY) return
        val pos = player.currentPosition
        if (pos <= 0) return
        position = pos
        completed = false
        if (player.duration <= 0) return
        if (pos >= player.duration * 0.95) recordNext()
        val entry = IptvLogic.ResumeEntry(item.resumeKey, item.kind, item.id, item.title, item.icon,
            item.meta, pos, player.duration, System.currentTimeMillis(), item.catKey, item.ext, item.directUrl,item.seriesId)
        prefs.setIptvResumeList(IptvLogic.withResume(prefs.iptvResumeList(), entry))
    }

    private fun step(delta: Int) {
        if (PlayQueue.current()?.resumeKey != item.resumeKey || PlayQueue.items.size < 2) return
        remember()
        val next = PlayQueue.move(delta) ?: return
        item = next
        session = java.util.UUID.randomUUID().toString(); sessionRecorded = false; nextRecorded = false
        position = resumePosition()
        shouldPlay = true
        load()
    }

    private fun aspect() {
        video.resizeMode = when (prefs.playerAspect) {
            PlayerLogic.ASPECT_STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            PlayerLogic.ASPECT_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }

    private fun options() {
        val player = engine ?: return
        val choices = linkedMapOf<String, () -> Unit>()
        choices[if (player.playWhenReady) "Pause" else "Play"] = { if (player.playWhenReady) player.pause() else player.play() }
        if (item.seekable) {
            choices["Back 10 seconds"] = { player.seekBack() }
            choices["Forward 30 seconds"] = { player.seekForward() }
        }
        if (PlayQueue.items.size > 1 && PlayQueue.current()?.resumeKey == item.resumeKey) {
            val unit = if (item.kind == IptvLogic.KIND_LIVE) "channel" else "episode"
            choices["Previous " + unit] = { step(-1) }
            choices["Next " + unit] = { step(1) }
        }
        catchUp()?.let { shift ->
            choices["Watch from start"] = {
                remember()
                item = shift
                position = 0
                shouldPlay = true
                load()
            }
        }
        choices["Aspect · " + PlayerLogic.aspectLabel(prefs.playerAspect)] = {
            prefs.playerAspect = PlayerLogic.nextAspect(prefs.playerAspect)
            aspect()
        }
        choices["Speed · " + PlayerLogic.speedLabel(speed)] = {
            choose("Playback speed", PlayerLogic.SPEEDS.map { PlayerLogic.speedLabel(it) }) { i ->
                speed = PlayerLogic.SPEEDS[i]
                player.setPlaybackSpeed(speed)
            }
        }
        choices["Stream format"] = { formatMenu() }
        choices["Audio"] = { tracks(C.TRACK_TYPE_AUDIO) }
        choices["Subtitles"] = { tracks(C.TRACK_TYPE_TEXT) }
        choices["Picture-in-picture"] = { enterPip() }
        choices["Open in another player"] = { external() }
        choose(item.title, choices.keys.toList()) { choices.values.elementAt(it).invoke() }
    }

    private fun catchUp(): PlayItem? {
        if (item.kind != IptvLogic.KIND_LIVE || item.tvArchive <= 0 || item.source != IptvLogic.SRC_XTREAM) return null
        val programmes = IptvClient.epgIndex(this)[item.epgId.ifEmpty { item.id }] ?: return null
        val now = IptvEpg.nowNext(programmes, System.currentTimeMillis()).first ?: return null
        return item.copy(kind = IptvClient.KIND_SHIFT, meta = now.title, shiftStartMs = now.startMs,
            shiftDurationMin = ((now.stopMs - now.startMs + 59999) / 60000).toInt().coerceAtLeast(1))
    }

    private fun tracks(type: Int) {
        val player = engine ?: return
        val available = player.currentTracks.groups.filter { it.type == type }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it }
        }
        val choices = mutableListOf(if (type == C.TRACK_TYPE_TEXT) "Off" else "Automatic")
        available.forEachIndexed { i, (group, index) ->
            val f = group.getTrackFormat(index)
            choices += (f.label ?: f.language ?: "Track " + (i + 1)) + if (group.isTrackSelected(index)) " ✓" else ""
        }
        choose(if (type == C.TRACK_TYPE_TEXT) "Subtitles" else "Audio", choices) { i ->
            val p = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
                .setTrackTypeDisabled(type, i == 0 && type == C.TRACK_TYPE_TEXT)
            if (i > 0) {
                val (g, track) = available[i - 1]
                p.setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, track))
            }
            player.trackSelectionParameters = p.build()
        }
    }

    private fun choose(label: String, choices: List<String>, select: (Int) -> Unit) {
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this).setTitle(label)
            .setItems(choices.toTypedArray()) { _, i -> select(i) }
            .setNegativeButton("Back", null).show()
    }

    private fun formatMenu() {
        val types=listOf(null, androidx.media3.common.MimeTypes.APPLICATION_M3U8, androidx.media3.common.MimeTypes.APPLICATION_MPD,
            androidx.media3.common.MimeTypes.VIDEO_MP2T, androidx.media3.common.MimeTypes.VIDEO_MP4)
        choose("Stream format",listOf("Automatic","HLS","DASH","MPEG transport stream","MP4")) { choice ->
            remember()
            streamType=types[choice]
            load()
        }
    }

    private fun playbackError() {
        if (isFinishing || isDestroyed) return
        choose("Couldn’t play " + item.title, listOf("Retry", "Stream format", "Open in another player", "Back to library")) {
            when (it) { 0 -> load(); 1 -> formatMenu(); 2 -> external(); else -> finish() }
        }
    }

    private fun external() {
        val url = IptvClient.playUrl(this, item) ?: return
        PlayIn.show(this, item.title, url)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key == KeyEvent.KEYCODE_MENU) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) options()
            return true
        }
        val select = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
        if (select && (buttonDown || !video.isControllerFullyVisible)) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                buttonDown = true
                if (event.repeatCount == 0) longPress = false
                if (event.isLongPress && !longPress) { longPress = true; options(); buttonDown = false }
            } else if (event.action == KeyEvent.ACTION_UP && buttonDown) {
                buttonDown = false
                if (!event.isCanceled && !longPress) {
                    engine?.let { if (it.isPlaying) it.pause() else it.play() }
                    video.showController()
                }
            }
            return true
        }
        if (!video.isControllerFullyVisible && event.action == KeyEvent.ACTION_DOWN) {
            when (key) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (item.kind == IptvLogic.KIND_LIVE) {
                    step(if (key == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (item.seekable) {
                    if (key == KeyEvent.KEYCODE_DPAD_LEFT) engine?.seekBack() else engine?.seekForward()
                    video.showController()
                    return true
                }
            }
        }
        if (key == KeyEvent.KEYCODE_BACK && video.isControllerFullyVisible) {
            if (event.action == KeyEvent.ACTION_UP) video.hideController()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun enterPip() {
        if (engine?.isPlaying != true) return
        try { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        catch (e: RuntimeException) { Toast.makeText(this, "Picture-in-picture unavailable", Toast.LENGTH_SHORT).show() }
    }

    override fun onUserLeaveHint() { super.onUserLeaveHint(); enterPip() }
    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        video.useController = !inPip
        if (inPip) { video.hideController(); more.visibility = View.GONE }
        else video.showController()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        remember()
        state.putParcelable("item", intent(this, item))
        state.putLong("position", position)
        state.putBoolean("play", engine?.playWhenReady ?: shouldPlay)
        state.putFloat("speed", speed)
        state.putInt("profile", profile)
        state.putString("streamType",streamType)
        state.putString("source",feed); state.putString("session",session); state.putBoolean("started",sessionRecorded); state.putBoolean("advanced",nextRecorded)
    }

    override fun onStop() {
        handler.removeCallbacks(checkpoint)
        remember()
        shouldPlay = engine?.playWhenReady == true && !completed
        val old = engine
        engine = null
        video.player = null
        old?.release()
        super.onStop()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }
}
