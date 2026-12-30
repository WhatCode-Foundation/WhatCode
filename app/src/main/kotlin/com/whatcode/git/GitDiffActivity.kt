package com.whatcode.git

import com.whatcode.ui.Glyph
import com.whatcode.ui.ui
import com.whatcode.settings.TweakSettings
import com.whatcode.adaptive.savedWidths
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.adaptive.WindowSize
import com.whatcode.editor.Highlighter
import com.whatcode.editor.Lang
import com.whatcode.editor.SyntaxScheme
import com.whatcode.settings.AppearanceSettings
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons

/**
 * One file's diff, or the files of a commit one after the other. Lines can be shown under each other or side by side
 * (changed words are marked inside a changed line), in the colours of the file's language. A tap on a line opens the
 * file there. Where git can take it, a hunk (or the lines picked with a long press) is staged, unstaged or thrown away
 * from here.
 */
class GitDiffActivity : Activity() {

    enum class Kind { WORK, STAGED, UNTRACKED, COMMIT, BETWEEN, STASH }

    private lateinit var palette: AppTheme.Palette
    private lateinit var repo: GitRepo
    private lateinit var actions: GitActions
    private lateinit var kind: Kind
    private var onlyPath: String? = null
    private var refA = ""
    private var refB = ""

    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var fileBar: LinearLayout
    private lateinit var fileName: TextView
    private lateinit var list: ListView
    private lateinit var emptyView: TextView
    private lateinit var bottom: LinearLayout
    private lateinit var sideButton: View

    private var files: List<DiffFile> = emptyList()
    private var current = 0
    private var items: List<Item> = emptyList()
    private val adapter = DiffAdapter()
    private var loading = false

    // View options, kept between visits.
    private val prefs by lazy { getSharedPreferences(GitPrefs.FILE, Context.MODE_PRIVATE) }
    private var context = 3
    private var ignoreSpace = false

    /** 0 chooses by the width of the screen, 1 is lines under each other, 2 is side by side. */
    private var layoutMode = 0

    // Lines picked with a long press: hunk index * 100000 + index of the line in the hunk.
    private val picked = LinkedHashSet<Int>()
    private val selecting: Boolean get() = picked.isNotEmpty()

    /** The colours of the syntax, or null when highlighting is off. */
    private var scheme: SyntaxScheme? = null

