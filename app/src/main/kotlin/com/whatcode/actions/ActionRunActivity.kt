package com.whatcode.actions

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.whatcode.R

/** What a home screen button of an action opens: it starts the action and goes away. */
class ActionRunActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Tools.blocks(this, Tool.ASSISTANT)) return
        val name = intent.data?.schemeSpecificPart.orEmpty()
        val action = Actions.of(this).approved(name)
        if (action != null) ActionEngine.start(this, action)
        else Toast.makeText(this, R.string.action_needs_approval, Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        fun pin(context: Context, name: String) {
            val shortcuts = context.getSystemService(ShortcutManager::class.java)
            if (!shortcuts.isRequestPinShortcutSupported) {
                return Toast.makeText(context, R.string.action_no_shortcut, Toast.LENGTH_LONG).show()
            }
            val open = Intent(context, ActionRunActivity::class.java).setAction(Intent.ACTION_VIEW)
                .setData(Uri.fromParts("action", name, null))
            val info = ShortcutInfo.Builder(context, "action:" + name.lowercase())
                .setShortLabel(name)
                .setIcon(Icon.createWithResource(context, context.applicationInfo.icon))
                .setIntent(open)
                .build()
            shortcuts.requestPinShortcut(info, null)
        }
    }
}
