package dev.otmgram

import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.otmgram.sync.CallPhase
import dev.otmgram.sync.Calls
import dev.otmgram.ui.LockScreenCall
import dev.otmgram.ui.theme.AppAppearance
import dev.otmgram.ui.theme.setThemedContent
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Where a ringing call's alert opens on a locked phone: the call screen and nothing else, so it
 * may show over the lock screen without the chats behind it. Closes with the call.
 */
@AndroidEntryPoint
class CallActivity : ComponentActivity() {

    @Inject
    lateinit var calls: Calls

    @Inject
    lateinit var appearance: AppAppearance

    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private var locked by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        calls.minimize(false)
        // Also while stopped, e.g. after the call was opened in the app itself.
        lifecycleScope.launch {
            calls.state.collect { if (it == null || it.minimized || it.phase == CallPhase.Confirm) finish() }
        }
        setThemedContent(appearance) {
            LockScreenCall(calls, locked, unlock = { keyguard.requestDismissKeyguard(this, null) }, onDone = ::finish)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        calls.minimize(false)
    }

    override fun onResume() {
        super.onResume()
        locked = keyguard.isKeyguardLocked
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        locked = keyguard.isKeyguardLocked
    }
}
