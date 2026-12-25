package dev.otmgram

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import java.util.UUID

/**
 * Any app can start [MainActivity] and put extras on the intent. The app's own notifications
 * and widget tiles sign theirs with this installation's key, and only a signed one opens a chat.
 */
internal object LaunchKey {
    private const val EXTRA = "dev.otmgram.extra.LAUNCH_KEY"

    @Volatile
    private var cached: String? = null

    private fun of(context: Context): String = cached ?: synchronized(this) {
        cached ?: run {
            val store = context.applicationContext.getSharedPreferences("launch", Context.MODE_PRIVATE)
            store.getString("key", null) ?: UUID.randomUUID().toString().also { key -> store.edit { putString("key", key) } }
        }.also { cached = it }
    }

    fun sign(context: Context, intent: Intent): Intent = intent.putExtra(EXTRA, of(context))

    fun signed(context: Context, intent: Intent): Boolean = intent.getStringExtra(EXTRA) == of(context)
}
