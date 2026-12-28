package com.whatcode.assistant

import com.whatcode.ui.ui
import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme

/**
 * A card that flows to where it is wanted and fades in and out on springs, so every change can be turned round half
 * way. While it leaves, touches go through it.
 */
class Panel(context: Context, val body: LinearLayout) : FrameLayout(context) {

    private val px = Spring(0f, 420f, 0.86f, 0.5f)
    private val py = Spring(0f, 420f, 0.86f, 0.5f)
    private val presence = Spring(0f, 420f, 1f, 0.005f)
    val wanted: Boolean get() = presence.target == 1f
    var maxWidth = Int.MAX_VALUE
    var maxHeight = Int.MAX_VALUE

    /** True for the bottom sheet look: the card takes the whole width it is given. */
    var fill = false
        set(value) {
            if (field != value) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) = super.onMeasure(
        MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(widthSpec), maxWidth), if (fill) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST),
        MeasureSpec.makeMeasureSpec(minOf(MeasureSpec.getSize(heightSpec), maxHeight), MeasureSpec.AT_MOST),
    )

    init {
        addView(body)
        visibility = View.GONE
    }

    /** Shows the card at [x], [y]; one that was not showing starts from [fromX], [fromY] and flows there. */
    fun present(x: Float, y: Float, fromX: Float, fromY: Float) {
        if (visibility != View.VISIBLE) {
            px.snap(fromX)
            py.snap(fromY)
            visibility = View.VISIBLE
            apply()
        }
        px.target = x
        py.target = y
        presence.target = 1f
    }

    fun dismiss() {
        presence.target = 0f
    }

    val atX: Float get() = px.value
    val atY: Float get() = py.value

    fun step(seconds: Float, alive: Boolean): Boolean {
        if (visibility != View.VISIBLE) return false
        val moving = if (alive) px.step(seconds) or py.step(seconds) or presence.step(seconds) else false
        if (!alive) {
            px.snap(px.target)
            py.snap(py.target)
            presence.snap(presence.target)
        }
        apply()
        if (presence.settled && !wanted) visibility = View.GONE
        return moving
    }

    private fun apply() {
        translationX = px.value
        translationY = py.value
        alpha = presence.value.coerceIn(0f, 1f)
        val s = 0.92f + 0.08f * presence.value
        scaleX = s
        scaleY = s
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = wanted && super.dispatchTouchEvent(event)
}

/** The three cards of the assistant, in the colours of the theme. */
class Cards(private val context: Context, val palette: AppTheme.Palette) {

