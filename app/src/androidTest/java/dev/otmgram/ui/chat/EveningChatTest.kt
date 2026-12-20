package dev.otmgram.ui.chat

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.R
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.ui.incomingShare
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmgramTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class EveningChatTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun reviewPhotoEditsOnACopy() {
        val original = OutgoingFiles(context).newFile("png")
        val edited = AtomicReference<Uri?>()
        try {
            original.outputStream().use { createBitmap(96, 48).compress(Bitmap.CompressFormat.PNG, 100, it) }
            val source = FileProvider.getUriForFile(context, "${context.packageName}.files", original)
            compose.setContent {
                OtmgramTheme(true) {
                    PhotoEditor(source, {}, edited::set)
                }
            }
            val crop = context.getString(R.string.photo_crop)
            compose.waitUntil(5000L) { compose.onAllNodesWithText(crop).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(context.getString(R.string.photo_turn)).performClick()
            compose.onNodeWithText(crop).performClick()
            compose.onNodeWithText(context.getString(R.string.photo_apply)).performClick()
            compose.waitUntil(5000L) { edited.get() != null }
            val copy = checkNotNull(edited.get())
            assertNotEquals(source, copy)
            val result = context.contentResolver.openInputStream(copy).use { BitmapFactory.decodeStream(it) }
            assertEquals(48, result.width)
            assertEquals(48, result.height)
            assertEquals(96, BitmapFactory.decodeFile(original.path).width)
        } finally {
            original.delete()
            edited.get()?.let { context.contentResolver.delete(it, null, null) }
        }
    }

    @Test
    fun incomingShareAcceptsTextAndRejectsUngrantedOrPrivateFiles() {
        val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, "Read this")
        assertEquals("Read this", context.incomingShare(send)?.text)
        for (uri in listOf("file:///data/example", "content://${context.packageName}.files/logs/example", "content://example.invalid/media/1")) {
            assertNull(context.incomingShare(send.putExtra(Intent.EXTRA_STREAM, uri.toUri())))
        }
    }

    @Test
    fun filterFilesAndVoteFromTheEveningChat() {
        var vote: Set<Int>? = null
        lateinit var search: ChatSearch
        compose.setContent {
            val scope = rememberCoroutineScope()
            search = androidx.compose.runtime.remember { ChatSearch(scope, { _, _ -> emptyList() }, {}, {}).apply { open() } }
            OtmgramTheme(true) {
                Column(Modifier.fillMaxSize().background(Otm.Paper).safeDrawingPadding()) {
                    SearchControls(search, true, {}, { emptyList() })
                    ChoicePanel(Choices(listOf(Choice(1, "Forest", false), Choice(0, "Lake", false)), enabled = true), false) { vote = it }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.filter_all)).performClick()
        compose.onNodeWithText(context.getString(R.string.filter_files)).performClick()
        compose.runOnIdle { assertEquals(SearchKind.Files, search.filter.kind) }
        compose.onNodeWithText("Forest").performClick()
        assertNull(vote)
        compose.onNodeWithText(context.getString(R.string.poll_vote)).performClick()
        assertEquals(setOf(1), vote)
    }
}
