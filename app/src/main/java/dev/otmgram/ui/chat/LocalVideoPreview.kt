package dev.otmgram.ui.chat

import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import dev.otmgram.R
import dev.otmgram.core.media.mediaAudio
import dev.otmgram.ui.format.formatDuration
import dev.otmgram.ui.media.buildPlayer
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decode only on explicit Play. The gallery and the Android picker both supply content URIs. */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun LocalVideoPreview(item: Uri, paused: Boolean) {
    val context = LocalContext.current
    var started by remember(item) { mutableStateOf(false) }
    var software by remember(item) { mutableStateOf(false) }
    var failed by remember(item) { mutableStateOf(false) }
    if (!started || failed) {
        val duration by produceState<Int?>(null, item) {
            value = withContext(Dispatchers.IO) {
                // Some document providers don't offer a duration. The video may still play.
                runCatching {
                    val column = MediaStore.MediaColumns.DURATION
                    context.contentResolver.query(item, arrayOf(column), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) (cursor.getLong(cursor.getColumnIndexOrThrow(column)) / 1000).toInt().takeIf { it > 0 } else null
                    }
                }.getOrNull()
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AsyncImage(item, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            if (!failed) {
                IconBtn(
                    OtmIcons.Play, stringResource(R.string.play_video), { started = true },
                    tint = Color.White, background = Color.Black.copy(.65f), size = 64.dp, iconSize = 32.dp, tag = "playPreview",
                )
            }
            Text(
                if (failed) stringResource(R.string.media_video_error) else duration?.let(::formatDuration) ?: stringResource(R.string.media_video_badge),
                Modifier.align(if (failed) Alignment.Center else Alignment.BottomStart).padding(12.dp)
                    .background(Color.Black.copy(.7f), CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
                color = Color.White, style = OtmType.Secondary,
            )
        }
        return
    }
    val player = remember(item, software) {
        buildPlayer(context, item, software).apply { mediaAudio(focus = true) }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (software) failed = true else software = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player.pause() }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(player, paused, focused) { if (paused || !focused) player.pause() }
    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                setShowPreviousButton(false)
                setShowNextButton(false)
            }
        },
        update = { it.player = player },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize().testTag("previewVideo"),
    )
}
