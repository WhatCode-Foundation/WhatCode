package com.whatcode.run

import com.whatcode.R
import com.whatcode.api.ApiRequest
import android.app.Activity
import android.os.Handler
import android.widget.Toast
import com.whatcode.editor.CodeEditText
import com.whatcode.editor.SyntaxScheme
import com.whatcode.lsp.CodeLens
import com.whatcode.lsp.LspCommand
import com.whatcode.lsp.PlacedLens
import com.whatcode.ui.AppTheme
import java.io.File

/** Ties a `.http` file on screen to its Run words, the sending of its requests and the response panel. */
internal class HttpController(
    private val activity: Activity,
    private val editor: CodeEditText,
    private val handler: Handler,
    scheme: () -> SyntaxScheme,
    private val fileName: () -> String?,
    private val filePath: () -> String?,
    private val folder: () -> String?,
) {
    val panel = HttpPanel(activity, scheme)

    private var runner: HttpRunner? = null
    private var token = 0
    private var environment: String? = null
    private var environments: List<String> = emptyList()
    private val refresh = Runnable { refresh() }

    init {
        panel.onCancel = {
            runner?.let {
                token++
                it.cancel()
                runner = null
                panel.failed(activity.getString(R.string.run_http_cancelled))
            }
        }
        panel.onEnvironment = { chooseEnvironment(it) }
        panel.setEnvironment(null)
        editor.onRequestLens = { offset -> send { list -> list.firstOrNull { it.lensOffset == offset } } }
    }

    /** True when the file on screen is one whose requests can be sent. */
    fun applies(): Boolean = HttpFileParser.isHttpFile(fileName())

    /** The text or the file changed: the Run words are placed again, shortly. */
    fun schedule() {
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, 200)
    }

    private fun requests(): List<HttpRequest> =
        if (applies() && editor.text.length <= MAX_FILE) HttpFileParser.parse(editor.text.toString()) else emptyList()

    private fun refresh() {
        val lenses = requests().map {
            PlacedLens(it.lensOffset, CodeLens(0, 0, 0, 0, LspCommand("\u25B6 Run", "whatcode.http", emptyList())))
        }
        if (lenses.isEmpty()) editor.requestLens.clear() else editor.requestLens.replace(lenses)
    }

    fun sendAtCursor() = send { HttpFileParser.at(it, editor.selectionStart) }

    private fun send(pick: (List<HttpRequest>) -> HttpRequest?) {
        val request = pick(requests())
        if (request == null) {
            Toast.makeText(activity, activity.getString(R.string.run_http_cursor_hint), Toast.LENGTH_SHORT).show()
            return
        }
        request.problem?.let {
            panel.failed(it)
            return
        }
        runner?.cancel()
        val mine = ++token
        val current = HttpRunner()
        runner = current
        panel.sending("${request.method} ${request.name.ifEmpty { request.url }}")
        val path = filePath()
        val root = folder()
        val chosen = environment
        Thread {
            var result: HttpResult? = null
            var failure: String? = null
            var names: List<String> = emptyList()
            var used: String? = null
            try {
                val (plain, envs) = variables(path, root)
                names = envs.keys.toList()
                used = chosen?.takeIf { it in envs } ?: names.firstOrNull { it == "dev" } ?: names.firstOrNull()
                val filled = HttpFileParser.fill(request, plain + envs[used].orEmpty())
                if (filled.missing.isNotEmpty()) {
                    throw HttpFailure(activity.getString(R.string.run_http_no_value, filled.missing.joinToString(", ") { "{{$it}}" }))
                }
                // A request that says it is GraphQL is sent as GraphQL.
                result = current.run(try {
                    ApiRequest.prepared(filled.request)
                } catch (e: IllegalArgumentException) {
                    throw HttpFailure(e.message ?: activity.getString(R.string.run_http_incomplete))
                })
            } catch (e: HttpFailure) {
                failure = e.message
            } catch (e: Exception) {
                failure = activity.getString(R.string.run_http_failed_type, e.javaClass.simpleName)
            }
            handler.post {
                if (mine != token || activity.isDestroyed) return@post
                runner = null
                environments = names
                environment = used
                panel.setEnvironment(used?.takeIf { names.size > 1 })
                result?.let { panel.answered(it) } ?: panel.failed(failure ?: activity.getString(R.string.run_http_failed))
            }
        }.start()
    }

    /**
     * The variables for a file at [path]: from its folder and those above it up to the open folder [root]. A nearer
     * file wins over one further up.
     */
    private fun variables(path: String?, root: String?): Pair<Map<String, String>, Map<String, Map<String, String>>> {
        val plain = LinkedHashMap<String, String>()
        val envs = LinkedHashMap<String, Map<String, String>>()
        val dirs = ArrayList<File>()
        var dir = path?.let { File(it).parentFile }
        while (dir != null && dirs.size < MAX_LEVELS) {
            dirs.add(dir)
            if (root == null || dir.path == root) break
            dir = dir.parentFile
        }
        fun read(f: File): String? = runCatching { if (f.isFile && f.length() <= MAX_FILE) f.readText() else null }.getOrNull()
        for (d in dirs.asReversed()) {
            read(File(d, ".env"))?.let { plain.putAll(HttpFileParser.dotEnv(it)) }
            read(File(d, "http-client.env.json"))?.let { json ->
                for ((name, values) in HttpFileParser.environments(json)) envs[name] = envs[name].orEmpty() + values
            }
        }
        return plain to envs
    }

    private fun chooseEnvironment(anchor: android.view.View) {
        val popup = AppTheme.popup(activity, anchor)
        environments.forEachIndexed { i, name -> popup.menu.add(0, i, i, name).setCheckable(true).isChecked = name == environment }
        popup.setOnMenuItemClickListener { item ->
            environment = environments.getOrNull(item.itemId)
            panel.setEnvironment(environment)
            true
        }
        popup.show()
    }

    fun shutdown() {
        token++
        runner?.cancel()
        runner = null
        handler.removeCallbacks(refresh)
    }

    private companion object {
        const val MAX_FILE = 500_000
        const val MAX_LEVELS = 6
    }
}
