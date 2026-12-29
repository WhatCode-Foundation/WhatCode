package com.whatcode.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.whatcode.R
import com.whatcode.assistant.SmartLinks.Site
import com.whatcode.assistant.SmartLinks.Want

/** Finds the page for a channel, video or search and opens it in the site's app. Reads the web, so not on the main thread. */
object SmartOpen {

    private val APPS = mapOf(
        Site.YOUTUBE to listOf("com.google.android.youtube"),
        Site.FACEBOOK to listOf("com.facebook.katana"),
        Site.INSTAGRAM to listOf("com.instagram.android"),
        Site.AMAZON to listOf("in.amazon.mShop.android.shopping", "com.amazon.mShop.android.shopping"),
    )

    fun resolve(context: Context, site: Site, want: Want, query: String): String {
        val country = context.resources.configuration.locales[0].country
        if (want == Want.SEARCH) return SmartLinks.search(site, query, country)
        val name = site.name.lowercase()
        // YouTube's own search for channels is asked first: a web search mostly finds single videos.
        val channel = (if (site == Site.YOUTUBE) youtubeChannel(query) else null)
            ?: SmartLinks.channel(site, results("$query $name channel").map { it.url })
            ?: return SmartLinks.search(site, query, country)
        if (want == Want.CHANNEL) return channel
        val list = SmartLinks.videos(site, channel)
        val video = when {
            // A search cannot tell what is newest, so only the channel's own page is trusted for that.
            want == Want.LATEST && site == Site.YOUTUBE ->
                runCatching { SmartLinks.firstVideo(Web.raw(list) { false }) }.getOrNull()
            want == Want.POPULAR -> SmartLinks.video(site, query, results("$query most popular video $name"))
            else -> null
        }
        return video ?: list
    }

    private fun youtubeChannel(query: String): String? = runCatching {
        SmartLinks.firstChannel(Web.raw(SmartLinks.channelSearch(query)) { false })
    }.getOrNull()

    private fun results(query: String): List<Web.Result> =
        runCatching { Web.lookUp(query) { false } }.getOrDefault(emptyList())

    fun open(context: Context, site: Site, url: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val app = context.applicationContext
        LockGate.run(context, LockGate.Slot.LAUNCH) {
            val inApp = APPS.getValue(site).any { runCatching { app.startActivity(Intent(view).setPackage(it)) }.isSuccess }
            if (!inApp && runCatching { app.startActivity(view) }.isFailure) throw ToolError(app.getString(R.string.personal_no_browser))
        }
    }
}
