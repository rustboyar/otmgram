package dev.otmgram.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.otmgram.core.log.AppLog
import dev.otmgram.data.AppSettings
import dev.otmgram.data.Appearance
import dev.otmgram.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** The system draws the launch window before the process can read DataStore. */
@Singleton
class AppAppearance @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: AppSettings,
    @ApplicationScope scope: CoroutineScope,
) {
    val mode: StateFlow<Appearance?> = settings.appearance.distinctUntilChanged()
        .onEach { appearance ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val night = when (appearance) {
                    Appearance.Day -> UiModeManager.MODE_NIGHT_NO
                    Appearance.Evening -> UiModeManager.MODE_NIGHT_YES
                    Appearance.System -> UiModeManager.MODE_NIGHT_AUTO
                }
                // Persist the app-local override for the next splash. AUTO clears the override.
                try {
                    context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(night)
                } catch (e: RuntimeException) {
                    AppLog.w("Appearance", "Unable to update the launch theme", e)
                }
            }
        }
        .catch { error ->
            AppLog.w("Appearance", "Unable to read the saved appearance", error)
            emit(Appearance.System)
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun set(mode: Appearance) = settings.setAppearance(mode)
}

/** Hold the launch window until Compose has applied the first real palette and system bars. */
internal fun ComponentActivity.setThemedContent(appearance: AppAppearance, content: @Composable () -> Unit) {
    val root = window.decorView
    var ready = false
    root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            if (ready) root.viewTreeObserver.removeOnPreDrawListener(this)
            return ready
        }
    })
    setContent {
        val mode = appearance.mode.collectAsStateWithLifecycle().value ?: return@setContent
        val dark = when (mode) {
            Appearance.System -> isSystemInDarkTheme()
            Appearance.Day -> false
            Appearance.Evening -> true
        }
        OtmgramTheme(dark) {
            val paper = Otm.Paper
            DisposableEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                window.setBackgroundDrawable(paper.toArgb().toDrawable())
                ready = true
                onDispose {}
            }
            content()
        }
    }
}
