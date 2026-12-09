package com.apoorvdarshan.calorietracker.kitchen.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Reads the schema.org `Recipe` that most recipe sites embed for search engines
 * (`<script type="application/ld+json">`). Structured, so titles, ingredient lines and steps come
 * from the site itself instead of the AI.
 */
object RecipeJsonLd {
    data class Page(
        val title: String,
        val author: String?,
        val servings: Int?,
        val prepMinutes: Int?,
        val cookMinutes: Int?,
        val ingredients: List<String>,
        val steps: List<String>,
        val kcalPerServing: Int?
    ) {
        /** Plain text for the AI, which then only has to split quantities and estimate nutrition. */
        fun asText(): String = buildString {
            appendLine(title)
            servings?.let { appendLine("Porzioni / servings: $it") }
            appendLine()
            ingredients.forEach { appendLine("- $it") }
            appendLine()
            steps.forEachIndexed { i, step -> appendLine("${i + 1}. $step") }
        }.trim()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val SCRIPT = Regex(
        """<script[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun find(html: String): Page? = SCRIPT.findAll(html)
        .mapNotNull { runCatching { json.parseToJsonElement(it.groupValues[1].trim()) }.getOrNull() }
        .flatMap { recipeObjects(it) }
        .mapNotNull(::toPage)
        .firstOrNull()

    private fun recipeObjects(element: JsonElement): Sequence<JsonObject> = when (element) {
        is JsonArray -> element.asSequence().flatMap { recipeObjects(it) }
        is JsonObject -> {
            val self = if (isRecipe(element)) sequenceOf(element) else emptySequence()
            val graph = element["@graph"]?.let { recipeObjects(it) } ?: emptySequence()
            self + graph
        }
        else -> emptySequence()
    }

    private fun isRecipe(obj: JsonObject): Boolean = when (val type = obj["@type"]) {
        is JsonPrimitive -> type.contentOrNull.equals("Recipe", ignoreCase = true)
        is JsonArray -> type.any { (it as? JsonPrimitive)?.contentOrNull.equals("Recipe", ignoreCase = true) }
        else -> false
    }

    private fun toPage(obj: JsonObject): Page? {
        val title = obj.string("name")?.let(::clean) ?: return null
        val ingredients = (obj["recipeIngredient"] ?: obj["ingredients"]).strings().map(::clean).filter { it.isNotEmpty() }
        if (ingredients.isEmpty()) return null
        return Page(
            title = title,
            author = authorOf(obj["author"]),
            servings = firstInt(obj["recipeYield"]),
            prepMinutes = isoMinutes(obj.string("prepTime")),
            cookMinutes = isoMinutes(obj.string("cookTime")),
            ingredients = ingredients,
            steps = steps(obj["recipeInstructions"]).map(::clean).filter { it.isNotEmpty() },
            kcalPerServing = (obj["nutrition"] as? JsonObject)?.string("calories")?.let { firstInt(JsonPrimitive(it)) }
        )
    }

    private fun steps(element: JsonElement?): List<String> = when (element) {
        null -> emptyList()
        is JsonPrimitive -> element.contentOrNull
            ?.split(Regex("\\n+|(?<=\\.)\\s+(?=\\d+\\.)"))
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        is JsonArray -> element.flatMap(::steps)
        is JsonObject -> when {
            element["itemListElement"] != null -> steps(element["itemListElement"])
            else -> listOfNotNull(element.string("text") ?: element.string("name"))
        }
    }

    private fun authorOf(element: JsonElement?): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull
        is JsonObject -> element.string("name")
        is JsonArray -> element.firstNotNullOfOrNull(::authorOf)
        else -> null
    }?.let(::clean)?.takeIf { it.isNotEmpty() }

    private fun firstInt(element: JsonElement?): Int? = when (element) {
        is JsonPrimitive -> element.contentOrNull?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }
        is JsonArray -> element.firstNotNullOfOrNull(::firstInt)
        else -> null
    }

    /** ISO 8601 durations as recipe sites write them: PT1H30M, PT45M, P0DT20M. */
    internal fun isoMinutes(value: String?): Int? {
        val match = Regex("""P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?""", RegexOption.IGNORE_CASE)
            .matchEntire(value?.trim() ?: return null) ?: return null
        val (d, h, m) = match.destructured
        val total = (d.toIntOrNull() ?: 0) * 1440 + (h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0)
        return total.takeIf { it > 0 }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.strings(): List<String> = when (this) {
        is JsonPrimitive -> listOfNotNull(contentOrNull)
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        else -> emptyList()
    }

    /** Strips tags and decodes the few entities recipe sites actually use. */
    private fun clean(value: String): String = value
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&nbsp;", " ").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: "" }
        .replace(Regex("\\s+"), " ")
        .trim()
}
