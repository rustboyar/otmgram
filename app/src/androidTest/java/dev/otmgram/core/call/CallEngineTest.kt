package dev.otmgram.core.call

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.view.KeyEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.OtmgramApp
import dev.otmgram.R
import dev.otmgram.sync.CallPhase
import dev.otmgram.sync.CallUi
import dev.otmgram.sync.callAudioFocus
import dev.otmgram.ui.CallOverlay
import dev.otmgram.ui.CallPanel
import dev.otmgram.ui.theme.OtmgramTheme
import io.github.pytgcalls.ConnectionState
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.webrtc.EglBase
import org.webrtc.JavaI420Buffer
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSink
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class CallEngineTest {
    @get:Rule val compose = createComposeRule()

    private fun assumeVirtualDevices() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("virtualDevices") == "yes" && android.os.Build.HARDWARE.startsWith("ranchu"))
    }

    @Test
    fun backMinimizesRingingAndAnAudioAnswerKeepsTheCameraOff() {
        assumeVirtualDevices()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val calls = (context.applicationContext as OtmgramApp).calls
        val incoming = CallUi(1L, "Test peer", true, CallPhase.Incoming, id = 42)
        val current = mutableStateOf(incoming)
        var declined = false
        compose.setContent {
            OtmgramTheme(true) {
                CallPanel(
                    calls, current.value,
                    onBegin = { expected, voice -> current.value = checkNotNull(current.value.begin(expected, voice)) },
                    onMinimize = { current.value = current.value.minimize(it) },
                    close = { declined = true },
                )
            }
        }
        val resume = context.getString(R.string.call_return)
        fun back() {
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000L) { compose.onAllNodesWithText(resume).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(!declined)
        }
        compose.onNodeWithText(context.getString(R.string.call_accept_video)).assertExists()
        back()
        assertEquals(CallPhase.Incoming, current.value.phase)
        compose.onNodeWithText(resume).performClick()
        if (InstrumentationRegistry.getArguments().getString("cameraDenied") == "yes") {
            compose.onNodeWithText(context.getString(R.string.call_accept_video)).performClick()
            val settings = context.getString(R.string.open_settings)
            compose.waitUntil(5000L) { compose.onAllNodesWithText(settings).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(context.getString(R.string.call_camera_required)).assertExists()
            assertEquals(CallPhase.Incoming, current.value.phase)
        }
        compose.onNodeWithText(context.getString(R.string.call_accept_voice)).performClick()
        compose.runOnIdle {
            assertTrue(current.value.voiceOnly && !current.value.camera)
            current.value = current.value.progress(CallPhase.Connected, android.os.SystemClock.elapsedRealtime())
        }
        back()
        compose.runOnIdle { current.value = checkNotNull(current.value.finish(R.string.call_failed, false)) }
        compose.onNodeWithText(context.getString(R.string.call_dropped)).assertExists()
    }

    @Test
    fun videoOfferCanBeDismissedWithoutDialing() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val calls = (ctx.applicationContext as OtmgramApp).calls
        assumeVirtualDevices()
        compose.setContent { OtmgramTheme(true) { CallOverlay(calls) } }
        compose.runOnIdle { calls.offer(1L, "Test peer", true) }
        try {
            compose.onNodeWithText(ctx.getString(R.string.call_confirm)).assertExists()
            val old = checkNotNull(calls.state.value)
            assertEquals(CallPhase.Confirm, old.phase)
            compose.waitUntil(10_000) { calls.state.value?.cameraReady == true }
            compose.onNodeWithText(ctx.getString(R.string.call_preview_only)).assertExists()
            if (calls.state.value?.canSwitch == true) {
                val flip = compose.onNodeWithContentDescription(ctx.getString(R.string.call_flip))
                compose.onNodeWithText(ctx.getString(R.string.call_front)).assertDoesNotExist()
                flip.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, ctx.getString(R.string.call_front)))
                flip.performClick()
                compose.waitUntil(10_000) { calls.state.value?.front == false }
                compose.onNodeWithText(ctx.getString(R.string.call_rear)).assertDoesNotExist()
                flip.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, ctx.getString(R.string.call_rear)))
                assertTrue(!calls.previewFront)
            }
            val front = calls.state.value?.front
            compose.runOnIdle {
                calls.hostStopped()
                assertEquals(false, calls.state.value?.cameraReady)
                calls.hostStarted()
            }
            compose.waitUntil(10_000) { calls.state.value?.cameraReady == true }
            assertEquals(front, calls.state.value?.front)
            assertEquals(CallPhase.Confirm, calls.state.value?.phase)
            assertEquals(0, calls.state.value?.id)
            compose.onNodeWithText(ctx.getString(R.string.call_preview_only)).assertExists()
            compose.onNodeWithText(ctx.getString(R.string.close)).performClick()
            compose.runOnIdle {
                assertNull(calls.state.value)
                calls.offer(1L, "Test peer", true)
                calls.begin(old)
                assertEquals(CallPhase.Confirm, calls.state.value?.phase)
            }
        } finally {
            compose.runOnIdle { calls.end(dismiss = true) }
        }
    }

    @Test
    fun privatePreviewSwitchesWithoutSignaling() {
        assumeVirtualDevices()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val events = CountDownLatch(1)
        val frames = LinkedBlockingQueue<Lens>()
        val peer = CallEngine(context, { _, _ -> events.countDown() }, { _, _ -> events.countDown() })
        try {
            peer.local = VideoSink { peer.lens?.let(frames::offer) }
            peer.preview(true)
            val lens = checkNotNull(frames.poll(10, TimeUnit.SECONDS))
            if (lens.canSwitch) {
                assertTrue(lens.front)
                for (front in listOf(false, true)) {
                    peer.preview(front)
                    compose.waitUntil(10_000) { frames.poll()?.front == front }
                }
            }
            assertEquals(1L, events.count)
        } finally {
            peer.stop(0)
        }
        assertNull(peer.lens)
    }

    @Test
    fun twoLocalPeersExchangeSignalingAudioAndVideo() = exchange()

    @Test
    fun twoPeersWithDirectConnectionsDisabled() {
        assumeVirtualDevices()
        val port = InstrumentationRegistry.getArguments().getString("localTurnPort")?.toIntOrNull()
        assumeTrue(port != null)
        // The emulator maps 10.0.2.2 to the host loopback. Never use an external TURN service.
        exchange(TdApi.CallServer(1L, "10.0.2.2", "", checkNotNull(port), TdApi.CallServerTypeWebrtc("local", "emulated", true, false)))
    }

    private fun exchange(relay: TdApi.CallServer? = null) {
        assumeVirtualDevices()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val connected = ConcurrentHashMap.newKeySet<Int>()
        val signals = LinkedBlockingQueue<Pair<Int, ByteArray>>()
        val frame = CountDownLatch(1)
        val local = CountDownLatch(1)
        val audio = CountDownLatch(1)
        val competing = java.util.concurrent.atomic.AtomicBoolean()
        val continued = CountDownLatch(10)
        val flippedAudio = CountDownLatch(1)
        val flippedVideo = CountDownLatch(3)
        val flipped = java.util.concurrent.atomic.AtomicBoolean()
        val peers = (1..2).associateWith {
            CallEngine(
                context, { id, data -> signals.add(id to data) }, { id, state ->
                    if (state == ConnectionState.CONNECTED) connected.add(id)
                },
                audioReceived = if (it == 2) (
                    {
                        audio.countDown()
                        if (competing.get()) continued.countDown()
                        if (flipped.get()) flippedAudio.countDown()
                    }
                    ) else null,
            )
        }
        val egl = EglBase.create()
        val renderer = compose.runOnIdle {
            SurfaceViewRenderer(context).apply {
                init(
                    egl.eglBaseContext,
                    object : RendererCommon.RendererEvents {
                        override fun onFirstFrameRendered() = frame.countDown()
                        override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) = Unit
                    },
                )
            }
        }
        compose.setContent { AndroidView(factory = { renderer }, modifier = Modifier.fillMaxSize()) }
        compose.waitForIdle()
        val key = ByteArray(256).also { java.security.SecureRandom().nextBytes(it) }
        val manager = context.getSystemService(AudioManager::class.java)
        val callFocus = callAudioFocus()
        val playback = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { }.build()
        try {
            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, manager.requestAudioFocus(callFocus))
            for ((id, peer) in peers) {
                val state = TdApi.CallStateReady().apply {
                    encryptionKey = key
                    servers = listOfNotNull(relay).toTypedArray()
                    allowP2p = relay == null
                    protocol = peer.protocol()
                }
                val call = TdApi.Call().apply { this.id = id; isOutgoing = id == 1 }
                if (id == 2) peer.remote = VideoSink {
                    renderer.onFrame(it)
                    if (flipped.get()) flippedVideo.countDown()
                }
                if (id == 1) peer.local = VideoSink {
                    local.countDown()
                    if (peer.lens?.front == false) flipped.set(true)
                }
                peer.connect(call, state, id == 1)
            }
            val until = android.os.SystemClock.elapsedRealtime() + 18000
            while (android.os.SystemClock.elapsedRealtime() < until && (frame.count > 0 || audio.count > 0 || local.count > 0)) {
                val (source, bytes) = signals.poll(100, TimeUnit.MILLISECONDS) ?: continue
                peers.getValue(3 - source).signal(3 - source, bytes)
            }
            assertTrue("No remote audio samples arrived", audio.count == 0L)
            assertTrue("Peers connected ${connected.size}, local frames ${local.count == 0L}, remote frames ${frame.count == 0L}", connected.size == 2 && frame.count == 0L && local.count == 0L)
            assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, manager.requestAudioFocus(playback))
            competing.set(true)
            assertTrue("No call audio after media took focus", continued.await(5, TimeUnit.SECONDS))
            val sender = peers.getValue(1)
            if (sender.lens?.canSwitch == true) {
                sender.preview(false)
                assertTrue("No video after switching", flippedVideo.await(10, TimeUnit.SECONDS))
                assertTrue("No audio after switching", flippedAudio.await(5, TimeUnit.SECONDS))
            }
        } finally {
            manager.abandonAudioFocusRequest(playback)
            manager.abandonAudioFocusRequest(callFocus)
            peers.forEach { (id, peer) -> peer.stop(id) }
            compose.runOnIdle { renderer.release() }
            egl.release()
        }
    }

    @Test
    fun mobileRoutingPreservesTelegramOptions() {
        val option = "network_use_default_route"
        val explicit = """{"network_use_default_route":false,"network_enable_shared_socket":true}"""
        assertEquals(explicit, mediaParameters(explicit, true))
        assertEquals("", mediaParameters("", false))
        val selected = org.json.JSONObject(mediaParameters("""{"network_enable_shared_socket":true}""", true))
        assertTrue(selected.getBoolean(option))
        assertTrue(selected.getBoolean("network_enable_shared_socket"))
        assertTrue(org.json.JSONObject(mediaParameters("", true)).getBoolean(option))
    }

    @Test
    fun loadsNativeProtocolAndVideoBuffers() {
        val engine = CallEngine(InstrumentationRegistry.getInstrumentation().targetContext, { _, _ -> }, { _, _ -> })
        val protocol = engine.protocol()
        assertTrue(protocol.libraryVersions.isNotEmpty())
        assertTrue(protocol.maxLayer >= protocol.minLayer)
        JavaI420Buffer.allocate(16, 16).release()
    }

    @Test
    fun voiceOnlyAnswerPreparesWithoutOpeningCamera() {
        assumeVirtualDevices()
        val engine = CallEngine(InstrumentationRegistry.getInstrumentation().targetContext, { _, _ -> }, { _, _ -> })
        try {
            engine.prepare(11, outgoing = false, key = ByteArray(256), camera = false, receiveVideo = false)
            assertNull(engine.lens)
        } finally {
            engine.stop(11)
        }
    }

    @Test
    fun prepareEmulatedDevicesWithoutDialing() {
        assumeVirtualDevices()
        val engine = CallEngine(InstrumentationRegistry.getInstrumentation().targetContext, { _, _ -> }, { _, _ -> })
        try {
            engine.prepare(10, true, ByteArray(256), true)
            engine.capture(false, true)
        } finally {
            engine.stop(10)
        }
    }
}
