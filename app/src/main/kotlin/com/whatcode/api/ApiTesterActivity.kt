package com.whatcode.api

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.tools.ToolFrame
import com.whatcode.files.isSafeToOpen
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.run.HttpFileParser
import com.whatcode.run.HttpResult
import com.whatcode.run.HttpRunner
import com.whatcode.settings.ValueStore
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import java.io.File

/** The API tester: REST and GraphQL requests, with collections, a history, environments and imports. */
class ApiTesterActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var store: ApiStore
    private lateinit var methodButton: TextView
    private lateinit var kindButton: TextView
    private lateinit var envButton: TextView
    private lateinit var sendButton: TextView
    private lateinit var url: EditText
    private lateinit var headers: EditText
    private lateinit var body: EditText
    private lateinit var variables: EditText
    private lateinit var bodyLabel: TextView
    private lateinit var variablesLabel: TextView
    private lateinit var schemaButton: View
    private lateinit var response: TextView
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var saved: LinearLayout
    private lateinit var savedScroll: ScrollView
    private var frame: ToolFrame? = null
    private var shownPage = 0

    private var method = "GET"
    private var graphql = false
    private var name = ""
    private var shownAnswer = ""
    private var runner: HttpRunner? = null
    private var token = 0
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        if (Tools.blocks(this, Tool.API)) return
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        store = ApiStore(preferences())
        build()
        val kept = savedInstanceState?.getString(STATE)
        val last = kept?.let { runCatching { ApiRequest.fromMap(com.whatcode.lsp.Json.parse(it) as Map<*, *>) }.getOrNull() }
        show(last ?: store.history().firstOrNull() ?: ApiRequest())
    }

    override fun onResume() {
        super.onResume()
        frame?.resume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        frame?.newIntent(intent)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val side = frame ?: return finish()
        if (side.isOpen) side.close() else if (shownPage != 0) showPage(0) else side.back()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE, com.whatcode.lsp.Json.write(current().toMap()))
    }

    override fun onDestroy() {
        runner?.cancel()
        super.onDestroy()
    }

    private fun preferences(): ValueStore {
        val prefs = getSharedPreferences(ApiStore.FILE, Context.MODE_PRIVATE)
        return object : ValueStore {
            override fun get(key: String): Any? = prefs.all[key]
            override fun put(key: String, value: Any?) {
                prefs.edit().apply { if (value == null) remove(key) else putString(key, value.toString()) }.apply()
            }
        }
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun tap(label: String, primary: Boolean = false, action: () -> Unit) = GitUi.smallButton(this, palette, label, primary, action)

    private fun heading(words: String) = TextView(this).apply {
        text = context.ui(words)
        textSize = 12f
        setTextColor(palette.muted)
        setPadding(0, dp(10), 0, dp(2))
    }

    private fun field(hint: String, lines: Int) = EditText(this).apply {
        this.hint = context.ui(hint)
        textSize = 13f
        typeface = Typeface.MONOSPACE
        setTextColor(palette.text)
        setHintTextColor(palette.muted)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            (if (lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_TEXT_VARIATION_URI)
        minLines = lines
        if (lines > 1) {
            maxLines = 14
            gravity = Gravity.TOP
        }
    }

    private fun build() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(8), dp(4))
        }
        val side = ToolFrame(
            this, Tool.API,
            listOf(R.string.api_page_request, R.string.api_menu_collections, R.string.api_menu_history, R.string.api_menu_environments),
            { shownPage }, ::showPage,
        )
        frame = side
        bar.addView(side.menuButton(), LinearLayout.LayoutParams(dp(42), dp(42)))
        bar.addView(TextView(this).apply {
            text = getString(R.string.api_title)
            textSize = 16f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.text)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Icons.button(this, Icon.MORE_VERT, getString(R.string.api_more_desc), palette.text) { menu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(bar)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(24))
        }
        val address = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        methodButton = tap("GET") {
            if (!graphql) GitUi.choose(this, getString(R.string.api_method), ApiRequest.METHODS) { setMethod(ApiRequest.METHODS[it]) }
        }
        address.addView(methodButton, LinearLayout.LayoutParams(-2, dp(42)))
        url = field("https://api.example.com/users", 1)
        address.addView(url, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(address)

        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        kindButton = tap("REST") { setGraphql(!graphql) }
        envButton = tap(getString(R.string.api_no_env)) { chooseEnvironment() }
        sendButton = tap(getString(R.string.common_send), true) { if (runner == null) send() else cancel() }
        actions.addView(kindButton)
        actions.addView(envButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        actions.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        actions.addView(sendButton)
        page.addView(actions)

        page.addView(heading(getString(R.string.api_headers)))
        headers = field("Authorization: Bearer {{token}}", 2)
        page.addView(headers)
        bodyLabel = heading(getString(R.string.api_body))
        page.addView(bodyLabel)
        body = field("", 4)
        page.addView(body)
        variablesLabel = heading(getString(R.string.api_variables))
        page.addView(variablesLabel)
        variables = field("{ \"id\": 1 }", 2)
        page.addView(variables)
        schemaButton = tap(getString(R.string.api_explore_schema)) { explore() }
        page.addView(schemaButton)

        page.addView(heading(getString(R.string.api_response)))
        status = TextView(this).apply {
            textSize = 14f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.text)
        }
        page.addView(status)
        response = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.text)
            setTextIsSelectable(true)
        }
        page.addView(response)
        page.addView(tap(getString(R.string.api_copy_response)) { if (shownAnswer.isNotEmpty()) GitUi.copy(this, getString(R.string.api_response), shownAnswer) })

        scroll = ScrollView(this).apply { addView(page) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        saved = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(24))
        }
        savedScroll = ScrollView(this).apply {
            addView(saved)
            visibility = View.GONE
        }
        root.addView(savedScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        AppTheme.fitSystemBars(root)
        setContentView(side.wrap(root))
    }

    // ------------------------------------------------------------------ the side bar's pages

    /** 0 is the request; the others list what is saved. */
    private fun showPage(index: Int) {
        shownPage = index
        scroll.visibility = if (index == 0) View.VISIBLE else View.GONE
        savedScroll.visibility = if (index == 0) View.GONE else View.VISIBLE
        saved.removeAllViews()
        when (index) {
            1 -> collections()
            2 -> history()
            3 -> environments()
        }
    }

    private fun entry(words: String, tap: () -> Unit) {
        saved.addView(TextView(this).apply {
            text = words
            textSize = 14f
            setTextColor(palette.text)
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener { tap() }
        })
    }

    // ------------------------------------------------------------------ the request

    private fun current() = ApiRequest(
        name, method, url.text.toString().trim(), headers.text.toString(), body.text.toString(), graphql, variables.text.toString(),
    )

    private fun show(r: ApiRequest) {
        name = r.name
        url.setText(r.url)
        headers.setText(r.headers)
        body.setText(r.body)
        variables.setText(r.variables)
        setMethod(r.method)
        setGraphql(r.graphql)
        envButton.text = store.environment() ?: getString(R.string.api_no_env)
        status.text = ""
        response.text = ""
        shownAnswer = ""
    }

    private fun setMethod(value: String) {
        method = value
        methodButton.text = if (graphql) "POST" else value
    }

    private fun setGraphql(on: Boolean) {
        graphql = on
        kindButton.text = if (on) "GraphQL" else "REST"
        methodButton.text = if (on) "POST" else method
        bodyLabel.text = getString(if (on) R.string.api_query else R.string.api_body)
        body.hint = if (on) "query { viewer { login } }" else "{ \"name\": \"value\" }"
        for (v in listOf(variablesLabel, variables, schemaButton)) v.visibility = if (on) View.VISIBLE else View.GONE
    }

    /** [request] made ready to send, with the variables of the chosen environment put in. */
    private fun filled(request: ApiRequest): com.whatcode.run.HttpRequest {
        val values = store.environment()?.let { HttpFileParser.dotEnv(store.environments()[it].orEmpty()) }.orEmpty()
        // Variables go in first, so that a value inside the GraphQL variables is still read as JSON.
        fun put(s: String) = values.entries.fold(s) { text, (k, v) -> text.replace("{{$k}}", v) }
        val ready = request.copy(url = put(request.url), headers = put(request.headers), body = put(request.body), variables = put(request.variables))
        val missing = Regex("\\{\\{\\s*[A-Za-z0-9_.\\-]+\\s*\\}\\}")
            .findAll(listOf(ready.url, ready.headers, ready.body, ready.variables).joinToString("\n")).map { it.value }.distinct().toList()
        require(missing.isEmpty()) { getString(R.string.api_missing_env, missing.joinToString(", ")) }
        return ready.toHttp()
    }

    private fun exchange(request: ApiRequest, done: (Result<HttpResult>) -> Unit) {
        val http = runCatching { filled(request) }.getOrElse { return done(Result.failure(it)) }
        runner?.cancel()
        val mine = ++token
        val current = HttpRunner()
        runner = current
        sendButton.text = getString(R.string.common_cancel)
        status.setTextColor(palette.text)
        status.text = getString(R.string.api_sending)
        response.text = ""
        Thread {
            val result = runCatching { current.run(http) }
            handler.post {
                if (mine != token || isDestroyed) return@post
                runner = null
                sendButton.text = getString(R.string.common_send)
                done(result)
            }
        }.start()
    }

    private fun send() {
        val request = current()
        exchange(request) { result ->
            result.onSuccess {
                store.remember(request)
                answered(it)
            }.onFailure { failed(it.message) }
        }
    }

    private fun cancel() {
        token++
        runner?.cancel()
        runner = null
        sendButton.text = getString(R.string.common_send)
        status.text = getString(R.string.api_cancelled)
    }

    private fun failed(words: String?) {
        status.text = words ?: getString(R.string.api_failed)
        status.setTextColor(GitUi.DELETED)
        response.text = ""
        shownAnswer = ""
    }

    private fun answered(result: HttpResult) {
        status.text = getString(com.whatcode.R.string.sc_response, result.status, result.message, result.millis, result.body.size) +
            if (result.truncated) getString(R.string.api_status_cut) else ""
        status.setTextColor(if (result.status < 400) GitUi.ADDED else GitUi.DELETED)
        val text = String(result.body, Charsets.UTF_8)
        shownAnswer = pretty(text)
        val head = result.headers.joinToString("\n") { "${it.first}: ${it.second}" }
        response.text = shownAnswer.take(MOST_SHOWN) + (if (shownAnswer.length > MOST_SHOWN) getString(R.string.api_response_cut) else "") +
            getString(R.string.api_response_headers) + head
        scroll.post { scroll.smoothScrollTo(0, status.top) }
    }

    // ------------------------------------------------------------------ menu

    private fun menu() {
        val items = listOf<Pair<String, () -> Unit>>(
            getString(R.string.api_menu_new) to { show(ApiRequest()) },
            getString(R.string.api_menu_collections) to { showPage(1) },
            getString(R.string.api_menu_save_collection) to { saveToCollection() },
            getString(R.string.api_menu_history) to { showPage(2) },
            getString(R.string.api_menu_environments) to { showPage(3) },
            getString(R.string.api_menu_import_curl) to { importCurl() },
            getString(R.string.api_menu_import_postman) to { pickFile(PICK_POSTMAN) },
            getString(R.string.api_menu_open_http) to { pickFile(PICK_HTTP) },
            getString(R.string.api_menu_save_http) to { saveToHttpFile() },
        ) + if (!com.whatcode.tools.Tools.single(this)) emptyList() else listOf<Pair<String, () -> Unit>>(
            getString(R.string.main_settings) to { startActivity(Intent(this, com.whatcode.settings.SettingsActivity::class.java)) },
        )
        GitUi.choose(this, null, items.map { it.first }) { items[it].second() }
    }

    private fun label(r: ApiRequest) = r.name.ifEmpty { r.url }.let { "${if (r.graphql) "GQL" else r.method}  $it" }

    private fun collections() {
        val all = store.collections()
        if (all.isEmpty()) saved.addView(heading(getString(R.string.api_nothing_saved)))
        for ((collection, requests) in all) {
            saved.addView(heading(collection))
            for (r in requests) {
                entry(label(r)) {
                    GitUi.choose(this, label(r), listOf(getString(R.string.common_open), getString(R.string.common_delete))) { a ->
                        if (a == 0) open(r) else {
                            store.delete(collection, r)
                            showPage(1)
                        }
                    }
                }
            }
            saved.addView(tap(getString(R.string.api_delete_collection)) {
                GitUi.confirm(this, getString(R.string.api_delete_collection_title, collection), getString(R.string.api_delete_collection_msg), getString(R.string.common_delete), danger = true) {
                    store.delete(collection)
                    showPage(1)
                }
            })
        }
    }

    private fun open(r: ApiRequest) {
        showPage(0)
        show(r)
    }

    private fun saveToCollection() {
        val first = store.collections().keys.firstOrNull() ?: getString(R.string.api_my_requests)
        GitUi.ask(this, getString(R.string.api_save_request), listOf(Triple(getString(R.string.api_collection), first, false), Triple(getString(R.string.api_request_name), name, false)), getString(R.string.common_save)) { v ->
            val collection = v[0].trim()
            val request = current().copy(name = v[1].trim().ifEmpty { url.text.toString() })
            if (collection.isEmpty()) return@ask GitUi.toast(this, getString(R.string.api_name_collection))
            name = request.name
            store.save(collection, request)
            GitUi.toast(this, getString(R.string.api_saved))
        }
    }

    private fun history() {
        val all = store.history()
        if (all.isEmpty()) return saved.addView(heading(getString(R.string.api_nothing_sent)))
        for (r in all) entry(label(r)) { open(r) }
        saved.addView(tap(getString(R.string.api_clear_history)) {
            store.clearHistory()
            showPage(2)
        })
    }

    private fun chooseEnvironment() {
        val names = store.environments().keys.toList()
        GitUi.choose(this, getString(R.string.api_environment), listOf(getString(R.string.api_no_env)) + names + getString(R.string.api_edit_environments)) { i ->
            if (i == names.size + 1) return@choose showPage(3)
            store.select(if (i == 0) null else names[i - 1])
            envButton.text = store.environment() ?: getString(R.string.api_no_env)
        }
    }

    private fun environments() {
        val all = store.environments()
        for ((env, lines) in all) {
            entry(if (env == store.environment()) "✓ $env" else env) {
                GitUi.choose(this, env, listOf(getString(R.string.api_edit), getString(R.string.common_delete))) { a ->
                    if (a == 0) editEnvironment(env, lines)
                    else {
                        store.setEnvironment(env, null)
                        envButton.text = store.environment() ?: getString(R.string.api_no_env)
                        showPage(3)
                    }
                }
            }
        }
        saved.addView(tap(getString(R.string.api_new_environment_ellipsis)) {
            GitUi.ask(this, getString(R.string.api_new_environment), listOf(Triple(getString(R.string.api_env_name_hint), "", false)), getString(R.string.api_next)) { v ->
                v[0].trim().takeIf { it.isNotEmpty() }?.let { editEnvironment(it, "base=https://") }
            }
        })
    }

    private fun editEnvironment(env: String, lines: String) {
        GitUi.editText(this, getString(R.string.api_edit_env_title, env), lines, getString(R.string.common_save)) {
            store.setEnvironment(env, it)
            store.select(env)
            envButton.text = env
            if (shownPage == 3) showPage(3)
        }
    }

    // ------------------------------------------------------------------ imports and files

    private fun importCurl() {
        GitUi.editText(this, getString(R.string.api_paste_curl), "", getString(R.string.api_import)) { text ->
            runCatching { ApiImport.curl(text) }.onSuccess { show(it) }.onFailure { GitUi.showMessage(this, getString(R.string.api_cannot_import), it.message.orEmpty()) }
        }
    }

    @Suppress("DEPRECATION")
    private fun pickFile(code: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), code)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        runCatching {
            if (!isSafeToOpen(uri, packageName)) throw java.io.IOException(getString(R.string.set_a_file_not_opened))
            val text = contentResolver.openInputStream(uri)!!.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(bytes.size() + n <= MOST_FILE) { getString(R.string.api_file_too_big) }
                    bytes.write(buffer, 0, n)
                }
                bytes.toString("UTF-8")
            }
            if (requestCode == PICK_POSTMAN) {
                val (collection, requests) = ApiImport.postman(text)
                val saved = store.add(collection, requests)
                GitUi.toast(this, getString(R.string.api_requests_saved, requests.size, saved))
                collections()
            } else {
                val requests = ApiRequest.fromHttpFile(text)
                require(requests.isNotEmpty()) { getString(R.string.api_file_no_request) }
                GitUi.choose(this, getString(R.string.api_requests), requests.map { label(it) }) { show(requests[it]) }
            }
        }.onFailure { GitUi.showMessage(this, getString(R.string.api_cannot_import), it.message.orEmpty()) }
    }

    private fun saveToHttpFile() {
        val folder = intent.getStringExtra(EXTRA_FOLDER)?.let { File(it) }?.takeIf { it.isDirectory }
            ?: return GitUi.showMessage(this, getString(R.string.api_no_project_folder), getString(R.string.api_open_folder_first))
        GitUi.ask(this, getString(R.string.api_add_http_title), listOf(Triple(getString(R.string.api_file_name_in, folder.name), "requests.http", false)), getString(R.string.api_add)) { v ->
            var file = v[0].trim()
            if (file.isEmpty() || '/' in file) return@ask GitUi.toast(this, getString(R.string.api_type_filename_only))
            if (!HttpFileParser.isHttpFile(file)) file += ".http"
            runCatching {
                val target = File(folder, file)
                val before = if (target.exists()) target.readText() else ""
                val gap = if (before.isEmpty()) "" else if (before.endsWith("\n")) "\n" else "\n\n"
                target.appendText(gap + current().copy(name = name.ifEmpty { method }).toHttpFile())
            }.onSuccess { GitUi.toast(this, getString(R.string.api_added_to, file)) }
                .onFailure { GitUi.showMessage(this, getString(R.string.api_could_not_save), it.message.orEmpty()) }
        }
    }

    // ------------------------------------------------------------------ GraphQL schema

    private fun explore() {
        val asked = current().copy(body = GraphqlSchema.INTROSPECTION, variables = "")
        exchange(asked) { result ->
            status.text = ""
            result.onFailure { failed(it.message) }.onSuccess { answer ->
                val schema = GraphqlSchema.parse(String(answer.body, Charsets.UTF_8))
                if (schema == null || answer.truncated) {
                    answered(answer)
                    GitUi.showMessage(this, getString(R.string.api_no_schema), getString(if (answer.truncated) R.string.api_schema_too_large else R.string.api_schema_not_told))
                } else {
                    types(schema)
                }
            }
        }
    }

    private fun types(schema: GraphqlSchema) {
        val roots = schema.roots.map { it.second }
        val others = schema.types.values.filter { it.name !in roots && (it.fields.isNotEmpty() || it.values.isNotEmpty()) }.map { it.name }.sorted()
        val names = roots + others
        GitUi.choose(this, getString(R.string.api_schema), names) { fields(schema, names[it]) }
    }

    private fun fields(schema: GraphqlSchema, typeName: String) {
        val type = schema.types[typeName] ?: return
        val operation = schema.roots.firstOrNull { it.second == typeName }?.first
        val labels = if (type.fields.isEmpty()) type.values else type.fields.map { f ->
            val args = if (f.args.isEmpty()) "" else f.args.joinToString(", ", "(", ")") { "${it.first}: ${it.second.written}" }
            "${f.name}$args: ${f.type.written}"
        }
        GitUi.choose(this, typeName, listOf(getString(R.string.api_all_types)) + labels) { i ->
            val field = type.fields.getOrNull(i - 1)
            when {
                i == 0 -> types(schema)
                field == null -> fields(schema, typeName)
                operation != null -> {
                    val (query, values) = schema.operation(operation, field)
                    body.setText(query)
                    variables.setText(values)
                }
                schema.types[field.type.named]?.let { it.fields.isNotEmpty() || it.values.isNotEmpty() } == true -> fields(schema, field.type.named)
                else -> fields(schema, typeName)
            }
        }
    }

    /** JSON indented for reading, without changing how its numbers and words are written; other text as it is. */
    private fun pretty(text: String): String = JsonText.indent(text)

    companion object {
        private const val EXTRA_FOLDER = "folder"
        private const val STATE = "request"
        private const val PICK_POSTMAN = 1
        private const val PICK_HTTP = 2
        private const val MOST_SHOWN = 100_000
        private const val MOST_FILE = 4 * 1024 * 1024

        /** Opens the tester. [folder] is the open project on phone storage, where `.http` files can be saved. */
        fun open(context: Context, folder: String?) {
            context.startActivity(Intent(context, ApiTesterActivity::class.java).putExtra(EXTRA_FOLDER, folder))
        }
    }
}
