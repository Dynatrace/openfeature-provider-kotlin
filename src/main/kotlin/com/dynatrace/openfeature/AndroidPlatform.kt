package com.dynatrace.openfeature

import android.content.Context
import java.util.UUID

internal fun sharedPreferencesAnonymousId(context: Context): () -> String =
    {
        val prefs = context.getSharedPreferences("com.dynatrace.openfeature", Context.MODE_PRIVATE)
        prefs.getString("anonymousId", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("anonymousId", it).apply() }
    }
