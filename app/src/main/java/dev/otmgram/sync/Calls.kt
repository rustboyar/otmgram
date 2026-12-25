package dev.otmgram.sync

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.otmgram.R
import dev.otmgram.core.call.CallEngine
import dev.otmgram.core.call.Lens
import dev.otmgram.core.log.AppLog
import dev.otmgram.core.td.TdException
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.core.td.tdNetworkType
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

/** TDLib owns signaling and the session key. Only an explicit start or answer enables transmission. */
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
    private var receivedSignals = 0
    private var sentSignals = 0
    private var starting = false
    private val early = ArrayDeque<ByteArray>()
    private var awaiting = 0
    private var hosts = 0
    private var ringEnabled = false
    private var cameraSession = 0
    private var setupSince = 0L
    private val refused = ArrayDeque<Int>()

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

    fun hostStarted() {
        if (++hosts != 1) return
        val ui = current.value ?: return
        if (ui.phase == CallPhase.Incoming && ringEnabled) notifier.ring(ui, visible = true)
        if (ui.phase == CallPhase.Confirm) showPreview(ui)
    }

    fun hostStopped() {
        if (--hosts != 0) return
        val ui = current.value ?: return
        if (ui.phase == CallPhase.Incoming && ringEnabled) notifier.ring(ui, visible = false)
        if (ui.phase == CallPhase.Confirm && ui.video) {
            cameraSession++
            current.value = ui.copy(cameraReady = false, switching = false)
            scope.launch(worker) { engine?.stopPreview() }
        }
    }

    fun offer(user: Long, name: String, video: Boolean) {
        if (current.value != null) return
        val ui = CallUi(user, name, video, CallPhase.Confirm)
        current.value = ui
        showPreview(ui)
    }

    // Only the explicit outgoing video offer may open a camera before the call starts.
    fun showPreview(expected: CallUi) {
        val ui = current.value ?: return
        if (ui.request !== expected.request || ui.phase != CallPhase.Confirm || !ui.video || hosts == 0) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera(ui)
    }

    fun begin(expected: CallUi, audioOnly: Boolean = false) {
        val ui = current.value?.begin(expected, audioOnly) ?: return
        val token = ++generation
        connected = CompletableDeferred()
        starting = false
        ringEnabled = false
        // An answered call is setting up from now; one being dialed, once the other side picks up.
        setupSince = if (ui.phase == CallPhase.Connecting) SystemClock.elapsedRealtime() else 0L
        notifier.cancel(ui.id)
        current.value = ui
        try {
            ContextCompat.startForegroundService(context, Intent(context, CallService::class.java).putExtra("token", token).putExtra("video", ui.withVideo))
        } catch (e: RuntimeException) {
            logFailure("Starting service", e)
            end(R.string.call_failed)
        }
    }

    fun activeToken(token: Int) = token == generation && current.value?.active == true

    fun serviceStarted(token: Int) {
        val ui = current.value ?: return
        if (!activeToken(token) || starting) return
        starting = true
        if (ui.camera && !ui.cameraReady) startCamera(ui)
        val lifetime = connected
        guarded(token, "Starting call") {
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
                val protocol = withContext(worker) { media().protocol() }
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
            delay(RING_LIMIT_MS)
            while (generation == token) {
                val waiting = current.value?.takeIf { it.since == 0L } ?: return@launch
                if (waiting.unanswered) {
                    end(R.string.call_missed)
                    return@launch
                }
                // Answered late: connecting gets its own time, not what was left of the ringing.
                val left = setupSince + SETUP_LIMIT_MS - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    end(R.string.call_failed)
                    return@launch
                }
                delay(left)
            }
        }
    }

    fun serviceStopped(token: Int) {
        if (activeToken(token)) end(R.string.call_failed)
    }

    private fun update(call: TdApi.Call) {
        val status = call.state
        if (call.id == awaiting && status !is TdApi.CallStatePending) awaiting = 0
        var ui = current.value
        val arrival = if (!call.isOutgoing && status is TdApi.CallStatePending && awaiting != call.id) ui.arrival(call.id) else Arrival.Known
        if (arrival == Arrival.Busy) {
            refuse(call)
            return
        }
        if (arrival != Arrival.Known) {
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
                    if (awaiting != call.id) return@launch
                    // Only a caller who will ring takes the place of a finished call's summary or an unsent offer.
                    if (current.value.arrival(call.id) == Arrival.Replace) end(discard = false, dismiss = true)
                    if (current.value != null) return@launch
                    val incoming = CallUi(call.userId, name, call.isVideo, CallPhase.Incoming, call.id)
                    current.value = incoming
                    ringEnabled = ring
                    if (ring) notifier.ring(incoming, hosts > 0)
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
        if (ui.phase == CallPhase.Incoming && status !is TdApi.CallStatePending && status !is TdApi.CallStateError) {
            end(discard = false, dismiss = true)
            return
        }
        when (status) {
            is TdApi.CallStatePending -> if (call.isOutgoing && status.isReceived) current.value = ui.progress(CallPhase.Ringing)
            is TdApi.CallStateExchangingKeys -> exchanging(ui)
            is TdApi.CallStateReady -> {
                if (ready || !starting) return
                ready = true
                if (setupSince == 0L) setupSince = SystemClock.elapsedRealtime()
                current.value = ui.progress(CallPhase.Connecting).copy(emojis = status.emojis.joinToString(" "))
                val pending = early.toList()
                early.clear()
                AppLog.i("Calls", "Media setup on ${networkLabel()}, ${status.servers.size} servers, ${pending.size} early signals")
                guarded(generation, "Connecting media") {
                    withContext(worker) {
                        val media = checkNotNull(engine)
                        media.connect(call, status, ui.camera, ui.front, receiveVideo = !ui.voiceOnly)
                        pending.forEach { media.signal(call.id, it) }
                    }
                }
            }
            is TdApi.CallStateError -> {
                AppLog.w("Calls", "TDLib error ${status.error.code} at ${ui.phase}")
                end(R.string.call_failed, discard = false)
            }
            is TdApi.CallStateDiscarded -> end(
                when (status.reason) {
                    is TdApi.CallDiscardReasonDeclined -> R.string.call_declined
                    is TdApi.CallDiscardReasonMissed -> R.string.call_missed
                    is TdApi.CallDiscardReasonDisconnected -> R.string.call_failed
                    else -> R.string.call_canceled
                },
                discard = false,
            )
        }
    }

    private fun networkLabel() = when (context.tdNetworkType()) {
        is TdApi.NetworkTypeMobile, is TdApi.NetworkTypeMobileRoaming -> "cellular"
        is TdApi.NetworkTypeWiFi -> "Wi-Fi"
        is TdApi.NetworkTypeNone -> "offline"
        else -> "other"
    }

    /** Someone calling while this phone is in a call is told so; the chat keeps the declined call. */
    private fun refuse(call: TdApi.Call) {
        if (call.id in refused) return
        refused.addLast(call.id)
        if (refused.size > 16) refused.removeFirst()
        scope.launch {
            try {
                // Calls from outside the folder are left to the account's other apps.
                if (!folders.isInFolder(call.userId)) return@launch
                AppLog.i("Calls", "Declining a second call while busy")
                td.whileConnected { td.send(TdApi.DiscardCall(call.id, false, "", 0, call.isVideo, 0)) }
            } catch (e: TdException) {
                AppLog.w("Calls", "Declining a second call failed with code ${e.error.code}")
            }
        }
    }

    private fun exchanging(ui: CallUi) {
        if (setupSince == 0L) setupSince = SystemClock.elapsedRealtime()
        if (ready || ui.phase == CallPhase.ExchangingKeys) return
        current.value = ui.progress(CallPhase.ExchangingKeys)
        AppLog.i("Calls", "Key exchange on ${networkLabel()}")
        val token = generation
        scope.launch {
            delay(8_000)
            if (token != generation || current.value?.phase != CallPhase.ExchangingKeys) return@launch
            val network = context.tdNetworkType()
            if (network is TdApi.NetworkTypeMobile || network is TdApi.NetworkTypeMobileRoaming) {
                // Refresh a stale mobile signaling connection once within TDLib's setup timeout.
                AppLog.i("Calls", "Refreshing cellular connection during key exchange")
                td.sendIgnoringResult(TdApi.SetNetworkType(network))
            }
        }
    }

    private fun receive(id: Int, bytes: ByteArray) {
        if (current.value?.id != id || current.value?.phase == CallPhase.Ended) return
        receivedSignals++
        if (!ready) {
            if (early.size < 128) early.addLast(bytes)
        } else guarded(generation, "Receiving signal") { withContext(worker) { engine?.signal(id, bytes) } }
    }

    private fun signal(id: Int, bytes: ByteArray) {
        scope.launch {
            val token = generation
            if (!ready || current.value?.id != id) return@launch
            try {
                td.sendCallSignal(id, bytes) { generation == token && ready }
                if (token == generation) sentSignals++
            } catch (e: TdException) {
                if (token == generation) AppLog.w("Calls", "Signaling failed with code ${e.error.code}")
            }
        }
    }

    private fun connection(id: Int, state: ConnectionState) {
        scope.launch {
            val ui = current.value?.takeIf { it.id == id && ready } ?: return@launch
            AppLog.i("Calls", "Media ${state.name} on ${networkLabel()}")
            when (state) {
                ConnectionState.CONNECTED -> {
                    current.value = ui.progress(CallPhase.Connected, SystemClock.elapsedRealtime())
                    // A hold that began while connecting, and a mute across a reconnect, still apply.
                    if (ui.silent) guarded(generation, "Keeping call silent") { withContext(worker) { engine?.mute(true) } }
                }
                ConnectionState.CONNECTING -> current.value = ui.progress(CallPhase.Connecting)
                else -> end(R.string.call_failed)
            }
        }
    }

    fun minimize(value: Boolean) {
        val ui = current.value ?: return
        current.value = ui.minimize(value)
    }

    /** A mobile-network call took the phone's audio, or gave it back. Nothing is sent meanwhile. */
    fun held(token: Int, value: Boolean) {
        val ui = current.value ?: return
        if (!activeToken(token) || ui.held == value) return
        val updated = ui.hold(value)
        current.value = updated
        AppLog.i("Calls", if (value) "On hold for a phone call" else "Back from a phone call")
        if (ready) guarded(generation, "Holding call") { withContext(worker) { engine?.mute(updated.silent) } }
    }

    fun headsetChanged(token: Int, present: Boolean) {
        val ui = current.value ?: return
        if (activeToken(token)) current.value = ui.withHeadset(present)
    }

    private fun media() = engine ?: CallEngine(context, ::signal, ::connection).also { engine = it }

    private fun startCamera(ui: CallUi) {
        val session = ++cameraSession
        current.value = ui.copy(camera = true, cameraFailed = false)
        guarded(generation, "Starting camera") {
            withContext(worker) {
                val media = media()
                media.onLens = { lens -> scope.launch { cameraChanged(session, lens) } }
                media.preview(ui.front)
            }
        }
    }

    private fun cameraChanged(session: Int, lens: Lens?) {
        val ui = current.value ?: return
        if (session != cameraSession || !ui.camera) return
        if (lens != null) {
            current.value = ui.copy(cameraReady = true, switching = false, front = lens.front, canSwitch = lens.canSwitch)
        } else {
            // A busy or disconnected camera must leave the voice path usable.
            AppLog.w("Calls", "Camera unavailable at ${ui.phase}")
            cameraSession++
            current.value = ui.copy(cameraReady = false, camera = false, switching = false, cameraFailed = true)
            val sending = ready
            guarded(generation, "Stopping camera") {
                withContext(worker) {
                    if (sending) {
                        engine?.capture(false, ui.front)
                        if (ui.silent) engine?.mute(true)
                    } else engine?.stopPreview()
                }
            }
        }
    }

    fun flip() {
        val ui = current.value ?: return
        if (!ui.cameraReady || !ui.canSwitch || ui.switching || ui.phase == CallPhase.Ended) return
        current.value = ui.copy(switching = true)
        guarded(generation, "Switching camera") { withContext(worker) { engine?.preview(!ui.front) } }
    }

    val previewFront get() = engine?.lens?.front == true

    fun sink(local: Boolean, sink: VideoSink?) {
        if (local) engine?.local = sink else engine?.remote = sink
    }

    fun controls(next: CallUi) {
        val ui = current.value?.takeIf { it.inCall && it.id == next.id } ?: return
        if (next.camera && !ui.withVideo) return
        val updated = ui.copy(
            muted = next.muted, speaker = next.speaker, camera = next.camera,
            cameraReady = ui.cameraReady && next.camera, switching = ui.switching && next.camera,
        )
        current.value = updated
        if (ui.camera != next.camera) {
            if (next.camera) startCamera(updated) else cameraSession++
        }
        guarded(generation, "Changing call controls") {
            withContext(worker) {
                val media = checkNotNull(engine)
                if (ui.camera != next.camera) media.capture(next.camera, ui.front)
                if (ui.muted != next.muted || updated.silent) media.mute(updated.silent)
            }
        }
    }

    fun end(reason: Int = R.string.call_canceled, discard: Boolean = true, dismiss: Boolean = false) {
        val ui = current.value ?: return
        val token = ++generation
        if (ui.id != 0 && ui.phase != CallPhase.Ended) {
            AppLog.i("Calls", "Finished at ${ui.phase} on ${networkLabel()}, signals sent=$sentSignals received=$receivedSignals")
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
        val ended = ui.finish(reason, dismiss)
        current.value = ended
        if (ended != null && (reason == R.string.call_failed || reason == R.string.call_unavailable)) {
            AppLog.w("Calls", "Failure at ${ui.phase}, connected=${ui.since > 0}, network=${networkLabel()}")
            if (hosts == 0) scope.launch {
                if (settings.notificationMode.first() != NotificationMode.Off && hosts == 0 && generation == token) notifier.failure(ended.reason)
            }
        }
        cameraSession++
        ringEnabled = false
        ready = false
        starting = false
        early.clear()
        sentSignals = 0
        receivedSignals = 0
        connected.complete(Unit)
        context.stopService(Intent(context, CallService::class.java))
        scope.launch(worker) { runCatching { engine?.stop(ui.id) } }
        if (current.value != null) scope.launch {
            delay(if (ended?.reason == R.string.call_canceled) 2500L else 5000L)
            if (generation == token) current.value = null
        }
    }

    private fun logFailure(operation: String, e: Throwable) {
        // Exceptions from TDLib or the media engine can contain private payloads.
        val code = if (e is TdException) " code=${e.error.code}" else ""
        AppLog.w("Calls", "$operation at ${current.value?.phase}: ${e.javaClass.simpleName}$code")
    }

    private fun guarded(token: Int, operation: String, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logFailure(operation, e)
                if (token == generation) end(R.string.call_failed)
            } catch (e: LinkageError) {
                logFailure(operation, e)
                if (token == generation) end(R.string.call_unavailable)
            }
        }
    }
}

/** How long an unanswered call rings before it counts as missed. */
private const val RING_LIMIT_MS = 75_000L

/** How long an answered call may take to connect. */
private const val SETUP_LIMIT_MS = 45_000L

// One retry of an undelivered signaling update. Never create or accept another call.
internal suspend fun TelegramClient.sendCallSignal(id: Int, bytes: ByteArray, active: () -> Boolean) {
    val update = TdApi.SendCallSignalingData(id, bytes)
    try {
        send(update)
    } catch (e: TdException) {
        if (e.error.code != 408 && e.error.code !in 500..599) throw e
        delay(400)
        if (active()) send(update)
    }
}
