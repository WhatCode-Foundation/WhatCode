package com.whatcode.actions

import android.content.Context
import com.whatcode.assistant.AssistantClient
import com.whatcode.assistant.ChatMessage
import com.whatcode.assistant.Prepared
import com.whatcode.assistant.assistantSettings
import com.whatcode.hosting.HttpsHostHttp

/** One question to the model the person set up. */
object ActionWords {

    /** Blocks; never call it on the main thread. */
    fun model(context: Context, system: String, user: String): String {
        val settings = assistantSettings(context)
        settings.missing()?.let { error(it) }
        val wire = HttpsHostHttp(120_000, loopbackHttp = true)
        val messages = listOf(ChatMessage("system", system), ChatMessage("user", user))
        return AssistantClient(settings, wire).ask(Prepared("Actions", messages)).text.trim()
    }

    fun yes(answer: String): Boolean = answer.trim().lowercase().trimStart('"', '*').startsWith("yes")
}
