package com.whatcode.assistant

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Paint
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** The to-do list as rows to tick, for the bubble inside and outside WhatCode and for the Assistant section. */
object TodoViews {

    fun list(context: Context, palette: AppTheme.Palette, remove: ((PersonalStore.Todo) -> Unit)? = null): LinearLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val store = PersonalStore.of(context)
        val out = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val todos = store.todos()
        if (todos.isEmpty()) {
            out.addView(TextView(context).apply {
                setText(R.string.personal_no_todos)
                setTextColor(palette.muted)
                textSize = 14f
                setPadding(0, dp(12), 0, dp(12))
            })
        }
        for (todo in todos) {
            val box = CheckBox(context).apply {
                text = todo.text + (todo.due?.let { "\n" + Personal.format(it) + if (todo.repeat.isEmpty()) "" else " · " + context.getString(if (todo.repeat == "daily") com.whatcode.R.string.personal_daily else com.whatcode.R.string.personal_weekly) } ?: "")
                textSize = 15f
                isChecked = todo.done
                buttonTintList = ColorStateList.valueOf(palette.accent)
                minHeight = dp(48)
                setPadding(dp(8), dp(6), dp(8), dp(6))
            }
            fun paint(done: Boolean) {
                box.setTextColor(if (done) palette.muted else palette.text)
                box.paintFlags = if (done) box.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else box.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            paint(todo.done)
            box.setOnCheckedChangeListener { _, checked ->
                store.setDone(todo.id, checked)
                Reminders.sync(context)
                paint(checked)
            }
            if (remove != null) {
                box.setOnLongClickListener {
                    remove(todo)
                    true
                }
            }
            out.addView(box, LinearLayout.LayoutParams(-1, -2))
        }
        return out
    }

    fun dialog(activity: Activity) {
        val palette = AppTheme.palette(activity)
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val scroll = ScrollView(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(list(activity, palette))
        }
        val shown = AppTheme.dialogBuilder(activity).setTitle(R.string.personal_todos).setView(scroll)
            .setPositiveButton(R.string.common_close, null).show()
        AppTheme.styleDialog(shown, activity)
    }
}
