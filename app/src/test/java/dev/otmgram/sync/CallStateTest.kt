package dev.otmgram.sync

import android.Manifest
import dev.otmgram.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CallStateTest {
    private val incoming = CallUi(1, "Peer", video = true, phase = CallPhase.Incoming, id = 42)
    private val offer = CallUi(1, "Peer", video = false, phase = CallPhase.Confirm)
    private val dialing = checkNotNull(offer.begin(offer, audioOnly = false))
    private val connected = dialing.progress(CallPhase.Connecting).progress(CallPhase.Connected, now = 100L)

    @Test
    fun `back leaves an incoming call ringing and it can still be answered`() {
        val minimized = incoming.minimize(true)
        assertTrue(minimized.minimized)
        assertEquals(CallPhase.Incoming, minimized.phase)
        assertEquals(incoming, minimized.minimize(false))
        val answer = checkNotNull(minimized.begin(incoming, audioOnly = false))
        assertEquals(CallPhase.Connecting, answer.phase)
        assertTrue(answer.camera)
        assertTrue(answer.keepScreenOn)
        assertFalse(answer.minimized)
        assertSame(offer, offer.minimize(true))
    }

    @Test
    fun `a permission result cannot answer a replacement or already accepted offer`() {
        assertNull(incoming.begin(incoming.copy(request = Any()), audioOnly = true))
        assertNull(dialing.begin(offer, audioOnly = false))
        assertNull(connected.begin(connected, audioOnly = false))
        assertNull(offer.begin(offer, audioOnly = true))
    }

    @Test
    fun `voice only requires no camera and starts on the earpiece`() {
        assertArrayEquals(arrayOf(Manifest.permission.RECORD_AUDIO), incoming.permissions(true))
        assertArrayEquals(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA), incoming.permissions(false))
        val voice = checkNotNull(incoming.begin(incoming, audioOnly = true))
        assertTrue(voice.video)
        assertFalse(voice.withVideo)
        assertFalse(voice.camera)
        assertFalse(voice.speaker)
        assertFalse(voice.keepScreenOn)
        assertTrue(voice.useProximity)
        assertFalse(voice.withHeadset(true).useProximity)
        assertFalse(voice.copy(speaker = true).useProximity)
        assertFalse(checkNotNull(voice.finish(R.string.call_canceled, false)).useProximity)
    }

    @Test
    fun `a video call prefers headphones and releases the display when minimized`() {
        val video = checkNotNull(incoming.begin(incoming, audioOnly = false))
        assertTrue(video.speaker)
        val headphones = video.withHeadset(true)
        assertFalse(headphones.speaker)
        assertFalse(headphones.useProximity)
        assertFalse(headphones.withHeadset(false).speaker)
        assertTrue(headphones.copy(speaker = true).withHeadset(true).speaker)
        assertTrue(headphones.keepScreenOn)
        assertFalse(headphones.minimize(true).keepScreenOn)
    }

    @Test
    fun `late ringing cannot rewind setup and reconnect keeps the first connection time`() {
        val ringing = dialing.progress(CallPhase.Ringing)
        assertEquals(CallPhase.Ringing, ringing.phase)
        val exchanging = ringing.progress(CallPhase.ExchangingKeys)
        assertSame(exchanging, exchanging.progress(CallPhase.Ringing))
        val retry = connected.progress(CallPhase.Connecting)
        assertSame(retry, retry.progress(CallPhase.ExchangingKeys))
        assertEquals(100L, retry.progress(CallPhase.Connected, now = 600100L).since)
    }

    @Test
    fun `minimized failures stay visible and a dropped call differs from a setup failure`() {
        val failure = checkNotNull(dialing.minimize(true).finish(R.string.call_failed, false))
        assertTrue(failure.minimized)
        assertEquals(CallPhase.Ended, failure.phase)
        assertEquals(R.string.call_failed, failure.reason)
        val dropped = checkNotNull(connected.minimize(true).progress(CallPhase.Connecting).finish(R.string.call_failed, false))
        assertEquals(R.string.call_dropped, dropped.reason)
        assertFalse(dropped.active)
        assertSame(dropped, dropped.progress(CallPhase.Connected, now = 200L))
        assertNull(dropped.finish(R.string.call_canceled, true))
        assertEquals(R.string.call_canceled, connected.finish(R.string.call_canceled, false)?.reason)
        assertNull(connected.finish(R.string.call_canceled, true))
    }

    @Test
    fun `controls and the timer stay through a reconnect, and a phone call holds the line`() {
        assertTrue(connected.inCall)
        assertFalse(connected.reconnecting)
        val reconnecting = connected.progress(CallPhase.Connecting)
        assertTrue(reconnecting.inCall)
        assertTrue(reconnecting.reconnecting)
        assertEquals(100L, reconnecting.progress(CallPhase.Connected, now = 900L).since)
        // Before the first connection there is nothing to control yet.
        assertFalse(dialing.progress(CallPhase.Connecting).inCall)
        assertFalse(dialing.progress(CallPhase.Connecting).reconnecting)

        val held = connected.hold(true)
        assertTrue(held.held)
        assertTrue(held.silent)
        assertFalse(held.muted)
        assertSame(held, held.hold(true))
        assertFalse(held.hold(false).silent)
        assertTrue(held.copy(muted = true).hold(false).silent)
        assertSame(incoming, incoming.hold(true))
        assertFalse(checkNotNull(held.finish(R.string.call_canceled, false)).held)
    }

    @Test
    fun `a second caller rings only when no call is ringing or under way`() {
        assertEquals(Arrival.Ring, null.arrival(7))
        assertEquals(Arrival.Known, incoming.arrival(42))
        // Ringing, dialing or talking: busy. An offer not started or a finished call's summary gives way.
        for (busy in listOf(incoming, incoming.minimize(true), dialing, connected, connected.hold(true))) assertEquals(Arrival.Busy, busy.arrival(7))
        assertEquals(Arrival.Replace, offer.arrival(7))
        assertEquals(Arrival.Replace, checkNotNull(connected.finish(R.string.call_canceled, false)).arrival(7))
    }

    @Test
    fun `only a call nobody picked up counts as unanswered`() {
        assertTrue(dialing.unanswered)
        assertTrue(dialing.progress(CallPhase.Ringing).unanswered)
        // Picked up late and still connecting: not a missed call.
        assertFalse(dialing.progress(CallPhase.ExchangingKeys).unanswered)
        assertFalse(dialing.progress(CallPhase.Connecting).unanswered)
        assertFalse(connected.unanswered)
        assertFalse(checkNotNull(incoming.begin(incoming, audioOnly = true)).unanswered)
    }
}
