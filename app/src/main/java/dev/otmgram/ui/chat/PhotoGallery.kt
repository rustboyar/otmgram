package dev.otmgram.ui.chat

import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import android.widget.photopicker.EmbeddedPhotoPickerFeatureInfo
import android.widget.photopicker.EmbeddedPhotoPickerProviderFactory
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.photopicker.embedded.compose.EmbeddedPhotoPicker
import androidx.photopicker.embedded.compose.rememberEmbeddedPhotoPickerState
import dev.otmgram.R
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import dev.otmgram.ui.format.formatSize
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmSheet
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.TextAction

internal fun supportsPhotoSheet(): Boolean = Build.VERSION.SDK_INT >= 34 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 15

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun GallerySheet(
    draft: MediaDraft<Uri>,
    title: String,
    quality: SendQuality,
    close: () -> Unit,
    qualityMenu: () -> Unit,
    browse: () -> Unit,
    onFile: () -> Unit,
    onLocation: () -> Unit,
    onVoice: () -> Unit,
    caption: @Composable () -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    val count = draft.items.size
    val resumed = remember { count > 0 }
    fun review() {
        if (draft.items.isEmpty()) return
        if (!resumed) draft.show(draft.items.first())
        draft.returnToGallery = true
        draft.returnToAlbum = false
        draft.page = MediaPage.Preview
    }

    OtmSheet(close) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(if (WindowInsets.isImeVisible) 1f else .78f)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (count > 0) {
                    Box(Modifier.weight(1f)) {
                        TextAction(pluralStringResource(R.plurals.media_review_count, count, count), ::review, Modifier.testTag("galleryReview"))
                    }
                    QualityButton(quality, qualityMenu)
                } else {
                    Text(stringResource(R.string.media_attach_to, title), Modifier.weight(1f), color = Otm.Ink, style = OtmType.Name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (count < MAX_PICKED_MEDIA) {
                    IconBtn(OtmIcons.Gallery, stringResource(R.string.media_attach_browse), browse, size = 48.dp, tag = "browseAll")
                }
                IconBtn(OtmIcons.Close, stringResource(R.string.close), close, size = 48.dp, tag = "closeGallery")
            }
            if (draft.limitReached) MediaNote(stringResource(R.string.media_limit))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (!failed && Build.VERSION.SDK_INT >= 34 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 15) {
                    EmbeddedGallery(draft, ::review, { failed = true })
                } else {
                    TextAction(stringResource(R.string.media_attach_browse), browse)
                }
            }
            if (count == 0) {
                AttachmentPanel(browse, onFile, onLocation, onVoice)
            } else {
                if (!WindowInsets.isImeVisible) {
                    if (resumed) PhotoRow(draft, review = ::review)
                    MediaNote(stringResource(R.string.send_to, title))
                }
                caption()
            }
        }
    }
}

@RequiresApi(34)
@RequiresExtension(extension = Build.VERSION_CODES.UPSIDE_DOWN_CAKE, version = 15)
@Composable
private fun EmbeddedGallery(draft: MediaDraft<Uri>, review: () -> Unit, failure: () -> Unit) {
    val context = LocalContext.current
    val provider = remember(context) { runCatching { EmbeddedPhotoPickerProviderFactory.create(context.applicationContext) }.getOrNull() }
    if (provider == null) {
        androidx.compose.runtime.LaunchedEffect(Unit) { failure() }
        return
    }
    // Snapshot once per session. Changing feature info for every tap restarts the picker.
    val initial = remember { draft.items }
    val features = remember {
        EmbeddedPhotoPickerFeatureInfo.Builder()
            .setMaxSelectionLimit(MAX_PICKED_MEDIA)
            // Some providers number preselected URIs in library order. Show our own ordered
            // thumbnails on re-entry and ask the provider for plain checks in that case.
            .setOrderedSelection(initial.isEmpty())
            .build()
    }
    val picker = rememberEmbeddedPhotoPickerState(
        initialMediaSelection = initial.toSet(),
        onUriPermissionGranted = { draft.add(it) },
        onUriPermissionRevoked = { uris -> uris.forEach { draft.remove(it, reversible = false) } },
        onSelectionComplete = review,
        onError = { failure() },
    )
    EmbeddedPhotoPicker(picker, Modifier.fillMaxSize().testTag("photoPicker"), provider, features)
}

@Composable
internal fun QualityButton(quality: SendQuality, onClick: () -> Unit) {
    val description = stringResource(R.string.quality)
    Box(
        Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description }.testTag("chooseQuality"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(quality.label), style = OtmType.Secondary, color = Otm.SlateDeep,
            modifier = Modifier.border(1.dp, Otm.Slate, RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 4.dp),
        )
    }
}

@Composable
internal fun QualitySheet(quality: SendQuality, sizes: SizeEstimate?, edited: Boolean, choose: (SendQuality) -> Unit, close: () -> Unit) {
    OtmSheet(close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.media_quality_for), Modifier.weight(1f), style = OtmType.Name, color = Otm.Ink)
                IconBtn(OtmIcons.Close, stringResource(R.string.close), close, size = 48.dp)
            }
            SendQuality.entries.forEach { option ->
                val selected = option == quality
                Row(
                    Modifier.fillMaxWidth().background(if (selected) Otm.Haze else Otm.Sheet)
                        .clickable(role = Role.RadioButton) { choose(option) }.testTag("quality-${option.name}")
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(22.dp).border(1.dp, Otm.Slate, CircleShape), contentAlignment = Alignment.Center) {
                        if (selected) Icon(OtmIcons.Check, null, Modifier.size(17.dp), tint = Otm.SlateDeep)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(option.label), style = OtmType.Name, color = Otm.Ink)
                        val hint = when (option) {
                            SendQuality.SD -> R.string.media_sd_detail
                            SendQuality.HD -> R.string.media_hd_detail
                            SendQuality.Original -> if (edited) R.string.media_original_edit else R.string.media_original_detail
                        }
                        Text(stringResource(hint), style = OtmType.Secondary, color = Otm.InkSoft)
                    }
                    sizes?.let { Text(formatSize(it.of(option)), style = OtmType.Secondary, color = Otm.Ink) }
                }
            }
            if (edited) MediaNote(stringResource(R.string.media_estimates))
        }
    }
}
