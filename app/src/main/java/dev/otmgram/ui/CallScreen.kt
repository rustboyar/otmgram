package dev.otmgram.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.otmgram.R
import dev.otmgram.sync.CallPhase
import dev.otmgram.sync.CallUi
import dev.otmgram.sync.Calls
import dev.otmgram.ui.format.formatDuration
import dev.otmgram.ui.theme.FullScreenDialog
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.PrimaryButton
import dev.otmgram.ui.theme.TextAction
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSink

@Suppress("ComposeCompositionLocalUsage")
internal val LocalCalls = staticCompositionLocalOf<Calls?> { null }

@Composable
internal fun CallButton(user: Long, name: String) {
    val calls = LocalCalls.current ?: return
    var menu by remember { mutableStateOf(false) }
    Box {
        IconBtn(OtmIcons.Phone, stringResource(R.string.summary_call), { menu = true }, tag = "call")
        DropdownMenu(menu, { menu = false }) {
            for (video in listOf(false, true)) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (video) R.string.call_video else R.string.call_voice)) },
                    onClick = {
                        menu = false
                        calls.offer(user, name, video)
                    },
                )
            }
        }
    }
}

@Composable
internal fun CallOverlay(calls: Calls) {
    LifecycleStartEffect(calls) {
        calls.hostStarted()
        onStopOrDispose { calls.hostStopped() }
    }
    val active by calls.state.collectAsStateWithLifecycle()
    val ui = active ?: return
    CallPanel(calls, ui, calls::begin, calls::minimize, { calls.end(dismiss = true) })
}

/**
 * The call alone, over the lock screen: nothing else of the app can be reached from it. Who is
 * calling stays hidden until the phone is unlocked or the call answered, as in the notification.
 */
@Composable
internal fun LockScreenCall(calls: Calls, locked: Boolean, unlock: () -> Unit, onDone: () -> Unit) {
    LifecycleStartEffect(calls) {
        calls.hostStarted()
        onStopOrDispose { calls.hostStopped() }
    }
    val active by calls.state.collectAsStateWithLifecycle()
    val ui = active
    if (ui == null || ui.minimized || ui.phase == CallPhase.Confirm) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    val ringing = ui.phase == CallPhase.Incoming
    CallPanel(
        calls, ui, calls::begin,
        // A ringing call can't be set aside here: its alert would only bring this screen back.
        onMinimize = { if (!ringing) calls.minimize(it) },
        close = { calls.end(dismiss = true) },
        concealed = ringing && locked,
        beforePermission = unlock,
    )
}