    private val d = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private fun card(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(10))
        background = AppTheme.card(context, palette, 20f)
        elevation = 6 * d
        isClickable = true
    }

    private fun text(size: Float, color: Int = palette.text) = TextView(context).apply {
        textSize = size
        setTextColor(color)
    }

    fun button(label: String, primary: Boolean = false, run: () -> Unit) = Button(context).apply {
        text = context.ui(label)
        AppTheme.button(context, this, palette, primary)
        minHeight = dp(48)
        minimumHeight = dp(48)
        setOnClickListener { run() }
    }

    private fun row(vararg views: View) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        for (v in views) addView(v, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    }

    inner class Bubble(advance: () -> Unit, dismiss: () -> Unit, stop: () -> Unit) {
        val words = text(16f).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val status = text(13f, palette.muted)
        val place = text(12f, palette.muted)
        var run: (() -> Unit)? = null
        val offer = button("", true) { run?.invoke() }
        val stopButton = button(context.getString(R.string.common_stop), run = stop)
        val close = button(context.getString(R.string.common_close), run = dismiss)
        val panel: Panel

        init {
            val body = card()
            body.addView(words, LinearLayout.LayoutParams(-2, -2))
            body.addView(status)
            body.addView(place)
            body.addView(row(offer, stopButton, close), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
            body.setOnClickListener { advance() }
            words.setOnClickListener { advance() }
            panel = Panel(context, body)
        }
    }

    inner class Ask(send: (String) -> Unit, cancel: () -> Unit, history: () -> Unit) {
        val field = EditText(context).apply {
            hint = context.getString(R.string.asst_card_ask_hint)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            textSize = 16f
            background = AppTheme.rounded(context, palette.key, 12f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            maxLines = 4
        }
        val panel: Panel

        fun wide(on: Boolean) {
            val width = if (on) -1 else dp(260)
            if (field.layoutParams.width != width) {
                field.layoutParams.width = width
                field.requestLayout()
            }
        }

        init {
            fun submit() {
                val words = field.text.toString().trim()
                if (words.isNotEmpty()) send(words)
            }
            field.setOnEditorActionListener { _, _, _ -> submit(); true }
            val body = card()
            body.addView(field, LinearLayout.LayoutParams(dp(260), -2))
            body.addView(row(button(context.getString(R.string.asst_chats), run = history), button(context.getString(R.string.common_cancel), run = cancel), button(context.getString(R.string.common_send), true, ::submit)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            panel = Panel(context, body)
        }
    }

    inner class Question(answer: (Decision) -> Unit, stop: () -> Unit) {
        private val title = text(17f).apply {
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private val detail = text(12f).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        private val note = text(12f, palette.muted)
        private val scroll = object : ScrollView(context) {
            var limit = dp(180)
            override fun onMeasure(widthSpec: Int, heightSpec: Int) =
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
        }
        private val always = button(context.getString(R.string.asst_card_always_accept)) { answer(Decision.ALWAYS) }
        val panel: Panel

        init {
            scroll.addView(detail)
            val body = card()
            body.addView(title)
            body.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            body.addView(note)
            // Shared widths, so that large text wraps inside a button and never pushes one off the card.
            val answers = LinearLayout(context)
            for (choice in listOf(button(context.getString(R.string.common_deny)) { answer(Decision.DENY) }, always, button(context.getString(R.string.common_accept), true) { answer(Decision.ACCEPT) })) {
                answers.addView(choice, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(6) })
            }
            body.addView(answers, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            body.addView(row(button(context.getString(R.string.asst_card_stop_task), run = stop)), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            panel = Panel(context, body)
            panel.accessibilityPaneTitle = context.getString(R.string.asst_card_perm_needed)
        }

        fun show(step: Step, height: Int) {
            title.text = title.context.ui(step.title)
            detail.text = detail.context.ui(step.detail)
            // What is left of a low screen after the title and the buttons.
            scroll.limit = maxOf(dp(40), minOf(dp(260), height / 3, height - dp(230)))
            scroll.scrollTo(0, 0)
            scroll.requestLayout()
            always.visibility = if (step.kind.automatable) View.VISIBLE else View.GONE
            note.text = if (step.kind.automatable) context.getString(R.string.asst_card_always_covers, step.kind.label) else context.getString(R.string.asst_card_asked_every_time)
        }
    }

    /** The assistant's questions, one at a time: tap an option, or write an answer. */
    inner class Quiz(private val reply: (String) -> Unit, back: () -> Unit, stop: () -> Unit) {
        private var shown: Asking? = null
        private var at = -1
        private val count = text(12f, palette.muted)
        private val title = text(17f).apply { typeface = Typeface.DEFAULT_BOLD }
        private val options = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(context).apply {
            hint = context.getString(R.string.asst_card_own_answer_hint)
            setTextColor(palette.text)
            setHintTextColor(palette.muted)
            textSize = 16f
            background = AppTheme.rounded(context, palette.key, 12f, palette.outline)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
            maxLines = 3
        }
        private val scroll = object : ScrollView(context) {
            var limit = dp(260)
            override fun onMeasure(widthSpec: Int, heightSpec: Int) =
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
        }
        private val previous = button(context.getString(R.string.common_back), run = back)
        private val next = button(context.getString(R.string.asst_card_skip), true) { reply(field.text.toString()) }
        val panel: Panel

        init {
            field.setOnEditorActionListener { _, _, _ ->
                if (field.text.isNotBlank()) reply(field.text.toString())
                true
            }
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    shown?.draft = s?.toString().orEmpty()
                    next.text = context.getString(if (s.isNullOrBlank()) R.string.asst_card_skip else R.string.asst_card_next)
                }
            })
            val choices = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(options, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
            scroll.addView(choices)
            val body = card()
            body.addView(count)
            body.addView(scroll, LinearLayout.LayoutParams(-1, -2))
            body.addView(field, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            val bar = LinearLayout(context)
            for (b in listOf(button(context.getString(R.string.asst_card_stop_task), run = stop), previous, next)) {
                bar.addView(b, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(6) })
            }
            body.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            panel = Panel(context, body)
            panel.accessibilityPaneTitle = context.getString(R.string.asst_card_question_title)
        }

        /** Draws the question [asking] is at, in a screen [height] high. Drawing the same one again changes nothing. */
        fun show(asking: Asking, height: Int) {
            scroll.limit = maxOf(dp(40), minOf(dp(320), height - dp(190)))
            if (asking === shown && asking.index == at) return
            shown = asking
            at = asking.index
            val question = asking.current
            count.text = context.getString(R.string.asst_card_question_count, asking.index + 1, asking.questions.size)
            title.text = title.context.ui(question.text)
            options.removeAllViews()
            for (option in question.options) {
                options.addView(button(option) { reply(option) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            }
            field.setText(asking.draft)
            next.text = context.getString(if (asking.draft.isBlank()) R.string.asst_card_skip else R.string.asst_card_next)
            previous.visibility = if (asking.index > 0) View.VISIBLE else View.GONE
            scroll.scrollTo(0, 0)
        }
    }

    /** The size [panel] wants when it may be [width] by [height] at most. */
    fun measure(panel: Panel, width: Int, height: Int) {
        if (panel.maxWidth != width || panel.maxHeight != height) {
            panel.maxWidth = width
            panel.maxHeight = height
            panel.requestLayout()
        }
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST),
        )
    }
}
