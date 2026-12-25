package dev.otmgram.ui.media

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.otmgram.R
import dev.otmgram.core.Strings
import dev.otmgram.core.launchLogged
import dev.otmgram.core.media.SoftwareFirstCodecSelector
import dev.otmgram.core.media.mediaAudio
import dev.otmgram.core.td.TelegramClient
import dev.otmgram.data.DownloadsFolder
import dev.otmgram.data.FileRepository
import dev.otmgram.data.FolderRepository
import dev.otmgram.data.maskedText
import dev.otmgram.data.senderName
import dev.otmgram.di.ApplicationScope
import dev.otmgram.di.onMain
import dev.otmgram.ui.MediaRoute
import dev.otmgram.ui.format.LocalClockFormat
import dev.otmgram.ui.format.postedAt
import dev.otmgram.ui.rememberStrings
import dev.otmgram.ui.theme.DarkSystemBars
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import org.drinkless.tdlib.TdApi
import java.io.File
import javax.inject.Inject

/** Full-screen photo (zoomable) or video of a message: the only dark screen, so pictures read true. */
@Composable
fun MediaViewerScreen(onBack: () -> Unit, onAction: (Long, String) -> Unit, modifier: Modifier = Modifier, viewModel: MediaViewerViewModel = hiltViewModel()) {
    val snackbar = remember { SnackbarHostState() }
    viewModel.notice?.let { notice ->
        LaunchedEffect(notice) {
            snackbar.showSnackbar(notice)
            viewModel.noticeShown()
        }
    }
    DarkSystemBars()
    val pages = viewModel.pages
    val pager = rememberPagerState(initialPage = viewModel.startIndex) { pages.size }
    // The album loads after the pager is created: start on the opened message, once (after
    // turning the phone, the pager is back where it was).
    var positioned by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pages) {
        if (pages.isNotEmpty() && !positioned) {
            pager.scrollToPage(viewModel.startIndex)
            positioned = true
        }
    }
    val current = pages.getOrNull(pager.currentPage)
    Box(modifier.fillMaxSize().background(Otm.Night)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { pages[it].messageId }) { index ->
            when (val content = pages[index].content) {
                is ViewerContent.Photo -> ZoomablePhoto(content)
                // Only the page on screen plays.
                is ViewerContent.Video -> if (index == pager.currentPage) FullVideo(content, viewModel::videoSource, viewModel::downloadVideo) else VideoStill(content)
            }
        }
        val info = viewModel.info
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Otm.Night.copy(alpha = 0.9f))
                .statusBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(OtmIcons.Back, stringResource(R.string.close), onBack, tint = Otm.NightText, tag = "closeViewer")
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                info?.let {
                    val time = postedAt(it.date, rememberStrings(), clock = LocalClockFormat.current)
                    Text(it.sender, style = OtmType.Name, color = Otm.NightText, maxLines = 1)
                    Text(
                        if (pages.size > 1) stringResource(R.string.viewer_position, time, pager.currentPage + 1, pages.size) else time,
                        style = OtmType.Secondary,
                        color = Otm.NightSoft,
                        modifier = Modifier.testTag("viewerPosition"),
                    )
                }
            }
            if (current != null) {
                val actions = viewModel.actions[current.messageId].orEmpty()
                if (actions.isNotEmpty()) Box {
                    var expanded by remember(current.messageId) { mutableStateOf(false) }
                    IconBtn(OtmIcons.More, stringResource(R.string.message_actions), { expanded = true }, tint = Otm.NightText)
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        for (action in actions) {
                            val label = when (action) {
                                "reply" -> R.string.action_reply
                                "forward" -> R.string.action_forward
                                else -> R.string.action_delete
                            }
                            DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                expanded = false
                                onAction(current.messageId, action)
                            })
                        }
                    }
                }
                IconBtn(OtmIcons.Save, stringResource(R.string.action_save), { viewModel.saveToDownloads(current) }, tint = Otm.NightText, tag = "saveMedia")
            }
        }
        current?.caption?.takeIf { it.isNotEmpty() && current.content is ViewerContent.Photo }?.let { caption ->
            // A caption with spoilers shows them on a tap, as its bubble does in the chat.
            var revealed by rememberSaveable(current.messageId) { mutableStateOf(false) }
            val hides = current.plainCaption != caption
            val show = stringResource(R.string.spoiler_show)
            Text(
                if (revealed) current.plainCaption else caption,
                style = OtmType.Body,
                color = Otm.NightText,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Otm.Night.copy(alpha = 0.9f))
                    .then(if (hides && !revealed) Modifier.clickable(onClickLabel = show) { revealed = true } else Modifier)
                    .testTag("viewerCaption")
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp)) {
            Snackbar(it, containerColor = Otm.NightText, contentColor = Otm.Night, shape = RoundedCornerShape(14.dp))
        }
    }
}

