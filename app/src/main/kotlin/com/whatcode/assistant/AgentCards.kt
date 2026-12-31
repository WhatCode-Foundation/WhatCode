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
import com.whatcode.assistant.AgentScreen.Companion.FAILED
import com.whatcode.assistant.AgentScreen.Companion.OK
import com.whatcode.assistant.AgentScreen.Companion.WARN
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

internal fun AgentScreen.entry(line: AgentLine): View = when (line.who) {
    "you" -> userBubble(line)
    "think" -> thinkingCard(line)
    "tool", "fail" -> toolCard(line)
    "todo" -> todoCard(line)
    "ui" -> uiProposalCard(line)
    "sub" -> helperCard(line)
    "step" -> stepNotice(line)
    else -> agentMessage(line)
}

/** Live interactive preview of a UI proposed by the agent using WhatCode's native [PluginUiView]. */
internal fun AgentScreen.uiProposalCard(line: AgentLine): View {
    val showCode = line in uiCodeView
    val state = uiStatus[line]
    val card = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(
            palette.surface,
            14f,
            when (state) {
                "accepted" -> OK
                "dismissed" -> palette.outline
                else -> palette.accent
            },
            1.5f,
        )
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    val head = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val badgeColor = when (state) {
        "accepted" -> OK
        "dismissed" -> palette.muted
        else -> palette.accent
    }
    val badgeText = when (state) {
        "accepted" -> str(R.string.agent_badge_accepted_ui)
        "dismissed" -> str(R.string.agent_badge_dismissed_ui)
        else -> str(R.string.agent_badge_proposed_ui)
    }
    head.addView(pill(badgeText, withAlpha(badgeColor, 0x22), badgeColor, size = 10f))
    head.addView(
        words(line.text.ifBlank { str(R.string.agent_badge_proposed_ui) }, 13.5f, palette.text).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) },
    )
    head.addView(words(str(if (showCode) R.string.agent_preview else R.string.agent_code), 11.5f, palette.accent).apply {
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(8), dp(2), dp(2), dp(2))
        setOnClickListener {
            if (!uiCodeView.remove(line)) uiCodeView.add(line)
            draw(false)
        }
    })
    card.addView(head)
    card.addView(divider(), LinearLayout.LayoutParams(-1, 1).apply { topMargin = dp(8); bottomMargin = dp(8) })

    if (showCode) {
        val code = mono(line.detail, 11f, palette.text).apply {
            setTextIsSelectable(true)
            background = rounded(palette.code, 8f, palette.outline)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        card.addView(CappedScrollView(activity, dp(260)).apply { addView(code) })
    } else {
        val parsed = runCatching { UiParser.parse(Json.parse(line.detail)) }.getOrNull()
        val doc = parsed?.document
        if (doc == null) {
            card.addView(words(str(R.string.agent_ui_render_error, parsed?.error ?: str(com.whatcode.R.string.sc_bad_json)), 12f, FAILED))
        } else {
            val values = uiValues.getOrPut(line) { UiValues() }
            values.show(doc)
            val preview = PluginUiView(activity, palette, values) { action, item ->
                val label = if (item != null) "$action ($item)" else action
                Toast.makeText(activity, str(R.string.agent_ui_action_toast, label), Toast.LENGTH_SHORT).show()
            }.render(doc)
            card.addView(preview)
        }
    }

    val footer = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(0, dp(10), 0, 0)
    }
    footer.addView(button(str(R.string.common_copy)) { copyText(line.text, line.detail) })
    if (AgentRun.project != null) {
        footer.addView(button(str(R.string.common_save)) {
            val slug = line.text.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "proposed-ui" }
            val dir = File(AgentRun.project!!, "ui").apply { mkdirs() }
            val target = File(dir, "$slug.json")
            runCatching { target.writeText(line.detail) }
                .onSuccess {
                    Assistant.app()?.assistantFilesChanged()
                    Toast.makeText(activity, str(R.string.agent_ui_saved, target.name), Toast.LENGTH_SHORT).show()
                }
                .onFailure { Toast.makeText(activity, str(R.string.agent_ui_save_failed, it.message.orEmpty()), Toast.LENGTH_LONG).show() }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
    }
    if (state == null) {
        footer.addView(button(str(R.string.common_dismiss)) {
            uiStatus[line] = "dismissed"
            draw(false)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        footer.addView(button(str(R.string.common_accept), true) {
            uiStatus[line] = "accepted"
            draw(false)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
    }
    card.addView(footer)
    return card
}

internal fun AgentScreen.userBubble(line: AgentLine): View {
    val row = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(0, dp(8), 0, dp(4))
    }
    val bubble = words(line.text, 15f).apply {
        setTextIsSelectable(true)
        background = rounded(palette.key, 18f)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        maxWidth = (activity.resources.displayMetrics.widthPixels * 0.82f).toInt()
    }
    row.addView(bubble, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(40) })
    return row
}

/** A reply is plain text across the screen, as in a chat, with Copy under it. */
internal fun AgentScreen.agentMessage(line: AgentLine): View {
    val message = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(6), dp(4), 0)
    }
    markdown.render(message, line.text)
    message.addView(words(str(R.string.common_copy), 12f, palette.muted).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), dp(16), dp(4))
        setOnClickListener { copyText(str(com.whatcode.R.string.sc_clip_reply), line.text) }
    }, LinearLayout.LayoutParams(-2, -2))
    return message
}

