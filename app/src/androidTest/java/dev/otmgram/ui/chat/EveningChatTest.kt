package dev.otmgram.ui.chat

import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.test.platform.app.InstrumentationRegistry
import dev.otmgram.R
import dev.otmgram.core.media.MediaTranscoder
import dev.otmgram.core.media.OutgoingFiles
import dev.otmgram.data.FilmPreviews
import dev.otmgram.data.OutgoingMedia
import dev.otmgram.data.SendQuality
import dev.otmgram.ui.incomingShare
import dev.otmgram.ui.theme.Otm
import dev.otmgram.ui.theme.OtmgramTheme
import dev.otmgram.ui.theme.Palette
import kotlinx.coroutines.runBlocking
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.LocalDate

class EveningChatTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun reviewPhotoEditsOnACopy() {
        val original = OutgoingFiles(context).newFile("png")
        var edited: File? = null
        try {
            original.outputStream().use { createBitmap(96, 48).compress(Bitmap.CompressFormat.PNG, 100, it) }
            val source = FileProvider.getUriForFile(context, "${context.packageName}.files", original)
            val draft = MediaDraft(listOf(source))
            val previews = FilmPreviews(context)
            compose.setContent {
                OtmgramTheme(true) {
                    MediaPreviewScreen(draft, "Maya", SendQuality.HD, null, "", { _, _, _ -> }, {}, previews)
                }
            }
            compose.waitUntil(5000L) { compose.onAllNodesWithTag("filmPhoto").fetchSemanticsNodes().isNotEmpty() }
            val frame = compose.onNodeWithTag("filmPhoto").fetchSemanticsNode().boundsInWindow
            compose.onNodeWithTag("tool-Crop").performClick()
            assertEquals(frame, compose.onNodeWithTag("filmPhoto").fetchSemanticsNode().boundsInWindow)
            compose.onNodeWithTag("rotatePhoto").performClick()
            compose.onNodeWithText("1:1").performClick()
            compose.onNodeWithTag("applyTool").performClick()
            val files = OutgoingFiles(context)
            val outgoing = OutgoingMedia(context, files, MediaTranscoder(context, files))
            val photo = runBlocking {
                outgoing.fromGallery(source, TdApi.FormattedText("", emptyArray()), SendQuality.Original, draft.current)
            } as TdApi.InputMessagePhoto
            val copy = File((photo.photo.photo as TdApi.InputFileLocal).path)
            edited = copy
            assertNotEquals(original, copy)
            val result = BitmapFactory.decodeFile(copy.path)
            assertEquals(48, result.width)
            assertEquals(48, result.height)
            assertEquals(96, BitmapFactory.decodeFile(original.path).width)
        } finally {
            original.delete()
            edited?.delete()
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
    fun multiShareChecksEveryGrantAndKeepsTheOriginalOrderAndCaption() {
        val first = "content://photos.example/1".toUri()
        val second = "content://photos.example/2".toUri()
        val grants = mutableSetOf(first)
        val receiver = object : ContextWrapper(context) {
            override fun checkUriPermission(uri: Uri, pid: Int, uid: Int, modeFlags: Int): Int {
                assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, modeFlags)
                return if (uri in grants) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            }
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .putExtra(Intent.EXTRA_TEXT, "Two photos")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(second, first))
        assertNull(receiver.incomingShare(intent))
        grants += second
        val share = checkNotNull(receiver.incomingShare(intent))
        assertEquals("Two photos", share.text)
        assertEquals(listOf(second, first), share.items)
        grants -= first
        assertNull(receiver.incomingShare(intent))
        val privateFile = ("content://0@" + context.packageName + ".files/internal").toUri()
        grants += privateFile
        assertNull(receiver.incomingShare(intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(second, privateFile))))
    }

    @Test
    fun filterFilesAndVoteFromTheEveningChat() {
        var vote: Set<Int>? = null
        lateinit var search: ChatSearch
        compose.setContent {
            val scope = rememberCoroutineScope()
            search = androidx.compose.runtime.remember { ChatSearch(scope, { _, _, _ -> SearchPage(emptyList()) }, {}, {}).apply { open() } }
            OtmgramTheme(true) {
                Column(Modifier.fillMaxSize().background(Otm.Paper).safeDrawingPadding().testTag("eveningChat")) {
                    SearchControls(search, true, {}, { emptyList() })
                    ChoicePanel(Choices(listOf(Choice(1, "Forest", false), Choice(0, "Lake", false)), enabled = true), false) { vote = it }
                }
            }
        }
        val screen = compose.onNodeWithTag("eveningChat").captureToImage().toPixelMap()
        val paper = screen[screen.width - 2, screen.height - 2]
        assertEquals(Palette(true).Paper, paper)
        val label = compose.onNodeWithText("Forest", useUnmergedTree = true).captureToImage().toPixelMap()
        val brightest = (0 until label.height).maxOf { y -> (0 until label.width).maxOf { x -> label[x, y].luminance() } }
        assertTrue((brightest + 0.05f) / (paper.luminance() + 0.05f) >= 4.5f)
        compose.onNodeWithText(context.getString(R.string.filter_all)).performClick()
        compose.onNodeWithTag("filter-All").assertIsSelected()
        compose.onNodeWithText(context.getString(R.string.filter_files)).performClick()
        compose.onNodeWithTag("kindFilter").assertIsSelected()
        compose.runOnIdle { assertEquals(SearchKind.Files, search.filter.kind) }
        compose.onNodeWithText("Forest").performClick()
        assertNull(vote)
        compose.onNodeWithText(context.getString(R.string.poll_vote)).performClick()
        assertEquals(setOf(1), vote)
    }

    @Test
    fun jumpCalendarKeepsTheSearchAndReturnsToTheSameMatch() {
        lateinit var search: ChatSearch
        val shown = mutableListOf<Long>()
        compose.setContent {
            val scope = rememberCoroutineScope()
            search = androidx.compose.runtime.remember {
                ChatSearch(scope, { _, _, _ -> SearchPage(listOf(SearchResult(15, "Maya", "Trip", 0)), 12) }, { shown.add(it) }, { throw it }).apply {
                    type("Trip")
                    filterBy(SearchFilter(SearchKind.Files))
                }
            }
            OtmgramTheme {
                Column(Modifier.fillMaxSize().background(Otm.Paper).safeDrawingPadding()) {
                    SearchControls(search, true, { day ->
                        search.jumpToDay(day) {
                            shown += 77L
                            null
                        }
                    }, { emptyList() })
                    FindStepper(search)
                }
            }
        }
        compose.waitUntil(5000L) { search.results != null }
        compose.onNodeWithText("1 of 1+").assertIsDisplayed()
        compose.onNodeWithTag("olderMatch").assertIsEnabled()
        compose.onNodeWithTag("dateFilter").performClick()
        compose.onNodeWithText("Jump to date").assertIsDisplayed()
        compose.onNodeWithTag("pickDate").performClick()
        compose.onNodeWithTag("dateFilter").assertIsSelected()
        compose.runOnIdle {
            assertEquals(LocalDate.now(), search.day)
            assertEquals("Trip", search.query)
            assertEquals(SearchKind.Files, search.filter.kind)
        }
        compose.onNodeWithTag("returnToMatch").performClick()
        compose.runOnIdle { assertEquals(listOf(15L, 77L, 15L), shown) }
    }

    @Test
    fun multiItemShareSurvivesLossOfTheOriginalUris() = runBlocking {
        val files = OutgoingFiles(context)
        val outgoing = OutgoingMedia(context, files, MediaTranscoder(context, files))
        val originals = List(3) { index ->
            files.newFile("txt").apply { writeText("item-$index") }
        }
        val progress = mutableListOf<Int>()
        val staged = outgoing.stageShare(originals.map { FileProvider.getUriForFile(context, context.packageName + ".files", it) }) { progress += it }
        try {
            assertEquals(listOf(1, 2, 3), progress)
            originals.forEach { assertTrue(it.delete()) }
            assertEquals(originals.map { it.name }, staged.values.map { it.name })
            staged.entries.forEachIndexed { index, (uri, privateCopy) ->
                outgoing.document(uri, TdApi.FormattedText("", emptyArray()), privateCopy)
                assertEquals("item-$index", privateCopy.readText())
            }
        } finally {
            outgoing.discardShare(staged.values)
            originals.forEach { it.delete() }
        }
    }

    @Test
    fun voicePreviewSeparatesPlayFromTrashAndConfirmsDiscard() {
        val confirm = mutableStateOf(false)
        var discarded = false
        var played = false
        compose.setContent {
            OtmgramTheme {
                RecordingPreview(22, false, { played = true }, { confirm.value = true }, {})
                if (confirm.value) DiscardRecording({ confirm.value = false }, { discarded = true; confirm.value = false })
            }
        }
        val trash = compose.onNodeWithContentDescription("Discard recording")
        val play = compose.onNodeWithContentDescription("Play recording")
        assertTrue(trash.fetchSemanticsNode().boundsInRoot.right < play.fetchSemanticsNode().boundsInRoot.left)
        trash.performClick()
        compose.onNodeWithText("Discard this recording?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        play.performClick()
        compose.runOnIdle { assertTrue(played && !discarded) }
        trash.performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.runOnIdle { assertTrue(discarded) }
    }
}