@Composable
private fun ZoomablePhoto(photo: ViewerContent.Photo) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { _, zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    TdImage(
        fileId = photo.fileId,
        minithumbnail = photo.minithumbnail,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .transformable(state, canPan = { scale > 1f })
            // Read while drawing: pinching and panning then redraw, without recomposing.
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .testTag("viewerPhoto"),
    )
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun FullVideo(
    video: ViewerContent.Video,
    videoSource: (Int) -> androidx.media3.exoplayer.source.MediaSource,
    download: suspend (Int) -> String,
) {
    var path by remember(video.fileId) { mutableStateOf(video.localPath) }
    var downloadFirst by remember(video.fileId) { mutableStateOf(false) }
    var failed by remember(video.fileId) { mutableStateOf(false) }
    var softwareDecoders by remember(video.fileId) { mutableStateOf(false) }
    // Where it was and whether it was playing: turning the phone builds a new player.
    var resumeAt by rememberSaveable { mutableLongStateOf(0L) }
    var playing by rememberSaveable { mutableStateOf(true) }
    if (failed) {
        VideoStill(video)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.background(Otm.Night.copy(alpha = 0.9f), RoundedCornerShape(16.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.viewer_play_failed), style = OtmType.Body, color = Otm.NightText)
                TextAction(stringResource(R.string.retry), {
                    failed = false
                    softwareDecoders = false
                    downloadFirst = false
                }, Modifier.testTag("retryVideo"), color = Otm.NightText)
            }
        }
        return
    }
    if (downloadFirst && path == null) {
        LaunchedEffect(video.fileId) {
            try {
                path = download(video.fileId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        VideoStill(video)
        val percent = ((rememberFileState(video.fileId)?.downloadProgress ?: 0f) * 100).toInt()
        VideoProgress(stringResource(R.string.viewer_downloading, percent))
        return
    }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val player = remember(video.fileId, path, softwareDecoders) {
        val prepared = path?.let { buildPlayer(context, it, softwareDecoders) } ?: run {
            val renderers = DefaultRenderersFactory(context)
            if (softwareDecoders) renderers.setMediaCodecSelector(SoftwareFirstCodecSelector)
            ExoPlayer.Builder(context, renderers).build().apply {
                setMediaSource(videoSource(video.fileId))
                prepare()
            }
        }
        prepared.apply {
            mediaAudio(focus = true)
            seekTo(resumeAt)
            playWhenReady = playing
        }
    }
    var firstFrame by remember(player) { mutableStateOf(false) }
    var buffering by remember(player) { mutableStateOf(true) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                resumeAt = player.currentPosition.coerceAtLeast(0)
                playing = player.playWhenReady
                when {
                    error.errorCode in 2000..2999 && !downloadFirst -> {
                        path = null
                        downloadFirst = true
                    }
                    !softwareDecoders && error.errorCode !in 2000..2999 -> softwareDecoders = true
                    else -> failed = true
                }
            }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                resumeAt = player.currentPosition
                // Turning the phone carries on playing; leaving the app pauses.
                playing = player.playWhenReady && activity?.isChangingConfigurations == true
                player.pause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { PlayerView(it) },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(top = 56.dp).testTag("viewerVideo"),
        )
        if (!firstFrame) VideoStill(video)
        if (!firstFrame || buffering) VideoProgress(stringResource(R.string.viewer_buffering))
    }
}

@Composable
private fun VideoProgress(label: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.testTag("videoProgress").background(Otm.Night.copy(alpha = 0.8f), RoundedCornerShape(16.dp)).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(color = Otm.NightText)
            Text(label, style = OtmType.Secondary, color = Otm.NightText)
        }
    }
}

