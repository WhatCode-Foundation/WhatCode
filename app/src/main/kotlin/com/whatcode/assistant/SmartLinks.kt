package com.whatcode.assistant

import java.net.URLEncoder

/** Which pages open a channel, its videos or a search on the sites the Assistant knows. No Android here (unit tested). */
object SmartLinks {

    enum class Site { YOUTUBE, FACEBOOK, INSTAGRAM, AMAZON }

    enum class Want { CHANNEL, LATEST, POPULAR, SEARCH }

    fun site(name: String): Site? = Site.values().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** What is wanted; a channel when nothing is said, and a search on a shop, which has no channels. */
    fun want(name: String, site: Site): Want {
        if (site == Site.AMAZON) return Want.SEARCH
        return Want.values().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } ?: Want.CHANNEL
    }

    private fun encode(words: String) = URLEncoder.encode(words.trim(), "UTF-8")

    private fun plain(words: String) = words.lowercase().filter { it.isLetterOrDigit() }

    fun search(site: Site, query: String, country: String = ""): String = when (site) {
        Site.YOUTUBE -> "https://www.youtube.com/results?search_query=" + encode(query)
        Site.FACEBOOK -> "https://www.facebook.com/search/top?q=" + encode(query)
        Site.INSTAGRAM -> "https://www.instagram.com/explore/search/keyword/?q=" + encode(query)
        Site.AMAZON -> "https://www." + shop(country) + "/s?k=" + encode(query)
    }

    private val SHOPS = mapOf(
        "IN" to "amazon.in", "GB" to "amazon.co.uk", "DE" to "amazon.de", "FR" to "amazon.fr", "IT" to "amazon.it",
        "ES" to "amazon.es", "CA" to "amazon.ca", "JP" to "amazon.co.jp", "AU" to "amazon.com.au", "BR" to "amazon.com.br",
        "MX" to "amazon.com.mx", "AE" to "amazon.ae", "SG" to "amazon.sg", "NL" to "amazon.nl",
    )

    private fun shop(country: String) = SHOPS[country.uppercase()] ?: "amazon.com"

    private val YOUTUBE_CHANNEL = Regex("^https?://(?:www\\.|m\\.)?youtube\\.com/(@[^/?#]+|(?:channel|c|user)/[^/?#]+)")
    private val FACEBOOK_PAGE = Regex("^https?://(?:www\\.|m\\.)?facebook\\.com/([A-Za-z0-9.\\-]+)/?(?:videos/?)?(?:[?#].*)?$")
    private val INSTAGRAM_PAGE = Regex("^https?://(?:www\\.)?instagram\\.com/([A-Za-z0-9._]+)/?(?:[?#].*)?$")
    private val NOT_PAGES = setOf("watch", "search", "groups", "events", "public", "pages", "explore", "p", "reel", "reels", "stories", "login")

    /** The channel or page among the [found] addresses, without a slash at the end; null when there is none. */
    fun channel(site: Site, found: List<String>): String? = found.firstNotNullOfOrNull { url ->
        when (site) {
            Site.YOUTUBE -> YOUTUBE_CHANNEL.find(url)?.let { "https://www.youtube.com/" + it.groupValues[1] }
            Site.FACEBOOK -> FACEBOOK_PAGE.find(url)?.groupValues?.get(1)?.takeIf { it !in NOT_PAGES }?.let { "https://www.facebook.com/$it" }
            Site.INSTAGRAM -> INSTAGRAM_PAGE.find(url)?.groupValues?.get(1)?.takeIf { it !in NOT_PAGES }?.let { "https://www.instagram.com/$it" }
            Site.AMAZON -> null
        }
    }

    /** YouTube's search, showing channels only. */
    fun channelSearch(query: String): String = search(Site.YOUTUBE, query, "") + "&sp=EgIQAg%3D%3D"

    private val CHANNEL_PATH = Regex("\"canonicalBaseUrl\":\"(/@[^\"]+)\"")

    /** The first channel on a page of channel results. The mobile page writes its quotes and slashes escaped. */
    fun firstChannel(page: String): String? =
        CHANNEL_PATH.find(page.replace("\\x22", "\"").replace("\\/", "/"))?.let { "https://www.youtube.com" + it.groupValues[1] }

    /** The page that lists a channel's videos. */
    fun videos(site: Site, channel: String): String = when (site) {
        Site.INSTAGRAM -> "$channel/reels/"
        else -> "$channel/videos"
    }

    private val VIDEO_ID = Regex("\"(?:videoId|contentId)\":\"([A-Za-z0-9_-]{11})\"")

    /** The first video on a channel's video page, which is its newest. */
    fun firstVideo(page: String): String? =
        VIDEO_ID.find(page.replace("\\x22", "\""))?.let { "https://www.youtube.com/watch?v=" + it.groupValues[1] }

    private val VIDEO = Regex("^https?://(?:www\\.|m\\.)?(?:youtube\\.com/watch\\?v=|facebook\\.com/[^/]+/videos/\\d|instagram\\.com/reel/)")

    /** A single video among the search results whose title or text names [name]. */
    fun video(site: Site, name: String, results: List<Web.Result>): String? = results.firstOrNull { result ->
        VIDEO.containsMatchIn(result.url) && site.name.lowercase() in result.url &&
            plain(name) in plain(result.title + result.snippet)
    }?.url
}
