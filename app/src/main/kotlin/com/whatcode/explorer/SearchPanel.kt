package com.whatcode.explorer

import com.whatcode.ui.ui
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.files.Workspace
import com.whatcode.search.FileHits
import com.whatcode.search.FileSearch
import com.whatcode.search.PathFilterException
import com.whatcode.search.ReplaceFlow
import com.whatcode.search.ReplaceSection
import com.whatcode.search.SearchLogic
import com.whatcode.search.SearchRun
import com.whatcode.ui.AppTheme

/**
 * The sidebar's Search panel: the text to look for, the options (match case, whole word, regular expression), which
 * files to look in, the replace, and the files that match, each with its matching lines. The options are kept in [prefs]. [close] closes the sidebar
 * when a result is opened; [hideKeyboard] puts the keyboard away when a search starts.
 */
internal class SearchPanel(
    private val activity: Activity,
    private val workspace: Workspace,
    private val host: SidebarHost,
    private val palette: AppTheme.Palette,
    private val prefs: SharedPreferences,
    private val close: () -> Unit,
    private val hideKeyboard: () -> Unit,
) {
    val view = LinearLayout(activity)
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var resultsBox: LinearLayout
    private lateinit var resultsScroll: ScrollView
    private val toggles = HashMap<String, TextView>()
    private var search: FileSearch? = null
    private lateinit var searchButton: Button
    private var searching = false

    /** What the finished (or stopped) search listed, for a replace; null while there is none. */
    private var lastRun: SearchRun? = null
    private val found = ArrayList<FileHits>()
    private var pending: SearchRun? = null

    private val replaceFlow = ReplaceFlow(
        activity,
        uriFor = { workspace.uriFor(it) },
        unsaved = { host.hasUnsavedChanges(it) },
        written = { host.filesReplaced(it) },
        changed = { filesWritten() },
    )
    private val replace = ReplaceSection(activity, palette, prefs, onPreview = { previewReplace() }, onUndo = { replaceFlow.undo() })

    private val colorKey get() = palette.key
    private val colorText get() = palette.text
    private val colorMuted get() = palette.muted
    private val colorAccent get() = palette.accent
    private val colorHit get() = palette.hit

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    init {
        view.orientation = LinearLayout.VERTICAL

        val title = TextView(activity).apply {
            text = activity.getString(R.string.exp_search_in_files)
            setTextColor(colorText)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(palette.surface)
        }
        view.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        // Options: match case, whole word, regular expression.
        val options = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10), dp(10), dp(10), 0)
        }
        fun toggle(key: String, label: String, description: String) {
            val t = TextView(activity).apply {
                text = context.ui(label)
                textSize = 14f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                contentDescription = context.ui(description)
                setOnClickListener {
                    prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply()
                    paintToggles()
                }
            }
            toggles[key] = t
            options.addView(t, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        toggle("case", "aA", activity.getString(R.string.exp_search_case_desc))
        toggle("word", "a-z", activity.getString(R.string.exp_search_word_desc))
        toggle("regex", ".*", activity.getString(R.string.exp_search_regex_desc))
        paintToggles()
        view.addView(options, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // The text to look for, and the button that starts the search.
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        input = EditText(activity).apply {
            hint = activity.getString(R.string.exp_search_hint)
            setHintTextColor(colorMuted)
            setTextColor(colorText)
            background = AppTheme.rounded(activity, palette.background, 10f, palette.outline)
            backgroundTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
                intArrayOf(colorAccent, palette.outline)
            )
            textSize = 15f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    runSearch()
                    true
                } else {
                    false
                }
            }
        }
        line.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchButton = Button(activity).apply {
            text = activity.getString(R.string.exp_search)
            isAllCaps = false
            textSize = 13f
            AppTheme.button(activity, this, palette, primary = true)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(14), 0, dp(14), 0)
            // While a search is going the button stops it.
            setOnClickListener { if (searching) stopSearch() else runSearch() }
        }
        line.addView(
            searchButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { setMargins(dp(8), 0, 0, 0) }
        )
        view.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        view.addView(replace.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        replace.setUndoAvailable(replaceFlow.canUndo())

        status = TextView(activity).apply {
            setTextColor(colorMuted)
            textSize = 12f
            setPadding(dp(14), dp(4), dp(14), dp(6))
        }
        view.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        resultsBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        resultsScroll = ScrollView(activity)
        resultsScroll.addView(resultsBox, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addView(resultsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Puts the cursor in the text to look for and brings the keyboard up. */
    fun focusInput() {
        input.requestFocus()
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        input.post { imm.showSoftInput(input, 0) }
    }

    /** Another folder was opened: stop any search and forget the old results. */
    fun reset() {
        search?.cancel()
        setSearching(false)
        forgetResults()
        status.text = ""
    }

    /** Opens the panel's replace fields, for the command palette. */
    fun focusReplace() = replace.focusReplace()

    fun undoReplace() = replaceFlow.undo()

    fun canUndoReplace(): Boolean = replaceFlow.canUndo()

    private fun forgetResults() {
        resultsBox.removeAllViews()
        found.clear()
        lastRun = null
        pending = null
    }

    private fun previewReplace() {
        replace.save()
        hideKeyboard()
        val run = lastRun
        when {
            searching -> status.text = activity.getString(R.string.exp_search_wait)
            run == null -> status.text = activity.getString(R.string.exp_search_first)
            run.hits.none { it.matches.isNotEmpty() } -> status.text = activity.getString(R.string.exp_search_no_replace_lines)
            else -> replaceFlow.preview(run, replace.replaceText)
        }
    }

    /** A replace or an undo wrote files: the list is out of date. */
    private fun filesWritten() {
        replace.setUndoAvailable(replaceFlow.canUndo())
        forgetResults()
        status.text = activity.getString(R.string.exp_search_files_changed)
    }

    private fun paintToggles() {
        for ((key, t) in toggles) {
            val on = prefs.getBoolean(key, false)
            t.background = AppTheme.pressable(activity, if (on) colorAccent else colorKey, palette.ripple, 9f, palette.outline)
            t.setTextColor(if (on) palette.lockedText else colorText)
        }
    }

    private fun setSearching(on: Boolean) {
        searching = on
        searchButton.text = activity.getString(if (on) R.string.common_stop else R.string.exp_search)
    }

    /** Cancels the running search and keeps what it found so far. */
    private fun stopSearch() {
        search?.cancel()
        setSearching(false)
        lastRun = pending?.let { SearchRun(it.query, it.pattern, it.regex, found.toList(), partial = true) }
        val rest = status.text.toString().removePrefix(activity.getString(R.string.exp_searching)).trim()
        status.text = activity.getString(R.string.exp_search_stopped, rest).trimEnd()
    }

    private fun runSearch() {
        search?.cancel()
        setSearching(false)
        forgetResults()
        replace.save()
        hideKeyboard()
        val q = input.text.toString()
        if (!workspace.hasFolder) {
            status.text = ""
            resultsBox.addView(noFolderView(activity, palette, workspace, activity.getString(R.string.exp_search_no_folder)))
            return
        }
        if (!workspace.canSearch) {
            status.text = activity.getString(R.string.exp_search_unavailable)
            return
        }
        if (q.isEmpty()) {
            status.text = activity.getString(R.string.exp_search_empty_query)
            return
        }
        val filter = try {
            replace.filter()
        } catch (e: PathFilterException) {
            status.text = status.context.ui(e.message)
            return
        }
        val case = prefs.getBoolean("case", false)
        val word = prefs.getBoolean("word", false)
        val regex = prefs.getBoolean("regex", false)
        // A broken expression is reported by the search itself.
        pending = runCatching { SearchRun(q, SearchLogic.compile(q, case, word, regex), regex, emptyList(), false) }.getOrNull()
        status.text = activity.getString(R.string.exp_searching)
        setSearching(true)
        val s = FileSearch(activity, workspace)
        search = s
        s.start(
            q,
            case,
            word,
            regex,
            filter,
            object : FileSearch.Listener {
                override fun onFile(hit: FileHits, files: Int, matches: Int) {
                    if (search !== s) return
                    found.add(hit)
                    searchResultView(activity, palette, workspace, host, hit, close)?.let { resultsBox.addView(it) }
                    status.text = activity.getString(R.string.exp_search_progress_hits, matchCount(matches), fileCount(files))
                }

                override fun onProgress(scanned: Int, files: Int, matches: Int) {
                    if (search !== s) return
                    status.text = activity.getString(R.string.exp_search_progress_scanned, scanned, matchCount(matches))
                }

                override fun onDone(scanned: Int, files: Int, matches: Int, truncated: Boolean) {
                    if (search !== s) return
                    setSearching(false)
                    val partial = truncated || found.any { it.matches.size >= SearchLogic.MAX_PER_FILE }
                    lastRun = pending?.let { SearchRun(it.query, it.pattern, it.regex, found.toList(), partial) }
                    status.text = when {
                        matches == 0 -> activity.getString(R.string.exp_search_none, scanned)
                        truncated -> activity.getString(R.string.exp_search_truncated, matchCount(matches), fileCount(files))
                        else -> activity.getString(R.string.exp_search_done, matchCount(matches), fileCount(files))
                    }
                }

                override fun onError(message: String) {
                    if (search !== s) return
                    setSearching(false)
                    status.text = status.context.ui(message)
                }
            }
        )
    }

    private fun matchCount(n: Int): String = activity.resources.getQuantityString(R.plurals.exp_search_match_count, n, n)
    private fun fileCount(n: Int): String = activity.resources.getQuantityString(R.plurals.exp_search_file_count, n, n)
}
