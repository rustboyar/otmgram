package dev.otmgram.core.call

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.OtmgramApp
import dev.otmgram.R
import dev.otmgram.sync.CallPhase
import dev.otmgram.ui.CallOverlay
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
        try {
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
            val sender = peers.getValue(1)
            if (sender.lens?.canSwitch == true) {
                sender.preview(false)
                assertTrue("No video after switching", flippedVideo.await(10, TimeUnit.SECONDS))
                assertTrue("No audio after switching", flippedAudio.await(5, TimeUnit.SECONDS))
            }
        } finally {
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
