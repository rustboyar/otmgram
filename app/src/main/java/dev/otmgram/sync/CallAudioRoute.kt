package dev.otmgram.sync

import android.annotation.SuppressLint
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import dev.otmgram.core.log.AppLog
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** Owned by one foreground call. Device changes and UI commands run on the main thread. */
internal class CallAudioRoute(
    private val audio: AudioManager,
    private val power: PowerManager,
    private val headsetChanged: (Boolean) -> Unit,
) : AudioDeviceCallback() {
    private var current: CallUi? = null
    private var applied: Pair<Boolean, Int?>? = null
    private val proximity = MutableStateFlow(false)
    private var sco = false

    fun start() = audio.registerAudioDeviceCallback(this, null)

    override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) = refresh()

    override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) = refresh()

    fun update(ui: CallUi?) {
        current = ui?.takeIf { it.active }
        refresh()
    }

    /** Another owner of the phone's audio may have changed the route: set it again. */
    fun reapply() {
        applied = null
        refresh()
    }

    private fun refresh() {
        val ui = current
        if (ui == null) {
            proximity.value = false
            return
        }
        try {
            val devices = if (Build.VERSION.SDK_INT >= 31) audio.availableCommunicationDevices else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            val headset = devices.filter { it.type in HEADSETS }.minByOrNull { HEADSETS.indexOf(it.type) }
            if (ui.headset != (headset != null)) {
                headsetChanged(headset != null)
                return
            }
            val key = ui.speaker to headset?.id
            if (key != applied) {
                if (Build.VERSION.SDK_INT >= 31) {
                    val device = if (ui.speaker) devices.find { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } else headset
                    if (device == null || !audio.setCommunicationDevice(device)) audio.clearCommunicationDevice()
                } else {
                    legacyRoute(ui.speaker, headset?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
                }
                applied = key
            }
            proximity.value = ui.useProximity && devices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
        } catch (e: RuntimeException) {
            proximity.value = false
            AppLog.w("Calls", "Audio route unavailable: ${e.javaClass.simpleName}")
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyRoute(speaker: Boolean, bluetooth: Boolean) {
        val useSco = bluetooth && !speaker
        if (sco != useSco) {
            if (useSco) audio.startBluetoothSco() else audio.stopBluetoothSco()
            sco = useSco
        }
        audio.isSpeakerphoneOn = speaker
    }

    // Only the proximity sensor blanks the display. The call, not a timer, bounds its lifetime.
    @SuppressLint("WakelockTimeout")
    suspend fun monitorProximity() {
        if (!power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        proximity.collectLatest { enabled ->
            if (!enabled) return@collectLatest
            val lock = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "otmgram:call-proximity")
            try {
                lock.acquire()
                awaitCancellation()
            } finally {
                if (lock.isHeld) lock.release()
            }
        }
    }

    fun close() {
        current = null
        proximity.value = false
        audio.unregisterAudioDeviceCallback(this)
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else legacyRoute(false, false)
    }

    private companion object {
        val HEADSETS = listOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        ) + if (Build.VERSION.SDK_INT >= 31) listOf(AudioDeviceInfo.TYPE_BLE_HEADSET) else emptyList()
    }
}
