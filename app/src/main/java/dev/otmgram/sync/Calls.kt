package dev.otmgram.sync

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.otmgram.R
import dev.otmgram.core.call.CallEngine
import dev.otmgram.core.td.TdException
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.core.td.updates
import dev.otmgram.data.AppSettings
import dev.otmgram.data.FolderRepository
import dev.otmgram.data.NotificationMode
import dev.otmgram.data.fullName
import dev.otmgram.di.ApplicationScope
import dev.otmgram.di.onMain
import io.github.pytgcalls.ConnectionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import org.webrtc.VideoSink
import javax.inject.Inject
import javax.inject.Singleton

enum class CallPhase { Confirm, Incoming, Dialing, Ringing, Connecting, Connected, Ended }

data class CallUi(
    val userId: Long,
    val name: String,
    val video: Boolean,
    val phase: CallPhase,
    val id: Int = 0,
    val camera: Boolean = video,
    val speaker: Boolean = video,
    val front: Boolean = true,
    val muted: Boolean = false,
    val since: Long = 0,
    val minimized: Boolean = false,
    val emojis: String = "",
    val reason: Int = R.string.call_canceled,
)

/** TDLib owns signaling and the session key. Only an explicit start or answer enables media. */
@Singleton
class Calls @Inject constructor(
    @ApplicationContext private val context: Context,
    private val td: TelegramClient,
    private val folders: FolderRepository,
    private val settings: AppSettings,
    private val notifier: CallNotifier,
    @ApplicationScope app: CoroutineScope,
) {
    private val scope = app.onMain()
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val current = MutableStateFlow<CallUi?>(null)
    val state = current.asStateFlow()
    private var generation = 0
    private var connected = CompletableDeferred<Unit>()
    private var ready = false
    private var starting = false
    private val early = ArrayDeque<ByteArray>()
    private var awaiting = 0

    @Volatile private var engine: CallEngine? = null

    fun start() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            td.updates { it is TdApi.UpdateCall || it is TdApi.UpdateNewCallSignalingData || it is TdApi.UpdateAuthorizationState }.collect { event ->
                when (event) {
                    is TdApi.UpdateCall -> update(event.call)
                    is TdApi.UpdateNewCallSignalingData -> receive(event.callId, event.data)
                    is TdApi.UpdateAuthorizationState -> if (event.authorizationState is TdApi.AuthorizationStateClosed) {
                        awaiting = 0
                        end(discard = false, dismiss = true)
                    }
                }
            }
        }
    }

    fun offer(user: Long, name: String, video: Boolean) {
        if (current.value != null) return
        current.value = CallUi(user, name, video, CallPhase.Confirm)
    }

    fun begin(expected: CallUi) {
        if (current.value !== expected || expected.phase !in listOf(CallPhase.Incoming, CallPhase.Confirm)) return
        val token = ++generation
        connected = CompletableDeferred()
        starting = false
        notifier.cancel(expected.id)
        current.value = expected.copy(phase = if (expected.id == 0) CallPhase.Dialing else CallPhase.Connecting)
        try {
            ContextCompat.startForegroundService(context, Intent(context, CallService::class.java).putExtra("token", token).putExtra("video", expected.video))
        } catch (_: RuntimeException) {
            end(R.string.call_failed)
        }
    }

    fun activeToken(token: Int) = token == generation && current.value != null

    fun serviceStarted(token: Int) {
        val ui = current.value ?: return
        if (token != generation || starting || ui.phase == CallPhase.Ended) return
        starting = true
        val lifetime = connected
        guarded(token) {
            td.whileConnected {
                if (!folders.isInFolder(ui.userId)) {
                    if (token == generation) end(R.string.call_unavailable)
                    return@whileConnected
                }
                if (ui.id == 0) {
                    val peer = td.send(TdApi.GetUserFullInfo(ui.userId))
                    if (!peer.canBeCalled || peer.hasPrivateCalls || (ui.video && !peer.supportsVideoCalls)) {
                        if (token == generation) end(R.string.call_unavailable)
                        return@whileConnected
                    }
                }
                if (token != generation) return@whileConnected
                val protocol = withContext(worker) {
                    val media = engine ?: CallEngine(context, ::signal, ::connection).also { engine = it }
                    media.protocol()
                }
                if (token != generation) return@whileConnected
                if (ui.id == 0) {
                    val call = td.send(TdApi.CreateCall(ui.userId, protocol, ui.video))
                    if (token != generation) {
                        td.sendIgnoringResult(TdApi.DiscardCall(call.id, false, "", 0, ui.video, 0))
                        return@whileConnected
                    }
                    if (current.value?.id == 0) current.value = current.value?.copy(id = call.id)
                } else {
                    td.send(TdApi.AcceptCall(ui.id, protocol))
                }
                lifetime.await()
            }
        }
        scope.launch {
            delay(75_000)
            if (generation == token && current.value?.since == 0L) end(R.string.call_missed)
        }
    }

    fun serviceStopped(token: Int) {
        if (token == generation) end(R.string.call_failed)
    }

    private fun update(call: TdApi.Call) {
        val status = call.state
        if (call.id == awaiting && status !is TdApi.CallStatePending) awaiting = 0
        var ui = current.value
        if (ui == null && !call.isOutgoing && status is TdApi.CallStatePending && awaiting != call.id) {
            awaiting = call.id
            scope.launch {
                try {
                    if (!folders.isInFolder(call.userId)) return@launch
                    val ring = settings.notificationMode.first() != NotificationMode.Off
                    val name = try {
                        td.send(TdApi.GetUser(call.userId)).fullName()
                    } catch (_: TdException) {
                        ""
                    }.ifBlank { context.getString(R.string.call_someone) }
                    if (awaiting != call.id || current.value != null) return@launch
                    current.value = CallUi(call.userId, name, call.isVideo, CallPhase.Incoming, call.id)
                    if (ring) notifier.show(call, name)
                    scope.launch {
                        delay(90_000)
                        if (current.value?.id == call.id && current.value?.phase == CallPhase.Incoming) end(discard = false, dismiss = true)
                    }
                } finally {
                    if (awaiting == call.id) awaiting = 0
                }
            }
            return
        }
        if (ui == null || ui.phase == CallPhase.Ended) return
        if (ui.id == 0 && call.isOutgoing && call.userId == ui.userId && ui.phase == CallPhase.Dialing) {
            ui = ui.copy(id = call.id)
            current.value = ui
        }
        if (call.id != ui.id) return
        if (ui.phase == CallPhase.Incoming && status !is TdApi.CallStatePending) {
            end(discard = false, dismiss = true)
            return
        }
        when (status) {
            is TdApi.CallStatePending -> if (call.isOutgoing && status.isReceived) current.value = ui.copy(phase = CallPhase.Ringing)
            is TdApi.CallStateExchangingKeys -> current.value = ui.copy(phase = CallPhase.Connecting)
            is TdApi.CallStateReady -> {
                if (ready || !starting) return
                ready = true
                current.value = ui.copy(phase = CallPhase.Connecting, emojis = status.emojis.joinToString(" "))
                val pending = early.toList()
                early.clear()
                val camera = ui.camera
                guarded(generation) {
                    withContext(worker) {
                        val media = checkNotNull(engine)
                        media.connect(call, status, camera)
                        pending.forEach { media.signal(call.id, it) }
                    }
                }
            }
            is TdApi.CallStateError -> end(R.string.call_failed, discard = false)
            is TdApi.CallStateDiscarded -> end(
                when (status.reason) {
                    is TdApi.CallDiscardReasonDeclined -> R.string.call_busy
                    is TdApi.CallDiscardReasonMissed -> R.string.call_missed
                    is TdApi.CallDiscardReasonDisconnected -> R.string.call_failed
                    else -> R.string.call_canceled
                },
                discard = false,
            )
        }
    }

    private fun receive(id: Int, bytes: ByteArray) {
        if (current.value?.id != id || current.value?.phase == CallPhase.Ended) return
        if (!ready) {
            if (early.size < 128) early.addLast(bytes)
        } else guarded(generation) { withContext(worker) { engine?.signal(id, bytes) } }
    }

    private fun signal(id: Int, bytes: ByteArray) {
        scope.launch {
            if (ready && current.value?.id == id) td.sendIgnoringResult(TdApi.SendCallSignalingData(id, bytes))
        }
    }

    private fun connection(id: Int, state: ConnectionState) {
        scope.launch {
            val ui = current.value?.takeIf { it.id == id && ready } ?: return@launch
            when (state) {
                ConnectionState.CONNECTED -> current.value = ui.copy(phase = CallPhase.Connected, since = ui.since.takeIf { it > 0 } ?: SystemClock.elapsedRealtime())
                ConnectionState.CONNECTING -> current.value = ui.copy(phase = CallPhase.Connecting)
                else -> end(R.string.call_failed)
            }
        }
    }

    fun minimize(value: Boolean) {
        val ui = current.value ?: return
        if (ui.phase == CallPhase.Connected || ui.phase == CallPhase.Connecting || ui.phase == CallPhase.Ringing || ui.phase == CallPhase.Dialing) {
            current.value = ui.copy(minimized = value)
        }
    }

    fun sink(local: Boolean, sink: VideoSink?) {
        if (local) engine?.local = sink else engine?.remote = sink
    }

    fun controls(next: CallUi) {
        val ui = current.value?.takeIf { it.phase == CallPhase.Connected && it.id == next.id } ?: return
        current.value = next
        guarded(generation) {
            withContext(worker) {
                val media = checkNotNull(engine)
                if (ui.camera != next.camera || ui.front != next.front) media.capture(next.camera, next.front)
                if (ui.muted != next.muted || next.muted) media.mute(next.muted)
            }
        }
    }

    fun end(reason: Int = R.string.call_canceled, discard: Boolean = true, dismiss: Boolean = false) {
        val ui = current.value ?: return
        val token = ++generation
        if (ui.id != 0 && ui.phase != CallPhase.Ended) {
            notifier.cancel(ui.id)
            if (discard) {
                val seconds = if (ui.since == 0L) 0 else ((SystemClock.elapsedRealtime() - ui.since) / 1000).toInt()
                // Keep the connection through hangup, even when the notification was used in the background.
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        withTimeoutOrNull(10_000) {
                            td.whileConnected {
                                td.send(TdApi.DiscardCall(ui.id, reason == R.string.call_failed, "", seconds, ui.video, 0))
                            }
                        }
                    } catch (_: TdException) {
                        // The other party may already have hung up.
                    }
                }
            }
        }
        current.value = if (dismiss || ui.phase == CallPhase.Confirm || ui.phase == CallPhase.Ended) null else ui.copy(phase = CallPhase.Ended, reason = reason)
        ready = false
        starting = false
        early.clear()
        connected.complete(Unit)
        context.stopService(Intent(context, CallService::class.java))
        scope.launch(worker) { runCatching { engine?.stop(ui.id) } }
        if (current.value != null) scope.launch {
            delay(2500)
            if (generation == token) current.value = null
        }
    }

    private fun guarded(token: Int, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (token == generation) end(R.string.call_failed)
            } catch (_: LinkageError) {
                if (token == generation) end(R.string.call_unavailable)
            }
        }
    }
}