@Composable
internal fun CallPanel(
    calls: Calls,
    ui: CallUi,
    onBegin: (CallUi, Boolean) -> Unit,
    onMinimize: (Boolean) -> Unit,
    close: () -> Unit,
    /** Hide who is calling. */
    concealed: Boolean = false,
    /** Runs before a permission is asked for, which Android can't do over the lock screen. */
    beforePermission: () -> Unit = {},
) {
    val context = LocalContext.current
    var denied by remember(ui.request) { mutableStateOf<String?>(null) }
    var permissionFor by remember { mutableStateOf<Pair<CallUi, Boolean>?>(null) }
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun missing(audioOnly: Boolean) = ui.permissions(audioOnly).firstOrNull { !granted(it) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val (expected, audioOnly) = permissionFor ?: return@rememberLauncherForActivityResult
        permissionFor = null
        if (expected.request === ui.request && expected.phase == ui.phase) {
            denied = missing(audioOnly)
            if (denied == null) onBegin(expected, audioOnly)
        }
    }
    fun begin(audioOnly: Boolean) {
        if (missing(audioOnly) == null) {
            denied = null
            onBegin(ui, audioOnly)
        } else {
            permissionFor = ui to audioOnly
            beforePermission()
            request.launch(ui.permissions(audioOnly))
        }
    }
    val previewPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (ui.phase == CallPhase.Confirm && ui.video) {
            if (allowed) calls.showPreview(ui) else denied = Manifest.permission.CAMERA
        }
    }
    LaunchedEffect(ui.request) {
        if (ui.phase == CallPhase.Confirm && ui.video && !granted(Manifest.permission.CAMERA)) {
            previewPermission.launch(Manifest.permission.CAMERA)
        }
    }
    LifecycleResumeEffect(ui.request) {
        if (denied?.let(::granted) == true) {
            denied = null
            if (ui.phase == CallPhase.Confirm && !ui.cameraReady) calls.showPreview(ui)
        }
        onPauseOrDispose {}
    }
    val incoming = ui.phase == CallPhase.Incoming
    val offered = incoming || ui.phase == CallPhase.Confirm
    val ended = ui.phase == CallPhase.Ended
    val showRemote = ui.withVideo && ui.since > 0 && !ended
    val showLocal = ui.withVideo && ui.cameraReady && !incoming && !ended
    val activeVideo = showRemote || showLocal
    if (ui.minimized) {
        Box(Modifier.fillMaxWidth().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Text(
                stringResource(
                    when {
                        ended -> ui.reason
                        incoming -> if (ui.video) R.string.call_incoming_video else R.string.call_incoming_voice
                        else -> R.string.call_return
                    },
                ),
                modifier = Modifier.padding(top = 4.dp).background(Otm.Night, CircleShape)
                    .clickable { if (ended) close() else onMinimize(false) }.padding(horizontal = 16.dp, vertical = 13.dp),
                color = Otm.NightText,
                style = OtmType.Name,
            )
        }
        return
    }
    FullScreenDialog({ if (ui.canMinimize) onMinimize(true) else close() }, dark = true) {
        if (ui.keepScreenOn) {
            val view = LocalView.current
            DisposableEffect(view) {
                val previous = view.keepScreenOn
                view.keepScreenOn = true
                onDispose { view.keepScreenOn = previous }
            }
        }
        Box(Modifier.fillMaxSize().background(Otm.Night).safeDrawingPadding()) {
            if (showRemote) VideoSurface(calls, false, Modifier.fillMaxSize())
            if (showLocal) {
                val size = if (showRemote) Modifier.align(Alignment.TopEnd).padding(top = 128.dp, end = 12.dp).size(100.dp, 138.dp) else Modifier.fillMaxSize()
                VideoSurface(calls, true, size)
            }
            Column(
                Modifier.fillMaxWidth().align(if (activeVideo) Alignment.TopCenter else Alignment.Center)
                    .background(Otm.Night.copy(alpha = 0.72f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!activeVideo && !concealed) Text(
                    ui.name.take(1).uppercase(),
                    Modifier.background(Otm.Haze, CircleShape).padding(28.dp),
                    color = Otm.SlateDeep,
                    style = OtmType.FolderName,
                )
                if (!concealed) Text(ui.name, color = Otm.NightText, style = OtmType.Headline, maxLines = 1, modifier = Modifier.testTag("callName"))
                CallStatus(ui, large = concealed)
                if (concealed) Text(stringResource(R.string.call_incoming_locked), color = Otm.NightSoft, style = OtmType.Body)
                if (ui.emojis.isNotBlank() && !ended) Text(ui.emojis, style = OtmType.Name)
            }
            if (ui.canMinimize) {
                IconBtn(
                    OtmIcons.ChevronDown, stringResource(R.string.call_minimize), { onMinimize(true) },
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp), tint = Otm.NightText, background = Otm.Night,
                )
            }
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).verticalScroll(rememberScrollState()).background(Otm.Night.copy(alpha = 0.8f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showLocal && !showRemote) {
                    if (ui.canSwitch) CameraSwitch(calls, ui)
                    if (ui.phase == CallPhase.Confirm) Text(stringResource(R.string.call_preview_only), color = Otm.NightSoft, style = OtmType.Body)
                }
                if (ui.cameraFailed && !ended) Text(stringResource(R.string.call_camera_unavailable), color = Otm.NightText)
                if (offered) {
                    denied?.let { permission ->
                        val label = if (permission == Manifest.permission.CAMERA) R.string.call_camera_required else R.string.call_microphone_required
                        Text(stringResource(label), color = Otm.NightText, textAlign = TextAlign.Center)
                        TextAction(stringResource(R.string.open_settings), context::openAppSettings, color = Otm.NightText)
                    }
                    val action = when {
                        !incoming -> R.string.call_confirm
                        ui.video -> R.string.call_accept_video
                        else -> R.string.call_accept
                    }
                    PrimaryButton(stringResource(action), { begin(false) })
                    if (incoming && ui.video) {
                        TextAction(stringResource(R.string.call_accept_voice), { begin(true) }, color = Otm.NightText)
                    }
                }
                // Kept through a reconnect: muting or hanging up must not wait for the network.
                if (ui.inCall) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                        CallToggle(
                            OtmIcons.Mic, stringResource(R.string.call_label_mute), stringResource(if (ui.muted) R.string.call_unmute else R.string.call_mute),
                            ui.muted, { calls.controls(ui.copy(muted = !ui.muted)) }, "callMute",
                        )
                        CallToggle(
                            OtmIcons.Unmuted, stringResource(R.string.call_speaker),
                            stringResource(if (!ui.speaker) R.string.call_speaker else if (ui.headset) R.string.call_headset else R.string.call_receiver),
                            ui.speaker, { calls.controls(ui.copy(speaker = !ui.speaker)) }, "callSpeaker",
                        )
                        if (ui.withVideo) {
                            CallToggle(
                                OtmIcons.Video, stringResource(R.string.call_label_camera), stringResource(if (ui.camera) R.string.call_stop_camera else R.string.call_camera),
                                ui.camera, { calls.controls(ui.copy(camera = !ui.camera)) }, "callCamera",
                            )
                            if (ui.canSwitch) CameraSwitch(calls, ui)
                        }
                    }
                }
                if (ended || ui.phase == CallPhase.Confirm) {
                    TextAction(stringResource(R.string.close), close, color = Otm.NightText)
                } else {
                    IconBtn(OtmIcons.Phone, stringResource(if (incoming) R.string.call_decline else R.string.call_end), close, tint = Color.White, background = Color(0xFFB63F40), size = 58.dp)
                }
            }
        }
    }
}

