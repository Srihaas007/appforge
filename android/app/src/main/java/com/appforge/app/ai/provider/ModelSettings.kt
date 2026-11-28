package com.appforge.app.ai.provider

import android.content.Context

/** Settings → AI model: Auto (default; picked per request by complexity) or a pinned ChatGPT model. */
class ModelSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ai_model_settings", Context.MODE_PRIVATE)

    /** The pinned ChatGPT model slug, or null for Auto. */
    fun chatGptPinned(): String? = prefs.getString("chatgpt_pinned", null)

    fun setChatGptPinned(slug: String?) {
        prefs.edit().apply { if (slug == null) remove("chatgpt_pinned") else putString("chatgpt_pinned", slug) }.apply()
    }
}
