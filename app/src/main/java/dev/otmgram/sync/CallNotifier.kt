package dev.otmgram.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.otmgram.CallActivity
import dev.otmgram.MainActivity
import dev.otmgram.R
import dev.otmgram.core.Strings
import dev.otmgram.core.log.AppLog
import dev.otmgram.core.td.TdException
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.di.ApplicationScope
import dev.otmgram.di.onMain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import javax.inject.Inject
import javax.inject.Singleton

/** Rings only for incoming calls admitted by the folder filter. */
@Singleton
class CallNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val strings: Strings,
    @ApplicationScope app: CoroutineScope,
) {
    private val scope = app.onMain()
    private var preparing: Job? = null
    private var ringtone: Ringtone? = null

    fun cancel(id: Int) {
        preparing?.cancel()
        preparing = null
        runCatching { ringtone?.stop() }
        ringtone = null
        NotificationManagerCompat.from(context).cancel(TAG, id)
    }

    /** The call screen is the only visible alert while the activity is on screen. */
    fun ring(call: CallUi, visible: Boolean) {
        cancel(call.id)
        createChannel()
        if (!visible) {
            show(call)
            return
        }
        // Keep the channel's sound, respecting silent mode, channel settings and Do Not Disturb.
        preparing = scope.launch {
            try {
                val sound = withContext(Dispatchers.IO) {
                    val manager = context.getSystemService(NotificationManager::class.java)
                    val channel = manager.getNotificationChannel(CHANNEL_ID) ?: return@withContext null
                    val uri = channel.sound ?: return@withContext null
                    if (!manager.areNotificationsEnabled() || channel.importance < NotificationManager.IMPORTANCE_DEFAULT ||
                        manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL ||
                        context.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL
                    ) return@withContext null
                    RingtoneManager.getRingtone(context, uri)?.apply {
                        channel.audioAttributes?.let { audioAttributes = it }
                        isLooping = true
                    }
                }
                ringtone = sound
                sound?.play()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                AppLog.w(TAG, "Incoming call sound unavailable")
            }
        }
    }

    private fun show(call: CallUi) {
        val open = openCall(context)
        val decline = PendingIntent.getBroadcast(
            context,
            call.id,
            Intent(context, Decline::class.java).putExtra(EXTRA_CALL, call.id).putExtra(EXTRA_VIDEO, call.video),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Android may show the full notification on a lock screen, even for VISIBILITY_PRIVATE.
        val title = strings.get(if (call.video) R.string.call_incoming_video else R.string.call_incoming)
        val text = strings.get(R.string.call_review)
        // The lock screen says a call is coming, not whose.
        val locked = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_message)
            .setContentTitle(strings.get(R.string.call_incoming))
            .build()
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_message)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(locked)
            .setOngoing(true)
            // Telegram gives up on an unanswered call after about a minute; this in case nothing says so.
            .setTimeoutAfter(RING_MAX_MS)
            .setContentIntent(open)
            // On a locked phone the call screen itself comes up, as for any phone call.
            .setFullScreenIntent(lockScreenCall(context), true)
            .addAction(0, strings.get(R.string.call_decline), decline)
        builder.addAction(0, strings.get(R.string.call_show), open)
        // Rings on, like a phone, until the call stops ringing.
        val notification = builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
        try {
            NotificationManagerCompat.from(context).notify(TAG, call.id, notification)
        } catch (e: SecurityException) {
            AppLog.w(TAG, "Can't ring: notifications aren't allowed", e)
        }
    }

    /** The in-app result isn't visible after the activity stops. Never include a peer or call ID. */
    fun failure(reason: Int) {
        try {
            val channel = "call_results"
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(channel, strings.get(R.string.call_results), NotificationManager.IMPORTANCE_LOW))
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_message)
                .setContentTitle(strings.get(reason))
                .setContentIntent(openCall(context))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify("CallResult", 0, notification)
        } catch (_: SecurityException) {
            AppLog.w(TAG, "Call result notification unavailable")
        }
    }

    private fun createChannel() {
        val system = context.getSystemService(NotificationManager::class.java)
        if (system.getNotificationChannel(CHANNEL_ID) != null) return
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, strings.get(R.string.calls_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 600, 800, 600)
            },
        )
    }

    /** Declines a call from its notification. */
    @AndroidEntryPoint
    class Decline : BroadcastReceiver() {

        @Inject lateinit var td: TelegramClient

        @Inject @ApplicationScope lateinit var scope: CoroutineScope

        override fun onReceive(context: Context, intent: Intent) {
            val callId = intent.getIntExtra(EXTRA_CALL, 0)
            NotificationManagerCompat.from(context).cancel(TAG, callId)
            val pending = goAsync()
            scope.launch {
                try {
                    td.whileConnected { td.send(TdApi.DiscardCall(callId, false, "", 0, intent.getBooleanExtra(EXTRA_VIDEO, false), 0)) }
                } catch (e: TdException) {
                    AppLog.w(TAG, "Declining a call failed", e)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private companion object {
        const val TAG = "CallNotifier"
        const val CHANNEL_ID = "calls"
        const val EXTRA_CALL = "dev.otmgram.extra.CALL"
        const val EXTRA_VIDEO = "dev.otmgram.extra.VIDEO"
        const val RING_MAX_MS = 90_000L
    }
}

internal fun lockScreenCall(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 1,
    Intent(context, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

internal fun openCall(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 0,
    Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_CALL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)
