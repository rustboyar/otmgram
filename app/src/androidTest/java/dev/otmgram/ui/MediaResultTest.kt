package dev.otmgram.ui

import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaResultTest {
    @Test
    fun viewerResultIsConsumedOnceAndLeavesTheLaunchArgumentAlone() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            runBlocking {
                for (launchAction in listOf(null, "forward")) {
                    val handle = SavedStateHandle(mapOf("viewerAction" to launchAction))
                    val received = mutableListOf<Pair<Long, String>>()
                    fun collect() = launch(start = CoroutineStart.UNDISPATCHED) {
                        handle.collectViewerActions { id, action -> received += id to action }
                    }
                    // Collect on entry, return from media while the chat is off screen, then resume twice.
                    collect().cancel()
                    assertEquals(emptyList<Pair<Long, String>>(), received)
                    val messageId = 9000000000L
                    handle.returnViewerAction(messageId, "reply")
                    collect().cancel()
                    collect().cancel()
                    assertEquals(listOf(messageId to "reply"), received)
                    assertEquals(launchAction, handle.get<String>("viewerAction"))
                }
            }
        }
    }
}
