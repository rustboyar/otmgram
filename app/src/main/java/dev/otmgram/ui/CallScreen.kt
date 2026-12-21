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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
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
    val context = LocalContext.current
    var denied by remember(ui.request) { mutableStateOf(false) }
    var permissionFor by remember { mutableStateOf<CallUi?>(null) }
    val permissions = if (ui.video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val requested = permissionFor
        permissionFor = null
        if (requested?.request === ui.request && requested.phase == ui.phase) {
            denied = !permissions.all { result[it] == true }
            if (!denied) calls.begin(ui)
        }
    }
    val previewPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) calls.showPreview(ui)
    }
    LaunchedEffect(ui.request) {
        if (ui.phase == CallPhase.Confirm && ui.video &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) previewPermission.launch(Manifest.permission.CAMERA)
    }
    val incoming = ui.phase == CallPhase.Incoming
    val offered = incoming || ui.phase == CallPhase.Confirm
    val ended = ui.phase == CallPhase.Ended
    val showRemote = ui.video && ui.since > 0 && !ended
    val showLocal = ui.video && ui.cameraReady && !incoming && !ended
    val activeVideo = showRemote || showLocal
    val close = { calls.end(dismiss = true) }
    if (ui.minimized) {
        if (!ended) Box(Modifier.fillMaxWidth().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Text(
                stringResource(R.string.call_return),
                modifier = Modifier.padding(top = 4.dp).background(Otm.Night, CircleShape)
                    .clickable { calls.minimize(false) }.padding(horizontal = 16.dp, vertical = 13.dp),
                color = Otm.NightText,
                style = OtmType.Name,
            )
        }
        return
    }
    // Back sets a call aside, ringing or running; it only closes what hasn't started or is over.
    val canMinimize = ui.phase != CallPhase.Confirm && !ended
    FullScreenDialog({ if (canMinimize) calls.minimize(true) else close() }, dark = true) {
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
                if (!activeVideo) Text(
                    ui.name.take(1).uppercase(),
                    Modifier.background(Otm.Haze, CircleShape).padding(28.dp),
                    color = Otm.SlateDeep,
                    style = OtmType.FolderName,
                )
                Text(ui.name, color = Otm.NightText, style = OtmType.Headline, maxLines = 1)
                CallStatus(ui)
                if (ui.emojis.isNotBlank() && !ended) Text(ui.emojis, style = OtmType.Name)
                if (denied) Text(stringResource(R.string.call_permissions), color = Otm.NightText, textAlign = TextAlign.Center)
            }
            if (canMinimize) {
                IconBtn(
                    OtmIcons.ChevronDown, stringResource(R.string.call_minimize), { calls.minimize(true) },
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp), tint = Otm.NightText, background = Otm.Night,
                )
            }
            Column(
                Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Otm.Night.copy(alpha = 0.8f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showLocal && !showRemote) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(if (ui.front) R.string.call_front else R.string.call_rear), color = Otm.NightText, style = OtmType.Name)
                        if (ui.canSwitch) CameraSwitch(calls, ui)
                    }
                    if (ui.phase == CallPhase.Confirm) Text(stringResource(R.string.call_preview_only), color = Otm.NightSoft, style = OtmType.Body)
                }
                if (ui.cameraFailed && !ended) Text(stringResource(R.string.call_camera_unavailable), color = Otm.NightText)
                if (offered) {
                    PrimaryButton(stringResource(if (incoming) R.string.call_accept else R.string.call_confirm), {
                        if (permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) {
                            calls.begin(ui)
                        } else {
                            permissionFor = ui
                            request.launch(permissions)
                        }
                    })
                }
                if (ui.phase == CallPhase.Connected) {
                    val on = Otm.NightText
                    val off = Otm.Ridge
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconBtn(OtmIcons.Mic, stringResource(if (ui.muted) R.string.call_unmute else R.string.call_mute), { calls.controls(ui.copy(muted = !ui.muted)) }, tint = if (ui.muted) Otm.Rose else on)
                        IconBtn(OtmIcons.Unmuted, stringResource(if (ui.speaker) R.string.call_receiver else R.string.call_speaker), { calls.controls(ui.copy(speaker = !ui.speaker)) }, tint = if (ui.speaker) on else off)
                        if (ui.video) {
                            IconBtn(OtmIcons.Video, stringResource(if (ui.camera) R.string.call_stop_camera else R.string.call_camera), { calls.controls(ui.copy(camera = !ui.camera)) }, tint = if (ui.camera) on else off)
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

@Composable
private fun CameraSwitch(calls: Calls, ui: CallUi) {
    IconBtn(OtmIcons.SwitchCamera, stringResource(R.string.call_flip), calls::flip, enabled = ui.cameraReady && !ui.switching, tint = Otm.NightText)
}

@Composable
private fun CallStatus(ui: CallUi) {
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
        CallPhase.Connecting -> if (ui.emojis.isBlank()) R.string.call_connecting else R.string.call_media
        CallPhase.Ended -> ui.reason
        CallPhase.Connected -> null
    }
    Text(label?.let { stringResource(it) } ?: formatDuration(((now - ui.since) / 1000).toInt().coerceAtLeast(0)), color = Otm.NightSoft, style = OtmType.Body)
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
