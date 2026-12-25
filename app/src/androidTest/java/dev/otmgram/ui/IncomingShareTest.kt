package dev.otmgram.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingShareTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aListWithEmptySlotsIsReadWithoutThem() {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf<Uri?>(null, null))
            .putExtra(Intent.EXTRA_TEXT, "Notes")
        assertEquals(IncomingShare("Notes", emptyList()), context.incomingShare(intent))
        assertNull(context.incomingShare(Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf<Uri?>(null))))
    }

    @Test
    fun filesTheSenderGaveNoAccessToAreRefusedButStillCountAsAShare() {
        val intent = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, "content://missing.example/item".toUri())
        assertNull(context.incomingShare(intent))
        assertTrue(intent.isShare())
        assertNull(context.incomingShare(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, "file:///sdcard/a.jpg".toUri())))
        assertNull(context.incomingShare(Intent(Intent.ACTION_MAIN)))
    }
}
