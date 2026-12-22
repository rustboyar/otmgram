package dev.otmgram.ui.videonote

import androidx.camera.core.Camera
import androidx.camera.core.ZoomState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.otmgram.R
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmType

/** Zoom the bound camera so the recording and the viewfinder share the same crop. */
@Composable
internal fun CameraZoom(camera: Camera, modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current
    val zoom = camera.cameraInfo.zoomState
    var ratio by remember(zoom) { mutableFloatStateOf(zoom.value?.zoomRatio ?: 1f) }
    DisposableEffect(zoom, owner) {
        val observer = Observer<ZoomState> { ratio = it.zoomRatio }
        zoom.observe(owner, observer)
        onDispose { zoom.removeObserver(observer) }
    }
    Box(
        modifier.pointerInput(camera) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.count { it.pressed } < 2) continue
                    // A pinch over the zoom label must not also tap Reset.
                    event.changes.forEach { it.consume() }
                    val state = zoom.value ?: continue
                    val next = (state.zoomRatio * event.calculateZoom()).coerceIn(state.minZoomRatio, state.maxZoomRatio)
                    if (next != state.zoomRatio) camera.cameraControl.setZoomRatio(next)
                } while (event.changes.any { it.pressed })
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        ZoomReset(ratio, { camera.cameraControl.setZoomRatio(1f) })
    }
}

@Composable
private fun ZoomReset(scale: Float, onReset: () -> Unit, modifier: Modifier = Modifier) {
    if (scale == 1f) return
    Box(
        modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClickLabel = stringResource(R.string.video_note_reset_zoom), role = Role.Button, onClick = onReset)
            .testTag("resetVideoZoom"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.video_note_zoom, scale), style = OtmType.Time, color = Color.White,
            modifier = Modifier.background(Otm.Shade.copy(alpha = 0.65f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