internal fun AgentScreen.thinkingCard(line: AgentLine): View {
    val expanded = line in open
    val preview = line.text.trim().lineSequence().firstOrNull().orEmpty().take(90)
    val card = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.raised, 12f, palette.outline)
    }
    val head = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setOnClickListener {
            if (!open.remove(line)) open.add(line)
            draw(false)
        }
    }
    head.addView(
        iconView(if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT, 14, palette.muted),
        LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) },
    )
    head.addView(pill(str(R.string.agent_badge_thought), palette.code, palette.muted, size = 10f))
    if (!expanded && preview.isNotEmpty()) {
        head.addView(
            words(preview, 12f, palette.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) },
        )
    } else {
        head.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(words(str(R.string.common_copy), 11f, palette.muted).apply {
            setPadding(dp(6), dp(2), dp(2), dp(2))
            setOnClickListener { copyText("Thinking", line.text) }
        })
    }
    card.addView(head)

    if (expanded) {
        card.addView(divider(), LinearLayout.LayoutParams(-1, 1))
        val body = words(line.text.trim(), 12.5f, palette.muted).apply {
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(10))
            setLineSpacing(0f, 1.25f)
        }
        card.addView(CappedScrollView(activity, dp(240)).apply { addView(body) }, LinearLayout.LayoutParams(-1, -2))
    }
    return card
}

internal fun AgentScreen.extractFilePath(line: AgentLine): String? {
    val label = line.text.substringBefore('\n')
    val name = label.substringBefore('(')
    if (name !in setOf("Read", "Edit", "Write", "Propose")) return null
    val path = label.substringAfter('(', "").removeSuffix(")").trim()
    return path.takeIf { it.isNotEmpty() && !it.endsWith("…") }
}

