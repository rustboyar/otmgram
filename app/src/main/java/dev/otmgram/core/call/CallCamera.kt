package dev.otmgram.core.call

import android.content.Context
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame

/** The lens that produced the frame, independent of the requested camera. */
internal data class Lens(val front: Boolean, val canSwitch: Boolean)

/** One camera for the private preview and the call. Only the capture thread delivers frames. */
internal class CallCamera(
    private val context: Context,
    private val onFrame: (VideoFrame, Lens) -> Unit,
    private val onFailure: () -> Unit,
) : CapturerObserver, CameraVideoCapturer.CameraEventsHandler, CameraVideoCapturer.CameraSwitchHandler {
    private val devices: CameraEnumerator =
        if (Camera2Enumerator.isSupported(context)) Camera2Enumerator(context) else Camera1Enumerator(false)
    private val names = devices.deviceNames
    private val selfie = names.firstOrNull(devices::isFrontFacing)
    private val rear = names.firstOrNull(devices::isBackFacing)
    private val canSwitch = selfie != null && rear != null
    private var capturer: CameraVideoCapturer? = null
    private var textures: SurfaceTextureHelper? = null

    @Volatile private var active: Lens? = null

    @Volatile private var closed = false
    private var nextFrame = 0L

    fun start(front: Boolean) {
        val name = (if (front) selfie else rear) ?: names.first()
        val camera = checkNotNull(devices.createCapturer(name, this))
        capturer = camera
        // Align camera timestamps to WebRTC's monotonic clock, also used by microphone capture.
        val helper = checkNotNull(SurfaceTextureHelper.create("CallCamera", null, true))
        textures = helper
        camera.initialize(helper, context, this)
        active = Lens(devices.isFrontFacing(name), canSwitch)
        camera.startCapture(WIDTH, HEIGHT, FPS)
    }

    fun select(front: Boolean) {
        val lens = active ?: return
        if (!canSwitch || lens.front == front) return
        // Leave the last frame on screen. Never show an old frame with the new mirror setting.
        active = null
        capturer?.switchCamera(this, checkNotNull(if (front) selfie else rear))
    }

    override fun onCameraSwitchDone(isFrontCamera: Boolean) {
        active = Lens(isFrontCamera, canSwitch)
    }

    override fun onFrameCaptured(frame: VideoFrame) {
        if (closed) return
        val lens = active ?: return
        // A device can supply 30/60 fps despite the request. Drop excess frames before conversion.
        val interval = 1_000_000_000L / FPS
        val now = frame.timestampNs
        if (now < nextFrame && nextFrame - now <= interval) return
        // Carry overshoot forward, so a 30 fps input yields 24 fps instead of 15.
        nextFrame = if (now in nextFrame..(nextFrame + interval)) nextFrame + interval else now + interval
        onFrame(frame, lens)
    }

    override fun onCapturerStarted(success: Boolean) { if (!success) fail() }
    override fun onCameraError(errorDescription: String) = fail()
    override fun onCameraDisconnected() = fail()
    override fun onCameraFreezed(errorDescription: String) = fail()
    override fun onCameraSwitchError(errorDescription: String) = fail()
    override fun onCameraOpening(cameraName: String) = Unit
    override fun onCameraClosed() = Unit
    override fun onFirstFrameAvailable() = Unit
    override fun onCapturerStopped() = Unit

    private fun fail() {
        if (closed) return
        closed = true
        onFailure()
    }

    fun close() {
        closed = true
        active = null
        try {
            capturer?.stopCapture()
        } finally {
            try {
                capturer?.dispose()
            } finally {
                textures?.dispose()
            }
        }
    }

    companion object {
        const val WIDTH = 640
        const val HEIGHT = 480
        const val FPS = 24
    }
}
