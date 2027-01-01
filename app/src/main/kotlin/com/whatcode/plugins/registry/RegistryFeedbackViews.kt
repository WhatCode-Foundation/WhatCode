package com.whatcode.plugins.registry

import android.app.Activity
import android.widget.LinearLayout
import android.widget.TextView
import com.whatcode.R
import com.whatcode.ui.AppTheme
import com.whatcode.ui.Loading
import java.util.Locale

// How the ratings, votes and reviews of a plugin are shown. The app only reads them: members give them on Discord.

/** "★ 4.5 (2 ratings) · 3 up, 1 down", or null when nobody rated or voted. */
internal fun Activity.ratingLine(entry: RegistryEntry): String? {
    val rating = if (entry.ratings == 0) null else resources.getQuantityString(
        R.plurals.plg_reg_rating, entry.ratings, String.format(Locale.getDefault(), "%.1f", entry.stars), entry.ratings,
    )
    val votes = if (entry.up == 0 && entry.down == 0) null else getString(R.string.plg_reg_votes, entry.up, entry.down)
    return listOfNotNull(rating, votes).joinToString(" · ").ifEmpty { null }
}

/** The totals, the reviews of an opened plugin and where to add one. [reviews] is null while they are being read. */
internal fun Activity.reviewList(
    palette: AppTheme.Palette,
    entry: RegistryEntry,
    reviews: List<RegistryReview>?,
    problem: String?,
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val density = resources.displayMetrics.density
    fun line(value: String, size: Float, color: Int, top: Int = 0) = addView(TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, (top * density).toInt(), 0, 0)
    })
    line(ratingLine(entry) ?: getString(R.string.plg_reg_no_ratings), 14f, palette.text)
    when {
        entry.ratings == 0 -> Unit
        problem != null -> line(problem, 13f, palette.muted, 8)
        reviews == null -> addView(Loading.row(this@reviewList, palette, getString(R.string.plg_reg_reading_reviews)))
        else -> for (r in reviews) {
            line(listOfNotNull("★".repeat(r.stars) + "☆".repeat(5 - r.stars), r.name, r.date).joinToString("  ·  "), 13f, palette.text, 10)
            if (r.text.isNotEmpty()) line(r.text, 13f, palette.muted, 2)
        }
    }
    line(getString(R.string.plg_reg_rate_on_discord), 12f, palette.muted, 10)
}
