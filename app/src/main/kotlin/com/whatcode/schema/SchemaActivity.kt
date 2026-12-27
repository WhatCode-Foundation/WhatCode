package com.whatcode.schema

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
    private lateinit var viewButton: TextView
    private lateinit var applyButton: TextView
    private lateinit var list: LinearLayout
    private lateinit var listScroll: ScrollView
    private lateinit var diagram: SchemaDiagramView

    private var schema = Schema()
    /** What the database holds, when one is open. */
    private var baseline: Schema? = null
    private var target: SchemaTarget? = null
    private var dialect = Dialect.SQLITE
    private var drawing = false
    private var busy = false
    private val handler = Handler(Looper.getMainLooper())

    private val prefs by lazy { getSharedPreferences("schema_editor", Context.MODE_PRIVATE) }
    private val folder: File? get() = intent.getStringExtra(EXTRA_FOLDER)?.let { File(it) }?.takeIf { it.isDirectory }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppTheme.applyActivityTheme(this)
        super.onCreate(savedInstanceState)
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
        else GitUi.confirm(this, "Discard the changes?", "They have not been applied to the database.", "Discard", danger = true, then = then)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leaving { finish() }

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
        bar.addView(Icons.button(this, Icon.CLOSE, "Close", palette.text) { leaving { finish() } }, LinearLayout.LayoutParams(dp(42), dp(42)))
        title = TextView(this).apply {
            textSize = 15f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(palette.text)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Icons.button(this, Icon.MORE_VERT, "Open, connect and more", palette.text) { menu() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(bar)

        val tools = LinearLayout(this).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        viewButton = GitUi.smallButton(this, palette, "Diagram") {
            drawing = !drawing
            refresh()
        }
        applyButton = GitUi.smallButton(this, palette, "Review changes", true) { review() }
        tools.addView(GitUi.smallButton(this, palette, "Add table") { addTable() })
        tools.addView(viewButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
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
        setContentView(root)
    }

    private fun refresh() {
        schema = schema.laidOut()
        title.text = target?.label ?: "Schema · ${dialect.label}"
        viewButton.text = if (drawing) "List" else "Diagram"
        applyButton.text = if (target == null) "View SQL" else "Review changes"
        listScroll.visibility = if (drawing) View.GONE else View.VISIBLE
        diagram.visibility = if (drawing) View.VISIBLE else View.GONE
        diagram.schema = schema
        list.removeAllViews()
        if (schema.tables.isEmpty()) list.addView(line("No tables yet. Add one, or open a file or a server from ⋮.", palette.muted) {})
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
            list.addView(line("    + Add a column", palette.muted) { addColumn(t.name) })
        }
    }

    private fun line(words: String, color: Int, tap: () -> Unit) = TextView(this).apply {
        text = words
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
        GitUi.ask(this, heading, listOf(Triple("Name", initial, false)), "OK") { v ->
            val name = v[0].trim()
            if (name.isEmpty()) GitUi.toast(this, "Type a name")
            else if (name != initial && taken.any { it.equals(name, true) }) GitUi.toast(this, "$name is taken")
            else then(name)
        }

    private fun addTable() = askName("New table", "", schema.tables.map { it.name }) { name ->
        val id = Column("id", if (dialect == Dialect.MYSQL) "INT" else "INTEGER", notNull = true, primary = true, autoIncrement = true)
        set(Schema(schema.tables + Table(name, listOf(id))))
    }

    private fun tableMenu(t: Table) {
        val columns = t.columns.map { "${it.name}  ${it.type}" }
        GitUi.choose(this, t.name, listOf("Add a column", "Rename the table", "Delete the table") + columns) { i ->
            when (i) {
                0 -> addColumn(t.name)
                1 -> askName("Rename ${t.name}", t.name, schema.tables.map { it.name }) { set(schema.renameTable(t.name, it)) }
                2 -> GitUi.confirm(this, "Delete ${t.name}?", "Foreign keys that point at it are removed too.", "Delete", danger = true) {
                    set(Schema(schema.tables.filter { it.name != t.name }.map { o -> o.copy(keys = o.keys.filter { it.table != t.name }) }))
                }
                else -> columnMenu(t.name, t.columns[i - 3].name)
            }
        }
    }

    private fun addColumn(table: String) {
        val t = schema.table(table) ?: return
        askName("New column", "", t.columns.map { it.name }) { name ->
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
        GitUi.choose(this, "Type of $column", types + "Other…") { i ->
            val picked = types.getOrNull(i)
            if (picked != null) column(table, column) { it.copy(type = picked) }
            else askName("Type of $column", "", emptyList()) { typed -> column(table, column) { it.copy(type = typed) } }
        }
    }

    private fun columnMenu(table: String, name: String) {
        val t = schema.table(table) ?: return
        val c = t.columns.firstOrNull { it.name == name } ?: return
        fun mark(on: Boolean, words: String) = (if (on) "✓ " else "") + words
        val key = t.keys.firstOrNull { name in it.columns }
        val items = listOf<Pair<String, () -> Unit>>(
            "Rename" to { askName("Rename $name", name, t.columns.map { it.name }) { set(schema.renameColumn(table, name, it)) } },
            "Type: ${c.type}" to { chooseType(table, name) },
            mark(c.primary, "Primary key") to { column(table, name) { it.copy(primary = !it.primary, notNull = it.notNull || !it.primary, autoIncrement = false) } },
            mark(c.notNull, "Not null") to { column(table, name) { it.copy(notNull = !it.notNull || it.primary) } },
            mark(c.unique, "Unique") to { column(table, name) { it.copy(unique = !it.unique) } },
            mark(c.autoIncrement, "Auto increment") to {
                if (!c.primary && !c.autoIncrement) GitUi.toast(this, "Make it the primary key first")
                else column(table, name) { it.copy(autoIncrement = !it.autoIncrement) }
            },
            "Default value…" to {
                GitUi.ask(this, "Default, as written in SQL", listOf(Triple("Such as 0 or 'new'", c.default, false)), "OK") { v ->
                    column(table, name) { it.copy(default = v[0].trim()) }
                }
            },
            (if (key == null) "Add a foreign key…" else "Remove the foreign key to ${key.table}") to {
                if (key == null) addKey(table, name) else edit(table) { it.copy(keys = it.keys - key) }
            },
            "Delete the column" to {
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
        if (targets.isEmpty()) return GitUi.toast(this, "No table has a primary key or a unique column to point at")
        GitUi.choose(this, "$column points at", targets.map { "${it.first}.${it.second}" }) { i ->
            val rules = listOf("", "CASCADE", "SET NULL", "RESTRICT")
            GitUi.choose(this, "When that row is deleted", listOf("Do nothing", "Delete this row too", "Set it to NULL", "Refuse")) { r ->
                edit(table) { it.copy(keys = it.keys + ForeignKey(listOf(column), targets[i].first, listOf(targets[i].second), rules[r])) }
            }
        }
    }

    // ------------------------------------------------------------------ menu, files and servers

    private fun menu() {
        val items = arrayListOf<Pair<String, () -> Unit>>(
            "New design" to { leaving { start(Schema(), dialect, null) } },
            "Open a .sql or database file…" to { leaving { openFile() } },
            "Connect to a server…" to { leaving { connect() } },
            "View as SQL" to { showSql() },
        )
        if (target == null) items += "Dialect: ${dialect.label}" to {
            GitUi.choose(this, "Dialect", Dialect.entries.map { it.label }) {
                dialect = Dialect.entries[it]
                refresh()
            }
        }
        GitUi.choose(this, null, items.map { it.first }) { items[it].second() }
    }

    private fun start(next: Schema, d: Dialect, from: SchemaTarget?) {
        // The draft is kept aside before a database takes its place on screen.
        if (target == null && from != null) prefs.edit().putString("draft", schema.toJson()).putInt("dialect", dialect.ordinal).apply()
        target = from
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
                result.onSuccess(done).onFailure { GitUi.showMessage(this, "That did not work", it.message ?: it.javaClass.simpleName) }
            }
        }.start()
    }

    private fun load(from: SchemaTarget) = background("Reading…", { from.read() }) { start(it, from.dialect, from) }

    private fun openFile() {
        val root = folder
        val found = root?.walkTopDown()?.maxDepth(5)?.onEnter { it.name != ".git" && it.name != "node_modules" && it.name != "build" }
            ?.filter { it.isFile && it.extension.lowercase() in setOf("sql", "db", "sqlite", "sqlite3") }?.take(100)?.toList().orEmpty()
        val names = found.map { it.relativeTo(root!!).path } + "Another .sql file on this phone…"
        GitUi.choose(this, "Open", names) { i ->
            val file = found.getOrNull(i)
            when {
                file == null -> {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK)
                }
                file.extension.equals("sql", true) -> background("Reading…", { readText(file.inputStream()) }) { script(it) }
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
            require(bytes.size() + n <= MOST_FILE) { "The file is too big" }
            bytes.write(buffer, 0, n)
        }
        bytes.toString("UTF-8")
    }

    private fun script(sql: String) {
        val read = SchemaParser.parse(sql)
        if (read.schema.tables.isEmpty()) return GitUi.showMessage(this, "No tables", "No CREATE TABLE statement could be read.")
        GitUi.choose(this, "Written for", Dialect.entries.map { it.label }) {
            start(read.schema, Dialect.entries[it], null)
            if (read.skipped > 0) {
                GitUi.showMessage(this, "Tables read", "${read.skipped} other statements, such as inserts or indexes, were left out. Saving makes a new file and does not keep them.")
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != PICK || resultCode != RESULT_OK || uri == null) return
        background("Reading…", { readText(contentResolver.openInputStream(uri)!!) }) { script(it) }
    }

    private fun connect() {
        val saved = runCatching { (Json.parse(prefs.getString("servers", "[]")!!) as List<*>).filterIsInstance<Map<*, *>>().map { server(it) } }
            .getOrDefault(emptyList())
        GitUi.choose(this, "Servers", saved.map { "${it.dialect.label}: ${it.label}" } + "New PostgreSQL…" + "New MySQL or MariaDB…") { i ->
            val known = saved.getOrNull(i)
            val d = known?.dialect ?: if (i == saved.size) Dialect.POSTGRES else Dialect.MYSQL
            if (known == null) return@choose details(Server(d, "", if (d == Dialect.POSTGRES) 5432 else 3306, "", "", "require"), saved)
            GitUi.choose(this, known.label, listOf("Connect", "Edit", "Forget")) { a ->
                when (a) {
                    0 -> password(known)
                    1 -> details(known, saved - known)
                    else -> save(saved - known)
                }
            }
        }
    }

    private fun server(m: Map<*, *>) = Server(
        Dialect.valueOf(m["dialect"].toString()), m["host"].toString(), m["port"].toString().toDouble().toInt(),
        m["database"].toString(), m["user"].toString(), m["tls"].toString(),
    )

    private fun save(servers: List<Server>) = prefs.edit().putString("servers", Json.write(servers.map {
        mapOf("dialect" to it.dialect.name, "host" to it.host, "port" to it.port.toString(), "database" to it.database, "user" to it.user, "tls" to it.tls)
    })).apply()

    private fun details(s: Server, others: List<Server>) = GitUi.ask(this, s.dialect.label, listOf(
        Triple("Host", s.host, false), Triple("Port", s.port.toString(), false), Triple("Database", s.database, false),
        Triple("User", s.user, false), Triple("TLS: off, require or verify", s.tls, false),
    ), "Next") { v ->
        val port = v[1].trim().toIntOrNull()
        val tls = v[4].trim().lowercase()
        if (v[0].isBlank() || v[2].isBlank() || port == null || tls !in listOf("off", "require", "verify")) {
            GitUi.toast(this, "Fill in the host, port and database, and off, require or verify for TLS")
        } else {
            val made = Server(s.dialect, v[0].trim(), port, v[2].trim(), v[3].trim(), tls)
            save(others + made)
            password(made)
        }
    }

    private fun password(s: Server) = GitUi.ask(this, "Password for ${s.user}", listOf(Triple("Not saved", "", true)), "Connect") { v ->
        load(ServerTarget(s, v[0]))
    }

    // ------------------------------------------------------------------ SQL and applying

    private fun showSql() {
        val sql = runCatching { SchemaSql.create(schema, dialect) }.getOrElse { return GitUi.showMessage(this, "Not ready", it.message.orEmpty()) }
        val root = folder
        val actions = listOf("Read it", "Copy it") + listOfNotNull("Save to a .sql file in the project".takeIf { root != null })
        GitUi.choose(this, "SQL for ${dialect.label}", actions) { i ->
            when (i) {
                0 -> GitUi.showMessage(this, dialect.label, sql)
                1 -> GitUi.copy(this, "SQL", sql)
                else -> GitUi.ask(this, "Save as", listOf(Triple("File name", "schema.sql", false)), "Save") { v ->
                    val name = v[0].trim()
                    if (name.isEmpty() || '/' in name) return@ask GitUi.toast(this, "Type a file name without folders")
                    val file = File(root, name)
                    val write = {
                        runCatching { file.writeText(sql) }
                            .onSuccess { GitUi.toast(this, "Saved $name") }
                            .onFailure { GitUi.showMessage(this, "Could not save", it.message.orEmpty()) }
                        Unit
                    }
                    if (file.exists()) GitUi.confirm(this, "Replace $name?", "The file there now is lost.", "Replace", danger = true, then = write)
                    else write()
                }
            }
        }
    }

    private fun review() {
        val to = target ?: return showSql()
        val old = baseline ?: return
        val plan = runCatching { SchemaSql.migrate(old, schema, dialect) }.getOrElse { return GitUi.showMessage(this, "Cannot do that", it.message.orEmpty()) }
        if (plan.statements.isEmpty()) return GitUi.toast(this, "Nothing to apply")
        val words = plan.warnings.joinToString("") { "⚠ $it\n" } + "\n" + plan.statements.joinToString("\n") { "$it;" }
        GitUi.confirm(this, "Apply to ${to.label}?", words, "Apply", danger = plan.warnings.isNotEmpty()) {
            val wanted = schema
            background("Applying…", {
                // Someone else may have changed the database since it was read.
                check(unplaced(to.read()) == unplaced(old)) { "The database changed since it was opened. Open it again." }
                to.apply(plan.statements)
                to.read()
            }) { now ->
                val placed = Schema(now.tables.map { t -> wanted.table(t.name)?.let { t.copy(x = it.x, y = it.y) } ?: t })
                start(placed, to.dialect, to)
                GitUi.toast(this, "Applied")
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
