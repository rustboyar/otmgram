package dev.otmgram.core.call

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.OtmgramApp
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
            compose.onNodeWithText(ctx.getString(dev.otmgram.R.string.call_confirm)).assertExists()
            val old = checkNotNull(calls.state.value)
            assertEquals(CallPhase.Confirm, old.phase)
            compose.onNodeWithText(ctx.getString(dev.otmgram.R.string.close)).performClick()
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
    fun twoLocalPeersExchangeSignalingAudioAndVideo() {
        assumeVirtualDevices()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val connected = ConcurrentHashMap.newKeySet<Int>()
        val signals = LinkedBlockingQueue<Pair<Int, ByteArray>>()
        val frame = CountDownLatch(1)
        val local = CountDownLatch(1)
        val audio = CountDownLatch(1)
        val peers = (1..2).associateWith {
            CallEngine(context, { id, data -> signals.add(id to data) }, { id, state ->
                if (state == ConnectionState.CONNECTED) connected.add(id)
            }, audioReceived = if (it == 2) ({ audio.countDown() }) else null)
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
                    servers = emptyArray()
                    allowP2p = true
                    protocol = peer.protocol()
                }
                val call = TdApi.Call().apply { this.id = id; isOutgoing = id == 1 }
                if (id == 2) peer.remote = renderer
                if (id == 1) peer.local = VideoSink { local.countDown() }
                peer.connect(call, state, id == 1)
            }
            val until = android.os.SystemClock.elapsedRealtime() + 18000
            while (android.os.SystemClock.elapsedRealtime() < until && (frame.count > 0 || audio.count > 0 || local.count > 0)) {
                val (source, bytes) = signals.poll(100, TimeUnit.MILLISECONDS) ?: continue
                peers.getValue(3 - source).signal(3 - source, bytes)
            }
            assertTrue("No remote audio samples arrived", audio.count == 0L)
            assertTrue("Peers connected ${connected.size}, local frames ${local.count == 0L}, remote frames ${frame.count == 0L}", connected.size == 2 && frame.count == 0L && local.count == 0L)
        } finally {
            peers.forEach { (id, peer) -> peer.stop(id) }
            compose.runOnIdle { renderer.release() }
            egl.release()
        }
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
