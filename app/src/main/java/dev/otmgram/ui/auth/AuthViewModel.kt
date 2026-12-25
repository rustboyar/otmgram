package dev.otmgram.ui.auth

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.otmgram.R
import dev.otmgram.core.Strings
import dev.otmgram.core.log.AppLog
import dev.otmgram.core.userMessage
import dev.otmgram.data.AuthRepository
import dev.otmgram.data.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val strings: Strings,
) : ViewModel() {

    val state: StateFlow<AuthState> =
        auth.state.stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)

    /** True while a request is in flight. */
    var busy by mutableStateOf(false)
        private set

    /** Error message of the last failed request, cleared by the next one. */
    var error by mutableStateOf<String?>(null)
        private set

    fun submitPhoneNumber(phoneNumber: String) = request { auth.setPhoneNumber(phoneNumber.trim()) }

    fun submitCode(code: String) = request { auth.checkCode(code.trim()) }

    fun resendCode() = request { auth.resendCode() }

    fun submitPassword(password: String) = request { auth.checkPassword(password) }

    fun startOver() = request { auth.logOut() }

    private fun request(block: suspend () -> Unit) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            error = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Telegram's reason is a code, never the number or the code typed.
                AppLog.w(TAG, "Sign-in step failed", e)
                error = e.userMessage(strings, R.string.error_sign_in)
            } finally {
                busy = false
            }
        }
    }
}

private const val TAG = "AuthViewModel"
