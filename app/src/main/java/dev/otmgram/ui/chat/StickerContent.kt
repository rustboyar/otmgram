package dev.otmgram.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import dev.otmgram.core.log.AppLog
import dev.otmgram.data.StickerKind
import dev.otmgram.data.StickerRepository
import dev.otmgram.ui.media.rememberDownloadedPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.GZIPInputStream

@Composable
fun StickerView(media: MessageMedia.Sticker, modifier: Modifier = Modifier, animate: Boolean = true, fallbackEmoji: String? = null, inline: Boolean = false) {
    // Android's decoders don't support transparent video: show the still thumbnail.
    val fileId = if (media.kind == StickerKind.Video) media.thumbnailFileId else media.fileId
    Box(modifier, contentAlignment = Alignment.Center) {
        key(fileId) {
            val path = fileId?.let { rememberDownloadedPath(it) }
            val composition = if (path != null && media.kind == StickerKind.Lottie) rememberTgs(path) else null
            when {
                path != null && media.kind != StickerKind.Lottie ->
                    AsyncImage(File(path), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                // Telegram stickers use merge paths, which Lottie disables by default.
                composition != null && animate ->
                    LottieAnimation(composition, iterations = LottieConstants.IterateForever, enableMergePaths = true, modifier = Modifier.fillMaxSize())
                composition != null ->
                    LottieAnimation(composition, progress = { 0f }, enableMergePaths = true, modifier = Modifier.fillMaxSize())
                fallbackEmoji != null -> Text(fallbackEmoji, fontSize = if (inline) 16.sp else 56.sp)
            }
        }
    }
}

/** TGS stickers are gzipped Lottie animations. Keep the emoji visible until the animation is ready. */
@Composable
private fun rememberTgs(path: String): LottieComposition? {
    val json by produceState<String?>(null, path) {
        value = withContext(Dispatchers.IO) { readTgs(File(path)) }
    }
    val loaded = json ?: return null
    return rememberLottieComposition(LottieCompositionSpec.JsonString(loaded)).value
}

/** The animation's JSON, or null if the file is broken or unpacks to more than [TGS_MAX_BYTES]. */
private fun readTgs(file: File): String? = try {
    GZIPInputStream(file.inputStream()).use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() <= TGS_MAX_BYTES) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        if (out.size() > TGS_MAX_BYTES) null else out.toString(Charsets.UTF_8.name())
    }
} catch (e: IOException) {
    AppLog.w("LottieSticker", "Can't read a sticker", e)
    null
}

/** Telegram allows 64 KB packed; real ones unpack to a few hundred KB. */
private const val TGS_MAX_BYTES = 2 * 1024 * 1024

@Suppress("ComposeCompositionLocalUsage")
internal val LocalStickers = staticCompositionLocalOf<StickerRepository?> { null }
