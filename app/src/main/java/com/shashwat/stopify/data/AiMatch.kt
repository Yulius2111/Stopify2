package com.shashwat.stopify.data

import android.content.Context

/** Penyimpanan jawaban AI Mode yang diterima. */
object AiMatch {
    @Volatile private var instance: AiMatchRules.Verdict? = null

    @Synchronized
    fun verdict(context: Context): AiMatchRules.Verdict = instance ?: run {
        val prefs = context.applicationContext.getSharedPreferences("ai_match", Context.MODE_PRIVATE)
        AiMatchRules.Verdict(object : AiMatchRules.Store {
            override fun get(id: String) = prefs.getString(id, null)?.split('\u0001')
                ?.takeIf { it.size == 2 }?.let { AiMatchRules.Answer(it[0], it[1]) }
            override fun put(id: String, answer: AiMatchRules.Answer) =
                prefs.edit().putString(id, answer.title + '\u0001' + answer.artist).apply()
            override fun remove(id: String) = prefs.edit().remove(id).apply()
        }).also { instance = it }
    }
}