    private sealed class Item {
        class Header(val file: DiffFile) : Item()
        class Hunk(val hunkIndex: Int, val hunk: DiffHunk) : Item()
        class Line(val hunkIndex: Int, val lineIndex: Int, val line: DiffLine, val marks: List<IntRange>, val colors: List<ColorSpan>) : Item()
        class Pair(
            val row: GitDiff.Pair2,
            val left: List<IntRange>,
            val right: List<IntRange>,
            val leftColors: List<ColorSpan>,
            val rightColors: List<ColorSpan>,
        ) : Item()
        class Note(val text: String) : Item()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.applyWindow(this)
        palette = AppTheme.palette(this)
        WindowSize.widths = savedWidths(TweakSettings(this))
        val cwd = intent.getStringExtra(EXTRA_CWD)
        if (cwd == null) {
            finish()
            return
        }
        repo = GitRepo(cwd)
        actions = GitActions(this, repo) { reload() }
        kind = runCatching { Kind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: "WORK") }.getOrDefault(Kind.WORK)
        onlyPath = intent.getStringExtra(EXTRA_PATH)
        refA = intent.getStringExtra(EXTRA_A).orEmpty()
        refB = intent.getStringExtra(EXTRA_B).orEmpty()
        context = prefs.getInt(GitPrefs.CONTEXT, GitPrefs.DEFAULT_CONTEXT)
        ignoreSpace = prefs.getBoolean(GitPrefs.IGNORE_SPACE, false)
        layoutMode = prefs.getInt(GitPrefs.LAYOUT, 0)
        val appearance = AppearanceSettings(this)
        if (appearance.syntaxHighlighting) {
            scheme = SyntaxScheme.of(palette.isLight, palette.editor, appearance.syntaxOverrides(palette.isLight))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
        }
        root.addView(topBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(buildFileBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val body = android.widget.FrameLayout(this)
        list = ListView(this).apply {
            divider = null
            setBackgroundColor(palette.editor)
            this.adapter = this@GitDiffActivity.adapter
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = true
            setOnItemClickListener { _, _, position, _ -> onTap(items.getOrNull(position)) }
            setOnItemLongClickListener { _, _, position, _ ->
                onLongPress(items.getOrNull(position))
                true
            }
        }
        body.addView(list, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        emptyView = TextView(this).apply {
            setTextColor(palette.muted)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        body.addView(emptyView, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        root.addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        AppTheme.fitSystemBars(root)
        setContentView(root)
        titleView.text = when (kind) {
            Kind.WORK -> getString(R.string.git_diff_changes)
            Kind.STAGED -> getString(R.string.git_diff_staged_changes)
            Kind.UNTRACKED -> getString(R.string.git_diff_new_file)
            Kind.COMMIT -> getString(R.string.git_diff_commit_title, refA.take(7))
            Kind.BETWEEN -> shortRef(refA) + " \u2192 " + shortRef(refB)
            Kind.STASH -> refA
        }
        subtitleView.text = onlyPath.orEmpty()
        subtitleView.visibility = if (onlyPath == null) View.GONE else View.VISIBLE
        reload()
    }

    private fun dp(v: Int) = GitUi.dp(this, v)

    private fun alive() = !isFinishing && !isDestroyed

    /** A commit by the start of its hash, a branch or tag by its name, and nothing as the working tree. */
    private fun shortRef(ref: String): String = when {
        ref.isEmpty() -> getString(R.string.git_diff_working_tree)
        ref.length == 40 && ref.all { it in "0123456789abcdef" } -> ref.take(7)
        else -> ref
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Turning the phone changes between lines under each other and side by side, unless one was chosen.
        if (::list.isInitialized && layoutMode == 0 && !loading) {
            picked.clear()
            rebuild()
        }
    }

    // ------------------------------------------------------------------ the bars

    private fun topBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        bar.addView(Icons.button(this, Icon.CLOSE, getString(R.string.common_close), palette.text) { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleView = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleView = TextView(this).apply {
            setTextColor(palette.muted)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        col.addView(titleView)
        col.addView(subtitleView)
        bar.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        sideButton = TextView(this).apply {
            text = Glyph.of("\u21C6")
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            contentDescription = getString(R.string.git_diff_layout_desc)
            background = AppTheme.pressable(this@GitDiffActivity, palette.surface, palette.ripple, 12f)
            setOnClickListener {
                layoutMode = if (sideBySide()) 1 else 2
                prefs.edit().putInt(GitPrefs.LAYOUT, layoutMode).apply()
                picked.clear()
                rebuild()
            }
        }
        bar.addView(sideButton, LinearLayout.LayoutParams(dp(42), dp(42)))
        val more = TextView(this).apply {
            text = Glyph.of("\u22EE")
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(palette.text)
            contentDescription = getString(R.string.git_menu)
            background = AppTheme.pressable(this@GitDiffActivity, palette.surface, palette.ripple, 12f)
        }
        more.setOnClickListener { menu() }
        bar.addView(more, LinearLayout.LayoutParams(dp(42), dp(42)))
        return bar
    }

    private fun buildFileBar(): View {
        fileBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.rail)
            visibility = View.GONE
        }
        fun arrow(icon: Icon, label: String, step: Int) = Icons.button(this, icon, label, palette.text) { goTo(current + step) }
        fileBar.addView(arrow(Icon.PREVIOUS, getString(R.string.git_diff_prev_file), -1), LinearLayout.LayoutParams(dp(42), dp(40)))
        fileName = TextView(this).apply {
            setTextColor(palette.text)
            textSize = 13f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setOnClickListener { chooseFile() }
        }
        fileBar.addView(fileName, LinearLayout.LayoutParams(0, dp(40), 1f))
        fileBar.addView(arrow(Icon.NEXT, getString(R.string.git_diff_next_file), 1), LinearLayout.LayoutParams(dp(42), dp(40)))
        return fileBar
    }

    private fun sideBySide(): Boolean = when (layoutMode) {
        1 -> false
        2 -> true
        else -> WindowSize.canSplit(resources.configuration.screenWidthDp)
    }

    private fun menu() {
        val file = files.getOrNull(current)
        val labels = arrayListOf<String>()
        val acts = arrayListOf<() -> Unit>()
        labels.add(if (ignoreSpace) getString(R.string.git_diff_show_whitespace) else getString(R.string.git_diff_ignore_whitespace))
        acts.add {
            ignoreSpace = !ignoreSpace
            prefs.edit().putBoolean(GitPrefs.IGNORE_SPACE, ignoreSpace).apply()
            picked.clear()
            reload()
        }
        labels.add(getString(R.string.git_diff_context_lines, context))
        acts.add {
            val sizes = GitPrefs.CONTEXT_PRESETS
            GitUi.choose(this, getString(R.string.git_diff_context_title), sizes.map { if (it == 100) getString(R.string.git_diff_context_100) else "$it" }) { i ->
                context = sizes[i]
                prefs.edit().putInt(GitPrefs.CONTEXT, context).apply()
                reload()
            }
        }
        if (file != null && !file.isDeleted && !file.binary) {
            labels.add(getString(R.string.git_diff_open_file))
            acts.add { openFile(file.path, 0) }
            labels.add(getString(R.string.git_diff_blame))
            acts.add { GitScreenActivity.open(this, repo.cwd, GitScreenActivity.Tab.BLAME, path = file.path) }
            labels.add(getString(R.string.git_diff_file_history))
            acts.add { GitScreenActivity.open(this, repo.cwd, GitScreenActivity.Tab.HISTORY, path = file.path) }
        }
        if (file != null) {
            labels.add(getString(R.string.git_diff_copy_patch))
            acts.add { GitUi.copy(this, "patch", file.header.joinToString("\n") + "\n" + file.hunks.joinToString("") { hunkText(it) }) }
        }
        GitUi.choose(this, null, labels) { i -> acts[i]() }
    }

    private fun hunkText(h: DiffHunk): String = h.header + "\n" + h.lines.joinToString("") { it.mark + it.text + "\n" }

    /** Opens a file of the repository (this screen's folder is its top) at [line], counted from 1. */
    private fun openFile(path: String, line: Int) {
        GitUi.openInEditor(this, "${repo.cwd}/$path", line)
    }

    // ------------------------------------------------------------------ loading

    private fun reload() {
        if (!alive() || loading) return
        loading = true
        val path = onlyPath
        val args = when (kind) {
            Kind.WORK -> GitCommands.diff(path, staged = false, context = context, ignoreSpace = ignoreSpace)
            Kind.STAGED -> GitCommands.diff(path, staged = true, context = context, ignoreSpace = ignoreSpace)
            Kind.UNTRACKED -> GitCommands.diffUntracked(path.orEmpty(), context)
            Kind.COMMIT -> GitCommands.diffCommit(refA, path, context, ignoreSpace)
            Kind.BETWEEN -> GitCommands.diffBetween(refA, refB, path, context, ignoreSpace)
            Kind.STASH -> GitCommands.diffStash(refA, path, context)
        }
        repo.diff(args) { r ->
            if (!alive()) return@diff
            when (r) {
                is GitResult.Failed -> {
                    loading = false
                    files = emptyList()
                    showEmpty(r.failure.words())
                }
                // A stash keeps the new files apart; a stash without any answers that there is no such commit.
                is GitResult.Ok -> if (kind == Kind.STASH && path == null) {
                    repo.diff(GitCommands.diffStashUntracked(refA, context)) { more ->
                        if (alive()) loaded(r.value + (more as? GitResult.Ok)?.value.orEmpty())
                    }
                } else {
                    loaded(r.value)
                }
            }
        }
    }

    private fun loaded(found: List<DiffFile>) {
        loading = false
        files = found
        if (current >= files.size) current = (files.size - 1).coerceAtLeast(0)
        picked.clear()
        rebuild()
    }

    private fun showEmpty(text: String) {
        items = emptyList()
        adapter.notifyDataSetChanged()
        emptyView.text = emptyView.context.ui(text)
        emptyView.visibility = View.VISIBLE
        fileBar.visibility = View.GONE
        buildBottom()
    }

    private fun goTo(i: Int) {
        if (i !in files.indices) return
        current = i
        picked.clear()
        rebuild()
        list.setSelection(0)
    }

    private fun chooseFile() {
        val labels = files.map { f ->
            val letter = when {
                f.isNew -> 'A'
                f.isDeleted -> 'D'
                f.isRename -> 'R'
                else -> 'M'
            }
            "$letter  ${f.path}" + if (f.binary) getString(R.string.git_diff_binary_tag) else "  +${f.added} \u2212${f.removed}"
        }
        GitUi.choose(this, getString(R.string.git_diff_files_count, files.size), labels) { goTo(it) }
    }

    /** Builds the list for the file that shows. */
    private fun rebuild() {
        if (files.isEmpty()) {
            showEmpty(
                when (kind) {
                    Kind.WORK -> getString(R.string.git_diff_empty_work)
                    Kind.STAGED -> getString(R.string.git_diff_empty_staged)
                    else -> getString(R.string.git_diff_empty_other)
                },
            )
            return
        }
        emptyView.visibility = View.GONE
        val file = files[current]
        fileBar.visibility = if (files.size > 1) View.VISIBLE else View.GONE
        fileName.text = "${current + 1} / ${files.size}   ${file.path}"
        if (onlyPath == null) subtitleView.text = "" else subtitleView.text = onlyPath
        subtitleView.visibility = if (onlyPath == null) View.GONE else View.VISIBLE

        val out = ArrayList<Item>()
        out.add(Item.Header(file))
        if (file.binary) out.add(Item.Note(getString(R.string.git_diff_binary_note)))
        else if (file.hunks.isEmpty()) out.add(Item.Note(if (file.isRename) getString(R.string.git_diff_renamed_no_change) else getString(R.string.git_diff_mode_or_empty)))
        val side = sideBySide()
        for ((hi, h) in file.hunks.withIndex()) {
            out.add(Item.Hunk(hi, h))
            val inline = GitDiff.inlineForHunk(h)
            val colors = if (scheme == null) emptyMap() else DiffColors.of(h, lang(file))
            if (side) {
                // Marks for a row are found through the lines the row holds.
                val index = HashMap<DiffLine, Int>()
                h.lines.forEachIndexed { i, l -> index[l] = i }
                for (row in GitDiff.sideBySide(h)) {
                    val l = row.left?.let { index[it] }?.let { inline[it] }.orEmpty().takeIf { row.left?.removed == true }.orEmpty()
                    val r = row.right?.let { index[it] }?.let { inline[it] }.orEmpty().takeIf { row.right?.added == true }.orEmpty()
                    out.add(
                        Item.Pair(
                            row, l, r,
                            row.left?.let { index[it] }?.let { colors[it] }.orEmpty(),
                            row.right?.let { index[it] }?.let { colors[it] }.orEmpty(),
                        ),
                    )
                }
            } else {
                for ((li, l) in h.lines.withIndex()) {
                    if (l.note) out.add(Item.Note(l.text.trim())) else out.add(Item.Line(hi, li, l, inline[li].orEmpty(), colors[li].orEmpty()))
                }
            }
        }
        items = out
        adapter.notifyDataSetChanged()
        buildBottom()
    }

    // ------------------------------------------------------------------ what a tap does

    private fun lang(file: DiffFile): Lang = Highlighter.languageFor(file.path.substringAfterLast('/'))

    private fun onTap(item: Item?) {
        if (selecting) {
            if (item is Item.Line && item.line.changed) togglePick(item)
            return
        }
        val file = files.getOrNull(current) ?: return
        // An old commit's line numbers say little about the file as it is now, but they are still the nearest place.
        val number = when (item) {
            is Item.Line -> if (item.line.newNo > 0) item.line.newNo else item.hunkIndex.let { newLineNear(file, it, item.line) }
            is Item.Pair -> item.row.right?.newNo?.takeIf { it > 0 } ?: 0
            else -> 0
        }
        if (number <= 0 || file.isDeleted) return
        GitUi.choose(this, null, listOf(getString(R.string.git_diff_open_at_line, number))) { openFile(file.path, number) }
    }

    /** Where a removed line was, as a line of the new file: the next line that is still there. */
    private fun newLineNear(file: DiffFile, hunkIndex: Int, line: DiffLine): Int {
        val hunk = file.hunks.getOrNull(hunkIndex) ?: return 0
        val at = hunk.lines.indexOf(line)
        return hunk.lines.drop(at + 1).firstOrNull { it.newNo > 0 }?.newNo ?: hunk.newStart.coerceAtLeast(1)
    }

    private fun onLongPress(item: Item?) {
        if (item is Item.Line && item.line.changed && canPatch()) togglePick(item)
    }

    private fun key(i: Item.Line) = i.hunkIndex * 100000 + i.lineIndex

    private fun togglePick(i: Item.Line) {
        val k = key(i)
        if (!picked.add(k)) picked.remove(k)
        adapter.notifyDataSetChanged()
        buildBottom()
    }

    /** Git takes a patch only for what is in the work tree or the index, and only when whitespace is not left out of it. */
    private fun canPatch(): Boolean = !ignoreSpace && (kind == Kind.WORK || kind == Kind.STAGED) && files.getOrNull(current)?.binary == false

    // ------------------------------------------------------------------ staging, unstaging, discarding

    private fun applyPatches(patches: List<String>, args: List<String>, title: String) {
        fun next(i: Int) {
            if (i >= patches.size) {
                picked.clear()
                reload()
                return
            }
            repo.change(args, GitRunOptions(stdin = patches[i])) { err ->
                if (!alive()) return@change
                if (err != null) {
                    GitUi.showMessage(this, getString(R.string.git_action_failed, title), err)
                    reload()
                } else {
                    next(i + 1)
                }
            }
        }
        next(0)
    }

    private fun hunkAction(h: DiffHunk, action: String) {
        val file = files[current]
        val patch = GitDiff.patchForHunk(file, h)
        when (action) {
            "stage" -> applyPatches(listOf(patch), GitCommands.applyToIndex(false), getString(R.string.git_stage))
            "unstage" -> applyPatches(listOf(patch), GitCommands.applyToIndex(true), getString(R.string.git_unstage))
            "discard" -> GitUi.confirm(this, getString(R.string.git_discard_hunk_title), getString(R.string.git_discard_hunk_message), getString(R.string.git_discard), danger = true) {
                applyPatches(listOf(patch), GitCommands.discardPatch(), getString(R.string.git_discard))
            }
        }
    }

    private fun pickedPatches(reverse: Boolean): List<String> {
        val file = files[current]
        val byHunk = picked.groupBy { it / 100000 }
        val out = ArrayList<String>()
        // Later hunks first: each patch carries its own line numbers, and the earlier ones then stay where they were.
        for (hi in byHunk.keys.sortedDescending()) {
            val h = file.hunks.getOrNull(hi) ?: continue
            val p = GitDiff.patchForLines(file, h, byHunk[hi].orEmpty().map { it % 100000 }.toSet(), reverse)
            if (p != null) out.add(p)
        }
        return out
    }

    private fun buildBottom() {
        bottom.removeAllViews()
        val file = files.getOrNull(current)
        fun add(label: String, primary: Boolean = false, tap: () -> Unit) {
            bottom.addView(
                GitUi.smallButton(this, palette, label, primary, tap),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (bottom.childCount > 0) marginStart = dp(6) },
            )
        }
        if (selecting) {
            val n = picked.size
            when (kind) {
                Kind.WORK -> {
                    add(resources.getQuantityString(R.plurals.git_stage_lines, n, n), true) { applyPatches(pickedPatches(false), GitCommands.applyToIndex(false), getString(R.string.git_stage)) }
                    add(getString(R.string.git_discard)) {
                        GitUi.confirm(this, resources.getQuantityString(R.plurals.git_discard_lines_title, n, n), getString(R.string.git_discard_lines_message), getString(R.string.git_discard), danger = true) {
                            applyPatches(pickedPatches(true), GitCommands.discardPatch(), getString(R.string.git_discard))
                        }
                    }
                }
                else -> add(resources.getQuantityString(R.plurals.git_unstage_lines, n, n), true) { applyPatches(pickedPatches(true), GitCommands.applyToIndex(true), getString(R.string.git_unstage)) }
            }
            add(getString(R.string.common_cancel)) {
                picked.clear()
                adapter.notifyDataSetChanged()
                buildBottom()
            }
            bottom.visibility = View.VISIBLE
            return
        }
        if (file == null) {
            bottom.visibility = View.GONE
            return
        }
        when (kind) {
            Kind.WORK -> {
                add(getString(R.string.git_stage_file), true) { actions.run(getString(R.string.git_stage), GitCommands.stage(listOf(file.path))) }
                add(getString(R.string.git_discard_file)) {
                    GitUi.confirm(this, getString(R.string.git_discard_file_title, file.path.substringAfterLast('/')), getString(R.string.git_discard_file_message), getString(R.string.git_discard), danger = true) {
                        actions.run(getString(R.string.git_discard), GitCommands.discard(listOf(file.path)))
                    }
                }
            }
            Kind.STAGED -> add(getString(R.string.git_unstage_file), true) { actions.run(getString(R.string.git_unstage), GitCommands.unstage(listOf(file.path))) }
            Kind.UNTRACKED -> add(getString(R.string.git_stage_file), true) { actions.run(getString(R.string.git_stage), GitCommands.stage(listOf(file.path))) }
            Kind.COMMIT -> if (!file.isDeleted) add(getString(R.string.git_restore_from_commit)) { restoreFromCommit(file) }
            else -> Unit
        }
        bottom.visibility = if (bottom.childCount == 0) View.GONE else View.VISIBLE
    }

    private fun restoreFromCommit(file: DiffFile) {
        GitUi.confirm(
            this, getString(R.string.git_restore_file_title, file.path.substringAfterLast('/')),
            getString(R.string.git_restore_file_message),
            getString(R.string.git_restore), danger = true,
        ) { actions.run(getString(R.string.git_restore), GitCommands.restoreFrom(refA, file.path)) }
    }

    // ------------------------------------------------------------------ drawing

    private val addBg get() = if (palette.isLight) 0xFFDFF5E1.toInt() else 0xFF123D22.toInt()
    private val delBg get() = if (palette.isLight) 0xFFFADBD8.toInt() else 0xFF4A1B1E.toInt()
    private val addStrong get() = if (palette.isLight) 0xFFA7E3B0.toInt() else 0xFF1F7A3B.toInt()
    private val delStrong get() = if (palette.isLight) 0xFFF1A9A4.toInt() else 0xFF8E2A30.toInt()
    private val pickedBg get() = if (palette.isLight) 0xFFFFE9A8.toInt() else 0xFF5A4A12.toInt()

    private fun numberView(): TextView = TextView(this).apply {
        setTextColor(palette.muted)
        textSize = 10f
        typeface = Typeface.MONOSPACE
        gravity = Gravity.END or Gravity.TOP
        setPadding(dp(2), dp(2), dp(4), dp(2))
    }

    private fun marked(text: String, ranges: List<IntRange>, color: Int, colors: List<ColorSpan>): CharSequence {
        if (ranges.isEmpty() && colors.isEmpty()) return text
        val s = SpannableString(text)
        val syntax = scheme
        if (syntax != null) {
            for (c in colors) {
                val end = c.end.coerceAtMost(text.length)
                if (c.start in 0 until end) {
                    s.setSpan(ForegroundColorSpan(syntax.resolve(c.marker)), c.start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        for (r in ranges) {
            val end = (r.last + 1).coerceAtMost(text.length)
            if (r.first in 0 until end) s.setSpan(BackgroundColorSpan(color), r.first, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    private inner class DiffAdapter : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getViewTypeCount(): Int = 5
        override fun getItemViewType(position: Int): Int = when (items[position]) {
            is Item.Header -> 0
            is Item.Hunk -> 1
            is Item.Line -> 2
            is Item.Pair -> 3
            is Item.Note -> 4
        }

        // Views are made fresh: a diff is short enough, and each kind of row is cheap.
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = when (val it = items[position]) {
            is Item.Header -> headerView(it.file)
            is Item.Hunk -> hunkView(it)
            is Item.Line -> lineView(it)
            is Item.Pair -> pairView(it)
            is Item.Note -> TextView(this@GitDiffActivity).apply {
                text = it.text
                setTextColor(palette.muted)
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setPadding(dp(12), dp(4), dp(12), dp(4))
            }
        }
    }

    private fun headerView(f: DiffFile): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        col.addView(TextView(this).apply {
            text = f.path
            setTextColor(palette.text)
            textSize = 13f
            typeface = Typeface.MONOSPACE
        })
        val sub = buildString {
            if (f.isRename) append(getString(R.string.git_diff_renamed_from, f.oldPath))
            if (f.isNew) append(getString(R.string.git_diff_new_file_tag))
            if (f.isDeleted) append(getString(R.string.git_diff_deleted_tag))
            if (!f.binary) append("+${f.added}  \u2212${f.removed}")
        }.trim()
        if (sub.isNotEmpty()) col.addView(TextView(this).apply {
            text = sub
            setTextColor(palette.muted)
            textSize = 11f
        })
        return col
    }

    private fun hunkView(item: Item.Hunk): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.rail)
            setPadding(dp(10), dp(2), dp(4), dp(2))
        }
        row.addView(
            TextView(this).apply {
                text = item.hunk.header
                setTextColor(palette.accent)
                textSize = 11f
                typeface = Typeface.MONOSPACE
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        fun action(label: String, what: String) {
            row.addView(
                TextView(this).apply {
                    text = context.ui(label)
                    setTextColor(palette.accent)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = AppTheme.pressable(this@GitDiffActivity, palette.rail, palette.ripple, 10f)
                    setOnClickListener { hunkAction(item.hunk, what) }
                },
            )
        }
        if (canPatch() && !selecting) {
            when (kind) {
                Kind.WORK -> {
                    action(getString(R.string.git_stage), "stage")
                    action(getString(R.string.git_discard), "discard")
                }
                Kind.STAGED -> action(getString(R.string.git_unstage), "unstage")
                else -> Unit
            }
        }
        return row
    }

    private fun lineView(item: Item.Line): View {
        val l = item.line
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val on = key(item) in picked
        val bg = when {
            on -> pickedBg
            l.added -> addBg
            l.removed -> delBg
            else -> Color.TRANSPARENT
        }
        row.setBackgroundColor(bg)
        row.addView(numberView().apply { text = if (l.oldNo > 0) l.oldNo.toString() else "" }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(numberView().apply { text = if (l.newNo > 0) l.newNo.toString() else "" }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(
            TextView(this).apply {
                text = l.mark.toString()
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(if (l.added) GitUi.ADDED else if (l.removed) GitUi.DELETED else palette.muted)
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(2), 0, dp(2))
            },
            LinearLayout.LayoutParams(dp(14), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        row.addView(
            TextView(this).apply {
                text = marked(l.text, item.marks, if (l.added) addStrong else delStrong, item.colors)
                setTextColor(palette.code)
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setPadding(0, dp(2), dp(6), dp(2))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        return row
    }

    private fun pairView(item: Item.Pair): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun half(l: DiffLine?, marks: List<IntRange>, number: Int, strong: Int, bg: Int, colors: List<ColorSpan>): View {
            val cell = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            cell.setBackgroundColor(if (l == null) palette.rail else if (l.changed) bg else Color.TRANSPARENT)
            cell.addView(numberView().apply { text = if (l != null && number > 0) number.toString() else "" }, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT))
            cell.addView(
                TextView(this).apply {
                    text = if (l == null) "" else marked(l.text, marks, strong, colors)
                    setTextColor(palette.code)
                    textSize = 11f
                    typeface = Typeface.MONOSPACE
                    setPadding(dp(2), dp(2), dp(4), dp(2))
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            return cell
        }
        row.addView(half(item.row.left, item.left, item.row.left?.oldNo ?: 0, delStrong, delBg, item.leftColors), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(View(this).apply { setBackgroundColor(palette.outline) }, LinearLayout.LayoutParams(1, ViewGroup.LayoutParams.MATCH_PARENT))
        row.addView(half(item.row.right, item.right, item.row.right?.newNo ?: 0, addStrong, addBg, item.rightColors), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        return row
    }

    companion object {
        private const val EXTRA_CWD = "cwd"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_A = "a"
        private const val EXTRA_B = "b"

        /** Shows the diff of [path] (or of everything the kind covers when null). [a] and [b] are the commits for the kinds that compare. */
        fun open(context: Context, cwd: String, kind: Kind, path: String?, a: String = "", b: String = "") {
            context.startActivity(
                Intent(context, GitDiffActivity::class.java)
                    .putExtra(EXTRA_CWD, cwd)
                    .putExtra(EXTRA_KIND, kind.name)
                    .putExtra(EXTRA_PATH, path)
                    .putExtra(EXTRA_A, a)
                    .putExtra(EXTRA_B, b),
            )
        }
    }
}
