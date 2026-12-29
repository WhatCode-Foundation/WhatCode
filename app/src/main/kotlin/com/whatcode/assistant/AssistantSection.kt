package com.whatcode.assistant

import com.whatcode.ui.ui
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.actions.ActionAccess
import com.whatcode.actions.ActionBlocks
import com.whatcode.actions.ActionEditorActivity
import com.whatcode.actions.ActionAlarms
import com.whatcode.actions.ActionEngine
import com.whatcode.actions.ActionFormat
import com.whatcode.actions.ActionIdeas
import com.whatcode.actions.ActionRunActivity
import com.whatcode.actions.ActionSetupActivity
import com.whatcode.actions.Actions
import com.whatcode.git.GitUi
import com.whatcode.settings.AssistantActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/** The Assistant screen: today, to-dos, notes, websites, routines and what is saved about the person. */
class AssistantSection(private val activity: Activity, private val onMenu: () -> Unit) {

    private enum class Tab(val label: Int) {
        TODAY(R.string.personal_today), CHATS(R.string.asst_chats), TODOS(R.string.personal_todos), NOTES(R.string.personal_notes),
        SITES(R.string.personal_sites), ROUTINES(R.string.personal_routines), ABOUT(R.string.personal_about)
    }

    private var tab = Tab.TODAY
    private var strip: HorizontalScrollView? = null
    private val palette get() = AppTheme.palette(activity)
    private val store get() = PersonalStore.of(activity)
    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()

    val view = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    init {
        // The action editor is a screen of its own, so the list is drawn again on the way back.
        view.viewTreeObserver.addOnWindowFocusChangeListener { focused -> if (focused && tab == Tab.ROUTINES) render() }
    }

    fun show() {
        Reminders.sync(activity)
        render()
    }

    private fun words(text: String, size: Float = 15f, color: Int = palette.text) = TextView(activity).apply {
        this.text = context.ui(text)
        textSize = size
        setTextColor(color)
    }

    private fun button(label: String, primary: Boolean = false, run: () -> Unit) = Button(activity).apply {
        text = context.ui(label)
        AppTheme.button(activity, this, palette, primary)
        setOnClickListener { run() }
    }

