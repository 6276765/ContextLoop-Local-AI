package com.contextloop.core.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.contextloop.ContextLoopApp
import com.contextloop.MainActivity
import com.contextloop.R
import com.contextloop.core.model.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ContextLoopPlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var notificationManager: NotificationManager
    private var noisyReceiverRegistered = false

    private val playbackManager by lazy {
        (application as ContextLoopApp).container.playbackManager
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (playbackManager.state.value.isPlaying) {
                    playbackManager.togglePlayPause()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()

        mediaSession = MediaSessionCompat(this, "ContextLoopMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    if (!playbackManager.state.value.isPlaying) playbackManager.togglePlayPause()
                }

                override fun onPause() {
                    if (playbackManager.state.value.isPlaying) playbackManager.togglePlayPause()
                }

                override fun onSkipToNext() {
                    playbackManager.next()
                }

                override fun onSkipToPrevious() {
                    playbackManager.previous()
                }

                override fun onStop() {
                    playbackManager.stop()
                }
            })
            isActive = true
        }

        val notification = buildNotification(playbackManager.state.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        registerReceiver(
            becomingNoisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        )
        noisyReceiverRegistered = true

        scope.launch {
            playbackManager.state.collectLatest { state ->
                updateMediaSession(state)
                notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        when (intent?.action) {
            ACTION_TOGGLE -> playbackManager.togglePlayPause()
            ACTION_NEXT -> playbackManager.next()
            ACTION_PREV -> playbackManager.previous()
            ACTION_STOP -> {
                playbackManager.stop()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        mediaSession.isActive = false
        mediaSession.release()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateMediaSession(state: PlaybackState) {
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_STOP

        val pbState = if (state.isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(pbState, 0L, 1.0f)
                .build()
        )
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, state.currentSentence?.targetTerm ?: "ContextLoop")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, state.activeLessonName.ifBlank { "Listening" })
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, state.currentSentence?.englishText.orEmpty())
                .build()
        )
    }

    private fun buildNotification(state: PlaybackState): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val prevIntent = serviceIntent(ACTION_PREV, 1)
        val toggleIntent = serviceIntent(ACTION_TOGGLE, 2)
        val nextIntent = serviceIntent(ACTION_NEXT, 3)
        val stopIntent = serviceIntent(ACTION_STOP, 4)

        val playPauseIcon = if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playPauseLabel = if (state.isPlaying) "Pause" else "Play"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state.activeLessonName.ifBlank { "ContextLoop" })
            .setContentText(state.currentSentence?.englishText ?: "Ready to listen")
            .setSubText(state.currentSentence?.targetTerm)
            .setContentIntent(openIntent)
            .setOngoing(state.isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", prevIntent)
            .addAction(playPauseIcon, playPauseLabel, toggleIntent)
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun serviceIntent(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this,
            code,
            Intent(this, ContextLoopPlaybackService::class.java).apply { this.action = action },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "ContextLoop Playback",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Controls for continuous English listening playback"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "contextloop_playback_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_TOGGLE = "com.contextloop.action.TOGGLE"
        private const val ACTION_NEXT = "com.contextloop.action.NEXT"
        private const val ACTION_PREV = "com.contextloop.action.PREV"
        private const val ACTION_STOP = "com.contextloop.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, ContextLoopPlaybackService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ContextLoopPlaybackService::class.java))
        }
    }
}
