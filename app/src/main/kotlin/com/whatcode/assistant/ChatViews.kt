package com.whatcode.assistant

import android.app.Activity
import android.content.Context
import android.text.format.DateUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.ui.AppTheme
import com.whatcode.ui.ui

/** Past chats as they show in the Assistant section and in both bubbles. */
object ChatViews {

    fun label(context: Context, chat: ChatStore.Past): String =
        chat.title + "\n" + DateUtils.getRelativeTimeSpanString(context, chat.updated)

    /** The turns as speech bubbles: the person's on the right. */
    fun transcript(context: Context, palette: AppTheme.Palette, turns: List<ChatLog.Turn>): LinearLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            for (turn in turns) {
                val words = TextView(context).apply {
                    text = context.ui(turn.text)
                    textSize = 14f
                    setTextColor(palette.text)
                    setTextIsSelectable(true)
                    background = AppTheme.rounded(context, if (turn.mine) palette.accentSoft else palette.key, 18f)
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                }
                addView(words, LinearLayout.LayoutParams(-2, -2).apply {
                    gravity = if (turn.mine) Gravity.END else Gravity.START
                    if (turn.mine) marginStart = dp(48) else marginEnd = dp(48)
                    bottomMargin = dp(8)
                })
                if (!turn.mine) addView(Speaker.button(context, words.text.toString()), LinearLayout.LayoutParams(-2, -2))
            }
        }
    }

    /** The list of past chats in a dialog; a tap opens one. */
    fun dialog(activity: Activity) {
        val store = ChatStore.of(activity)
        val chats = store.chats()
        if (chats.isEmpty()) return GitUi.toast(activity, activity.getString(R.string.asst_chats_none))
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(R.string.asst_chats)
            .setItems(chats.map { label(activity, it) }.toTypedArray()) { _, which -> open(activity, chats[which]) }
            .setNegativeButton(R.string.common_close, null)
            .show()
        AppTheme.styleDialog(dialog, activity)
    }

    /** One chat to read, with the choice to delete it; [deleted] runs after that. */
    fun open(activity: Activity, chat: ChatStore.Past, deleted: () -> Unit = {}) {
        val store = ChatStore.of(activity)
        val words = transcript(activity, AppTheme.palette(activity), store.turns(chat.id))
        val pad = GitUi.dp(activity, 16)
        words.setPadding(pad, pad, pad, 0)
        val scroll = ScrollView(activity).apply { addView(words) }
        val dialog = AppTheme.dialogBuilder(activity)
            .setTitle(chat.title)
            .setView(scroll)
            .setNegativeButton(R.string.common_close, null)
            .setNeutralButton(R.string.personal_delete) { _, _ ->
                store.delete(chat.id)
                deleted()
            }
            .show()
        AppTheme.styleDialog(dialog, activity)
    }
}
