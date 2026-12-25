package dev.otmgram.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.R
import dev.otmgram.core.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Started from a visible, user-confirmed call only, after runtime permissions. */
@AndroidEntryPoint
class CallService : Service() {
    @Inject lateinit var calls: Calls
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private val focus by lazy { callAudioFocus() }
    private var token = -1
    private var previousMode = AudioManager.MODE_NORMAL
    private var hasFocus = false
    private var route: CallAudioRoute? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = intent?.getIntExtra("token", -1) ?: -1
        if (intent?.action == "end") {
            if (token == requested) calls.end()
            if (token < 0) stopSelf()
            return START_NOT_STICKY
        }
        if (token >= 0 && calls.activeToken(token)) return START_NOT_STICKY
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
                AppLog.w("Calls", "Audio focus denied at startup")
                calls.serviceStopped(token)
                stopSelf()
                return START_NOT_STICKY
            }
            audio.mode = AudioManager.MODE_IN_COMMUNICATION
            val devices = CallAudioRoute(audio, getSystemService(PowerManager::class.java)) { calls.headsetChanged(requested, it) }
            route = devices
            devices.start()
            scope.launch { devices.monitorProximity() }
            scope.launch {
                calls.state.collect { devices.update(it.takeIf { calls.activeToken(requested) }) }
            }
            scope.launch {
                // A call on the mobile network takes the phone's audio without asking. Hold this one
                // rather than end it or carry on sending into silence, and take the audio back after.
                var held = false
                while (isActive) {
                    val phone = audio.mode == AudioManager.MODE_IN_CALL
                    if (phone != held) {
                        held = phone
                        if (!phone) {
                            runCatching { audio.mode = AudioManager.MODE_IN_COMMUNICATION }
                            devices.reapply()
                        }
                        calls.held(requested, phone)
                    }
                    delay(HOLD_CHECK_MS)
                }
            }
            calls.serviceStarted(token)
        } catch (e: RuntimeException) {
            AppLog.w("Calls", "Foreground call setup failed: " + e.javaClass.simpleName)
            calls.serviceStopped(token)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (hasFocus) {
            runCatching { route?.close() }.onFailure { AppLog.w("Calls", "Audio route cleanup failed") }
            runCatching { audio.mode = previousMode }.onFailure { AppLog.w("Calls", "Audio mode cleanup failed") }
            audio.abandonAudioFocusRequest(focus)
        }
        calls.serviceStopped(token)
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "active_call"
        const val HOLD_CHECK_MS = 1_000L
    }
}

/**
 * Playing media can take focus, including a voice message in this app. It must not hang up.
 * A phone call on the mobile network is told apart by the audio mode instead, see [CallService].
 */
internal fun callAudioFocus(): AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
    .setOnAudioFocusChangeListener { }.build()
