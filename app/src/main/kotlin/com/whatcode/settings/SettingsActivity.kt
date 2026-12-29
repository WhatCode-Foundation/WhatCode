package com.whatcode.settings

import com.whatcode.tools.Tools
import com.whatcode.ui.ui
import android.content.Intent
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Badges
import com.whatcode.ui.ThemeMode
import com.whatcode.update.ReleaseActivity
import com.whatcode.update.UpdateAppActivity
import com.whatcode.update.UpdateController
import com.whatcode.tools.ToolFrame

/** The app's settings hub: appearance, the pages of the tools (code editor, file explorer, terminal), backup, updates and project information. */
class SettingsActivity : SettingsHubPage("Settings") {

    private lateinit var updateTitle: TextView
    private lateinit var updates: UpdateController
    private var themeAtCreate: ThemeMode = ThemeMode.SYSTEM
    private var localeAtCreate: String = ""

    /** The search box. It is kept while what is under it changes, so typing is not interrupted. */
    private val search by lazy { searchField() }

    /** The groups of pages, or what the search found. */
    private val list by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }

    /** The pages it lists carry the Experimental section, not the hub itself. */
    override val emptyExperimental: Boolean get() = false

    /** The group of pages that shows; the side bar lists them. */
    private var shownPage = 0

    override fun makeFrame() = ToolFrame(this, null, GROUPS, { shownPage }, ::showPage)

    private fun showPage(index: Int) {
        shownPage = index
        search.text.clear()
        renderList()
    }

    override fun innerBack(): Boolean {
        if (shownPage == 0) return false
        showPage(0)
        return true
    }

    override fun onPrepare() {
        themeAtCreate = AppTheme.mode(this)
        localeAtCreate = com.whatcode.ui.AppLocale.current(this)
        updates = UpdateController(this) { renderUpdateButton(updates.needsAttention()) }
    }

    override fun onResume() {
        super.onResume()
        if (built) renderList()
        if (themeAtCreate != AppTheme.mode(this) || localeAtCreate != com.whatcode.ui.AppLocale.current(this)) {
            recreate()
            return
        }
        AppTheme.applyWindow(this)
        if (::updateTitle.isInitialized) {
            updates.refresh()
            renderUpdateButton(updates.needsAttention())
        }
    }

    override fun render() {
        content.removeAllViews()
        // The page takes the focus first, so that opening Settings does not bring up the keyboard.
        content.isFocusableInTouchMode = true
        content.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8) })
        content.addView(list)
        renderList()
    }

    private fun searchField() = EditText(this).apply {
        hint = getString(R.string.set_b_hub_search_hint)
        textSize = 15f
        setTextColor(palette.text)
        setHintTextColor(palette.muted)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        background = AppTheme.rounded(this@SettingsActivity, palette.surface, 14f, palette.outline)
        setPadding(dp(16), 0, dp(16), 0)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = renderList()
        })
    }

    private fun renderList() {
        list.removeAllViews()
        val query = search.text.toString()
        if (query.isBlank()) showGroups() else showFound(SettingsIndex.search(query) { ui(it) }, SettingsIndex.searchSettings(query) { ui(it) })
    }

    private fun showFound(pages: List<SettingsIndex.Entry>, settings: List<SettingsIndex.Found>) {
        if (pages.isEmpty() && settings.isEmpty()) {
            list.addView(muted(getString(R.string.set_b_hub_no_match)).apply { setPadding(dp(4), dp(22), dp(4), 0) })
            return
        }
        if (pages.isNotEmpty()) {
            list.addView(groupTitle(resources.getQuantityString(R.plurals.set_b_hub_pages_count, pages.size, pages.size)))
            val rows = pages.map { entry ->
                settingRow(entry.glyph, ui(entry.title), "${ui(entry.where)} · ${ui(entry.summary)}") { open(entry) }
            }
            list.addView(group(*rows.toTypedArray()))
        }
        if (settings.isNotEmpty()) {
            list.addView(groupTitle(resources.getQuantityString(R.plurals.set_b_hub_settings_count, settings.size, settings.size)))
            val rows = settings.take(MOST_SETTINGS).map { found ->
                val under = "${ui(found.page.title)} · ${ui(found.row.description)}"
                settingRow(found.page.glyph, ui(found.row.title), under) { open(found.page, found.row.part) }
            }
            list.addView(group(*rows.toTypedArray()))
            if (settings.size > MOST_SETTINGS) {
                list.addView(muted(getString(R.string.set_b_hub_narrow_list)).apply { setPadding(dp(4), dp(10), dp(4), 0) })
            }
        }
    }

    private fun open(entry: SettingsIndex.Entry, part: LspActivity.Part? = null) {
        val intent = Intent(this, entry.page)
        if (entry.page == ReleaseActivity::class.java) intent.putExtra(ReleaseActivity.EXTRA_MODE, ReleaseActivity.MODE_ABOUT)
        if (part != null) intent.putExtra(LspActivity.EXTRA_PART, part.name)
        startActivity(intent)
    }

    private fun showGroups() {
        when (shownPage) {
            0 -> {
                list.addView(groupTitle(getString(R.string.set_b_hub_group_look)))
                list.addView(group(
                    settingRow(SettingsGlyph.LAYOUT, getString(R.string.tools_title), getString(R.string.tools_desc)) {
                        startActivity(Intent(this, ToolsActivity::class.java))
                    },
                    settingRow(SettingsGlyph.APPEARANCE, getString(R.string.set_b_hub_appearance_title), getString(R.string.set_b_hub_appearance_desc)) {
                        startActivity(Intent(this, AppearanceActivity::class.java))
                    },
                    settingRow(SettingsGlyph.APPEARANCE, getString(R.string.set_b_hub_language_title), getString(R.string.set_b_hub_language_desc)) {
                        startActivity(Intent(this, LanguageActivity::class.java))
                    },
                ))
            }
            1 -> {
                list.addView(groupTitle(getString(R.string.set_b_hub_group_tools)))
                list.addView(group(*listOfNotNull(
                    row(CodeEditorSettingsActivity::class.java) {
                        settingRow(SettingsGlyph.CODE_EDITOR, getString(R.string.set_b_hub_editor_title), getString(R.string.set_b_hub_editor_desc)) {
                            startActivity(Intent(this, CodeEditorSettingsActivity::class.java))
                        }
                    },
                    row(com.whatcode.settings.explorer.ExplorerSettingsActivity::class.java) {
                        settingRow(SettingsGlyph.EXPLORER, getString(R.string.set_b_hub_explorer_title), getString(R.string.set_b_hub_explorer_desc)) {
                            startActivity(Intent(this, com.whatcode.settings.explorer.ExplorerSettingsActivity::class.java))
                        }
                    },
                    row(LspActivity::class.java) {
                        settingRow(SettingsGlyph.LSP, getString(R.string.set_b_hub_lsp_title), getString(R.string.set_b_hub_lsp_desc)) {
                            startActivity(Intent(this, LspActivity::class.java))
                        }
                    },
                    row(GitSettingsActivity::class.java) {
                        settingRow(SettingsGlyph.GIT, getString(R.string.set_b_hub_git_title), getString(R.string.set_b_hub_git_desc)) {
                            startActivity(Intent(this, GitSettingsActivity::class.java))
                        }
                    },
                    row(GitHostingActivity::class.java) {
                        settingRow(SettingsGlyph.HOSTING, getString(R.string.set_b_hub_hosting_title), getString(R.string.set_b_hub_hosting_desc)) {
                            startActivity(Intent(this, GitHostingActivity::class.java))
                        }
                    },
                    row(AgentSettingsActivity::class.java) {
                        settingRow(SettingsGlyph.ASSISTANT, getString(R.string.set_b_hub_agent_title), getString(R.string.set_b_hub_agent_desc)) {
                            startActivity(Intent(this, AgentSettingsActivity::class.java))
                        }
                    },
                    row(AssistantActivity::class.java) {
                        settingRow(SettingsGlyph.ASSISTANT, getString(R.string.set_b_hub_assistant_title), getString(R.string.set_b_hub_assistant_desc)) {
                            startActivity(Intent(this, AssistantActivity::class.java))
                        }
                    },
                    row(ScreenControlActivity::class.java) {
                        settingRow(SettingsGlyph.ASSISTANT, getString(R.string.screen_title), getString(R.string.screen_hub_desc)) {
                            startActivity(Intent(this, ScreenControlActivity::class.java))
                        }
                    },
                    row(RemoteActivity::class.java) {
                        settingRow(SettingsGlyph.REMOTE, getString(R.string.set_b_hub_remote_title), getString(R.string.set_b_hub_remote_desc)) {
                            startActivity(Intent(this, RemoteActivity::class.java))
                        }
                    },
                    row(TerminalActivity::class.java) {
                        settingRow(SettingsGlyph.TERMINAL, getString(R.string.set_b_hub_terminal_title), getString(R.string.set_b_hub_terminal_desc)) {
                            startActivity(Intent(this, TerminalActivity::class.java))
                        }
                    },
                    row(PluginsActivity::class.java) {
                        settingRow(SettingsGlyph.PLUGINS, getString(R.string.set_b_hub_plugins_title), getString(R.string.set_b_hub_plugins_desc)) {
                            startActivity(Intent(this, PluginsActivity::class.java))
                        }
                    },
                ).toTypedArray()))
            }
            2 -> {
                list.addView(groupTitle(getString(R.string.set_b_hub_group_runtime)))
                list.addView(group(*listOfNotNull(
                    row(DebuggersActivity::class.java) {
                        settingRow(SettingsGlyph.DEBUGGER, getString(R.string.set_b_hub_debuggers_title), getString(R.string.set_b_hub_debuggers_desc)) {
                            startActivity(Intent(this, DebuggersActivity::class.java))
                        }
                    },
                    row(EnvCheckActivity::class.java) {
                        settingRow(SettingsGlyph.ENV_CHECK, getString(R.string.set_b_hub_env_check_title), getString(R.string.set_b_hub_env_check_desc)) {
                            startActivity(Intent(this, EnvCheckActivity::class.java))
                        }
                    },
                    row(ProcessesActivity::class.java) {
                        settingRow(SettingsGlyph.PROCESSES, getString(R.string.set_b_hub_processes_title), getString(R.string.set_b_hub_processes_desc)) {
                            startActivity(Intent(this, ProcessesActivity::class.java))
                        }
                    },
                ).toTypedArray()))
            }
            3 -> {
                list.addView(groupTitle(getString(R.string.set_b_hub_group_backup)))
                list.addView(group(
                    settingRow(SettingsGlyph.BACKUP, getString(R.string.set_b_hub_backup_title), getString(R.string.set_b_hub_backup_desc)) {
                        startActivity(Intent(this, BackupActivity::class.java))
                    },
                    settingRow(SettingsGlyph.SYNC, getString(R.string.set_b_hub_sync_title), getString(R.string.set_b_hub_sync_desc)) {
                        startActivity(Intent(this, SettingsSyncActivity::class.java))
                    },
                ))
            }
            else -> {
                list.addView(groupTitle(getString(R.string.set_b_hub_group_about)))
                val updateRow = settingRow(SettingsGlyph.UPDATE, getString(R.string.set_b_hub_update_title), getString(R.string.set_b_hub_update_desc), keepTitle = true) {
                    startActivity(Intent(this, UpdateAppActivity::class.java))
                }
                updateTitle = updateRow.tag as TextView
                list.addView(group(
                    updateRow,
                    settingRow(SettingsGlyph.DIAGNOSTICS, getString(R.string.set_b_hub_diagnostics_title), getString(R.string.set_b_hub_diagnostics_desc)) {
                        startActivity(Intent(this, DiagnosticsActivity::class.java))
                    },
                    settingRow(SettingsGlyph.ABOUT, getString(R.string.set_b_hub_about_title), getString(R.string.set_b_hub_about_desc)) {
                        startActivity(Intent(this, ReleaseActivity::class.java).putExtra(ReleaseActivity.EXTRA_MODE, ReleaseActivity.MODE_ABOUT))
                    },
                ))
            }
        }
        renderUpdateButton(updates.needsAttention())
    }

    /** A page of a removed tool is left out. */
    private fun <T> row(page: Class<*>, build: () -> T): T? = if (Tools.pageShown(page.name)) build() else null

    private companion object {
        /** The side bar's pages, in the order [showGroups] counts them. */
        val GROUPS = listOf(
            R.string.set_page_look, R.string.set_page_tools, R.string.set_page_runtime,
            R.string.set_page_backup, R.string.set_page_about,
        )

        /** The most settings listed at once, so that one typed letter does not build hundreds of rows. */
        const val MOST_SETTINGS = 30
    }

    private fun renderUpdateButton(needsAttention: Boolean) {
        if (!::updateTitle.isInitialized) return
        updateTitle.text = if (needsAttention) {
            Badges.dot(getString(R.string.set_b_hub_update_title), palette.accent, resources.displayMetrics.density, getString(R.string.set_b_hub_update_available))
        } else {
            getString(R.string.set_b_hub_update_title)
        }
    }
}
