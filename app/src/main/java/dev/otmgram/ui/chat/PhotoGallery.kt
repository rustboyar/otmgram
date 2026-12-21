package dev.otmgram.ui.chat

import android.Manifest.permission
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.otmgram.R
import dev.otmgram.data.DeviceGallery
import dev.otmgram.data.SendQuality
import dev.otmgram.data.SizeEstimate
import dev.otmgram.ui.format.formatSize
import dev.otmgram.ui.openAppSettings
import dev.otmgram.ui.theme.IconBtn
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmSheet
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.PrimaryButton
import dev.otmgram.ui.theme.TextAction

private enum class LibraryAccess { None, Limited, Full }

private fun libraryPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(permission.READ_MEDIA_IMAGES, permission.READ_MEDIA_VIDEO, permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(permission.READ_MEDIA_IMAGES, permission.READ_MEDIA_VIDEO)
    else -> arrayOf(permission.READ_EXTERNAL_STORAGE)
}

private fun libraryAccess(context: Context): LibraryAccess {
    fun granted(name: String) = ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED
    if (Build.VERSION.SDK_INT < 33) return if (granted(permission.READ_EXTERNAL_STORAGE)) LibraryAccess.Full else LibraryAccess.None
    val images = granted(permission.READ_MEDIA_IMAGES)
    val videos = granted(permission.READ_MEDIA_VIDEO)
    return when {
        images && videos -> LibraryAccess.Full
        images || videos || (Build.VERSION.SDK_INT >= 34 && granted(permission.READ_MEDIA_VISUAL_USER_SELECTED)) -> LibraryAccess.Limited
        else -> LibraryAccess.None
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun GallerySheet(
    draft: MediaDraft<Uri>,
    title: String,
    quality: SendQuality,
    close: () -> Unit,
    confirmClose: Boolean,
    qualityMenu: () -> Unit,
    browse: () -> Unit,
    onFile: () -> Unit,
    onLocation: () -> Unit,
    onVoice: () -> Unit,
    caption: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val gallery = remember(context) { DeviceGallery(context.contentResolver) }
    var access by remember { mutableStateOf(libraryAccess(context)) }
    var generation by remember { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var folderName by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    // Own the scroll state outside the modal window so the editor can restore it.
    val scroll = key(folder) { rememberLazyGridState() }
    fun refresh() {
        access = libraryAccess(context)
        generation++
    }
    // Returning from Settings or updating a limited grant can change the visible set.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh() }
    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        settings = access == LibraryAccess.None && libraryPermissions().none { activity?.shouldShowRequestPermissionRationale(it) == true }
        folder = null
        folderName = null
    }
    val request: () -> Unit = {
        if (settings) context.openAppSettings() else permissionRequest.launch(libraryPermissions())
    }
    val count = draft.items.size
    val replacing = draft.replace != null
    val allowed = access != LibraryAccess.None
    val canBrowse = replacing || count < MAX_PICKED_MEDIA
    OtmSheet(close, confirmBeforeHide = confirmClose && !replacing) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(if (WindowInsets.isImeVisible) 1f else .78f).testTag("gallerySheet")) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (allowed) {
                        GalleryFolderButton(folderName, { menu = true })
                        if (menu) GalleryFolderMenu(
                            gallery, { menu = false },
                            browse = if (canBrowse) browse else null,
                            manage = if (access == LibraryAccess.Limited) request else null,
                        ) {
                            folder = it?.id
                            folderName = it?.name
                        }
                    } else if (count == 0) {
                        Text(stringResource(R.string.media_attach_to, title), style = OtmType.Name, color = Otm.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                when {
                    replacing -> Text(stringResource(R.string.media_replace), style = OtmType.Name, color = Otm.Ink)
                    count > 0 -> {
                        TextAction(stringResource(R.string.media_review_count, count), { draft.review() }, Modifier.testTag("galleryReview"))
                        QualityButton(quality, qualityMenu)
                    }
                    access == LibraryAccess.Limited -> TextAction(stringResource(R.string.gallery_access_more), request, Modifier.testTag("managePhotos"))
                }
                IconBtn(OtmIcons.Close, stringResource(R.string.close), close, size = 48.dp, tag = "closeGallery")
            }
            if (draft.limitReached) MediaNote(stringResource(R.string.media_limit))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (allowed) {
                    GalleryGrid(gallery, folder, generation, scroll, draft, ::refresh)
                } else {
                    GalleryPermission(settings, request, if (canBrowse) browse else null)
                }
            }
            when {
                replacing -> Unit
                count > 0 -> caption()
                else -> AttachmentPanel(if (allowed) ({ menu = true }) else null, onFile, onLocation, onVoice, albums = true)
            }
        }
    }
}

@Composable
private fun GalleryPermission(settings: Boolean, request: () -> Unit, browse: (() -> Unit)?) {
    Column(
        Modifier.widthIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(OtmIcons.Gallery, null, Modifier.size(60.dp).background(Otm.Haze, CircleShape).padding(15.dp), tint = Otm.SlateDeep)
        Text(stringResource(R.string.gallery_title), style = OtmType.BarTitle, color = Otm.Ink)
        Text(stringResource(R.string.gallery_notice), style = OtmType.Body, color = Otm.InkSoft, textAlign = TextAlign.Center)
        PrimaryButton(stringResource(if (settings) R.string.open_settings else R.string.gallery_allow), request, Modifier.testTag("allowPhotos"))
        if (browse != null) TextAction(stringResource(R.string.media_attach_browse), browse, Modifier.testTag("browseAll"))
    }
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