internal fun AgentScreen.toolCard(line: AgentLine): View {
    val ok = line.who == "tool"
    val expanded = line in open
    val parts = line.text.split('\n')
    val label = parts.firstOrNull().orEmpty()
    val summary = parts.drop(1).joinToString("\n").trim()
    val toolName = label.substringBefore('(').ifBlank { if (ok) "Tool" else "Failed" }
    val target = if ('(' in label && label.endsWith(')')) {
        label.substringAfter('(').removeSuffix(")")
    } else {
        ""
    }
    val statusColor = if (ok) OK else FAILED
    val hasDetail = line.detail.isNotEmpty() || summary.isNotEmpty()
    val filePath = extractFilePath(line)

    val card = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.surface, 12f, if (ok) palette.outline else withAlpha(FAILED, 0x80))
    }

    val head = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        if (hasDetail) {
            setOnClickListener {
                if (!open.remove(line)) open.add(line)
                draw(false)
            }
        }
    }
    head.addView(View(activity).apply { background = rounded(statusColor, 999f) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
    head.addView(pill(toolName, withAlpha(statusColor, 0x22), statusColor, size = 10f))
    val titleText = target.ifEmpty { summary.lineSequence().firstOrNull().orEmpty() }
    head.addView(
        mono(titleText, 12f, palette.text).apply {
            maxLines = if (expanded) 3 else 1
            ellipsize = TextUtils.TruncateAt.END
        },
        LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8); marginEnd = dp(6) },
    )
    if (hasDetail) {
        head.addView(
            iconView(
                if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT,
                14,
                palette.muted,
                str(if (expanded) R.string.agent_collapse_tool else R.string.agent_expand_tool),
            ),
            LinearLayout.LayoutParams(dp(14), dp(14)),
        )
    }
    card.addView(head)

    if (!expanded) {
        if (summary.isNotEmpty() && target.isNotEmpty()) {
            card.addView(
                mono(summary.replace('\n', ' '), 11f, palette.muted).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(26), 0, dp(12), dp(8))
                },
            )
        }
        return card
    }

    card.addView(divider(), LinearLayout.LayoutParams(-1, 1))
    val bodyWrap = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(palette.code)
        setPadding(dp(10), dp(8), dp(10), dp(10))
    }
    val content = line.detail.ifEmpty { summary.ifEmpty { str(R.string.agent_no_output) } }
    val toolbar = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(6))
    }
    toolbar.addView(words(str(if (ok) R.string.agent_details else R.string.agent_error_details), 11f, palette.muted).apply {
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }, LinearLayout.LayoutParams(0, -2, 1f))
    if (filePath != null) {
        toolbar.addView(words(str(R.string.agent_open_file), 11f, palette.accent).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener {
                if (Assistant.app()?.assistantOpenFile(inProject(filePath), 0) != true) {
                    Toast.makeText(activity, str(R.string.agent_open_file_failed, filePath), Toast.LENGTH_SHORT).show()
                }
            }
        })
    }
    toolbar.addView(words(str(R.string.common_copy), 11f, palette.accent).apply {
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(8), dp(2), dp(2), dp(2))
        setOnClickListener { copyText(label, content) }
    })
    bodyWrap.addView(toolbar)

    val detailView = mono(formatDetail(content), 11.5f, palette.text).apply { setTextIsSelectable(true) }
    bodyWrap.addView(CappedScrollView(activity, dp(280)).apply { addView(detailView) })
    card.addView(bodyWrap)
    return card
}

