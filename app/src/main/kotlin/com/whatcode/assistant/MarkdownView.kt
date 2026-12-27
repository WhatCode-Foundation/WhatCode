package com.whatcode.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.ui.AppTheme

/** Draws a chat reply's Markdown as native views: see [Markdown]. */
class MarkdownView(private val activity: Activity, private val palette: AppTheme.Palette) {

    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private fun box(fill: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius * density
        if (stroke != 0) setStroke(dp(1).coerceAtLeast(1), stroke)
    }

    private fun words(text: CharSequence, size: Float = BODY, color: Int = palette.text) = TextView(activity).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        setLineSpacing(0f, 1.25f)
    }

    /** Puts [source] into [into], one view per block, ahead of whatever is added after. */
    fun render(into: LinearLayout, source: String) = add(into, Markdown.blocks(source), 0)

    /** For a reply that is growing: the blocks that are as before keep their views, so only the end is built again. */
    fun update(into: LinearLayout, source: String) {
        val blocks = Markdown.blocks(source)
        val before = (into.tag as? List<*>).orEmpty()
        var same = 0
        while (same < minOf(before.size, blocks.size) && before[same] == blocks[same]) same++
        if (same < into.childCount) into.removeViews(same, into.childCount - same)
        add(into, blocks, same)
        into.tag = blocks
    }

    private fun add(into: LinearLayout, blocks: List<Markdown.Block>, from: Int) {
        for (i in from until blocks.size) {
            val block = blocks[i]
            val gap = when {
                i == 0 -> 0
                block is Markdown.Block.Item && blocks[i - 1] is Markdown.Block.Item -> 4
                block is Markdown.Block.Heading -> 16
                else -> 10
            }
            into.addView(view(block), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
        }
    }

    private fun view(block: Markdown.Block): View = when (block) {
        is Markdown.Block.Paragraph -> prose(block.text)
        is Markdown.Block.Heading -> prose(block.text, if (block.level == 1) 21f else if (block.level == 2) 18f else 16f).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }
        is Markdown.Block.Item -> LinearLayout(activity).apply {
            setPadding(dp(4 + 18 * block.depth), 0, 0, 0)
            addView(words(block.mark).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            addView(prose(block.text), LinearLayout.LayoutParams(0, -2, 1f))
        }
        is Markdown.Block.Quote -> LinearLayout(activity).apply {
            addView(View(activity).apply { background = box(palette.outline, 2) }, LinearLayout.LayoutParams(dp(3), -1))
            addView(prose(block.text).apply { setTextColor(palette.muted) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        }
        is Markdown.Block.Code -> code(block)
        is Markdown.Block.Table -> table(block)
        Markdown.Block.Rule -> View(activity).apply {
            setBackgroundColor(palette.outline)
            minimumHeight = 1
        }
    }

    private fun prose(source: String, size: Float = BODY): TextView {
        val rich = Markdown.inline(source)
        val text = SpannableStringBuilder(rich.text)
        var links = false
        fun mark(what: Any, span: Markdown.Span) = text.setSpan(what, span.start, span.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        for (span in rich.spans) {
            when (span.style) {
                Markdown.Style.BOLD -> mark(StyleSpan(Typeface.BOLD), span)
                Markdown.Style.ITALIC -> mark(StyleSpan(Typeface.ITALIC), span)
                Markdown.Style.STRIKE -> mark(StrikethroughSpan(), span)
                Markdown.Style.CODE -> {
                    mark(TypefaceSpan("monospace"), span)
                    mark(BackgroundColorSpan(palette.code), span)
                }
                Markdown.Style.LINK -> {
                    links = true
                    mark(
                        object : ClickableSpan() {
                            override fun onClick(widget: View) {
                                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(span.url))) }
                            }
                        },
                        span,
                    )
                }
            }
        }
        return words(text, size).apply {
            setTextIsSelectable(true)
            if (links) {
                setLinkTextColor(palette.accent)
                movementMethod = LinkMovementMethod.getInstance()
            }
        }
    }

    private fun code(block: Markdown.Block.Code): View {
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = box(palette.code, 12, palette.outline)
        }
        val head = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
        }
        head.addView(
            words(block.language.ifEmpty { activity.getString(R.string.agent_code_block) }, 12f, palette.muted),
            LinearLayout.LayoutParams(0, -2, 1f),
        )
        head.addView(words(activity.getString(R.string.common_copy), 12f, palette.muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(2), 0)
            setOnClickListener {
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(ClipData.newPlainText(block.language, block.code))
                Toast.makeText(activity, activity.getString(R.string.common_copied), Toast.LENGTH_SHORT).show()
            }
        })
        wrap.addView(head)
        // Code keeps its own line breaks: long lines scroll sideways.
        val body = words(block.code, 12.5f).apply {
            typeface = Typeface.MONOSPACE
            setHorizontallyScrolling(true)
            setTextIsSelectable(true)
            setPadding(dp(12), dp(4), dp(12), dp(12))
        }
        wrap.addView(HorizontalScrollView(activity).apply { addView(body) })
        return wrap
    }

    private fun table(block: Markdown.Block.Table): View {
        val table = TableLayout(activity).apply { background = box(0, 8, palette.outline) }
        val columns = block.rows.maxOf { it.size }
        block.rows.forEachIndexed { r, cells ->
            val row = TableRow(activity)
            if (r == 0) row.setBackgroundColor(palette.code)
            for (c in 0 until columns) {
                val cell = prose(cells.getOrElse(c) { "" }, 13f).apply {
                    maxWidth = dp(220)
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                    if (r == 0) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                }
                row.addView(cell)
            }
            table.addView(row)
        }
        return HorizontalScrollView(activity).apply { addView(table) }
    }

    private companion object {
        const val BODY = 15f
    }
}
