package dev.otmgram.core.call

import android.content.Context
import io.github.pytgcalls.ConnectionKind
import io.github.pytgcalls.ConnectionState
import io.github.pytgcalls.NTgCalls
import io.github.pytgcalls.media.AudioDescription
import io.github.pytgcalls.media.Format
import io.github.pytgcalls.media.MediaDescription
import io.github.pytgcalls.media.MediaSource
import io.github.pytgcalls.media.StreamDevice
import io.github.pytgcalls.media.StreamMode
import io.github.pytgcalls.media.VideoDescription
import io.github.pytgcalls.models.Frame
import io.github.pytgcalls.p2p.RTCServer
import org.drinkless.tdlib.TdApi
import org.webrtc.ContextUtils
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/** One native call at a time. Control operations run on the call dispatcher, callbacks on WebRTC threads. */
internal class CallEngine(
    context: Context,
    onSignal: (Int, ByteArray) -> Unit,
    onConnection: (Int, ConnectionState) -> Unit,
    // Optional headless receiver for virtual-device tests. Reports delivery without exposing samples.
    private val audioReceived: (() -> Unit)? = null,
) {
    @Volatile var local: VideoSink? = null

    @Volatile var remote: VideoSink? = null

    @Volatile private var current = 0L
    private val engine: NTgCalls

    init {
        ContextUtils.initialize(context.applicationContext)
        engine = NTgCalls()
        engine.onSignalingData { id, data -> if (id == current) onSignal(id.toInt(), data) }
        engine.onConnectionChange { id, info ->
            if (id == current && info.kind == ConnectionKind.NORMAL) onConnection(id.toInt(), info.state)
        }
        engine.onFrames { id, mode, device, frames ->
            if (id == current && mode == StreamMode.PLAYBACK && (device == StreamDevice.MICROPHONE || device == StreamDevice.SPEAKER)) {
                if (frames.any { it.data.isNotEmpty() }) audioReceived?.invoke()
            }
            if (id == current && device == StreamDevice.CAMERA) {
                val sink = if (mode == StreamMode.CAPTURE) local else remote
                if (sink != null) frames.lastOrNull()?.let { render(it, sink) }
            }
        }
    }

    fun protocol(): TdApi.CallProtocol {
        val p = NTgCalls.getProtocol()
        return TdApi.CallProtocol(p.udp_p2p, p.udp_reflector, p.min_layer, p.max_layer, p.library_versions.toTypedArray())
    }

    fun connect(call: TdApi.Call, ready: TdApi.CallStateReady, camera: Boolean) {
        prepare(call.id, call.isOutgoing, ready.encryptionKey, camera)
        engine.connectP2p(current, ready.servers.mapNotNull { it.rtcServer() }, ready.protocol.libraryVersions.toList(), ready.allowP2p, ready.customParameters.orEmpty())
    }

    /** TDLib handles the Telegram key exchange. The negotiated key stays in memory. */
    fun prepare(id: Int, outgoing: Boolean, key: ByteArray, camera: Boolean) {
        check(current == 0L && key.size == 256)
        engine.createP2pCall(id.toLong())
        current = id.toLong()
        try {
            engine.skipExchange(current, key, outgoing)
            capture(camera, true)
            val output = if (audioReceived == null) {
                AudioDescription(MediaSource.DEVICE, 48000, 1, NTgCalls.getMediaDevices().speaker.first().metadata, false)
            } else {
                AudioDescription(MediaSource.EXTERNAL, 48000, 1, "", false, null, Format.PCM, null)
            }
            engine.setStreamSources(
                current, StreamMode.PLAYBACK,
                MediaDescription(
                    output,
                    null, VideoDescription(MediaSource.EXTERNAL, 0, 0, 30, "", false, Format.I420, null, null, null, null), null,
                ),
            )
        } catch (e: Exception) {
            stop(id)
            throw e
        }
    }

    fun capture(camera: Boolean, front: Boolean) {
        val devices = NTgCalls.getMediaDevices()
        val video = if (camera) {
            val selected = devices.camera.find { it.name.contains(if (front) "front" else "back", true) }
                ?: if (front) devices.camera.first() else devices.camera.last()
            VideoDescription(MediaSource.DEVICE, 640, 480, 24, selected.metadata, false)
        } else null
        engine.setStreamSources(
            current, StreamMode.CAPTURE,
            MediaDescription(AudioDescription(MediaSource.DEVICE, 48000, 1, devices.microphone.first().metadata, false), null, video, null),
        )
    }

    fun signal(id: Int, data: ByteArray) {
        if (current == id.toLong()) engine.sendSignalingData(current, data)
    }

    fun mute(muted: Boolean) {
        if (muted) engine.mute(current) else engine.unmute(current)
    }

    fun stop(id: Int) {
        if (current == 0L || current != id.toLong()) return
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
        val video = VideoFrame(buffer, info.rotation.ordinal * 90, System.nanoTime())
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
