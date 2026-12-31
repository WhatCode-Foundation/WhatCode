package com.whatcode.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.explorer.ProjectsActivity
import com.whatcode.git.GitUi
import com.whatcode.lsp.InstallOp
import com.whatcode.lsp.Json
import com.whatcode.lsp.LspInstalls
import com.whatcode.lsp.LspServerSettings
import com.whatcode.lsp.lspStore
import com.whatcode.plugins.ui.PluginUiView
import com.whatcode.plugins.ui.UiParser
import com.whatcode.plugins.ui.UiValues
import com.whatcode.settings.LspServerActivity
import com.whatcode.ui.AppTheme
import com.whatcode.ui.CappedScrollView
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.Loading
import com.whatcode.ui.VectorIcon
import com.whatcode.ui.ui
import java.io.File

/** [path] as a full path: the agent's folder need not be the editor's. */
internal fun AgentScreen.inProject(path: String): String {
    val file = File(path)
    return if (file.isAbsolute) path else AgentRun.project?.let { File(it, path).path } ?: path
}

internal fun AgentScreen.pickContextFile() {
    val rootPath = AgentRun.project
    if (rootPath == null) {
        Toast.makeText(activity, str(R.string.agent_open_folder_first), Toast.LENGTH_SHORT).show()
        return
    }
    val root = File(rootPath)
    val activeName = Assistant.app()?.assistantFileName().orEmpty().takeIf { it.isNotBlank() }
    val files = runCatching {
        Transcript.glob(root, "**/*").lines().filter { it.isNotBlank() && it != Transcript.NOTHING }.take(60)
    }.getOrDefault(emptyList())
    val items = ArrayList<String>()
    if (activeName != null) items.add(str(com.whatcode.R.string.sc_current_file, activeName))
    items.addAll(files)
    if (items.isEmpty()) {
        Toast.makeText(activity, str(R.string.agent_no_files_found), Toast.LENGTH_SHORT).show()
        return
    }
    GitUi.choose(activity, str(R.string.agent_attach_file_title), items) { idx ->
        val picked = items[idx].removePrefix(str(com.whatcode.R.string.sc_current_file, ""))
        val current = input.text.toString()
        val addition = if (current.isBlank() || current.endsWith(" ")) "@$picked " else " @$picked "
        input.append(addition)
        input.setSelection(input.text.length)
    }
}

internal fun AgentScreen.pickSession() {
    val all = AgentRun.sessions(activity.applicationContext)
    val labels = listOf(str(R.string.agent_new_session_plus)) + all.map { it.title }
    GitUi.choose(activity, str(R.string.agent_sessions), labels) { i ->
        if (AgentRun.working != null) {
            Toast.makeText(activity, str(R.string.agent_stop_current_first), Toast.LENGTH_SHORT).show()
            return@choose
        }
        if (i == 0) AgentRun.show(AgentSession(System.currentTimeMillis()))
        else AgentRun.show(all[i - 1])
    }
}

internal fun AgentScreen.menu() {
    GitUi.choose(
        activity,
        str(R.string.exp_agent),
        listOfNotNull(
            str(R.string.agent_menu_projects),
            str(R.string.agent_menu_open_project),
            str(R.string.agent_menu_new_project),
            str(R.string.agent_new_session),
            str(R.string.agent_menu_earlier_sessions),
            str(R.string.agent_memory_title),
            str(R.string.agent_menu_review),
            str(R.string.agent_checkpoints),
            str(R.string.agent_config),
            // With one tool there is no tool list, so Settings is offered here too.
            str(R.string.main_settings).takeIf { com.whatcode.tools.Tools.choices.single() },
        ),
    ) { i ->
        if (i in 1..2 && AgentRun.working != null) return@choose
        when (i) {
            0 -> activity.startActivity(Intent(activity, ProjectsActivity::class.java).putExtra(ProjectsActivity.EXTRA_FOR_AGENT, true))
            1 -> Assistant.app()?.assistantPickFolder()
            2 -> Assistant.app()?.assistantNewProject()
            3 -> AgentRun.show(AgentSession(System.currentTimeMillis()))
            4 -> {
                val all = AgentRun.sessions(activity.applicationContext)
                GitUi.choose(activity, str(R.string.agent_sessions), all.map { it.title }) { AgentRun.show(all[it]) }
            }
            5 -> memory()
            6 -> Assistant.app()?.assistantReview()
            7 -> checkpoints()
            8 -> configure()
            else -> activity.startActivity(Intent(activity, com.whatcode.settings.SettingsActivity::class.java))
        }
    }
}

internal fun AgentScreen.configure(text: String = AgentRun.config(activity.applicationContext)) {
    val box = EditText(activity).apply {
        setText(text)
        hint = AgentConfig.EXAMPLE
        textSize = 12f
        typeface = Typeface.MONOSPACE
        gravity = Gravity.TOP
        minLines = 10
        maxLines = 16
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val dialog = AppTheme.dialogBuilder(activity).setTitle(str(R.string.agent_config)).setView(box)
        .setPositiveButton(str(R.string.common_save)) { _, _ ->
            val typed = box.text.toString()
            val wrong = AgentRun.setConfig(activity.applicationContext, typed)
            if (wrong != null) {
                Toast.makeText(activity, activity.ui(wrong), Toast.LENGTH_LONG).show()
                // Open again, so that nothing typed is lost.
                configure(typed)
            }
        }
        .setNegativeButton(str(R.string.common_cancel), null).show()
    AppTheme.styleDialog(dialog, activity)
}

internal fun AgentScreen.checkpoints() {
    if (AgentRun.working != null) {
        Toast.makeText(activity, str(R.string.agent_stop_current_first), Toast.LENGTH_SHORT).show()
        return
    }
    val points = AgentRun.checkpointList(activity.applicationContext)
    if (points.isEmpty()) {
        Toast.makeText(activity, str(R.string.agent_checkpoints_none), Toast.LENGTH_SHORT).show()
        return
    }
    val labels = points.map { str(R.string.agent_checkpoint_row, it.request.lineSequence().first().take(60), it.files) }
    GitUi.choose(activity, str(R.string.agent_checkpoints), labels) { at ->
        val choices = listOf(str(R.string.agent_restore_code), str(R.string.agent_restore_chat), str(R.string.agent_restore_both))
        GitUi.choose(activity, str(R.string.agent_restore_title), choices) { what ->
            val request = AgentRun.restore(activity.applicationContext, points[at], code = what != 1, talk = what != 0)
            if (request != null) input.setText(request)
        }
    }
}

internal fun AgentScreen.memory() {
    val box = EditText(activity).apply {
        setText(AgentRun.memory(activity.applicationContext))
        hint = str(R.string.agent_memory_hint)
        textSize = 13f
        gravity = Gravity.TOP
        minLines = 8
        maxLines = 14
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
    }
    val dialog = AppTheme.dialogBuilder(activity).setTitle(str(R.string.agent_memory_title)).setView(box)
        .setPositiveButton(str(R.string.common_save)) { _, _ -> AgentRun.setMemory(activity.applicationContext, box.text.toString()) }
        .setNegativeButton(str(R.string.common_cancel), null).show()
    AppTheme.styleDialog(dialog, activity)
}
