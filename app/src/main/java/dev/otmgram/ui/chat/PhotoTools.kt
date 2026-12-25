package dev.otmgram.ui.chat

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.otmgram.R
import dev.otmgram.core.media.FilmLook
import dev.otmgram.core.media.LabelStyle
import dev.otmgram.core.media.PhotoCrop
import dev.otmgram.core.media.PhotoLabel
import dev.otmgram.data.FilmPreview
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmField
import dev.otmgram.ui.theme.OtmIcons
import dev.otmgram.ui.theme.OtmSwitch
import dev.otmgram.ui.theme.OtmType
import dev.otmgram.ui.theme.PillHeight
import dev.otmgram.ui.theme.PillShape
import dev.otmgram.ui.theme.ProseKeyboard
import dev.otmgram.ui.theme.TextAction

@Composable
internal fun ToolControls(session: EditSession, bitmap: Bitmap, preview: FilmPreview, lastFilm: FilmLook.Stock?, photoCount: Int, resetCompare: () -> Unit) {
    val edits = session.value
    when (session.tool) {
        PhotoTool.Crop -> CropControls(session, edits.aspect(bitmap.width, bitmap.height))
        PhotoTool.Draw -> DrawControls(session)
        PhotoTool.Text -> TextControls(session)
        PhotoTool.Film -> {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                FilmStrip(preview, edits.film, lastFilm, onPick = {
                    resetCompare()
                    session.change(edits.copy(film = it))
                })
                if (photoCount > 1) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).toggleable(session.applyAll, role = Role.Switch) { session.applyAll = it }.testTag("filmAll"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(pluralStringResource(R.plurals.media_film_all, photoCount, photoCount), Modifier.weight(1f), color = Otm.Ink, style = OtmType.Body)
                        OtmSwitch(session.applyAll, null)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Option(label: String, selected: Boolean, click: () -> Unit) {
    Box(
        Modifier.weight(1f).height(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = click),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, maxLines = 1, style = OtmType.Secondary, color = if (selected) Otm.OnSlate else Otm.Ink,
            modifier = Modifier.background(if (selected) Otm.Slate else Color.Transparent, CircleShape).padding(horizontal = 7.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CropControls(session: EditSession, aspect: Float) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val edits = session.value
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Option(stringResource(R.string.media_free), session.ratio == null) { session.ratio = null }
            for ((ratio, label) in listOf(1f to "1:1", .8f to "4:5", (16f / 9f) to "16:9")) {
                Option(label, session.ratio == ratio) {
                    session.ratio = ratio
                    session.change(edits.copy(crop = PhotoCrop.centered(ratio / aspect)))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            MediaTool(OtmIcons.Rotate, stringResource(R.string.photo_turn), {
                session.ratio = null
                session.change(edits.rotate())
            }, Modifier.testTag("rotatePhoto"))
            History(session)
            MediaTool(OtmIcons.Reset, stringResource(R.string.photo_undo), {
                session.ratio = null
                session.change(edits.resetCrop())
            })
        }
    }
}

@Composable
private fun History(session: EditSession) {
    MediaTool(OtmIcons.Undo, stringResource(R.string.media_undo), session::undo, Modifier.testTag("toolUndo"), enabled = session.canUndo)
    MediaTool(OtmIcons.Redo, stringResource(R.string.media_redo), session::redo, Modifier.testTag("toolRedo"), enabled = session.canRedo)
}

@Composable
private fun DrawControls(session: EditSession) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val description = stringResource(R.string.media_width)
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(5.dp).background(Color.White, CircleShape))
            Slider(session.brush, { session.brush = it }, Modifier.weight(1f).semantics { contentDescription = description }, valueRange = .003f..0.07f)
            Box(Modifier.size(18.dp).background(Color.White, CircleShape))
        }
        Palette(session.color) { session.color = it; session.erasing = false }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            MediaTool(OtmIcons.Edit, stringResource(R.string.media_pen), { session.erasing = false }, active = !session.erasing)
            MediaTool(OtmIcons.Eraser, stringResource(R.string.media_eraser), { session.erasing = true }, active = session.erasing)
            History(session)
        }
    }
}

@Composable
private fun Palette(selected: Int, pick: (Int) -> Unit) {
    val colors = listOf(Color.White, Color(0xFFFFBD80), Color(0xFFF46D68), Color(0xFF76D5B0), Color(0xFF83C3FF), Color.Black)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        colors.forEachIndexed { index, color ->
            val current = selected == color.toArgb()
            val label = stringResource(R.string.media_color, index + 1)
            Box(
                Modifier.size(48.dp).clip(CircleShape).selectable(current, role = Role.RadioButton) { pick(color.toArgb()) }
                    .semantics { contentDescription = label }.padding(5.dp)
                    .border(if (current) 2.dp else 1.dp, if (current) Otm.Slate else Otm.Outline, CircleShape)
                    .padding(4.dp).background(color, CircleShape),
            )
        }
    }
}

@Composable
private fun TextControls(session: EditSession) {
    val value = session.value
    val current = value.label
    val label = current ?: PhotoLabel("", value.crop.at(.5f, .5f))
    fun update(next: PhotoLabel) = session.change(session.value.copy(label = next))
    fun preview(next: PhotoLabel) = session.changeContinuously(session.value.copy(label = next.takeIf { it.text.isNotBlank() }))
    var sizing by remember { mutableStateOf(false) }
    if (session.typing) {
        val focus = remember { FocusRequester() }
        val manager = LocalFocusManager.current
        fun finish() {
            manager.clearFocus()
            session.finishChange()
            session.typing = false
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                OtmField(
                    label.text, { preview(label.copy(text = it)) },
                    Modifier.weight(1f).focusRequester(focus).testTag("photoText"),
                    placeholder = stringResource(R.string.media_text_input),
                    shape = PillShape, height = PillHeight, textStyle = OtmType.Body,
                    keyboardOptions = ProseKeyboard.copy(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { finish() }),
                )
                TextAction(stringResource(R.string.media_style), ::finish, Modifier.testTag("placeText"), enabled = current != null)
            }
            // Where it goes only matters once there's something to place.
            if (current != null) MediaNote(stringResource(R.string.media_text_hint))
        }
        // The tool is for typing: the keyboard comes with it, for a new label as for an existing one.
        LaunchedEffect(Unit) { focus.requestFocus() }
        return
    }
    if (current != null) {
        if (sizing) {
            val description = stringResource(R.string.media_text_size)
            Slider(
                label.size, { preview(label.copy(size = it)) },
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics { contentDescription = description },
                valueRange = .035f..0.24f, onValueChangeFinished = session::finishChange,
            )
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                LabelStyle.entries.forEach { style ->
                    val name = when (style) {
                        LabelStyle.Simple -> R.string.media_text_simple
                        LabelStyle.Serif -> R.string.media_text_serif
                        LabelStyle.Bold -> R.string.media_text_bold
                        LabelStyle.Box -> R.string.media_text_box
                    }
                    Option(stringResource(name), style == label.style) { update(label.copy(style = style)) }
                }
            }
        }
        Palette(label.color) { update(label.copy(color = it)) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        MediaTool(OtmIcons.Text, stringResource(R.string.media_text_edit), { session.typing = true })
        MediaTool(OtmIcons.TextSize, stringResource(R.string.media_text_size), { sizing = !sizing }, enabled = current != null, active = sizing)
        History(session)
        MediaTool(OtmIcons.Trash, stringResource(R.string.media_remove), { session.change(value.copy(label = null)) }, enabled = current != null)
    }
}
