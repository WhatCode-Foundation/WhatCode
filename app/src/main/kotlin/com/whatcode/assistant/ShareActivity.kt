package com.whatcode.assistant

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** "Share to WhatCode": saves shared text as a note or a to-do, and a shared link also as a website. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Tools.blocks(this, Tool.ASSISTANT)) return
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
        if (text.isNullOrEmpty()) return finish()
        val link = Regex("https?://\\S+").find(text)?.value
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val name = title.ifEmpty { link?.substringAfter("://")?.substringBefore('/')?.removePrefix("www.") ?: text.lineSequence().first() }
        val store = PersonalStore.of(this)
        val choices = mutableListOf<Pair<Int, () -> Unit>>(
            R.string.personal_as_note to { store.add(PersonalStore.Kind.NOTES, name.take(60), text) },
            R.string.personal_as_todo to { store.addTodo(text, null); Unit },
        )
        if (link != null) choices.add(R.string.personal_as_site to { store.add(PersonalStore.Kind.SITES, name.take(60), Personal.site(link) ?: link) })
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(R.string.personal_share_title)
            .setItems(choices.map { getString(it.first) }.toTypedArray()) { _, which ->
                choices[which].second()
                Toast.makeText(this, R.string.personal_saved, Toast.LENGTH_SHORT).show()
            }
            .setOnDismissListener { finish() }
            .show()
        AppTheme.styleDialog(dialog, this)
    }
}
