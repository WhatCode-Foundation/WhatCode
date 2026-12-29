package com.whatcode.actions

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.lsp.Json
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Makes or changes one action, as blocks or as JSON. Both edit the same draft: the action's JSON form held as maps
 * and lists, which [ActionFormat] checks before anything is saved.
 */
class ActionEditorActivity : SettingsPage("Action") {

    private var draft: MutableMap<String, Any?> = blank()
    private var start = ""
    private var json: String? = null
    private var jsonField: EditText? = null
    private var leaving = false

    override val pageTitle: String get() = getString(R.string.action_title)

    override fun onPrepare() {
        val original = intent.getStringExtra(EXTRA_NAME)
        original?.let { Actions.of(this).get(it) }?.let { draft = mutable(ActionFormat.toMap(it)) }
        intent.getStringExtra(EXTRA_TEMPLATE)?.let { draft = mutable(ActionFormat.toMap(ActionFormat.parse(it))) }
        start = Json.write(draft)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = savedInstanceState?.getString(STATE_DRAFT) ?: return
        draft = mutable(Json.parse(saved) as Map<*, *>)
        json = savedInstanceState.getString(STATE_JSON)
        rebuild()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_DRAFT, Json.write(draft))
        jsonField?.let { outState.putString(STATE_JSON, it.text.toString()) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = finish()

    override fun finish() {
        val changed = Json.write(draft) != start || jsonField?.let { it.text.toString() != json } == true
        if (leaving || !changed) return super.finish()
        GitUi.confirm(this, getString(R.string.action_discard), "", getString(R.string.action_discard_yes), true) {
            leaving = true
            finish()
        }
    }

    override fun render() {
        content.removeAllViews()
        jsonField = null
        val text = json
        add(wide(getString(if (text == null) R.string.action_show_json else R.string.action_show_blocks)) { switchView() })
        if (text == null) renderBlocks() else renderJson(text)
        add(wide(getString(R.string.action_describe)) { describe() })
        add(wide(getString(R.string.action_test)) { test() })
        add(button(getString(R.string.common_save), true) { save() })
    }

    private fun add(view: android.view.View) = content.addView(
        view,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) },
    )

    private fun renderJson(text: String) {
        val field = EditText(this).apply {
            setText(text)
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 13f
            setTextColor(colorText)
            gravity = Gravity.TOP
            minLines = 12
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        jsonField = field
        add(field)
    }

    /** Takes the JSON field into the draft; false, with the reason shown, when it is not a valid action. */
    private fun takeJson(): Boolean {
        val field = jsonField ?: return true
        return try {
            draft = mutable(ActionFormat.toMap(ActionFormat.parse(field.text.toString())))
            true
        } catch (e: ActionFormat.Invalid) {
            GitUi.toast(this, e.message.orEmpty())
            false
        }
    }

    private fun switchView() {
        if (json == null) {
            json = Json.write(draft)
        } else {
            if (!takeJson()) return
            json = null
        }
        render()
    }

    private fun renderBlocks() {
        val name = draft["name"]?.toString().orEmpty()
        add(wide(getString(R.string.action_name, name)) {
            ask(getString(R.string.action_name_hint), name) { draft["name"] = it.trim() }
        })
        add(sectionTitle(getString(R.string.action_when)))
        triggers(list(draft, "triggers"))
        add(sectionTitle(getString(R.string.action_do)))
        blocks(list(draft, "steps"), 0)
    }

    private fun triggers(triggers: MutableList<Any?>) {
        triggers.forEachIndexed { i, entry ->
            val trigger = map(entry)
            val rest = trigger.filterKeys { it != "type" }.entries.joinToString { "${it.key} ${it.value}" }
            block("${trigger["type"]}: $rest", 0) {
                GitUi.choose(this, null, listOf(getString(R.string.action_delete))) {
                    triggers.removeAt(i)
                    render()
                }
            }
        }
        block(getString(R.string.action_add_trigger), 0) {
            val types = ActionCatalog.TRIGGERS.map { it.first }
            GitUi.choose(this, getString(R.string.action_add_trigger), types.map { getString(ActionCatalog.label(it)) }) { pick ->
                val (type, keys) = ActionCatalog.TRIGGERS[pick]
                form(getString(ActionCatalog.label(type)), keys) { values ->
                    triggers.add(LinkedHashMap<String, Any?>().apply {
                        put("type", type)
                        putAll(values.filterValues { it.isNotEmpty() })
                    })
                    render()
                }
            }
        }
    }

    /** One text field for each of [keys], with what each may hold as its hint. */
    private fun form(title: String, keys: List<Pair<String, Int>>, start: Map<*, *> = emptyMap<String, String>(), done: (Map<String, String>) -> Unit) {
        if (keys.isEmpty()) return done(emptyMap())
        val fields = keys.map { Triple(getString(it.second), start[it.first]?.toString().orEmpty(), false) }
        GitUi.ask(this, title, fields, getString(R.string.common_save)) { got ->
            done(keys.indices.associate { keys[it].first to got[it].trim() })
        }
    }

    private fun phoneStep(put: (String, Map<String, String>, String) -> Unit) {
        val tools = ActionCatalog.TOOLS
        GitUi.choose(this, getString(R.string.action_step_phone), tools.map { getString(ActionCatalog.label(it.first)) }) { pick ->
            val (tool, keys) = tools[pick]
            form(getString(ActionCatalog.label(tool)), keys + ("into" to R.string.action_into_hint)) { values ->
                put(tool, values.filterKeys { it != "into" }, values["into"].orEmpty())
            }
        }
    }

    private fun blocks(steps: MutableList<Any?>, depth: Int) {
        steps.forEachIndexed { index, entry ->
            val step = map(entry)
            block(ActionBlocks.describe(step), depth) { options(steps, index) }
            when {
                "if" in step -> {
                    blocks(list(step, "then"), depth + 1)
                    val others = list(step, "elif")
                    others.forEachIndexed { i, other ->
                        val branch = map(other)
                        block(getString(R.string.action_else_if, ActionBlocks.condition(branch["if"])), depth) {
                            GitUi.choose(this, null, listOf(getString(R.string.action_edit), getString(R.string.action_delete))) { pick ->
                                if (pick == 1) {
                                    others.removeAt(i)
                                    render()
                                } else editCondition { branch["if"] = it }
                            }
                        }
                        blocks(list(branch, "then"), depth + 1)
                    }
                    block(getString(R.string.action_add_else_if), depth) {
                        editCondition { others.add(mutableMapOf<String, Any?>("if" to it, "then" to mutableListOf<Any?>())) }
                    }
                    block(getString(R.string.action_else), depth, null)
                    blocks(list(step, "else"), depth + 1)
                }
                "repeat" in step || "while" in step -> blocks(list(step, "steps"), depth + 1)
            }
        }
        block(getString(R.string.action_add_step), depth) { addStep(steps) }
    }

    private fun block(label: String, depth: Int, tap: (() -> Unit)?) {
        val view = wide(label) { tap?.invoke() }
        view.isEnabled = tap != null
        view.minHeight = dp(44)
        content.addView(
            view,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
                leftMargin = dp(16) * depth.coerceAtMost(6)
            },
        )
    }

    private fun options(steps: MutableList<Any?>, index: Int) {
        val labels = listOf(R.string.action_edit, R.string.action_up, R.string.action_down, R.string.action_delete).map { getString(it) }
        GitUi.choose(this, null, labels) { pick ->
            when (pick) {
                0 -> edit(map(steps[index]))
                1 -> if (index > 0) steps.add(index - 1, steps.removeAt(index))
                2 -> if (index < steps.size - 1) steps.add(index + 1, steps.removeAt(index))
                else -> steps.removeAt(index)
            }
            if (pick != 0) render()
        }
    }

    private fun addStep(steps: MutableList<Any?>) {
        val labels = listOf(
            R.string.action_step_ask, R.string.action_step_if, R.string.action_step_repeat, R.string.action_step_while,
            R.string.action_step_wait, R.string.action_step_set, R.string.action_step_run, R.string.action_step_stop,
            R.string.action_step_phone,
        ).map { getString(it) }
        GitUi.choose(this, getString(R.string.action_add_step), labels) { pick ->
            fun put(vararg pairs: Pair<String, Any?>) {
                steps.add(mutableMapOf(*pairs))
                render()
            }
            when (pick) {
                0 -> ask(getString(R.string.action_request_hint), "") { put("do" to "ask", "args" to mutableMapOf<String, Any?>("request" to it)) }
                1 -> editCondition { put("if" to it, "then" to mutableListOf<Any?>(), "elif" to mutableListOf<Any?>(), "else" to mutableListOf<Any?>()) }
                2 -> number(R.string.action_times, TIMES) { put("repeat" to it, "steps" to mutableListOf<Any?>()) }
                3 -> editCondition { put("while" to it, "steps" to mutableListOf<Any?>()) }
                4 -> number(R.string.action_seconds, SECONDS) { put("wait" to it) }
                5 -> askTwo(R.string.action_variable_hint, "", R.string.action_value_hint, "") { a, b -> put("set" to a.trim(), "to" to b) }
                6 -> chooseAction { put("run" to it) }
                7 -> put("stop" to true)
                else -> phoneStep { tool, args, into ->
                    put("do" to tool, "args" to LinkedHashMap<String, Any?>(args), "into" to into)
                }
            }
        }
    }

    private fun edit(step: MutableMap<String, Any?>) {
        fun change(key: String, value: Any?) {
            step[key] = value
            render()
        }
        when {
            "do" in step -> {
                val args = map(step["args"])
                val tool = step["do"].toString()
                val keys = if (tool == "ask") listOf("request" to R.string.action_request_hint) else ActionCatalog.TOOLS.firstOrNull { it.first == tool }?.second
                    ?: return GitUi.toast(this, getString(R.string.action_edit_as_json))
                form(getString(ActionCatalog.label(tool)), keys, args) { values -> change("args", LinkedHashMap<String, Any?>(values)) }
            }
            "if" in step -> editCondition { change("if", it) }
            "while" in step -> editCondition { change("while", it) }
            "repeat" in step -> number(R.string.action_times, TIMES) { change("repeat", it) }
            "wait" in step -> number(R.string.action_seconds, SECONDS) { change("wait", it) }
            "set" in step -> askTwo(R.string.action_variable_hint, step["set"]?.toString().orEmpty(), R.string.action_value_hint, step["to"]?.toString().orEmpty()) { a, b ->
                step["set"] = a.trim()
                change("to", b)
            }
            "run" in step -> chooseAction { change("run", it) }
        }
    }

    /** One comparison or one question for the AI. Joined conditions (all, any, not) are written in the JSON view. */
    private fun editCondition(done: (MutableMap<String, Any?>) -> Unit) {
        val kinds = listOf(getString(R.string.action_compare), getString(R.string.action_ask_ai))
        GitUi.choose(this, getString(R.string.action_condition), kinds) { pick ->
            if (pick == 1) {
                ask(getString(R.string.action_question_hint), "") { done(mutableMapOf<String, Any?>("ai" to it)) }
            } else {
                ask(getString(R.string.action_left_hint), "") { left ->
                    GitUi.choose(this, left, ActionFormat.OPERATORS) { op ->
                        val operator = ActionFormat.OPERATORS[op]
                        fun finishWith(right: String) {
                            done(mutableMapOf<String, Any?>("left" to left, "op" to operator, "right" to right))
                            render()
                        }
                        if (operator == "empty") finishWith("") else ask(getString(R.string.action_value_hint), "") { finishWith(it) }
                    }
                }
            }
        }
    }

    /** A preset list, with "Custom…" for any other value. */
    private fun number(title: Int, presets: List<String>, done: (String) -> Unit) {
        val labels = presets + getString(R.string.action_custom)
        GitUi.choose(this, getString(title), labels) { pick ->
            if (pick < presets.size) done(presets[pick]) else ask(getString(title), "") { done(it.trim()) }
        }
    }

    private fun chooseAction(done: (String) -> Unit) {
        val names = Actions.of(this).all().map { it.name }.filter { !it.equals(draft["name"]?.toString(), ignoreCase = true) }
        if (names.isEmpty()) return GitUi.toast(this, getString(R.string.action_no_others))
        GitUi.choose(this, getString(R.string.action_step_run), names) { done(names[it]) }
    }

    private fun ask(hint: String, start: String, done: (String) -> Unit) {
        GitUi.ask(this, hint, listOf(Triple(hint, start, false)), getString(R.string.common_save)) {
            done(it[0])
            render()
        }
    }

    private fun askTwo(first: Int, one: String, second: Int, two: String, done: (String, String) -> Unit) {
        val fields = listOf(Triple(getString(first), one, false), Triple(getString(second), two, false))
        GitUi.ask(this, getString(R.string.action_step_set), fields, getString(R.string.common_save)) {
            done(it[0], it[1])
            render()
        }
    }

    private fun describe() {
        if (!takeJson()) return
        GitUi.ask(this, getString(R.string.action_describe), listOf(Triple(getString(R.string.action_describe_hint), "", false)), getString(R.string.common_save), multiline = true) {
            val wanted = it[0].trim()
            if (wanted.isEmpty()) return@ask
            GitUi.toast(this, getString(R.string.action_writing))
            val now = Json.write(draft)
            val app = applicationContext
            Thread {
                val made = runCatching { ActionIdeas.read(ActionWords.model(app, ActionIdeas.PROMPT, "The action now: $now\n\nWhat is wanted: $wanted")) }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    made.onSuccess { action ->
                        draft = mutable(ActionFormat.toMap(action))
                        json = null
                        render()
                    }.onFailure { e -> GitUi.toast(this, e.message.orEmpty()) }
                }
            }.start()
        }
    }

    /** Runs the draft as it is, asking before each block. */
    private fun test() {
        if (!takeJson()) return
        val action = try {
            ActionFormat.read(draft)
        } catch (e: ActionFormat.Invalid) {
            return GitUi.toast(this, e.message.orEmpty())
        }
        ActionEngine.start(this, action, before = { label -> goOn(label) })
    }

    /** Called on the run's thread; waits for the person's answer. */
    private fun goOn(label: String): Boolean {
        val latch = CountDownLatch(1)
        var go = false
        runOnUiThread {
            if (isDestroyed || isFinishing) return@runOnUiThread latch.countDown()
            val dialog = AppTheme.dialogBuilder(this)
                .setTitle(R.string.action_next)
                .setMessage(label)
                .setPositiveButton(R.string.action_step_on) { _, _ -> go = true }
                .setNegativeButton(R.string.action_stop, null)
                .setOnDismissListener { latch.countDown() }
                .show()
            AppTheme.styleDialog(dialog, this)
        }
        // A screen that goes away without answering ends the test.
        return latch.await(10, TimeUnit.MINUTES) && go
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        ActionAlarms.sync(this)
        finish()
    }

    private fun save() {
        if (!takeJson()) return
        val action = try {
            ActionFormat.read(draft)
        } catch (e: ActionFormat.Invalid) {
            return GitUi.toast(this, e.message.orEmpty())
        }
        val store = Actions.of(this)
        val original = intent.getStringExtra(EXTRA_NAME)
        val renamed = original != null && !original.equals(action.name, ignoreCase = true)
        if ((original == null || renamed) && store.get(action.name) != null) {
            return GitUi.toast(this, getString(R.string.action_name_taken))
        }
        GitUi.confirm(this, getString(R.string.action_approve), ActionBlocks.outline(action), getString(R.string.action_approve_yes)) {
            store.save(action, approve = true)
            if (renamed) store.delete(original!!)
            ActionAlarms.sync(this)
            leaving = true
            if (action.triggers.any { it.type == "bluetooth" } && !ActionListenerService.bluetoothAllowed(this)) {
                requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 1)
            } else finish()
        }
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_TEMPLATE = "template"
        private const val STATE_DRAFT = "draft"
        private const val STATE_JSON = "json"
        private val TIMES = listOf("2", "3", "5", "10")
        private val SECONDS = listOf("1", "5", "30", "60", "300")

        /** Opens the action of that [name], or a new one when it is null. */
        fun open(context: Context, name: String?) =
            context.startActivity(Intent(context, ActionEditorActivity::class.java).putExtra(EXTRA_NAME, name))

        /** Opens a new action that starts as [template]. It is saved and approved like any other. */
        fun fromTemplate(context: Context, template: String) =
            context.startActivity(Intent(context, ActionEditorActivity::class.java).putExtra(EXTRA_TEMPLATE, template))

        private fun blank(): MutableMap<String, Any?> =
            mutableMapOf("name" to "", "triggers" to mutableListOf<Any?>(), "steps" to mutableListOf<Any?>())

        /** A copy that can be changed in place. */
        private fun mutable(source: Map<*, *>): MutableMap<String, Any?> =
            source.entries.associateTo(LinkedHashMap()) { it.key.toString() to copy(it.value) }

        private fun copy(value: Any?): Any? = when (value) {
            is Map<*, *> -> mutable(value)
            is List<*> -> value.mapTo(ArrayList<Any?>()) { copy(it) }
            else -> value
        }

        @Suppress("UNCHECKED_CAST")
        private fun map(value: Any?): MutableMap<String, Any?> = value as? MutableMap<String, Any?> ?: LinkedHashMap()

        /** The list under [key], made when it is not there. */
        @Suppress("UNCHECKED_CAST")
        private fun list(of: MutableMap<String, Any?>, key: String): MutableList<Any?> =
            of[key] as? MutableList<Any?> ?: ArrayList<Any?>().also { of[key] = it }
    }
}