    private fun card(title: String, detail: String, tap: () -> Unit, hold: (() -> Unit)?) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = AppTheme.card(activity, palette)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(words(title, 16f))
        if (detail.isNotEmpty()) addView(words(detail, 13f, palette.muted))
        setOnClickListener { tap() }
        if (hold != null) {
            setOnLongClickListener {
                hold()
                true
            }
        }
    }

    private fun LinearLayout.put(child: View) = addView(child, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

    private fun chip(label: String, selected: Boolean, run: () -> Unit) = button(label, selected, run).apply {
        background = AppTheme.pressable(activity, if (selected) palette.accent else palette.surface, palette.ripple, 22f, if (selected) null else palette.outline)
        isSelected = selected
    }

    private fun render() {
        // The strip is built again on every tap, so where it was scrolled to is carried over.
        val scrolled = strip?.scrollX ?: 0
        view.removeAllViews()
        view.setBackgroundColor(palette.background)
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            addView(Icons.button(activity, Icon.MENU, activity.getString(R.string.personal_menu), palette.text) { onMenu() }, LinearLayout.LayoutParams(dp(52), dp(52)))
            addView(words(activity.getString(R.string.personal_title), 18f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(Icons.button(activity, Icon.SETTINGS, activity.getString(R.string.personal_settings), palette.muted) {
                activity.startActivity(Intent(activity, AssistantActivity::class.java))
            }, LinearLayout.LayoutParams(dp(52), dp(52)))
        }
        view.addView(bar, LinearLayout.LayoutParams(-1, -2))
        val tabs = LinearLayout(activity)
        for (entry in Tab.values()) {
            tabs.addView(chip(activity.getString(entry.label), entry == tab) {
                tab = entry
                render()
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        val row = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(12), dp(10), dp(4), dp(10))
            addView(tabs)
        }
        strip = row
        view.addView(row, LinearLayout.LayoutParams(-1, -2))
        row.post { row.scrollTo(scrolled, 0) }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(24))
        }
        fill(body)
        view.addView(ScrollView(activity).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun fill(body: LinearLayout) {
        when (tab) {
            Tab.TODAY -> {
                body.put(words(PersonalTools.summary(activity), 16f).apply {
                    background = AppTheme.card(activity, palette)
                    setPadding(dp(16), dp(16), dp(16), dp(16))
                })
                body.put(button(activity.getString(R.string.personal_add_todo), true) { addTodo() })
                if (!Reminders.allowed(activity)) body.put(card(activity.getString(R.string.personal_allow_notifications), "", {
                    if (android.os.Build.VERSION.SDK_INT >= 33) activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7420)
                }, null))
                if (!Reminders.exact(activity)) body.put(card(activity.getString(R.string.personal_allow_exact), "", {
                    if (android.os.Build.VERSION.SDK_INT >= 31) open(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                }, null))
                body.put(card(activity.getString(R.string.personal_app_info), activity.getString(R.string.personal_reminder_note), {
                    open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                }, null))
            }
            Tab.CHATS -> {
                val chats = ChatStore.of(activity).chats()
                if (chats.isEmpty()) body.put(words(activity.getString(R.string.asst_chats_none), 14f, palette.muted))
                for (chat in chats) {
                    body.put(card(chat.title, android.text.format.DateUtils.getRelativeTimeSpanString(activity, chat.updated).toString(), {
                        ChatViews.open(activity, chat) { render() }
                    }, {
                        confirm(chat.title) { ChatStore.of(activity).delete(chat.id) }
                    }))
                }
            }
            Tab.TODOS -> {
                body.put(button(activity.getString(R.string.personal_add_todo), true) { addTodo() })
                val list = TodoViews.list(activity, palette) { todo ->
                    confirm(todo.text) {
                        Reminders.cancel(activity, todo.id)
                        store.deleteTodo(todo.id)
                    }
                }
                list.background = AppTheme.card(activity, palette)
                list.setPadding(dp(12), dp(8), dp(12), dp(8))
                body.put(list)
                body.put(words(activity.getString(R.string.personal_hold), 13f, palette.muted))
            }
            Tab.NOTES -> entries(body, PersonalStore.Kind.NOTES, R.string.personal_add_note, listOf(R.string.personal_note_hint))
            Tab.SITES -> entries(body, PersonalStore.Kind.SITES, R.string.personal_add_site, listOf(R.string.personal_triggers_hint, R.string.personal_target_hint))
            Tab.ROUTINES -> actions(body)
            Tab.ABOUT -> {
                body.put(button(activity.getString(R.string.personal_export)) { PersonalTransferActivity.open(activity, false) })
                body.put(button(activity.getString(R.string.personal_import)) { PersonalTransferActivity.open(activity, true) })
                body.put(words(activity.getString(R.string.personal_about_note), 13f, palette.muted))
                entries(body, PersonalStore.Kind.FACTS, R.string.personal_add_fact, listOf(R.string.personal_fact_hint))
            }
        }
    }

    private fun actions(body: LinearLayout) {
        val actions = Actions.of(activity)
        body.put(button(activity.getString(R.string.action_add), true) { ActionEditorActivity.open(activity, null) })
        ActionAlarms.sync(activity)
        val triggers = actions.all().flatMap { it.triggers }.map { it.type }.toSet()
        if ("notification" in triggers && activity.packageName !in Settings.Secure.getString(activity.contentResolver, "enabled_notification_listeners").orEmpty()
        ) {
            body.put(card(activity.getString(R.string.action_allow_notifications), "", {
                runCatching { activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }, null))
        }
        if (ActionAccess.running == null && ("app" in triggers || actions.all().any { ActionBlocks.usesTools(it, setOf("tap", "type", "press")) })) {
            body.put(card(activity.getString(R.string.action_allow_access), activity.getString(R.string.action_access_about), {
                runCatching { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }, null))
        }
        body.put(button(activity.getString(R.string.action_templates)) {
            val templates = ActionIdeas.TEMPLATES
            GitUi.choose(activity, activity.getString(R.string.action_templates), templates.map { activity.getString(it.first) }) {
                ActionEditorActivity.fromTemplate(activity, templates[it].second)
            }
        })
        body.put(button(activity.getString(R.string.action_import)) { importAction() })
        body.put(button(activity.getString(R.string.action_history)) { history() })
        for (action in actions.all()) {
            val detail = if (actions.approved(action.name) == null) activity.getString(R.string.action_needs_approval) else ActionBlocks.outline(action)
            body.put(card(action.name, detail, { ActionEditorActivity.open(activity, action.name) }, {
                menu(action.name)
            }))
        }
        body.put(words(activity.getString(R.string.personal_hold), 13f, palette.muted))
    }

    private fun menu(name: String) {
        val labels = listOf(R.string.action_run, R.string.action_pin, R.string.action_stop, R.string.action_share, R.string.personal_delete).map { activity.getString(it) }
        GitUi.choose(activity, name, labels) { pick ->
            when (pick) {
                0 -> Actions.of(activity).approved(name)?.let { ActionSetupActivity.run(activity, it) }
                    ?: GitUi.toast(activity, activity.getString(R.string.action_needs_approval))
                1 -> ActionRunActivity.pin(activity, name)
                2 -> ActionEngine.stop(name)
                3 -> Actions.of(activity).get(name)?.let {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ActionFormat.write(it))
                    activity.startActivity(Intent.createChooser(send, name))
                }
                else -> confirm(name) {
                    Actions.of(activity).delete(name)
                    ActionAlarms.sync(activity)
                }
            }
        }
    }

    private fun importAction() {
        val clip = activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip
        val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        val field = Triple(activity.getString(R.string.action_import_hint), if (pasted.startsWith("{")) pasted else "", false)
        GitUi.ask(activity, activity.getString(R.string.action_import), listOf(field), activity.getString(R.string.common_save), multiline = true) {
            runCatching { ActionFormat.parse(it[0]) }
                .onSuccess { action -> ActionEditorActivity.fromTemplate(activity, ActionFormat.write(action)) }
                .onFailure { e -> GitUi.toast(activity, e.message.orEmpty()) }
        }
    }

    private fun history() {
        val runs = Actions.of(activity).runs()
        if (runs.isEmpty()) return GitUi.toast(activity, activity.getString(R.string.action_no_runs))
        val labels = runs.map { (if (it.ok) "\u2713 " else "\u2717 ") + it.action + " · " + android.text.format.DateUtils.getRelativeTimeSpanString(activity, it.time) }
        GitUi.choose(activity, activity.getString(R.string.action_history), labels) { i ->
            GitUi.confirm(activity, runs[i].action, runs[i].log.joinToString("\n"), activity.getString(android.R.string.ok)) {}
        }
    }

    private fun open(action: String) {
        val intent = Intent(action, Uri.parse("package:" + activity.packageName))
        runCatching { activity.startActivity(intent) }
    }

    private fun confirm(name: String, delete: () -> Unit) {
        GitUi.confirm(activity, activity.getString(R.string.personal_delete), name, activity.getString(R.string.personal_delete), true) {
            delete()
            render()
        }
    }

    private fun entries(body: LinearLayout, kind: PersonalStore.Kind, add: Int, hints: List<Int>) {
        body.put(button(activity.getString(add), true) {
            val fields = hints.map { Triple(activity.getString(it), "", false) }
            GitUi.ask(activity, activity.getString(add), fields, activity.getString(R.string.common_save)) { v ->
                val first = v[0].trim()
                val value = v.last().trim()
                if (first.isNotEmpty() && value.isNotEmpty()) {
                    if (kind == PersonalStore.Kind.SITES) store.add(kind, first.take(200), Personal.target(value))
                    else store.add(kind, first.take(60), value)
                    render()
                }
            }
        })
        for (entry in store.list(kind)) {
            val title = if (hints.size == 1) entry.value else entry.name
            val detail = if (hints.size == 1) "" else entry.value
            body.put(card(title, detail, {
                if (kind == PersonalStore.Kind.SITES) runCatching { PersonalTools.open(activity, entry) }.onFailure { GitUi.toast(activity, it.message.orEmpty()) }
            }, {
                if (kind == PersonalStore.Kind.SITES) editOrDelete(entry) else confirm(title) { store.delete(kind, entry.id) }
            }))
        }
        body.put(words(activity.getString(if (kind == PersonalStore.Kind.SITES) R.string.personal_hold_edit else R.string.personal_hold), 13f, palette.muted))
    }

    private fun editOrDelete(entry: PersonalStore.Entry) {
        val choices = arrayOf(activity.getString(R.string.personal_edit), activity.getString(R.string.personal_delete))
        val dialog = com.whatcode.ui.AppTheme.dialogBuilder(activity)
            .setTitle(entry.name)
            .setItems(choices) { _, which ->
                if (which == 1) confirm(entry.name) { store.delete(PersonalStore.Kind.SITES, entry.id) }
                else {
                    val fields = listOf(
                        Triple(activity.getString(R.string.personal_triggers_hint), entry.name, false),
                        Triple(activity.getString(R.string.personal_target_hint), entry.value, false),
                    )
                    GitUi.ask(activity, activity.getString(R.string.personal_edit), fields, activity.getString(R.string.common_save)) { v ->
                        val names = v[0].trim()
                        val value = v[1].trim()
                        if (names.isNotEmpty() && value.isNotEmpty()) {
                            store.update(PersonalStore.Kind.SITES, entry.id, names.take(200), Personal.target(value))
                            render()
                        }
                    }
                }
            }
            .show()
        com.whatcode.ui.AppTheme.styleDialog(dialog, activity)
    }

    private fun addTodo() {
        val fields = listOf(
            Triple(activity.getString(R.string.personal_todo_hint), "", false),
            Triple(activity.getString(R.string.personal_time_hint), "", false),
            Triple(activity.getString(R.string.personal_repeat_hint), "", false),
        )
        GitUi.ask(activity, activity.getString(R.string.personal_add_todo), fields, activity.getString(R.string.common_save)) { v ->
            val text = v[0].trim()
            val time = v[1].trim()
            val due = if (time.isEmpty()) null else Personal.due(time, System.currentTimeMillis())
            if (time.isNotEmpty() && due == null) GitUi.toast(activity, activity.getString(R.string.personal_bad_time))
            else if (text.isNotEmpty()) {
                store.addTodo(text, due, Personal.repeat(v[2]))
                Reminders.sync(activity)
                if (due != null && !Reminders.allowed(activity) && android.os.Build.VERSION.SDK_INT >= 33) {
                    activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7420)
                }
                render()
            }
        }
    }
}
