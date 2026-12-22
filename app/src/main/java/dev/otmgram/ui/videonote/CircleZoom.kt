package dev.otmgram.ui.videonote

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.otmgram.R
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmType

/** Leave one finger to chat scrolling and taps. Once a second finger lands, own the gesture
 * through the last up, so lifting one finger first can't start playback or move the chat. */
internal fun Modifier.circlePinch(owner: Any, onPinch: (Float, Offset, Offset) -> Unit): Modifier = pointerInput(owner) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                pinching = true
                val bounds = size.toSize()
                val radius = bounds.minDimension / 2f
                if (radius > 0 && event.changes.count { it.previousPressed && it.pressed } >= 2) {
                    val focus = event.calculateCentroid(useCurrent = false) - bounds.center
                    onPinch(event.calculateZoom(), focus / radius, event.calculatePan() / radius)
                }
            }
            if (pinching) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

/** Positions are in circle radii, so the same detail stays in view as a video grows for sound. */
internal class CircleZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    fun pinch(factor: Float, focus: Offset, pan: Offset) {
        val next = (scale * factor).coerceIn(1f, 4f)
        val moved = focus + pan + (offset - focus) * (next / scale)
        // Keep the entire viewport inside the original circle, even on a diagonal drag.
        val limit = next - 1f
        val distance = moved.getDistance()
        offset = if (distance > limit) moved * (limit / distance) else moved
        scale = next
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }
}

@Composable
internal fun ZoomReset(zoom: () -> Float, onReset: () -> Unit, modifier: Modifier = Modifier) {
    val scale = zoom()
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
