package com.leafvibe.leafpodcast

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder

/** Lecteur unique partagé entre l'écran et le service d'arrière-plan. */
object PodcastPlayer {
    var player: MediaPlayer? = null
    var currentUri: String? = null
    var currentTitle: String = ""
    var speed: Float = 1f
    var onCompleted: (() -> Unit)? = null

    fun play(context: Context, uri: String, title: String, startMs: Long = 0L) {
        stop()
        val mp = MediaPlayer()
        player = mp; currentUri = uri; currentTitle = title
        mp.setOnPreparedListener {
            try {
                if (startMs > 0) it.seekTo(startMs.toInt())
                if (Build.VERSION.SDK_INT >= 23) it.playbackParams = it.playbackParams.setSpeed(speed)
                it.start()
            } catch (_: Exception) { }
        }
        mp.setOnCompletionListener { onCompleted?.invoke() }
        try {
            mp.setDataSource(context, Uri.parse(uri)); mp.prepareAsync()
        } catch (_: Exception) {
            try { mp.setDataSource(uri); mp.prepareAsync() } catch (_: Exception) { }
        }
        PodcastPlaybackService.start(context, title)
    }

    fun toggle(): Boolean {
        val mp = player ?: return false
        return try {
            if (mp.isPlaying) mp.pause() else mp.start(); mp.isPlaying
        } catch (_: Exception) { false }
    }
    val isPlaying: Boolean get() = try { player?.isPlaying == true } catch (_: Exception) { false }
    val positionMs: Long get() = try { (player?.currentPosition ?: 0).toLong() } catch (_: Exception) { 0L }
    val durationMs: Long get() = try { (player?.duration ?: 0).toLong() } catch (_: Exception) { 0L }

    fun seekTo(ms: Long) { try { player?.seekTo(ms.coerceAtLeast(0).toInt()) } catch (_: Exception) { } }
    fun seekBy(deltaMs: Long) = seekTo(positionMs + deltaMs)
    fun applySpeed(value: Float) {
        speed = value
        try {
            val mp = player
            if (mp != null && Build.VERSION.SDK_INT >= 23 && mp.isPlaying)
                mp.playbackParams = mp.playbackParams.setSpeed(value)
        } catch (_: Exception) { }
    }
    fun stop() {
        try { player?.stop() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
        player = null; currentUri = null
    }
}

/** Service d'écoute en arrière-plan avec notification (lecture / pause / arrêter). */
class PodcastPlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PodcastPlayer.toggle()
            ACTION_STOP -> { PodcastPlayer.stop(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        }
        val title = intent?.getStringExtra("title") ?: PodcastPlayer.currentTitle.ifBlank { "LeafPodcast" }
        try { startForeground(42, buildNotification(title)) } catch (_: Exception) { }
        return START_STICKY
    }

    private fun buildNotification(title: String): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager?.createNotificationChannel(
                NotificationChannel("lecture", "Lecture podcast", NotificationManager.IMPORTANCE_LOW))
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun actionIntent(action: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, PodcastPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26)
            Notification.Builder(this, "lecture") else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setContentTitle(title).setContentText("LeafPodcast — écoute en arrière-plan")
            .setSmallIcon(android.R.drawable.ic_media_play).setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Lecture / Pause", actionIntent(ACTION_TOGGLE, 1))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Arrêter", actionIntent(ACTION_STOP, 2))
            .setOngoing(true).build()
    }

    companion object {
        const val ACTION_TOGGLE = "com.leafvibe.leafpodcast.TOGGLE"
        const val ACTION_STOP = "com.leafvibe.leafpodcast.STOP"
        fun start(context: Context, title: String) {
            try {
                val intent = Intent(context, PodcastPlaybackService::class.java).putExtra("title", title)
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
                else context.startService(intent)
            } catch (_: Exception) { }
        }
    }
}
