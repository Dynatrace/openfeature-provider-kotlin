package com.dynatrace.openfeature

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import java.util.UUID

/** Returns an unregister function. */
internal fun interface AppBackground {
    fun register(onBackground: () -> Unit): () -> Unit
}

internal object ProcessLifecycleBackground : AppBackground {
    override fun register(onBackground: () -> Unit): () -> Unit {
        val observer =
            object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) = onBackground()
            }
        // main thread only
        val main = Handler(Looper.getMainLooper())
        main.post { ProcessLifecycleOwner.get().lifecycle.addObserver(observer) }
        return { main.post { ProcessLifecycleOwner.get().lifecycle.removeObserver(observer) } }
    }
}

internal fun sharedPreferencesAnonymousId(context: Context): () -> String =
    {
        val prefs = context.getSharedPreferences("com.dynatrace.openfeature", Context.MODE_PRIVATE)
        prefs.getString("anonymousId", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("anonymousId", it).apply() }
    }
