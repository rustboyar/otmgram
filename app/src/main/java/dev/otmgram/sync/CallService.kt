package dev.otmgram.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Started from a visible, user-confirmed call only, after runtime permissions. */
@AndroidEntryPoint
class CallService : Service() {
    @Inject lateinit var calls: Calls
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            // Losing focus doesn't hang up: a voice message played here or another app's sound
            // takes it too. Only the people on the call end it.
            .setOnAudioFocusChangeListener { }.build()
    }
    private var token = -1
    private var previousMode = AudioManager.MODE_NORMAL
    private var hasFocus = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = intent?.getIntExtra("token", -1) ?: -1
        if (intent?.action == "end") {
            if (token == requested) calls.end()
            if (token < 0) stopSelf()
            return START_NOT_STICKY
        }
        token = requested
        val title = getString(R.string.call_ongoing)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, token, Intent(this, CallService::class.java).setAction("end").putExtra("token", token), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_message)
            .setContentTitle(title).setOngoing(true).setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(openCall(this)).addAction(0, getString(R.string.call_end), stop).build()
        try {
            val types = if (Build.VERSION.SDK_INT < 30) 0 else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                (if (intent?.getBooleanExtra("video", false) == true) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0)
            ServiceCompat.startForeground(this, 4713, notification, types)
            if (!calls.activeToken(token)) {
                stopSelf()
                return START_NOT_STICKY
            }
            previousMode = audio.mode
            hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!hasFocus) {
                calls.serviceStopped(token)
                stopSelf()
                return START_NOT_STICKY
            }
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            scope.launch {
                calls.state.map { it?.speaker }.distinctUntilChanged().collect { enabled ->
                    if (enabled != null) route(enabled)
                }
            }
            calls.serviceStarted(token)
        } catch (_: RuntimeException) {
            calls.serviceStopped(token)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun route(speaker: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            if (speaker) {
                val device = audio.availableCommunicationDevices.find { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (device != null) audio.setCommunicationDevice(device)
            } else audio.clearCommunicationDevice()
        } else audio.isSpeakerphoneOn = speaker
    }

    override fun onDestroy() {
        scope.cancel()
        if (hasFocus) {
            route(false)
            audio.mode = previousMode
            audio.abandonAudioFocusRequest(focus)
        }
        calls.serviceStopped(token)
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "active_call"
    }
}