/** Formats tool input/output and diffs with clear section headers and red/green line coloring. */
internal fun AgentScreen.formatDetail(text: String): CharSequence {
    val out = SpannableStringBuilder()
    val lines = text.lines()
    lines.forEachIndexed { i, raw ->
        val start = out.length
        out.append(raw)
        val end = out.length
        when {
            raw == "Input:" || raw == "Output:" || raw == "Error:" -> {
                out.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(if (raw == "Error:") FAILED else palette.accent), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            raw.startsWith("- ") -> {
                out.setSpan(ForegroundColorSpan(FAILED), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(BackgroundColorSpan(withAlpha(FAILED, 0x1F)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            raw.startsWith("+ ") -> {
                out.setSpan(ForegroundColorSpan(OK), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(BackgroundColorSpan(withAlpha(OK, 0x1F)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            raw.startsWith("Line ") && raw.drop(5).all { it.isDigit() } -> {
                out.setSpan(ForegroundColorSpan(palette.muted), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (i < lines.lastIndex) out.append('\n')
    }
    return out
}

internal fun AgentScreen.todoCard(line: AgentLine): View {
    val tasks = line.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val doneCount = tasks.count { it.startsWith("[x]") }
    val card = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.surface, 12f, palette.outline)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }
    val head = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(6))
    }
    head.addView(words(str(R.string.agent_tasks), 13f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
    head.addView(pill("$doneCount/${tasks.size}", palette.accentSoft, palette.accent, size = 10f))
    card.addView(head)

    for (task in tasks) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        val (symbol, color, label) = when {
            task.startsWith("[x]") -> Triple("✓", OK, task.drop(3).trim())
            task.startsWith("[~]") -> Triple("●", palette.accent, task.drop(3).trim())
            else -> Triple("○", palette.muted, task.removePrefix("[ ]").trim())
        }
        row.addView(words(symbol, 13f, color).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(dp(18), -2))
        row.addView(words(label, 13f, if (task.startsWith("[x]")) palette.muted else palette.text), LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row)
    }
    return card
}

/** A helper's work: its name and count, and after a tap its actions, tool details, report and screenshots. */
internal fun AgentScreen.helperCard(line: AgentLine): View {
    val parts = line.text.split('\n')
    val expanded = line in open
    val detailsOpen = line in openDetails
    val card = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.surface, 12f, palette.outline)
    }
    val head = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(9), dp(10), dp(9))
        setOnClickListener {
            if (!open.remove(line)) open.add(line)
            draw(false)
        }
    }
    head.addView(View(activity).apply { background = rounded(OK, 999f) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
    head.addView(pill(str(R.string.agent_badge_helper), palette.accentSoft, palette.accent, size = 10f))
    val info = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), 0, dp(6), 0)
    }
    info.addView(mono(parts.firstOrNull().orEmpty(), 12f, palette.text).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    })
    info.addView(words(parts.getOrNull(1).orEmpty(), 11f, palette.muted))
    head.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
    head.addView(iconView(if (expanded) Icon.CHEVRON_DOWN else Icon.CHEVRON_RIGHT, 14, palette.muted), LinearLayout.LayoutParams(dp(14), dp(14)))
    card.addView(head)

    if (!expanded) return card

    card.addView(divider(), LinearLayout.LayoutParams(-1, 1))
    val bodyWrap = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(10))
    }
    val (shots, body) = parts.drop(2).partition { it.startsWith(AgentRun.SHOT) }
    bodyWrap.addView(mono(body.joinToString("\n"), 11.5f, palette.muted).apply { setTextIsSelectable(true) })
    if (line.detail.isNotEmpty()) {
        val toggle = words(str(if (detailsOpen) R.string.agent_hide_tool_details else R.string.agent_show_tool_details), 12f, palette.accent).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(4))
            setOnClickListener {
                if (!openDetails.remove(line)) openDetails.add(line)
                draw(false)
            }
        }
        bodyWrap.addView(toggle)
        if (detailsOpen) {
            val detailBox = mono(formatDetail(line.detail), 11f, palette.text).apply {
                setTextIsSelectable(true)
                background = rounded(palette.code, 8f, palette.outline)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            bodyWrap.addView(CappedScrollView(activity, dp(260)).apply { addView(detailBox) })
        }
    }
    for (shot in shots) {
        val bitmap = BitmapFactory.decodeFile(
            shot.removePrefix(AgentRun.SHOT),
            BitmapFactory.Options().apply { inSampleSize = 3 },
        ) ?: continue
        bodyWrap.addView(
            ImageView(activity).apply {
                setImageBitmap(bitmap)
                adjustViewBounds = true
                contentDescription = str(R.string.agent_screenshot)
            },
            LinearLayout.LayoutParams(-1, dp(260)).apply { topMargin = dp(8) },
        )
    }
    card.addView(bodyWrap)
    return card
}

internal fun AgentScreen.stepNotice(line: AgentLine): View {
    val isLast = line === AgentRun.session.lines.lastOrNull()
    val canRecover = isLast && AgentRun.working == null && (
        line.text.startsWith("Stopped") ||
            line.text.contains("did not work", ignoreCase = true) ||
            line.text.contains("error", ignoreCase = true) ||
            line.text.contains("timed out", ignoreCase = true) ||
            line.text.contains("too long", ignoreCase = true)
        )
    return LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(2), dp(4), dp(2))
        addView(words(line.text, 12f, palette.muted).apply { setTextIsSelectable(true) })
        if (canRecover) {
            val actions = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            actions.addView(button(str(R.string.common_continue), primary = true) {
                AgentRun.continueTask(activity)?.let { Toast.makeText(activity, activity.ui(it), Toast.LENGTH_LONG).show() }
            })
            if (AgentRun.lastRequest != null) {
                actions.addView(button(str(R.string.common_retry)) {
                    AgentRun.retry(activity)?.let { Toast.makeText(activity, activity.ui(it), Toast.LENGTH_LONG).show() }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
            }
            addView(actions)
        }
    }
}

