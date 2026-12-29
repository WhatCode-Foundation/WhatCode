package com.whatcode.actions

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.EditText
import android.widget.LinearLayout
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.lsp.Json
import com.whatcode.ui.AppTheme
import com.whatcode.ui.SettingsPage
import com.whatcode.ui.ui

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
            GitUi.toast(this, ui(e.message.orEmpty()))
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
                val labels = listOf(getString(R.string.action_edit), getString(R.string.action_delete))
                GitUi.choose(this, null, labels) { pick ->
                    val type = trigger["type"].toString()
                    if (pick == 1) {
                        triggers.removeAt(i)
                        render()
                    } else {
                        val keys = ActionCatalog.TRIGGERS.firstOrNull { it.first == type }?.second.orEmpty()
                        form(getString(ActionCatalog.label(type)), keys, trigger) { values ->
                            triggers[i] = triggerOf(type, values)
                            render()
                        }
                    }
                }
            }
        }
        block(getString(R.string.action_add_trigger), 0) {
            val types = ActionCatalog.TRIGGERS.map { it.first }
            GitUi.choose(this, getString(R.string.action_add_trigger), types.map { getString(ActionCatalog.label(it)) }) { pick ->
                val (type, keys) = ActionCatalog.TRIGGERS[pick]
                form(getString(ActionCatalog.label(type)), keys) { values ->
                    triggers.add(triggerOf(type, values))
                    render()
                }
            }
        }
    }

    private fun triggerOf(type: String, values: Map<String, String>) = LinkedHashMap<String, Any?>().apply {
        put("type", type)
        putAll(values.filterValues { it.isNotEmpty() })
    }

    /** One row for each of [keys]: a drop-down of ready values with "Custom…", or a text field where there are none. */
    private fun form(title: String, keys: List<Pair<String, Int>>, start: Map<*, *> = emptyMap<String, String>(), done: (Map<String, String>) -> Unit) {
        if (keys.isEmpty()) return done(emptyMap())
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val values = keys.map<Pair<String, Int>, () -> String> { (key, hint) ->
            val old = start[key]?.toString().orEmpty()
            val field = EditText(this).apply {
                this.hint = getString(hint)
                setText(old)
                setTextColor(colorText)
                setHintTextColor(colorMuted)
            }
            val presets = ActionPresets.of(this, hint)
            column.addView(muted(getString(hint)))
            if (presets == null) {
                column.addView(field)
                return@map { field.text.toString().trim() }
            }
            val choices = if (old in presets || old.isEmpty()) presets else listOf(old) + presets
            val labels = choices.map { it.ifEmpty { getString(R.string.action_any) } } + getString(R.string.action_custom)
            val spinner = Spinner(this)
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
            spinner.setSelection(choices.indexOf(old).coerceAtLeast(0))
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                    field.visibility = if (position == choices.size) android.view.View.VISIBLE else android.view.View.GONE
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            column.addView(spinner)
            column.addView(field)
            return@map { choices.getOrNull(spinner.selectedItemPosition) ?: field.text.toString().trim() }
        }
        val dialog = AppTheme.dialogBuilder(this)
            .setTitle(title)
            .setView(android.widget.ScrollView(this).apply { addView(column) })
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.common_save) { _, _ -> done(keys.indices.associate { keys[it].first to values[it]() }) }
            .show()
        AppTheme.styleDialog(dialog, this)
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
            block(ui(ActionBlocks.describe(step)), depth) { options(steps, index) }
            when {
                "if" in step -> {
                    blocks(list(step, "then"), depth + 1)
                    val others = list(step, "elif")
                    others.forEachIndexed { i, other ->
                        val branch = map(other)
                        block(getString(R.string.action_else_if, ui(ActionBlocks.condition(branch["if"]))), depth) {
                            GitUi.choose(this, null, listOf(getString(R.string.action_edit), getString(R.string.action_delete))) { pick ->
                                if (pick == 1) {
                                    others.removeAt(i)
                                    render()
                                } else editCondition(branch["if"]) { branch["if"] = it }
                            }
                        }
                        blocks(list(branch, "then"), depth + 1)
                    }
                    block(getString(R.string.action_add_else_if), depth) {
                        editCondition(null) { others.add(mutableMapOf<String, Any?>("if" to it, "then" to mutableListOf<Any?>())) }
                    }
                    block(getString(R.string.action_else), depth, null)
                    blocks(list(step, "else"), depth + 1)
                }
                "repeat" in step || "while" in step || "each" in step -> blocks(list(step, "steps"), depth + 1)
                "try" in step -> {
                    blocks(list(step, "try"), depth + 1)
                    block(getString(R.string.action_if_fails), depth, null)
                    blocks(list(step, "catch"), depth + 1)
                }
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
            R.string.action_step_phone, R.string.action_step_calc, R.string.action_step_each, R.string.action_step_try,
            R.string.action_step_return, R.string.action_step_break, R.string.action_step_continue,
        ).map { getString(it) }
        GitUi.choose(this, getString(R.string.action_add_step), labels) { pick ->
            fun put(vararg pairs: Pair<String, Any?>) {
                steps.add(mutableMapOf(*pairs))
                render()
            }
            when (pick) {
                0 -> ask(getString(R.string.action_request_hint), "") { put("do" to "ask", "args" to mutableMapOf<String, Any?>("request" to it)) }
                1 -> editCondition(null) { put("if" to it, "then" to mutableListOf<Any?>(), "elif" to mutableListOf<Any?>(), "else" to mutableListOf<Any?>()) }
                2 -> number(R.string.action_times, TIMES) { put("repeat" to it, "steps" to mutableListOf<Any?>()) }
                3 -> editCondition(null) { put("while" to it, "steps" to mutableListOf<Any?>()) }
                4 -> number(R.string.action_seconds, SECONDS) { put("wait" to it) }
                5 -> askTwo(R.string.action_variable_hint, "", R.string.action_value_hint, "") { a, b -> put("set" to a.trim(), "to" to b) }
                6 -> chooseAction { name -> askRun(emptyMap<String, Any?>(), "") { with, into -> put("run" to name, "with" to with, "into" to into) } }
                7 -> put("stop" to true)
                8 -> phoneStep { tool, args, into ->
                    put("do" to tool, "args" to LinkedHashMap<String, Any?>(args), "into" to into)
                }
                9 -> askTwo(R.string.action_variable_hint, "", R.string.action_calc_hint, "") { a, b -> put("calc" to a.trim(), "is" to b) }
                10 -> askTwo(R.string.action_list_hint, "", R.string.action_item_hint, "item") { a, b ->
                    put("each" to a, "as" to b.trim(), "steps" to mutableListOf<Any?>())
                }
                11 -> number(R.string.action_retries, RETRIES) { put("try" to mutableListOf<Any?>(), "catch" to mutableListOf<Any?>(), "retries" to it) }
                12 -> ask(getString(R.string.action_value_hint), "") { put("return" to it) }
                13 -> put("break" to true)
                else -> put("continue" to true)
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
                val old = LinkedHashMap<String, Any?>(args).apply { put("into", step["into"]?.toString().orEmpty()) }
                form(getString(ActionCatalog.label(tool)), keys + ("into" to R.string.action_into_hint), old) { values ->
                    step["into"] = values["into"].orEmpty()
                    change("args", LinkedHashMap<String, Any?>(values.filterKeys { it != "into" }))
                }
            }
            "if" in step -> editCondition(step["if"]) { change("if", it) }
            "while" in step -> editCondition(step["while"]) { change("while", it) }
            "repeat" in step -> number(R.string.action_times, TIMES) { change("repeat", it) }
            "wait" in step -> number(R.string.action_seconds, SECONDS) { change("wait", it) }
            "set" in step -> askTwo(R.string.action_variable_hint, step["set"]?.toString().orEmpty(), R.string.action_value_hint, step["to"]?.toString().orEmpty()) { a, b ->
                step["set"] = a.trim()
                change("to", b)
            }
            "run" in step -> chooseAction { name ->
                askRun(map(step["with"] ?: emptyMap<String, Any?>()), step["into"]?.toString().orEmpty()) { with, into ->
                    step["run"] = name
                    step["with"] = with
                    change("into", into)
                }
            }
            "calc" in step -> askTwo(R.string.action_variable_hint, step["calc"]?.toString().orEmpty(), R.string.action_calc_hint, step["is"]?.toString().orEmpty()) { a, b ->
                step["calc"] = a.trim()
                change("is", b)
            }
            "each" in step -> askTwo(R.string.action_list_hint, step["each"]?.toString().orEmpty(), R.string.action_item_hint, step["as"]?.toString().orEmpty()) { a, b ->
                step["each"] = a
                change("as", b.trim())
            }
            "try" in step -> number(R.string.action_retries, RETRIES) { change("retries", it) }
            "return" in step -> ask(getString(R.string.action_value_hint), step["return"]?.toString().orEmpty()) { step["return"] = it }
        }
    }

    /** Changes [current], or makes a new condition when there is none. Groups can hold groups. */
    private fun editCondition(current: Any? = null, done: (MutableMap<String, Any?>) -> Unit) {
        if (current == null) return newCondition(done)
        // A copy, so that leaving the dialog half way changes nothing.
        val condition = mutable(map(current))
        if ("all" in condition || "any" in condition) return group(condition, done)
        val labels = listOf(R.string.action_change, R.string.action_and, R.string.action_or, R.string.action_not).map { getString(it) }
        GitUi.choose(this, ui(ActionBlocks.condition(condition)), labels) { pick ->
            when (pick) {
                0 -> newCondition(done)
                1 -> group(mutableMapOf<String, Any?>("all" to mutableListOf<Any?>(condition)), done)
                2 -> group(mutableMapOf<String, Any?>("any" to mutableListOf<Any?>(condition)), done)
                // Choosing "not" on one that is already negated takes the negation off.
                else -> {
                    done(if ("not" in condition) map(condition["not"]) else mutableMapOf<String, Any?>("not" to condition))
                    render()
                }
            }
        }
    }

    private fun newCondition(done: (MutableMap<String, Any?>) -> Unit) {
        val kinds = listOf(R.string.action_compare, R.string.action_ask_ai, R.string.action_all, R.string.action_any_of, R.string.action_not).map { getString(it) }
        GitUi.choose(this, getString(R.string.action_condition), kinds) { pick ->
            when (pick) {
                0 -> compare(done)
                1 -> ask(getString(R.string.action_question_hint), "") { done(mutableMapOf<String, Any?>("ai" to it)) }
                2 -> newCondition { group(mutableMapOf<String, Any?>("all" to mutableListOf<Any?>(it)), done) }
                3 -> newCondition { group(mutableMapOf<String, Any?>("any" to mutableListOf<Any?>(it)), done) }
                else -> newCondition {
                    done(mutableMapOf<String, Any?>("not" to it))
                    render()
                }
            }
        }
    }

    private fun compare(done: (MutableMap<String, Any?>) -> Unit) {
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

    /** The list of an "all" or "any": tap one to change or remove it, then "Use these". */
    private fun group(condition: MutableMap<String, Any?>, done: (MutableMap<String, Any?>) -> Unit) {
        val key = if ("all" in condition) "all" else "any"
        val parts = list(condition, key)
        val labels = parts.map { ui(ActionBlocks.condition(it)) } + listOf(
            getString(R.string.action_add_condition),
            getString(if (key == "all") R.string.action_to_any else R.string.action_to_all),
            getString(R.string.action_use_these),
        )
        GitUi.choose(this, getString(if (key == "all") R.string.action_all else R.string.action_any_of), labels) { pick ->
            when (pick - parts.size) {
                0 -> newCondition {
                    parts.add(it)
                    group(condition, done)
                }
                1 -> group(mutableMapOf<String, Any?>((if (key == "all") "any" else "all") to parts), done)
                2 -> {
                    done(condition)
                    render()
                }
                else -> GitUi.choose(this, null, listOf(getString(R.string.action_edit), getString(R.string.action_delete))) { what ->
                    if (what == 1) {
                        parts.removeAt(pick)
                        group(condition, done)
                    } else {
                        editCondition(parts[pick]) {
                            parts[pick] = it
                            group(condition, done)
                        }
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

    /** The values passed to another action, written as "a=1; b={x}", and where its result goes. */
    private fun askRun(with: Map<*, *>, into: String, done: (LinkedHashMap<String, Any?>, String) -> Unit) {
        val written = with.entries.joinToString("; ") { "${it.key}=${it.value}" }
        askTwo(R.string.action_with_hint, written, R.string.action_into_hint, into) { values, result ->
            val passed = LinkedHashMap<String, Any?>()
            values.split(';').filter { '=' in it }.forEach { passed[it.substringBefore('=').trim()] = it.substringAfter('=').trim() }
            done(passed, result.trim())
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
                        GitUi.confirm(this, getString(R.string.action_draft_title), ActionBlocks.preview(action), getString(R.string.action_draft_use)) {
                            draft = mutable(ActionFormat.toMap(action))
                            json = null
                            render()
                        }
                    }.onFailure { e -> GitUi.toast(this, ui(e.message.orEmpty())) }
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
            return GitUi.toast(this, ui(e.message.orEmpty()))
        }
        val app = applicationContext
        val title = getString(R.string.action_next)
        ActionEngine.start(this, action, before = { label ->
            ActionPrompt.ask(app, title, label) { false }
        })
    }

    private fun save() {
        if (!takeJson()) return
        val action = try {
            ActionFormat.read(draft)
        } catch (e: ActionFormat.Invalid) {
            return GitUi.toast(this, ui(e.message.orEmpty()))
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
            ActionSetupActivity.saved(this, action)
            finish()
        }
    }

    companion object {
        private const val EXTRA_NAME = "name"
        private const val EXTRA_TEMPLATE = "template"
        private const val STATE_DRAFT = "draft"
        private const val STATE_JSON = "json"
        private val RETRIES = listOf("0", "1", "2", "3")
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
