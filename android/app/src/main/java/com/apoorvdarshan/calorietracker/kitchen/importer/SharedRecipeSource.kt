package com.apoorvdarshan.calorietracker.kitchen.importer

import com.apoorvdarshan.calorietracker.kitchen.data.RecipeSourceType
import java.net.URI
import java.util.Locale

/**
 * What arrived with an Android share: the first link (normalized, so the same reel shared twice
 * is recognised) and whatever text came with it.
 */
data class SharedRecipeSource(
    val url: String?,
    val text: String,
    val type: RecipeSourceType
) {
    /** The share carried only a link from a site whose page we do not fetch (social video). */
    val isBareSocialLink: Boolean
        get() = url != null && type in SOCIAL && textWithoutUrl().length < MIN_RECIPE_TEXT

    /** The share is a link to an ordinary web page, worth fetching for schema.org data. */
    val isFetchableWebPage: Boolean get() = url != null && type == RecipeSourceType.WEB

    fun textWithoutUrl(): String =
        URL_REGEX.replace(text, " ").replace(Regex("\\s+"), " ").trim()

    companion object {
        /** Below this many characters a caption cannot hold a recipe ("Buonissima! 😍"). */
        const val MIN_RECIPE_TEXT = 60

        private val SOCIAL = setOf(RecipeSourceType.INSTAGRAM, RecipeSourceType.TIKTOK, RecipeSourceType.YOUTUBE)
        private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
        private val TRACKING_PARAMS = setOf("igsh", "igshid", "si", "feature", "fbclid", "gclid", "ref", "share_id", "is_from_webapp", "sender_device")

        fun parse(sharedText: String?, sharedSubject: String? = null): SharedRecipeSource {
            val text = listOfNotNull(sharedSubject?.trim(), sharedText?.trim())
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("\n")
            val raw = URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?')
            val url = raw?.let(::normalizeUrl)
            return SharedRecipeSource(url, text, url?.let(::typeOf) ?: RecipeSourceType.TEXT)
        }

        fun typeOf(url: String): RecipeSourceType {
            val host = runCatching { URI(url).host }.getOrNull()?.lowercase(Locale.ROOT)?.removePrefix("www.")
                ?: return RecipeSourceType.WEB
            return when {
                host == "instagram.com" || host.endsWith(".instagram.com") || host == "instagr.am" -> RecipeSourceType.INSTAGRAM
                host == "tiktok.com" || host.endsWith(".tiktok.com") -> RecipeSourceType.TIKTOK
                host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> RecipeSourceType.YOUTUBE
                else -> RecipeSourceType.WEB
            }
        }

        /**
         * Lowercase scheme and host, no "www.", no fragment, no tracking parameters, no trailing
         * slash. "https://www.instagram.com/reel/ABC/?igsh=xyz" -> "https://instagram.com/reel/ABC".
         */
        fun normalizeUrl(url: String): String {
            val uri = runCatching { URI(url) }.getOrNull() ?: return url
            val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.removePrefix("m.") ?: return url
            val query = uri.rawQuery
                ?.split('&')
                ?.filter { part ->
                    val key = part.substringBefore('=').lowercase(Locale.ROOT)
                    key.isNotEmpty() && key !in TRACKING_PARAMS && !key.startsWith("utm_")
                }
                ?.takeIf { it.isNotEmpty() }
                ?.joinToString("&")
            val path = (uri.rawPath ?: "").trimEnd('/')
            return buildString {
                append("https://").append(host)
                if (uri.port != -1 && uri.port != 443 && uri.port != 80) append(':').append(uri.port)
                append(path)
                if (query != null) append('?').append(query)
            }
        }
    }
}
