package dev.otmgram.sync

import android.Manifest
import dev.otmgram.R

enum class CallPhase { Confirm, Incoming, Dialing, Ringing, ExchangingKeys, Connecting, Connected, Ended }

/** What someone starting to call means for the call on screen, if there is one. */
enum class Arrival {
    /** Nothing in the way: it rings. */
    Ring,

    /** Only a finished call's summary or an offer not yet started is showing: it gives way. */
    Replace,

    /** A call is ringing or under way: the new caller is told this phone is busy. */
    Busy,

    /** The call already on screen. */
    Known,
}

fun CallUi?.arrival(callId: Int): Arrival = when {
    this == null -> Arrival.Ring
    id == callId -> Arrival.Known
    phase == CallPhase.Ended || phase == CallPhase.Confirm -> Arrival.Replace
    else -> Arrival.Busy
}

data class CallUi(
    val userId: Long,
    val name: String,
    val video: Boolean,
    val phase: CallPhase,
    val id: Int = 0,
    val camera: Boolean = video,
    val speaker: Boolean = video,
    val headset: Boolean = false,
    // Preserve the original Telegram call type for signaling even when answering with audio only.
    val voiceOnly: Boolean = false,
    val front: Boolean = true,
    val cameraReady: Boolean = false,
    val switching: Boolean = false,
    val canSwitch: Boolean = false,
    val cameraFailed: Boolean = false,
    val muted: Boolean = false,
    // A phone call on the mobile network has the microphone and earpiece for now.
    val held: Boolean = false,
    val since: Long = 0,
    val minimized: Boolean = false,
    val emojis: String = "",
    // Retain identity across preview updates while a permission dialog is open.
    val request: Any = Any(),
    val reason: Int = R.string.call_canceled,
) {
    val withVideo get() = video && !voiceOnly
    val canMinimize get() = phase != CallPhase.Confirm && phase != CallPhase.Ended
    val active get() = canMinimize && phase != CallPhase.Incoming

    /** Talking, or getting back to it: the controls and the timer stay through a reconnect. */
    val inCall get() = active && since > 0
    val reconnecting get() = inCall && phase == CallPhase.Connecting
    val silent get() = muted || held

    /** Still waiting for the other side to pick up. */
    val unanswered get() = since == 0L && (phase == CallPhase.Dialing || phase == CallPhase.Ringing)
    val useProximity get() = active && !withVideo && !speaker && !headset
    val keepScreenOn get() = withVideo && !minimized && phase != CallPhase.Ended

    /** A permission result belongs to one offer, even when the preview updates in the meantime. */
    fun begin(expected: CallUi, audioOnly: Boolean): CallUi? {
        if (request !== expected.request || phase != expected.phase) return null
        if (phase != CallPhase.Incoming && phase != CallPhase.Confirm) return null
        if (audioOnly && (phase != CallPhase.Incoming || !video)) return null
        return copy(
            phase = if (phase == CallPhase.Incoming) CallPhase.Connecting else CallPhase.Dialing,
            voiceOnly = audioOnly,
            camera = camera && !audioOnly,
            speaker = speaker && !audioOnly,
            minimized = false,
        )
    }

    fun permissions(audioOnly: Boolean): Array<String> =
        if (video && !audioOnly) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)

    /** A newly attached headset takes precedence over video speakerphone. Unplugging stays private. */
    fun withHeadset(present: Boolean) = if (headset == present) this else copy(headset = present, speaker = false)

    fun minimize(value: Boolean) = if (canMinimize) copy(minimized = value) else this

    fun hold(value: Boolean) = if (held == value || !active) this else copy(held = value)

    /** Ignore late setup updates. A reconnect keeps the original duration. */
    fun progress(next: CallPhase, now: Long = 0L): CallUi {
        if (!active) return this
        return when (next) {
            CallPhase.Ringing -> if (phase == CallPhase.Dialing) copy(phase = next) else this
            CallPhase.ExchangingKeys -> if (since == 0L) copy(phase = next) else this
            CallPhase.Connecting -> copy(phase = next)
            CallPhase.Connected -> copy(phase = next, since = since.takeIf { it > 0 } ?: now)
            else -> this
        }
    }

    fun finish(reason: Int, dismiss: Boolean): CallUi? {
        if (dismiss || phase == CallPhase.Ended || (phase == CallPhase.Confirm && reason == R.string.call_canceled)) return null
        val dropped = since > 0 && reason != R.string.call_canceled
        return copy(phase = CallPhase.Ended, reason = if (dropped) R.string.call_dropped else reason, cameraReady = false, switching = false, held = false)
    }
}
