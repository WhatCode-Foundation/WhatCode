package com.whatcode.explorer

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.explorer.logic.SearchKind
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Icon
import com.whatcode.ui.Icons
import com.whatcode.ui.VectorIcon

/**
 * The bar above a list of files, on the phone, in Termux and on a server: the way back, the folder's name over its
 * parent, then search, view and \u22EE. Searching turns the name into a field with a row of kinds under it.
 */
internal class ExplorerTopBar(
    private val activity: Activity,
    private val palette: AppTheme.Palette,
    private val onTitle: (View) -> Unit,
    onView: (View) -> Unit,
    onMore: (View) -> Unit,
    private val onSearch: (String, SearchKind?) -> Unit,
    private val onSearchClosed: () -> Unit,
) {
    val view = LinearLayout(activity)
    var searching = false
        private set
    private var kind: SearchKind? = null

    private val leading = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER }
    private val titles = LinearLayout(activity)
    private val heading = TextView(activity)
    private val below = TextView(activity)
    val field = EditText(activity)
    private val find = button(Icon.FIND, R.string.exp_find_file) { openSearch() }
    private val clear = button(Icon.CLOSE, R.string.common_close) { if (field.text.isEmpty()) closeSearch() else field.setText("") }
    private val chips = LinearLayout(activity)
    private val chipScroll = HorizontalScrollView(activity)
    private var back: Pair<Boolean, () -> Unit> = false to {}

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun button(icon: Icon, label: Int, tap: (View) -> Unit): ImageView {
        val made = Icons.button(activity, icon, activity.getString(label), palette.text) {}
        made.setOnClickListener { tap(it) }
        return made
    }

    init {
        view.orientation = LinearLayout.VERTICAL
        view.setBackgroundColor(palette.surface)
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        heading.textSize = 17f
        below.textSize = 13f
        heading.setTextColor(palette.text)
        below.setTextColor(palette.muted)
        titles.orientation = LinearLayout.VERTICAL
        for (line in listOf(heading, below)) {
            line.maxLines = 1
            line.ellipsize = TextUtils.TruncateAt.START
            titles.addView(line)
        }
        titles.background = AppTheme.pressable(activity, Color.TRANSPARENT, palette.ripple, 8f)
        titles.setOnClickListener { onTitle(it) }
        field.hint = activity.getString(R.string.exp_search)
        field.setTextColor(palette.text)
        field.setHintTextColor(palette.muted)
        field.background = null
        field.setSingleLine()
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (searching) onSearch(s.toString(), kind)
            }
        })
        val middle = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) }
        bar.addView(leading, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(titles, middle)
        bar.addView(field, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(8) })
        bar.addView(find, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(clear, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(button(Icon.VIEW_COMPACT, R.string.exp_view_and_sort, onView), LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(button(Icon.MORE_VERT, R.string.exp_menu, onMore), LinearLayout.LayoutParams(dp(40), dp(44)))
        view.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        chips.orientation = LinearLayout.HORIZONTAL
        chips.setPadding(dp(8), 0, dp(8), dp(8))
        chipScroll.isHorizontalScrollBarEnabled = false
        chipScroll.addView(chips)
        view.addView(chipScroll)
        show(false)
    }

    /** The folder's [name] and [parent]; [atTop] shows the menu button where the back arrow would be. */
    fun set(name: CharSequence, parent: CharSequence, atTop: Boolean, onLeading: () -> Unit) {
        heading.text = name
        below.text = parent
        back = atTop to onLeading
        if (!searching) paintLeading()
    }

    private fun paintLeading() {
        val menu = back.first && !searching
        leading.setImageDrawable(VectorIcon(if (menu) Icon.MENU else Icon.BACK, dp(22)))
        leading.setColorFilter(palette.text)
        leading.contentDescription = activity.getString(if (menu) R.string.exp_menu else R.string.exp_go_up)
        leading.setOnClickListener { if (searching) closeSearch() else back.second() }
    }

    private fun show(search: Boolean) {
        searching = search
        titles.visibility = if (search) View.GONE else View.VISIBLE
        find.visibility = titles.visibility
        field.visibility = if (search) View.VISIBLE else View.GONE
        clear.visibility = field.visibility
        chipScroll.visibility = field.visibility
        paintLeading()
    }

    private fun paintChips() {
        chips.removeAllViews()
        val labels = listOf(
            R.string.exp_kind_folder, R.string.exp_kind_apk, R.string.exp_kind_archive, R.string.exp_kind_audio,
            R.string.exp_kind_document, R.string.exp_kind_image, R.string.exp_kind_video,
        )
        val colors = longArrayOf(0xFFF44336, 0xFFFF7A30, 0xFFF59300, 0xFFD500F9, 0xFF2979FF, 0xFF00BFA5, 0xFF7C4DFF)
        SearchKind.values().forEachIndexed { i, k ->
            val color = colors[i].toInt()
            val chip = TextView(activity).apply {
                text = activity.getString(labels[i])
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setTextColor(if (kind == k) Color.WHITE else palette.text)
                background = AppTheme.pressable(activity, if (kind == k) color else Color.TRANSPARENT, palette.ripple, 18f, color)
                setOnClickListener {
                    kind = if (kind == k) null else k
                    paintChips()
                    onSearch(field.text.toString(), kind)
                }
            }
            chips.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginEnd = dp(6) })
        }
    }

    private fun keyboard() = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    fun openSearch() {
        kind = null
        field.setText("")
        show(true)
        paintChips()
        field.requestFocus()
        field.post { keyboard().showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
        onSearch("", null)
    }

    fun closeSearch() {
        if (!searching) return
        show(false)
        keyboard().hideSoftInputFromWindow(field.windowToken, 0)
        onSearchClosed()
    }
}
