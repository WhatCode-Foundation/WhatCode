package com.whatcode.db

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.tools.ToolFrame
import com.whatcode.ui.ui
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.apk.HexViewerActivity
import com.whatcode.editor.Highlighter
import com.whatcode.editor.SyntaxScheme
import com.whatcode.settings.AppearanceSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Looks into an SQLite database: its tables and schema, its rows a page at a time and a box for statements. */
class SqliteViewerActivity : Activity() {
    private enum class Mode { ROWS, SCHEMA, QUERY }

    private lateinit var palette: AppTheme.Palette
    private lateinit var file: File
    private lateinit var store: SqliteStore
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private var signal: CancellationSignal? = null
    private var busy = false

    private var objects: List<SqliteObject> = emptyList()
    private var table: String? = null
    private var mode = Mode.ROWS
    private var offset = 0

    private lateinit var writeButton: TextView
    private lateinit var tableButton: TextView
    private lateinit var queryBox: EditText
    private lateinit var queryBar: LinearLayout
    private lateinit var grid: LinearLayout
    private lateinit var pager: LinearLayout
    private lateinit var previous: TextView
    private lateinit var next: TextView
    private lateinit var tableList: LinearLayout
    private lateinit var tableScroll: ScrollView
    private lateinit var data: LinearLayout
    private var frame: ToolFrame? = null
    private var shownPage = 1
    private lateinit var status: TextView
    private lateinit var cancel: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Tools.blocks(this, Tool.DATABASE)) return
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        // Reached from the tool list, the database that was open last is shown again.
        val prefs = getSharedPreferences("database", Context.MODE_PRIVATE)
        val path = intent.getStringExtra(EXTRA_PATH) ?: prefs.getString("last", null)?.takeIf { File(it).isFile }
        if (path == null) {
            buildEmpty()
            return
        }
        prefs.edit().putString("last", path).apply()
        file = File(path)
        store = SqliteStore(file, File(cacheDir, "sqlite/" + UUID.randomUUID()))
        build()
        open(write = false)
    }

    override fun onResume() {
        super.onResume()
        frame?.resume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        frame?.newIntent(intent)
        val path = intent.getStringExtra(EXTRA_PATH) ?: return
        if (!::file.isInitialized || path != file.absolutePath) {
            setIntent(intent)
            recreate()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val side = frame ?: return finish()
        when {
            side.isOpen -> side.close()
            ::file.isInitialized && shownPage != 1 -> showPage(1)
            else -> side.back()
        }
    }

    private fun sideBar(): ToolFrame = ToolFrame(this, Tool.DATABASE, listOf(R.string.schema_page_tables, R.string.db_page_data), { shownPage }, ::showPage).also { frame = it }

    /** The Tables page lists the database's tables; the Data page is one of them. */
    private fun showPage(index: Int) {
        shownPage = index
        if (!::file.isInitialized) return
        tableScroll.visibility = if (index == 0) View.VISIBLE else View.GONE
        data.visibility = if (index == 0) View.GONE else View.VISIBLE
        if (index == 0) listTables()
    }

    private fun listTables() {
        tableList.removeAllViews()
        val names = tables()
        if (names.isEmpty()) tableList.addView(word(getString(R.string.db_no_tables)) {})
        for (name in names) {
            tableList.addView(word(name) {
                if (busy) return@word
                table = name
                offset = 0
                showPage(1)
                show(Mode.ROWS)
            }.apply {
                text = name
                gravity = Gravity.CENTER_VERTICAL
            }, wide())
        }
    }

    private fun buildEmpty() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val side = sideBar()
        val top = row().apply { setBackgroundColor(palette.surface) }
        top.addView(side.menuButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(com.whatcode.tools.SingleToolMenu(this, palette.text), LinearLayout.LayoutParams(dp(44), dp(48)))
        root.addView(top, wide())
        root.addView(word(getString(R.string.db_open_from_explorer)) { Tools.go(this, Tool.EXPLORER) }, wide())
        AppTheme.fitSystemBars(root)
        setContentView(side.wrap(root))
    }

    override fun onDestroy() {
        signal?.cancel()
        if (::store.isInitialized) worker.execute { store.close() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun word(words: String, tap: (View) -> Unit) = TextView(this).apply {
        text = context.ui(words)
        setTextColor(palette.accent)
        textSize = 14f
        gravity = Gravity.CENTER
        minWidth = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(10), 0, dp(10), 0)
        setOnClickListener { tap(it) }
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun build() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        val top = row().apply { setBackgroundColor(palette.surface) }
        val side = sideBar()
        top.addView(side.menuButton(), LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(
            TextView(this).apply {
                text = file.name
                setTextColor(palette.text)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        writeButton = word(getString(R.string.db_read_only)) { toggleWriting() }
        top.addView(writeButton)
        top.addView(com.whatcode.tools.SingleToolMenu(this, palette.text), LinearLayout.LayoutParams(dp(44), dp(48)))
        root.addView(top, wide())

        tableList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tableScroll = ScrollView(this).apply {
            addView(tableList)
            visibility = View.GONE
        }
        root.addView(tableScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        data = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(data, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = row()
        tableButton = word(getString(R.string.db_table)) { chooseTable(it) }.apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        bar.addView(tableButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(word(getString(R.string.db_rows)) { show(Mode.ROWS) })
        bar.addView(word(getString(R.string.db_schema)) { show(Mode.SCHEMA) })
        bar.addView(word(getString(R.string.db_query)) { show(Mode.QUERY) })
        data.addView(bar, wide())

        val scheme = AppearanceSettings(this).let { SyntaxScheme.of(palette.isLight, palette.editor, it.syntaxOverrides(palette.isLight)) }
        val sql = Highlighter.languageFor("query.sql")
        queryBox = EditText(this).apply {
            hint = "SELECT \u2026"
            contentDescription = getString(R.string.db_statement_desc)
            typeface = Typeface.MONOSPACE
            textSize = 14f
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            setBackgroundColor(palette.editor)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minLines = 2
            maxLines = 6
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (s != null && s.length <= 20_000) Highlighter.paint(s, Highlighter.tokenize(s.toString(), sql), scheme)
                }
            })
        }
        queryBar = row().apply {
            addView(queryBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(word(getString(R.string.db_run)) { runQuery() })
        }
        data.addView(queryBar, wide())

        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val across = HorizontalScrollView(this).apply { addView(grid) }
        data.addView(ScrollView(this).apply { addView(across) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        pager = row().apply { setBackgroundColor(palette.surface) }
        previous = word(getString(R.string.db_previous)) { turn(-SqliteRules.PAGE) }
        next = word(getString(R.string.db_next)) { turn(SqliteRules.PAGE) }
        status = TextView(this).apply {
            setTextColor(palette.muted)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        cancel = word(getString(R.string.common_cancel)) { signal?.cancel() }.apply { visibility = View.GONE }
        pager.addView(previous)
        pager.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        pager.addView(cancel)
        pager.addView(next)
        data.addView(pager, wide())
        AppTheme.fitSystemBars(root)
        setContentView(side.wrap(root))
        show(Mode.ROWS, load = false)
    }

    /** Does [work] off the main thread and hands what it gave to [done]; one piece of work at a time. */
    private fun <T> background(words: String, work: (CancellationSignal) -> T, failed: () -> Unit = {}, done: (T) -> Unit) {
        if (busy) return
        busy = true
        val stop = CancellationSignal()
        signal = stop
        status.text = status.context.ui(words)
        cancel.visibility = View.VISIBLE
        worker.execute {
            var result: Result<T>
            try {
                result = Result.success(work(stop))
            } catch (e: Throwable) {
                result = Result.failure(e)
            }
            ui.post {
                if (isDestroyed) return@post
                busy = false
                cancel.visibility = View.GONE
                result.fold(done) { e ->
                    status.text = when (e) {
                        is OperationCanceledException -> getString(R.string.db_cancelled)
                        is OutOfMemoryError -> getString(R.string.db_oom)
                        else -> e.message?.take(300) ?: getString(R.string.db_unreadable)
                    }
                    failed()
                }
            }
        }
    }

    private fun open(write: Boolean) {
        background(getString(R.string.db_opening), { store.open(write); store.objects() }, failed = { if (!write) notReadable(status.text.toString()) else open(write = false) }) { found ->
            objects = found
            writeButton.text = getString(if (store.writable) R.string.db_writing_on else R.string.db_read_only)
            writeButton.contentDescription = getString(if (store.writable) R.string.db_writing_on_desc else R.string.db_read_only_desc)
            val tables = tables()
            if (table !in tables) {
                table = tables.firstOrNull { !it.startsWith("sqlite_") } ?: tables.firstOrNull()
                offset = 0
            }
            show(mode)
        }
    }

    private fun notReadable(why: String) {
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.db_cannot_read_title, file.name))
            .setMessage(why)
            .setPositiveButton(getString(R.string.db_hex_viewer)) { _, _ ->
                HexViewerActivity.launch(this, file)
                finish()
            }
            .setNegativeButton(getString(R.string.common_close)) { _, _ -> finish() }
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun toggleWriting() {
        if (busy) return
        if (store.writable) {
            open(write = false)
            return
        }
        AppTheme.dialogBuilder(this)
            .setTitle(getString(R.string.db_turn_writing_on_title))
            .setMessage(getString(R.string.db_turn_writing_on_msg, file.name))
            .setPositiveButton(getString(R.string.db_turn_on)) { _, _ -> open(write = true) }
            .setNegativeButton(getString(R.string.common_cancel), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun tables() = objects.filter { it.type == "table" || it.type == "view" }.map { it.name }

    private fun chooseTable(anchor: View) {
        val names = tables()
        val popup = AppTheme.popup(this, anchor)
        names.forEachIndexed { i, name -> popup.menu.add(0, i, i, name).setCheckable(true).isChecked = name == table }
        popup.setOnMenuItemClickListener { item ->
            table = names.getOrNull(item.itemId)
            offset = 0
            show(if (mode == Mode.QUERY) Mode.ROWS else mode)
            true
        }
        popup.show()
    }

    private fun show(to: Mode, load: Boolean = true) {
        if (busy) return
        mode = to
        queryBar.visibility = if (to == Mode.QUERY) View.VISIBLE else View.GONE
        previous.visibility = if (to == Mode.ROWS) View.VISIBLE else View.GONE
        next.visibility = previous.visibility
        tableButton.text = (table ?: getString(R.string.db_no_tables)) + " \u25BE"
        grid.removeAllViews()
        if (!load) return
        status.text = ""
        when (to) {
            Mode.ROWS -> page()
            Mode.SCHEMA -> schema()
            Mode.QUERY -> status.text = getString(R.string.db_one_statement)
        }
    }

    private fun turn(by: Int) {
        if (busy) return
        offset = (offset + by).coerceAtLeast(0)
        page()
    }

    private fun page() {
        val name = table ?: run {
            status.text = getString(R.string.db_no_tables_msg)
            return
        }
        previous.isEnabled = false
        next.isEnabled = false
        val from = offset
        background(getString(R.string.db_reading), { store.page(name, from, it) }) { rows ->
            fill(rows)
            previous.isEnabled = from > 0
            next.isEnabled = rows.more
            previous.alpha = if (previous.isEnabled) 1f else 0.4f
            next.alpha = if (next.isEnabled) 1f else 0.4f
            status.text = if (rows.rows.isEmpty()) getString(R.string.db_no_rows) else getString(R.string.db_rows_range, from + 1, from + rows.rows.size)
        }
    }

    private fun schema() {
        grid.removeAllViews()
        val own = objects.filter { it.name == table }
        val others = objects.filter { it.name != table && it.sql.isNotEmpty() }
        for (o in own + others) grid.addView(cell("${o.type} ${o.name}\n${o.sql}", heading = false, width = resources.displayMetrics.widthPixels, lines = 200))
        status.text = getString(R.string.db_tables_and_views, tables().size)
    }

    private fun runQuery() {
        val sql = queryBox.text.toString()
        grid.removeAllViews()
        background(getString(R.string.db_running), { signal ->
            val result = store.run(sql, signal)
            result to store.objects()
        }) { (result, found) ->
            objects = found
            result.first?.let { fill(it) }
            status.text = result.second
        }
    }

    private fun cell(words: String, heading: Boolean, width: Int, lines: Int = 2) = TextView(this).apply {
        text = context.ui(words)
        setTextColor(palette.text)
        textSize = 13f
        typeface = if (heading) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else Typeface.MONOSPACE
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        minimumHeight = dp(48)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setBackgroundColor(if (heading) palette.surface else palette.background)
        layoutParams = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnClickListener { full(words) }
    }

    private fun full(words: String) {
        AppTheme.dialogBuilder(this)
            .setMessage(this.ui(words))
            .setPositiveButton(getString(R.string.common_copy)) { _, _ ->
                (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("value", words))
            }
            .setNegativeButton(getString(R.string.common_close), null)
            .show().also { AppTheme.styleDialog(it, this) }
    }

    private fun fill(rows: SqliteRows) {
        grid.removeAllViews()
        val width = dp(140)
        val head = row()
        for (c in rows.columns) head.addView(cell(c, heading = true, width = width))
        grid.addView(head)
        for (values in rows.rows) {
            val line = row()
            for (v in values) line.addView(cell(v, heading = false, width = width))
            grid.addView(line)
        }
    }

    companion object {
        private const val EXTRA_PATH = "path"

        fun launch(context: Context, file: File) {
            context.startActivity(Intent(context, SqliteViewerActivity::class.java).putExtra(EXTRA_PATH, file.absolutePath))
        }
    }
}