@Composable
private fun VideoStill(video: ViewerContent.Video) {
    TdImage(video.thumbnailFileId, video.minithumbnail, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
}

sealed interface ViewerContent {
    data class Photo(val fileId: Int, val minithumbnail: ByteArray?) : ViewerContent
    data class Video(val fileId: Int, val thumbnailFileId: Int?, val minithumbnail: ByteArray?, val localPath: String? = null) : ViewerContent
}

/**
 * One photo or video of the album; [saveAs] is the file name and type for Downloads.
 * [caption] has spoilers masked; [plainCaption] is what it says once the reader taps it.
 */
data class ViewerPage(val messageId: Long, val content: ViewerContent, val caption: String, val saveAs: Pair<String, String>, val plainCaption: String = caption)

/** Who sent it and when: "Rustem", "Today, 19:01". */
data class ViewerInfo(val sender: String, val date: Int)

@HiltViewModel
class MediaViewerViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val td: TelegramClient,
    private val folders: FolderRepository,
    private val files: FileRepository,
    private val downloads: DownloadsFolder,
    private val strings: Strings,
    @ApplicationScope appScope: CoroutineScope,
) : ViewModel() {

    /** Saving finishes even if the viewer is closed. */
    private val lasting = appScope.onMain()

    /** The opened photo or video, and the rest of its album around it. */
    var pages by mutableStateOf<List<ViewerPage>>(emptyList())
        private set

    var actions by mutableStateOf(emptyMap<Long, List<String>>())
        private set

    var startIndex by mutableIntStateOf(0)
        private set

    var info by mutableStateOf<ViewerInfo?>(null)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    init {
        val chatId: Long = savedState.toRoute<MediaRoute>().chatId
        val messageId: Long = savedState.toRoute<MediaRoute>().messageId
        viewModelScope.launchLogged(TAG, onError = { notice = strings.get(R.string.viewer_unavailable) }) {
            val message = td.send(TdApi.GetMessage(chatId, messageId))
            info = ViewerInfo(sender(message), message.date)
            val album = if (message.mediaAlbumId == 0L) listOf(message) else albumOf(message)
            pages = album.mapNotNull(::page)
            startIndex = pages.indexOfFirst { it.messageId == messageId }.coerceAtLeast(0)
            if (folders.isInFolder(chatId)) {
                for (page in pages) {
                    val props = td.send(TdApi.GetMessageProperties(chatId, page.messageId))
                    actions = actions + (
                        page.messageId to buildList {
                            if (props.canBeReplied) add("reply")
                            if (props.canBeForwarded) add("forward")
                            if (props.canBeDeletedForAllUsers || props.canBeDeletedOnlyForSelf) add("delete")
                        }
                        )
                }
            }
        }
    }

    /** Messages of the album, in order; albums have at most 10, all next to each other. */
    private suspend fun albumOf(message: TdApi.Message): List<TdApi.Message> {
        val around = td.send(TdApi.GetChatHistory(message.chatId, message.id, -ALBUM_MAX, 2 * ALBUM_MAX, false)).messages
        return (around.filter { it.mediaAlbumId == message.mediaAlbumId } + message).distinctBy { it.id }.sortedBy { it.id }
    }

    private fun page(message: TdApi.Message): ViewerPage? = when (val media = message.content) {
        is TdApi.MessagePhoto -> media.photo.sizes.maxByOrNull { it.width }?.let {
            ViewerPage(message.id, ViewerContent.Photo(it.photo.id, media.photo.minithumbnail?.data), media.caption.maskedText(), "photo-${message.id}.jpg" to "image/jpeg", media.caption.text)
        }
        is TdApi.MessageVideo -> ViewerPage(
            message.id,
            ViewerContent.Video(media.video.video.id, media.video.thumbnail?.file?.id, media.video.minithumbnail?.data, media.video.video.completePath()),
            media.caption.maskedText(),
            media.video.fileName.ifEmpty { "video-${message.id}.mp4" } to media.video.mimeType.ifEmpty { "video/mp4" },
            media.caption.text,
        )
        // From a profile's shared voice: played full screen, as a square.
        is TdApi.MessageVideoNote -> ViewerPage(
            message.id,
            ViewerContent.Video(media.videoNote.video.id, media.videoNote.thumbnail?.file?.id, media.videoNote.minithumbnail?.data, media.videoNote.video.completePath()),
            "",
            "round-${message.id}.mp4" to "video/mp4",
        )
        else -> null
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun videoSource(id: Int) = ProgressiveMediaSource.Factory { TelegramVideoSource(td, id, files.transfers) }
        .createMediaSource(MediaItem.fromUri("tdvideo://stream/$id"))

    suspend fun downloadVideo(id: Int) = files.downloadNow(id)

    fun saveToDownloads(page: ViewerPage) {
        val fileId = when (val c = page.content) {
            is ViewerContent.Photo -> c.fileId
            is ViewerContent.Video -> c.fileId
        }
        val (name, mimeType) = page.saveAs
        lasting.launchLogged(TAG, onError = { notice = strings.get(R.string.viewer_save_failed) }) {
            val local = (page.content as? ViewerContent.Video)?.localPath
            downloads.save(File(local ?: files.downloadNow(fileId)), name, mimeType)
            notice = strings.get(R.string.notice_saved_to_downloads)
        }
    }

    fun noticeShown() {
        notice = null
    }

    private suspend fun sender(message: TdApi.Message): String = td.senderName(message.senderId).orEmpty()
}

internal fun TdApi.File.completePath(): String? = local.path.takeIf { local.isDownloadingCompleted && it.isNotBlank() }

private const val ALBUM_MAX = 10
private const val TAG = "MediaViewer"
