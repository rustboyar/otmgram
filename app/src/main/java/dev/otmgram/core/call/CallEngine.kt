package dev.otmgram.core.call

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.otmgram.core.log.AppLog
import io.github.pytgcalls.ConnectionKind
import io.github.pytgcalls.ConnectionState
import io.github.pytgcalls.NTgCalls
import io.github.pytgcalls.VideoRotation
import io.github.pytgcalls.media.AudioDescription
import io.github.pytgcalls.media.Format
import io.github.pytgcalls.media.MediaDescription
import io.github.pytgcalls.media.MediaSource
import io.github.pytgcalls.media.StreamDevice
import io.github.pytgcalls.media.StreamMode
import io.github.pytgcalls.media.VideoDescription
import io.github.pytgcalls.models.Codec
import io.github.pytgcalls.models.Frame
import io.github.pytgcalls.models.FrameData
import io.github.pytgcalls.p2p.RTCServer
import org.drinkless.tdlib.TdApi
import org.json.JSONException
import org.json.JSONObject
import org.webrtc.ContextUtils
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.nio.ByteBuffer

// Keep adaptive playout, with a tighter ceiling on buffered audio after a network stall.
private const val MAX_AUDIO_DELAY_MS = 250

/** One native call at a time. Control operations run on the call dispatcher, callbacks on WebRTC threads. */
internal class CallEngine(
    private val context: Context,
    onSignal: (Int, ByteArray) -> Unit,
    onConnection: (Int, ConnectionState) -> Unit,
    // Optional headless receiver for virtual-device tests. Reports delivery without exposing samples.
    private val audioReceived: (() -> Unit)? = null,
) {
    @Volatile var local: VideoSink? = null

    @Volatile var remote: VideoSink? = null

    @Volatile var onLens: (Lens?) -> Unit = {}

    @Volatile var lens: Lens? = null
        private set

    @Volatile private var cameraSource: CallCamera? = null

    @Volatile private var connected = false

    @Volatile private var videoEnabled = false
    private var packed = ByteArray(0)
    private val rotations = VideoRotation.values()

    @Volatile private var current = 0L
    private val engine: NTgCalls

    init {
        ContextUtils.initialize(context.applicationContext)
        engine = NTgCalls()
        engine.onSignalingData { id, data -> if (id == current) onSignal(id.toInt(), data) }
        engine.onConnectionChange { id, info ->
            if (id == current && info.kind == ConnectionKind.NORMAL) {
                connected = info.state == ConnectionState.CONNECTED
                onConnection(id.toInt(), info.state)
            }
        }
        engine.onFrames { id, mode, device, frames ->
            if (id == current && mode == StreamMode.PLAYBACK && (device == StreamDevice.MICROPHONE || device == StreamDevice.SPEAKER)) {
                if (frames.any { it.data.isNotEmpty() }) audioReceived?.invoke()
            }
            if (id == current && device == StreamDevice.CAMERA && mode == StreamMode.PLAYBACK) {
                remote?.let { sink -> frames.lastOrNull()?.let { render(it, sink) } }
            }
        }
    }

    fun protocol(): TdApi.CallProtocol {
        val p = NTgCalls.getProtocol()
        return TdApi.CallProtocol(p.udp_p2p, p.udp_reflector, p.min_layer, p.max_layer, p.library_versions.toTypedArray())
    }

    fun connect(call: TdApi.Call, ready: TdApi.CallStateReady, camera: Boolean, front: Boolean = true, receiveVideo: Boolean = true) {
        prepare(call.id, call.isOutgoing, ready.encryptionKey, camera, front, receiveVideo)
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.getNetworkCapabilities(manager.activeNetwork)
        val servers = ready.servers.mapNotNull { it.rtcServer() }
        val cellular = network?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true &&
            network.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) && !network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val parameters = mediaParameters(ready.customParameters.orEmpty(), cellular && servers.any { it.turn || it.peer_tag != null })
        engine.connectP2p(current, servers, ready.protocol.libraryVersions.toList(), ready.allowP2p, parameters)
    }

    /** TDLib handles the Telegram key exchange. The negotiated key stays in memory. */
    fun prepare(id: Int, outgoing: Boolean, key: ByteArray, camera: Boolean, front: Boolean = true, receiveVideo: Boolean = true) {
        check(current == 0L && key.size == 256)
        engine.createP2pCall(id.toLong())
        current = id.toLong()
        try {
            engine.skipExchange(current, key, outgoing)
            capture(camera, front)
            val output = if (audioReceived == null) {
                AudioDescription(MediaSource.DEVICE, 48000, 1, NTgCalls.getMediaDevices().speaker.first().metadata, false, null, null, MAX_AUDIO_DELAY_MS)
            } else {
                AudioDescription(MediaSource.EXTERNAL, 48000, 1, "", false, null, Format.PCM, MAX_AUDIO_DELAY_MS)
            }
            engine.setStreamSources(
                current, StreamMode.PLAYBACK,
                MediaDescription(
                    output,
                    null, if (receiveVideo) VideoDescription(MediaSource.EXTERNAL, 0, 0, 30, "", false, Format.I420, null, null, null, null) else null, null,
                ),
            )
        } catch (e: Exception) {
            stop(id)
            throw e
        }
    }

    /** Local only, with no microphone, call ID or network required. */
    fun preview(front: Boolean) {
        try {
            val existing = cameraSource
            if (existing != null) {
                // A permission result or service start may have installed a new listener
                // between capture of the first frame and its delivery to the UI.
                val active = lens
                if (active != null && active.front == front) onLens(active) else existing.select(front)
                return
            }
            lateinit var source: CallCamera
            source = CallCamera(context, { frame, facing ->
                if (cameraSource === source) {
                    try {
                        cameraFrame(frame, facing)
                    } catch (_: RuntimeException) {
                        if (cameraSource === source) onLens(null)
                    }
                }
            }, { if (cameraSource === source) onLens(null) })
            cameraSource = source
            source.start(front)
        } catch (_: Exception) {
            stopPreview()
            onLens(null)
        }
    }

    fun stopPreview() {
        val old = cameraSource
        cameraSource = null
        if (old != null) {
            try {
                old.close()
            } catch (_: Exception) {
                AppLog.w("Calls", "Camera already closed")
            }
        }
        lens = null
        packed = ByteArray(0)
    }

    fun capture(camera: Boolean, front: Boolean) {
        if (!camera) {
            videoEnabled = false
            stopPreview()
        }
        val video = if (camera) {
            VideoDescription(MediaSource.EXTERNAL, CallCamera.WIDTH, CallCamera.HEIGHT, CallCamera.FPS, "", false, Format.I420, null, null, null, null)
        } else null
        engine.setStreamSources(
            current, StreamMode.CAPTURE,
            MediaDescription(AudioDescription(MediaSource.DEVICE, 48000, 1, NTgCalls.getMediaDevices().microphone.first().metadata, false), null, video, null),
        )
        videoEnabled = camera
        if (camera && cameraSource == null) preview(front)
    }

    // One conversion, no frame queue. The preview and sender see the same unmirrored pixels.
    private fun cameraFrame(frame: VideoFrame, facing: Lens) {
        if (lens != facing) {
            lens = facing
            onLens(facing)
        }
        val id = current
        val send = id != 0L && connected && videoEnabled
        val sink = local
        if (sink == null && !send) return
        val buffer = frame.buffer.toI420() ?: return
        try {
            sink?.onFrame(VideoFrame(buffer, frame.rotation, frame.timestampNs))
            if (!send || current != id || !videoEnabled) return
            val w = buffer.width
            val h = buffer.height
            val cw = (w + 1) / 2
            val ch = (h + 1) / 2
            val size = w * h + 2 * cw * ch
            if (packed.size != size) packed = ByteArray(size)
            copyPlane(buffer.dataY, buffer.strideY, w, h, 0)
            copyPlane(buffer.dataU, buffer.strideU, cw, ch, w * h)
            copyPlane(buffer.dataV, buffer.strideV, cw, ch, w * h + cw * ch)
            engine.sendExternalFrame(
                id, StreamDevice.CAMERA, packed,
                FrameData(frame.timestampNs / 1_000_000L, rotations[frame.rotation / 90], w, h, Codec.I420, true),
            )
        } finally {
            buffer.release()
        }
    }

    private fun copyPlane(data: ByteBuffer, stride: Int, w: Int, h: Int, offset: Int) {
        if (stride == w) {
            data.get(packed, offset, w * h)
        } else {
            for (row in 0 until h) {
                data.position(row * stride)
                data.get(packed, offset + row * w, w)
            }
        }
    }

    fun signal(id: Int, data: ByteArray) {
        if (current == id.toLong()) engine.sendSignalingData(current, data)
    }

    fun mute(muted: Boolean) {
        if (muted) engine.mute(current) else engine.unmute(current)
    }

    fun stop(id: Int) {
        if (current != 0L && current != id.toLong()) return
        connected = false
        videoEnabled = false
        stopPreview()
        onLens = {}
        if (current == 0L) return
        current = 0L
        engine.stop(id.toLong())
    }

    private fun render(frame: Frame, sink: VideoSink) {
        val info = frame.frame_data
        val w = info.width
        val h = info.height
        if (w !in 1..4096 || h !in 1..4096) return
        val y = w * h
        val uv = ((w + 1) / 2) * ((h + 1) / 2)
        if (frame.data.size != y + 2 * uv) return
        val buffer = JavaI420Buffer.allocate(w, h)
        buffer.dataY.put(frame.data, 0, y)
        buffer.dataU.put(frame.data, y, uv)
        buffer.dataV.put(frame.data, y + uv, uv)
        // NTgCalls rc02 puts WebRTC timestamp_us() in this field for decoded video.
        val timestamp = info.absolute_capture_timestamp_ms.takeIf { it > 0 }?.times(1000L) ?: System.nanoTime()
        val video = VideoFrame(buffer, info.rotation.ordinal * 90, timestamp)
        try {
            sink.onFrame(video)
        } finally {
            video.release()
        }
    }
}

internal fun TdApi.CallServer.rtcServer(): RTCServer? = when (val server = type) {
    is TdApi.CallServerTypeWebrtc -> RTCServer(
        id, ipAddress, ipv6Address, port, server.username, server.password, server.supportsTurn, server.supportsStun, false,
    )
    is TdApi.CallServerTypeTelegramReflector -> RTCServer(
        id, ipAddress, ipv6Address, port, "", "", false, false, server.isTcp, server.peerTag,
    )
    else -> null
}

// On cellular, try the active data route instead of gathering candidates from inactive
// interfaces as well. Keep Telegram's explicit routing choice and all negotiated relays.
internal fun mediaParameters(parameters: String, mobileWithRelay: Boolean): String {
    if (!mobileWithRelay) return parameters
    val option = "network_use_default_route"
    return try {
        val json = if (parameters.isBlank()) JSONObject() else JSONObject(parameters)
        if (json.has(option)) parameters else json.put(option, true).toString()
    } catch (_: JSONException) {
        parameters
    }
}
