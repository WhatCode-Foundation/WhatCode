package com.whatcode.schema

import com.whatcode.tools.Tools
import com.whatcode.tools.Tool
import com.whatcode.tools.ToolFrame
import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.lsp.Json
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import java.io.File

/** The visual schema editor: a list and a diagram of tables, from nothing, a script, a database file or a server. */
class SchemaActivity : Activity() {

    private lateinit var palette: AppTheme.Palette
    private lateinit var title: TextView
    private lateinit var applyButton: TextView
    private lateinit var list: LinearLayout
    private lateinit var listScroll: ScrollView
    private lateinit var diagram: SchemaDiagramView
    private lateinit var tools: LinearLayout
    private var frame: ToolFrame? = null

    /** The side bar's page: tables, diagram, SQL or connections. */
    private var shownPage = 0

    private var schema = Schema()
    /** What the database holds, when one is open. */
    private var baseline: Schema? = null
    private var target: SchemaTarget? = null
    private var dialect = Dialect.SQLITE
    private var busy = false
    private val handler = Handler(Looper.getMainLooper())

    private val prefs by lazy { getSharedPreferences("schema_editor", Context.MODE_PRIVATE) }
    private val folder: File? get() = intent.getStringExtra(EXTRA_FOLDER)?.let { File(it) }?.takeIf { it.isDirectory }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
        if (Tools.blocks(this, Tool.SQL)) return
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        build()
        // The design made without a database is kept between visits.
        dialect = Dialect.entries.getOrElse(prefs.getInt("dialect", 0)) { Dialect.SQLITE }
        runCatching { schema = Schema.fromJson(prefs.getString("draft", "[]")!!) }
        refresh()
    }

    override fun onPause() {
        if (target == null) prefs.edit().putString("draft", schema.toJson()).putInt("dialect", dialect.ordinal).apply()
        super.onPause()
    }

    private fun unplaced(s: Schema) = s.tables.map { it.copy(x = 0f, y = 0f) }.toSet()

    /** Runs [then] at once, or after the person agrees to lose what was not applied. */
    private fun leaving(then: () -> Unit) {
        val old = baseline
        if (old == null || unplaced(old) == unplaced(schema)) then()
        else GitUi.confirm(this, getString(R.string.schema_discard_title), getString(R.string.schema_discard_msg), getString(R.string.schema_discard), danger = true, then = then)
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
        if (side.isOpen) side.close() else if (shownPage != 0) showPage(0) else side.back(::leaving)
    }

    private fun showPage(index: Int) {
        shownPage = index
        refresh()
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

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
            this, Tool.SQL,
            listOf(R.string.schema_page_tables, R.string.schema_diagram, R.string.schema_page_sql, R.string.schema_page_connections),
            { shownPage }, ::showPage,
        )
        frame = side
        bar.addView(side.menuButton(), LinearLayout.LayoutParams(dp(42), dp(42)))
        title = TextView(this).apply {
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.text)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Icons.button(this, Icon.MORE_VERT, getString(R.string.schema_more_desc), palette.text) { menu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(bar)

        tools = LinearLayout(this).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        applyButton = GitUi.smallButton(this, palette, getString(R.string.schema_review_changes), true) { review() }
        tools.addView(GitUi.smallButton(this, palette, getString(R.string.schema_add_table)) { addTable() })
        tools.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tools.addView(applyButton)
        root.addView(tools)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(24))
        }
        listScroll = ScrollView(this).apply { addView(list) }
        root.addView(listScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        diagram = SchemaDiagramView(this, palette, { name, x, y ->
            schema = Schema(schema.tables.map { if (it.name == name) it.copy(x = x, y = y) else it })
            diagram.schema = schema
        }, { name -> schema.table(name)?.let { tableMenu(it) } })
        root.addView(diagram, LinearLayout.LayoutParams(-1, 0, 1f))
        AppTheme.fitSystemBars(root)
        setContentView(side.wrap(root))
    }

    private fun refresh() {
        schema = schema.laidOut()
        title.text = target?.label ?: getString(R.string.schema_title_default, dialect.label)
        applyButton.text = getString(if (target == null) R.string.schema_view_sql else R.string.schema_review_changes)
        tools.visibility = if (shownPage < 2) View.VISIBLE else View.GONE
        listScroll.visibility = if (shownPage == 1) View.GONE else View.VISIBLE
        diagram.visibility = if (shownPage == 1) View.VISIBLE else View.GONE
        diagram.schema = schema
        list.removeAllViews()
        if (shownPage == 2) return sqlPage()
        if (shownPage == 3) return connectionsPage()
        if (schema.tables.isEmpty()) list.addView(line(getString(R.string.schema_empty), palette.muted) {})
        for (t in schema.tables) {
            list.addView(line(t.name, palette.text) { tableMenu(t) }.apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) })
            for (c in t.columns) {
                val notes = listOfNotNull(
                    "PK".takeIf { c.primary }, "NOT NULL".takeIf { c.notNull && !c.primary }, "UNIQUE".takeIf { c.unique },
                    "AUTO".takeIf { c.autoIncrement }, c.default.takeIf { it.isNotEmpty() }?.let { "= $it" },
                    t.keys.firstOrNull { c.name in it.columns }?.let { "→ ${it.table}" },
                )
                list.addView(line("    ${c.name}  ${c.type}  ${notes.joinToString(" · ")}", palette.text) { columnMenu(t.name, c.name) })
            }
            list.addView(line(getString(R.string.schema_add_column_row), palette.muted) { addColumn(t.name) })
        }
    }

    private fun line(words: String, color: Int, tap: () -> Unit) = TextView(this).apply {
        text = context.ui(words)
        textSize = 13f
        setTextColor(color)
        setPadding(0, dp(9), 0, dp(9))
        setOnClickListener { tap() }
    }

    // ------------------------------------------------------------------ editing

    private fun set(next: Schema) {
        schema = next
        refresh()
    }

    private fun edit(table: String, change: (Table) -> Table) = set(Schema(schema.tables.map { if (it.name == table) change(it) else it }))

    private fun askName(heading: String, initial: String, taken: List<String>, then: (String) -> Unit) =
        GitUi.ask(this, heading, listOf(Triple(getString(R.string.schema_name), initial, false)), getString(R.string.schema_ok)) { v ->
            val name = v[0].trim()
            if (name.isEmpty()) GitUi.toast(this, getString(R.string.schema_type_name))
            else if (name != initial && taken.any { it.equals(name, true) }) GitUi.toast(this, getString(R.string.schema_name_taken, name))
            else then(name)
        }

    private fun addTable() = askName(getString(R.string.schema_new_table), "", schema.tables.map { it.name }) { name ->
        val id = Column("id", if (dialect == Dialect.MYSQL) "INT" else "INTEGER", notNull = true, primary = true, autoIncrement = true)
        set(Schema(schema.tables + Table(name, listOf(id))))
    }

    private fun tableMenu(t: Table) {
        val columns = t.columns.map { "${it.name}  ${it.type}" }
        GitUi.choose(this, t.name, listOf(getString(R.string.schema_add_column), getString(R.string.schema_rename_table), getString(R.string.schema_delete_table)) + columns) { i ->
            when (i) {
                0 -> addColumn(t.name)
                1 -> askName(getString(R.string.schema_rename_item, t.name), t.name, schema.tables.map { it.name }) { set(schema.renameTable(t.name, it)) }
                2 -> GitUi.confirm(this, getString(R.string.schema_delete_item, t.name), getString(R.string.schema_delete_table_msg), getString(R.string.common_delete), danger = true) {
                    set(Schema(schema.tables.filter { it.name != t.name }.map { o -> o.copy(keys = o.keys.filter { it.table != t.name }) }))
                }
                else -> columnMenu(t.name, t.columns[i - 3].name)
            }
        }
    }

    private fun addColumn(table: String) {
        val t = schema.table(table) ?: return
        askName(getString(R.string.schema_new_column), "", t.columns.map { it.name }) { name ->
            edit(table) { it.copy(columns = it.columns + Column(name)) }
            chooseType(table, name)
        }
    }

    private fun column(table: String, column: String, change: (Column) -> Column) =
        edit(table) { t -> t.copy(columns = t.columns.map { if (it.name == column) change(it) else it }) }

    private fun chooseType(table: String, column: String) {
        val types = when (dialect) {
            Dialect.SQLITE -> listOf("INTEGER", "TEXT", "REAL", "BLOB", "NUMERIC")
            Dialect.POSTGRES -> listOf("INTEGER", "BIGINT", "TEXT", "VARCHAR(255)", "BOOLEAN", "NUMERIC(10,2)", "TIMESTAMPTZ", "DATE", "UUID", "JSONB", "BYTEA")
            Dialect.MYSQL -> listOf("INT", "BIGINT", "VARCHAR(255)", "TEXT", "TINYINT(1)", "DECIMAL(10,2)", "DATETIME", "DATE", "JSON", "BLOB")
        }
        GitUi.choose(this, getString(R.string.schema_type_of, column), types + getString(R.string.schema_other)) { i ->
            val picked = types.getOrNull(i)
            if (picked != null) column(table, column) { it.copy(type = picked) }
            else askName(getString(R.string.schema_type_of, column), "", emptyList()) { typed -> column(table, column) { it.copy(type = typed) } }
        }
    }

    private fun columnMenu(table: String, name: String) {
        val t = schema.table(table) ?: return
        val c = t.columns.firstOrNull { it.name == name } ?: return
        fun mark(on: Boolean, words: String) = (if (on) "✓ " else "") + words
        val key = t.keys.firstOrNull { name in it.columns }
        val items = listOf<Pair<String, () -> Unit>>(
            getString(R.string.common_rename) to { askName(getString(R.string.schema_rename_item, name), name, t.columns.map { it.name }) { set(schema.renameColumn(table, name, it)) } },
            getString(R.string.schema_type_label, c.type) to { chooseType(table, name) },
            mark(c.primary, getString(R.string.schema_primary_key)) to { column(table, name) { it.copy(primary = !it.primary, notNull = it.notNull || !it.primary, autoIncrement = false) } },
            mark(c.notNull, getString(R.string.schema_not_null)) to { column(table, name) { it.copy(notNull = !it.notNull || it.primary) } },
            mark(c.unique, getString(R.string.schema_unique)) to { column(table, name) { it.copy(unique = !it.unique) } },
            mark(c.autoIncrement, getString(R.string.schema_auto_increment)) to {
                if (!c.primary && !c.autoIncrement) GitUi.toast(this, getString(R.string.schema_make_pk_first))
                else column(table, name) { it.copy(autoIncrement = !it.autoIncrement) }
            },
            getString(R.string.schema_default_value) to {
                GitUi.ask(this, getString(R.string.schema_default_sql_title), listOf(Triple(getString(R.string.schema_default_hint), c.default, false)), getString(R.string.schema_ok)) { v ->
                    column(table, name) { it.copy(default = v[0].trim()) }
                }
            },
            (if (key == null) getString(R.string.schema_add_fk) else getString(R.string.schema_remove_fk, key.table)) to {
                if (key == null) addKey(table, name) else edit(table) { it.copy(keys = it.keys - key) }
            },
            getString(R.string.schema_delete_column) to {
                set(Schema(schema.tables.map { o ->
                    o.copy(
                        columns = if (o.name == table) o.columns.filter { it.name != name } else o.columns,
                        keys = o.keys.filterNot { (o.name == table && name in it.columns) || (it.table == table && name in it.targets) },
                    )
                }))
            },
        )
        GitUi.choose(this, "$table.$name", items.map { it.first }) { items[it].second() }
    }

    private fun addKey(table: String, column: String) {
        val targets = schema.tables.flatMap { t -> t.columns.filter { it.primary || it.unique }.map { t.name to it.name } }
        if (targets.isEmpty()) return GitUi.toast(this, getString(R.string.schema_no_fk_target))
        GitUi.choose(this, getString(R.string.schema_points_at, column), targets.map { "${it.first}.${it.second}" }) { i ->
            val rules = listOf("", "CASCADE", "SET NULL", "RESTRICT")
            GitUi.choose(
                this,
                getString(R.string.schema_on_delete),
                listOf(getString(R.string.schema_do_nothing), getString(R.string.schema_cascade), getString(R.string.schema_set_null), getString(R.string.schema_restrict)),
            ) { r ->
                edit(table) { it.copy(keys = it.keys + ForeignKey(listOf(column), targets[i].first, listOf(targets[i].second), rules[r])) }
            }
        }
    }

    // ------------------------------------------------------------------ menu, files and servers

    private fun menu() {
        val items = arrayListOf<Pair<String, () -> Unit>>(
            getString(R.string.schema_menu_new) to { leaving { start(Schema(), dialect, null) } },
            getString(R.string.schema_menu_open_file) to { leaving { openFile() } },
            getString(R.string.schema_menu_connect) to { showPage(3) },
            getString(R.string.schema_menu_view_sql) to { showPage(2) },
        )
        if (target == null) items += getString(R.string.schema_menu_dialect, dialect.label) to {
            GitUi.choose(this, getString(R.string.schema_dialect), Dialect.entries.map { it.label }) {
                dialect = Dialect.entries[it]
                refresh()
            }
        }
        if (com.whatcode.tools.Tools.single(this)) items += getString(R.string.main_settings) to {
            startActivity(Intent(this, com.whatcode.settings.SettingsActivity::class.java))
        }
        GitUi.choose(this, null, items.map { it.first }) { items[it].second() }
    }

    private fun start(next: Schema, d: Dialect, from: SchemaTarget?) {
        // The draft is kept aside before a database takes its place on screen.
        if (target == null && from != null) prefs.edit().putString("draft", schema.toJson()).putInt("dialect", dialect.ordinal).apply()
        target = from
        // What was opened or started shows on the Tables or Diagram page.
        if (shownPage > 1) shownPage = 0
        baseline = if (from == null) null else next
        dialect = d
        set(next)
    }

    private fun <T> background(what: String, work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        title.text = what
        Thread {
            val result = runCatching(work)
            handler.post {
                busy = false
                if (isDestroyed) return@post
                refresh()
                result.onSuccess(done).onFailure { GitUi.showMessage(this, getString(R.string.schema_error_title), it.message ?: it.javaClass.simpleName) }
            }
        }.start()
    }

    private fun load(from: SchemaTarget) = background(getString(R.string.schema_reading), { from.read() }) { start(it, from.dialect, from) }

    private fun openFile() {
        val root = folder
        val found = root?.walkTopDown()?.maxDepth(5)?.onEnter { it.name != ".git" && it.name != "node_modules" && it.name != "build" }
            ?.filter { it.isFile && it.extension.lowercase() in setOf("sql", "db", "sqlite", "sqlite3") }?.take(100)?.toList().orEmpty()
        val names = found.map { it.relativeTo(root!!).path } + getString(R.string.schema_another_sql)
        GitUi.choose(this, getString(R.string.common_open), names) { i ->
            val file = found.getOrNull(i)
            when {
                file == null -> {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK)
                }
                file.extension.equals("sql", true) -> background(getString(R.string.schema_reading), { readText(file.inputStream()) }) { script(it) }
                else -> load(SqliteTarget(file))
            }
        }
    }

    private fun readText(input: java.io.InputStream): String = input.use {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            require(bytes.size() + n <= MOST_FILE) { getString(R.string.schema_file_too_big) }
            bytes.write(buffer, 0, n)
        }
        bytes.toString("UTF-8")
    }

    private fun script(sql: String) {
        val read = SchemaParser.parse(sql)
        if (read.schema.tables.isEmpty()) return GitUi.showMessage(this, getString(R.string.schema_no_tables_title), getString(R.string.schema_no_create_table))
        GitUi.choose(this, getString(R.string.schema_written_for), Dialect.entries.map { it.label }) {
            start(read.schema, Dialect.entries[it], null)
            if (read.skipped > 0) {
                GitUi.showMessage(this, getString(R.string.schema_tables_read), getString(R.string.schema_skipped_msg, read.skipped))
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != PICK || resultCode != RESULT_OK || uri == null) return
        background(getString(R.string.schema_reading), { readText(contentResolver.openInputStream(uri)!!) }) { script(it) }
    }

    private fun connectionsPage() {
        val saved = runCatching { (Json.parse(prefs.getString("servers", "[]")!!) as List<*>).filterIsInstance<Map<*, *>>().map { server(it) } }
            .getOrDefault(emptyList())
        for (known in saved) {
            list.addView(line("${known.dialect.label}: ${known.label}", palette.text) {
                GitUi.choose(this, known.label, listOf(getString(R.string.schema_connect), getString(R.string.schema_edit), getString(R.string.schema_forget))) { a ->
                    when (a) {
                        0 -> leaving { password(known) }
                        1 -> leaving { details(known, saved - known) }
                        else -> {
                            save(saved - known)
                            refresh()
                        }
                    }
                }
            })
        }
        for ((words, d) in listOf(R.string.schema_new_postgres to Dialect.POSTGRES, R.string.schema_new_mysql to Dialect.MYSQL)) {
            list.addView(line(getString(words), palette.accent) {
                leaving { details(Server(d, "", if (d == Dialect.POSTGRES) 5432 else 3306, "", "", "require"), saved) }
            })
        }
        list.addView(line(getString(R.string.schema_menu_open_file), palette.accent) { leaving { openFile() } })
    }

    private fun server(m: Map<*, *>) = Server(
        Dialect.valueOf(m["dialect"].toString()), m["host"].toString(), m["port"].toString().toDouble().toInt(),
        m["database"].toString(), m["user"].toString(), m["tls"].toString(),
    )

    private fun save(servers: List<Server>) = prefs.edit().putString("servers", Json.write(servers.map {
        mapOf("dialect" to it.dialect.name, "host" to it.host, "port" to it.port.toString(), "database" to it.database, "user" to it.user, "tls" to it.tls)
    })).apply()

    private fun details(s: Server, others: List<Server>) = GitUi.ask(this, s.dialect.label, listOf(
        Triple(getString(R.string.schema_host), s.host, false), Triple(getString(R.string.schema_port), s.port.toString(), false), Triple(getString(R.string.schema_database), s.database, false),
        Triple(getString(R.string.schema_user), s.user, false), Triple(getString(R.string.schema_tls), s.tls, false),
    ), getString(R.string.schema_next)) { v ->
        val port = v[1].trim().toIntOrNull()
        val tls = v[4].trim().lowercase()
        if (v[0].isBlank() || v[2].isBlank() || port == null || tls !in listOf("off", "require", "verify")) {
            GitUi.toast(this, getString(R.string.schema_server_validation))
        } else {
            val made = Server(s.dialect, v[0].trim(), port, v[2].trim(), v[3].trim(), tls)
            save(others + made)
            password(made)
        }
    }

    private fun password(s: Server) = GitUi.ask(this, getString(R.string.schema_password_for, s.user), listOf(Triple(getString(R.string.schema_not_saved), "", true)), getString(R.string.schema_connect)) { v ->
        load(ServerTarget(s, v[0]))
    }

    // ------------------------------------------------------------------ SQL and applying

    private fun sqlPage() {
        val sql = runCatching { SchemaSql.create(schema, dialect) }.getOrElse {
            list.addView(line(getString(R.string.schema_not_ready) + "\n" + it.message.orEmpty(), palette.muted) {})
            return
        }
        val root = folder
        list.addView(line(getString(R.string.schema_copy_it), palette.accent) { GitUi.copy(this, "SQL", sql) })
        if (root != null) list.addView(line(getString(R.string.schema_save_to_project), palette.accent) { saveSql(root, sql) })
        list.addView(TextView(this).apply {
            text = sql
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.text)
            setTextIsSelectable(true)
        })
    }

    private fun saveSql(root: File, sql: String) {
        GitUi.ask(this, getString(R.string.schema_save_as), listOf(Triple(getString(R.string.schema_file_name), "schema.sql", false)), getString(R.string.common_save)) { v ->
            val name = v[0].trim()
            if (name.isEmpty() || '/' in name) return@ask GitUi.toast(this, getString(R.string.schema_filename_only))
            val file = File(root, name)
            val write = {
                runCatching { file.writeText(sql) }
                    .onSuccess { GitUi.toast(this, getString(R.string.schema_saved_file, name)) }
                    .onFailure { GitUi.showMessage(this, getString(R.string.schema_could_not_save), it.message.orEmpty()) }
                Unit
            }
            if (file.exists()) GitUi.confirm(this, getString(R.string.schema_replace_title, name), getString(R.string.schema_replace_msg), getString(R.string.schema_replace), danger = true, then = write)
            else write()
        }
    }

    private fun review() {
        val to = target ?: return showPage(2)
        val old = baseline ?: return
        val plan = runCatching { SchemaSql.migrate(old, schema, dialect) }.getOrElse { return GitUi.showMessage(this, getString(R.string.schema_cannot_do_that), it.message.orEmpty()) }
        if (plan.statements.isEmpty()) return GitUi.toast(this, getString(R.string.schema_nothing_to_apply))
        val words = plan.warnings.joinToString("") { "⚠ $it\n" } + "\n" + plan.statements.joinToString("\n") { "$it;" }
        GitUi.confirm(this, getString(R.string.schema_apply_title, to.label), words, getString(R.string.schema_apply), danger = plan.warnings.isNotEmpty()) {
            val wanted = schema
            background(getString(R.string.schema_applying), {
                // Someone else may have changed the database since it was read.
                check(unplaced(to.read()) == unplaced(old)) { getString(R.string.schema_changed_error) }
                to.apply(plan.statements)
                to.read()
            }) { now ->
                val placed = Schema(now.tables.map { t -> wanted.table(t.name)?.let { t.copy(x = it.x, y = it.y) } ?: t })
                start(placed, to.dialect, to)
                GitUi.toast(this, getString(R.string.schema_applied))
            }
        }
    }

    companion object {
        private const val EXTRA_FOLDER = "folder"
        private const val PICK = 1
        private const val MOST_FILE = 4 * 1024 * 1024

        /** Opens the editor. [folder] is the open project on phone storage. */
        fun open(context: Context, folder: String?) {
            context.startActivity(Intent(context, SchemaActivity::class.java).putExtra(EXTRA_FOLDER, folder))
        }
    }
}