/** What the rows of the running helpers are made from, apart from their clocks. */
internal fun AgentScreen.helperState() = AgentRun.helpers.filter { it.running }.joinToString { "${it.id} ${it.now} ${it.tokens}" }

internal fun AgentScreen.workingBar(status: String): View {
    val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.surface, 12f, withAlpha(palette.accent, 0x60))
        setPadding(dp(12), dp(9), dp(12), dp(9))
    }
    val row = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    row.addView(Loading.spinner(activity, palette), LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(10) })
    row.addView(words("$status…", 13f, palette.text).apply {
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }, LinearLayout.LayoutParams(0, -2, 1f))
    val timer = words(formatElapsed(), 11.5f, palette.muted)
    liveTimerView = timer
    row.addView(timer, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    box.addView(row)

    val detail = mono("", 11f, palette.muted).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        visibility = View.GONE
    }
    liveDetail = detail
    box.addView(detail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); marginStart = dp(26) })
    helperRows.clear()
    val helpers = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    for (record in AgentRun.helpers.filter { it.running }) {
        val line = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val words = mono(HelperViews.line(activity, record), 11f, palette.muted).apply {
            setOnClickListener { HelperViews.show(activity, record) }
        }
        helperRows.add(record to words)
        line.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        line.addView(button(str(R.string.common_stop)) { AgentRun.stopHelper(record.id) })
        helpers.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }
    if (helpers.childCount > 0) box.addView(CappedScrollView(activity, dp(200)).apply { addView(helpers) })
    return box
}

internal fun AgentScreen.questionCard(asking: Asking): View {
    val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.raised, 14f, palette.accent)
        setPadding(dp(12), dp(12), dp(12), dp(12))
    }
    box.addView(pill(str(R.string.agent_badge_question), palette.accentSoft, palette.accent, size = 10f))
    box.addView(words(asking.current.text, 14f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(8) })
    for (option in asking.current.options) {
        val opt = words(option, 13f, palette.text).apply {
            background = rounded(palette.surface, 10f, palette.outline)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { AgentRun.reply(option) }
        }
        box.addView(opt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }
    return box
}

internal fun AgentScreen.approvalCard(pending: Pending): View {
    val step = pending.step
    val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(palette.raised, 14f, WARN, 1.5f)
        setPadding(dp(12), dp(12), dp(12), dp(10))
    }
    val head = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    head.addView(pill(str(R.string.agent_badge_approval), withAlpha(WARN, 0x26), WARN, size = 10f))
    head.addView(words(step.title, 14f).apply { setTypeface(Typeface.DEFAULT, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
    box.addView(head)
    if (pending.from.isNotEmpty()) box.addView(words(str(R.string.agent_helper_from, pending.from), 12f, palette.muted))

    val detailView = mono(formatDetail(step.detail), 11.5f, palette.text).apply {
        setTextIsSelectable(true)
        background = rounded(palette.code, 8f, palette.outline)
        setPadding(dp(8), dp(8), dp(8), dp(8))
    }
    box.addView(
        CappedScrollView(activity, dp(if (step.kind == ActionKind.REVIEW) 240 else 170)).apply { addView(detailView) },
        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) },
    )

    val buttons = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(0, dp(8), 0, 0)
    }
    buttons.addView(button(str(R.string.common_deny)) { AgentRun.answer(Decision.DENY) })
    if (step.kind.automatable) buttons.addView(button(str(R.string.common_always)) { AgentRun.answer(Decision.ALWAYS) })
    if (step.kind == ActionKind.REVIEW && step.title.startsWith(AgentRun.REVIEW)) {
        buttons.addView(button(str(R.string.agent_accept_rest)) { AgentRun.acceptRest() })
    }
    buttons.addView(button(str(R.string.common_accept), true) { AgentRun.answer(Decision.ACCEPT) })
    box.addView(buttons)
    return box
}
