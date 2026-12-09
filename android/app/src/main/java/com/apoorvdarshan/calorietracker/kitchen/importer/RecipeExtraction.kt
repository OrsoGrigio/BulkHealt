package com.apoorvdarshan.calorietracker.kitchen.importer

import com.apoorvdarshan.calorietracker.models.CanonicalFoodAllergens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import kotlin.math.roundToInt

/** A recipe as extracted, before the user reviews it. Nutrition is for the whole recipe. */
data class RecipeDraft(
    val title: String,
    val author: String? = null,
    val servings: Int = 2,
    val prepMinutes: Int? = null,
    val cookMinutes: Int? = null,
    val ingredients: List<DraftIngredient> = emptyList(),
    val steps: List<String> = emptyList()
)

data class DraftIngredient(
    val text: String,
    val name: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val grams: Double? = null,
    val optional: Boolean = false,
    val kcal: Int? = null,
    val protein: Double? = null,
    val carbs: Double? = null,
    val fat: Double? = null,
    val allergens: List<String> = emptyList()
)

sealed interface ExtractionResult {
    data class Recipe(val draft: RecipeDraft) : ExtractionResult
    /** The model read the text and found no recipe in it. */
    data object NotARecipe : ExtractionResult
    /** The answer could not be read as the JSON we asked for. */
    data object Unreadable : ExtractionResult
}

object RecipeExtraction {
    /** Keeps the prompt inside the context of the small on-device models. */
    const val MAX_INPUT_CHARS = 6_000

    val UNITS = setOf("g", "kg", "ml", "l", "piece", "clove", "tbsp", "tsp", "cup", "pinch", "to_taste")

    fun prompt(text: String): String = """
        You extract one cooking recipe from text a user shared (a social media caption, a web page, notes, or OCR of a screenshot).
        Respond ONLY with JSON in this shape:
        {"is_recipe":true,"title":"...","author":null,"servings":2,"prep_minutes":null,"cook_minutes":null,"ingredients":[{"text":"2 cloves of garlic","name":"garlic","quantity":2,"unit":"clove","grams":10,"optional":false,"calories":15,"protein":0.6,"carbs":3.3,"fat":0.1,"allergens":[]}],"steps":["..."]}
        Rules:
        - Keep the language of the source for title, ingredient text, name and steps. Do not translate.
        - "text" is the ingredient line as written. "name" is only the ingredient, singular, lowercase, without amount or preparation ("pomodoro", not "400 g di pomodori pelati").
        - "unit" is one of ${UNITS.joinToString(", ")}, or null. "to_taste" for "q.b." / "to taste".
        - "grams" is the estimated weight of the stated amount; null when it is to taste.
        - calories (integer), protein, carbs, fat (grams) are for that ingredient's amount in the whole recipe, not per serving. Use null when the amount is unknown.
        - "allergens" uses only these exact IDs: ${CanonicalFoodAllergens.ids.joinToString(", ")}. [] when none apply.
        - servings is the stated number; if none is stated, estimate it from the quantities.
        - steps are short imperative sentences in order. [] when the text has no method.
        - Never invent ingredients that are not in the text. Ignore hashtags, emojis, promotions and comments.
        - If the text contains no recipe, respond {"is_recipe":false}.
    """.trimIndent() + "\n\nText:\n" + text.take(MAX_INPUT_CHARS)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(answer: String): ExtractionResult {
        val obj = extractObject(answer) ?: return ExtractionResult.Unreadable
        if (obj.bool("is_recipe") == false) return ExtractionResult.NotARecipe
        val ingredients = (obj["ingredients"] as? JsonArray).orEmpty().mapNotNull(::ingredient)
        val title = obj.str("title")?.trim()?.takeIf { it.isNotEmpty() }
        if (title == null && ingredients.isEmpty()) return ExtractionResult.NotARecipe
        val steps = (obj["steps"] as? JsonArray).orEmpty()
            .mapNotNull { step ->
                when (step) {
                    is JsonPrimitive -> step.contentOrNull
                    is JsonObject -> step.str("text")
                    else -> null
                }?.trim()?.takeIf { it.isNotEmpty() }
            }
        return ExtractionResult.Recipe(
            RecipeDraft(
                title = title ?: ingredients.first().text,
                author = obj.str("author")?.trim()?.takeIf { it.isNotEmpty() && it != "null" },
                servings = obj.num("servings")?.roundToInt()?.coerceIn(1, 50) ?: 2,
                prepMinutes = obj.num("prep_minutes")?.roundToInt()?.takeIf { it in 1..1440 },
                cookMinutes = obj.num("cook_minutes")?.roundToInt()?.takeIf { it in 1..2880 },
                ingredients = ingredients,
                steps = steps
            )
        )
    }

    private fun ingredient(element: JsonElement): DraftIngredient? {
        if (element is JsonPrimitive) {
            return element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { DraftIngredient(text = it) }
        }
        val obj = element as? JsonObject ?: return null
        val name = obj.str("name")?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val text = obj.str("text")?.trim()?.takeIf { it.isNotEmpty() } ?: name ?: return null
        val unit = obj.str("unit")?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in UNITS }
        val nameAllergens = listOfNotNull(name?.let(CanonicalFoodAllergens::idFor))
        val aiAllergens = (obj["allergens"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return DraftIngredient(
            text = text,
            name = name,
            quantity = obj.num("quantity")?.takeIf { it > 0 },
            unit = unit,
            grams = obj.num("grams")?.takeIf { it > 0 && unit != "to_taste" },
            optional = obj.bool("optional") == true,
            kcal = obj.num("calories")?.takeIf { it >= 0 }?.roundToInt(),
            protein = obj.num("protein")?.takeIf { it >= 0 },
            carbs = obj.num("carbs")?.takeIf { it >= 0 },
            fat = obj.num("fat")?.takeIf { it >= 0 },
            allergens = CanonicalFoodAllergens.clean(aiAllergens + nameAllergens)
        )
    }

    /** Takes the JSON object out of answers wrapped in ```json fences or a sentence of prose. */
    internal fun extractObject(answer: String): JsonObject? {
        val start = answer.indexOf('{')
        val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { json.parseToJsonElement(answer.substring(start, end + 1)) as? JsonObject }.getOrNull()
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.let {
        it.booleanOrNull ?: it.contentOrNull?.lowercase(Locale.ROOT)?.let { s -> s == "true" }
    }

    /** Numbers as numbers or strings: 2, "2", "2,5", "1/2", "1 1/2". */
    private fun JsonObject.num(key: String): Double? {
        val p = this[key] as? JsonPrimitive ?: return null
        p.doubleOrNull?.let { return it.takeIf(Double::isFinite) }
        return parseAmount(p.contentOrNull ?: return null)
    }

    internal fun parseAmount(value: String): Double? {
        val s = value.trim().replace(',', '.')
        Regex("""^(\d+)\s+(\d+)/(\d+)$""").matchEntire(s)?.let { m ->
            val (w, n, d) = m.destructured
            return d.toDouble().takeIf { it > 0 }?.let { w.toDouble() + n.toDouble() / it }
        }
        Regex("""^(\d+)/(\d+)$""").matchEntire(s)?.let { m ->
            val (n, d) = m.destructured
            return d.toDouble().takeIf { it > 0 }?.let { n.toDouble() / it }
        }
        return Regex("""^\d+(\.\d+)?""").find(s)?.value?.toDoubleOrNull()
    }
}