/** On is a filled button, not only a colour; the label names what it switches. */
@Composable
private fun CallToggle(icon: ImageVector, label: String, action: String, on: Boolean, onClick: () -> Unit, tag: String) {
    val state = stringResource(if (on) R.string.call_state_on else R.string.call_state_off)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        IconBtn(
            icon, action, onClick,
            modifier = Modifier.semantics { stateDescription = state },
            tint = if (on) Otm.Night else Otm.NightText,
            background = if (on) Otm.NightText else Otm.NightText.copy(alpha = 0.14f),
            size = 52.dp, tag = tag,
        )
        // The button already says what a tap does.
        Text(label, Modifier.clearAndSetSemantics {}, color = Otm.NightSoft, style = OtmType.Secondary)
    }
}

@Composable
private fun CameraSwitch(calls: Calls, ui: CallUi) {
    val lens = stringResource(if (ui.front) R.string.call_front else R.string.call_rear)
    IconBtn(
        OtmIcons.SwitchCamera, stringResource(R.string.call_flip), calls::flip,
        modifier = Modifier.semantics { stateDescription = lens },
        enabled = ui.cameraReady && !ui.switching, tint = Otm.NightText, background = Otm.NightText.copy(alpha = 0.14f), size = 52.dp,
    )
}

@Composable
private fun CallStatus(ui: CallUi, large: Boolean = false) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(ui.phase) {
        while (ui.phase == CallPhase.Connected) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    val label = when (ui.phase) {
        CallPhase.Confirm -> if (ui.video) R.string.call_video else R.string.call_voice
        CallPhase.Incoming -> if (ui.video) R.string.call_incoming_video else R.string.call_incoming
        CallPhase.Dialing -> R.string.call_starting
        CallPhase.Ringing -> R.string.call_ringing
        CallPhase.ExchangingKeys -> R.string.call_exchanging
        CallPhase.Connecting -> when {
            ui.reconnecting -> R.string.call_reconnecting
            ui.emojis.isBlank() -> R.string.call_connecting
            else -> R.string.call_media
        }
        CallPhase.Ended -> ui.reason
        CallPhase.Connected -> if (ui.held) R.string.call_held else null
    }
    Text(
        label?.let { stringResource(it) } ?: formatDuration(((now - ui.since) / 1000).toInt().coerceAtLeast(0)),
        color = if (large) Otm.NightText else Otm.NightSoft,
        style = if (large) OtmType.Headline else OtmType.Body,
        modifier = Modifier.testTag("callStatus"),
    )
}

@Composable
private fun VideoSurface(calls: Calls, local: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val egl = remember { EglBase.create() }
    val renderer = remember {
        SurfaceViewRenderer(context).apply {
            setZOrderMediaOverlay(local)
            init(egl.eglBaseContext, null)
            setScalingType(if (local) RendererCommon.ScalingType.SCALE_ASPECT_FILL else RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        }
    }
    AndroidView(factory = { renderer }, modifier = modifier)
    DisposableEffect(renderer) {
        // Change mirroring on the first frame from the new lens, independent of recomposition.
        var mirrored = false
        val sink = if (local) VideoSink { frame ->
            val front = calls.previewFront
            if (front != mirrored) {
                renderer.setMirror(front)
                mirrored = front
            }
            renderer.onFrame(frame)
        } else renderer
        calls.sink(local, sink)
        onDispose {
            calls.sink(local, null)
            renderer.release()
            egl.release()
        }
    }
}
