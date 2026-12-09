package com.apoorvdarshan.calorietracker.kitchen

import com.apoorvdarshan.calorietracker.kitchen.data.ImportJobEntity
import com.apoorvdarshan.calorietracker.kitchen.data.ImportStatus
import com.apoorvdarshan.calorietracker.kitchen.data.KitchenDatabase
import com.apoorvdarshan.calorietracker.kitchen.data.NutritionBasis
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeCookLogEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeIngredientEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeSourceType
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeStatus
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeStepEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeWithDetails
import com.apoorvdarshan.calorietracker.kitchen.importer.DraftIngredient
import com.apoorvdarshan.calorietracker.kitchen.importer.ExtractionResult
import com.apoorvdarshan.calorietracker.kitchen.importer.RecipeDraft
import com.apoorvdarshan.calorietracker.kitchen.importer.RecipeExtraction
import com.apoorvdarshan.calorietracker.kitchen.importer.RecipeJsonLd
import com.apoorvdarshan.calorietracker.kitchen.importer.SharedRecipeSource
import com.apoorvdarshan.calorietracker.models.FoodEntry
import com.apoorvdarshan.calorietracker.models.FoodSource
import com.apoorvdarshan.calorietracker.models.MealIngredient
import com.apoorvdarshan.calorietracker.models.MealType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.roundToInt

/** Why an import stopped. Stored in import_job.error_code and shown in the user's language. */
object ImportError {
    const val LINK_ONLY = "link_only"
    const val NO_RECIPE = "no_recipe_found"
    const val UNREADABLE = "unreadable"
    const val AI_UNAVAILABLE = "ai_unavailable"
    const val NETWORK = "network"
}

sealed interface ShareOutcome {
    data class Queued(val jobId: String) : ShareOutcome
    /** The same link was imported before; open that recipe instead of making a copy. */
    data class AlreadySaved(val recipeId: String) : ShareOutcome
}

/** Totals per serving computed from the ingredient lines. */
data class ServingNutrition(
    val kcal: Int?,
    val protein: Double?,
    val carbs: Double?,
    val fat: Double?,
    val basis: NutritionBasis
)

/**
 * Fork (BulkHealt): recipe library and share import. Everything stays on the phone; the AI call
 * goes to the provider the user picked (on-device Gemma or their own key).
 */
class KitchenRepository(
    private val db: KitchenDatabase,
    private val completeJson: suspend (prompt: String) -> String,
    private val fetchPage: suspend (url: String) -> String,
    private val addDiaryEntry: suspend (FoodEntry) -> Boolean,
    private val enqueueImport: (jobId: String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val recipes get() = db.recipes()
    private val jobs get() = db.importJobs()

    fun library(): Flow<List<RecipeEntity>> = recipes.observeReady()
    fun drafts(): Flow<List<RecipeEntity>> = recipes.observeDrafts()
    fun openImports(): Flow<List<ImportJobEntity>> = jobs.observeOpen()
    fun recipe(id: String): Flow<RecipeWithDetails?> = recipes.observeDetails(id)
    fun importJob(id: String): Flow<ImportJobEntity?> = jobs.observe(id)

    suspend fun share(sharedText: String?, subject: String?, sourcePackage: String?): ShareOutcome {
        val source = SharedRecipeSource.parse(sharedText, subject)
        source.url?.let { url ->
            recipes.findBySourceUrl(url)?.takeIf { it.status == RecipeStatus.READY }?.let {
                return ShareOutcome.AlreadySaved(it.id)
            }
        }
        val t = now()
        val job = ImportJobEntity(
            id = UUID.randomUUID().toString(),
            sharedUrl = source.url,
            sharedText = source.text.takeIf { it.isNotBlank() },
            sourcePackage = sourcePackage,
            createdAt = t,
            updatedAt = t
        )
        jobs.insert(job)
        enqueueImport(job.id)
        return ShareOutcome.Queued(job.id)
    }

    /** The share had only a link: the user pasted the caption (or any recipe text) to go on. */
    suspend fun retryWithText(jobId: String, pastedText: String) {
        val job = jobs.get(jobId) ?: return
        val text = listOfNotNull(job.sharedUrl, pastedText.trim().takeIf { it.isNotEmpty() }).joinToString("\n")
        jobs.update(job.copy(sharedText = text, status = ImportStatus.QUEUED, errorCode = null, updatedAt = now()))
        enqueueImport(jobId)
    }

    suspend fun retry(jobId: String) {
        val job = jobs.get(jobId) ?: return
        jobs.update(job.copy(status = ImportStatus.QUEUED, errorCode = null, updatedAt = now()))
        enqueueImport(jobId)
    }

    suspend fun cancelImport(jobId: String) {
        val job = jobs.get(jobId) ?: return
        job.recipeId?.let { id -> recipes.details(id)?.takeIf { it.recipe.status == RecipeStatus.DRAFT }?.let { recipes.delete(id) } }
        jobs.update(job.copy(status = ImportStatus.CANCELLED, updatedAt = now()))
    }

    /**
     * Jobs a process death left half done run again. A job still running keeps its worker
     * (unique work, KEEP) and writes its own result.
     */
    suspend fun resumeInterrupted() {
        jobs.requeueInterrupted(now())
        jobs.queuedIds().forEach(enqueueImport)
    }

    /** The worker's body: turns one shared item into a draft recipe for review. */
    suspend fun runImport(jobId: String) {
        val job = jobs.get(jobId) ?: return
        if (job.status != ImportStatus.QUEUED) return
        val running = job.copy(status = ImportStatus.EXTRACTING, attempts = job.attempts + 1, updatedAt = now())
        jobs.update(running)
        val failed = { code: String -> running.copy(status = ImportStatus.FAILED, errorCode = code, updatedAt = now()) }
        try {
            val source = SharedRecipeSource.parse(running.sharedText ?: running.sharedUrl)
            var page: RecipeJsonLd.Page? = null
            val text = when {
                source.isFetchableWebPage && source.textWithoutUrl().length < SharedRecipeSource.MIN_RECIPE_TEXT -> {
                    val html = try {
                        fetchPage(source.url!!)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        jobs.update(failed(ImportError.NETWORK)); return
                    }
                    page = RecipeJsonLd.find(html)
                    page?.asText() ?: visibleText(html)
                }
                source.isBareSocialLink -> {
                    jobs.update(failed(ImportError.LINK_ONLY)); return
                }
                else -> source.textWithoutUrl().ifBlank { source.text }
            }
            if (text.isBlank()) {
                jobs.update(failed(ImportError.NO_RECIPE)); return
            }
            val answer = try {
                completeJson(RecipeExtraction.prompt(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                jobs.update(failed(ImportError.AI_UNAVAILABLE)); return
            }
            when (val result = RecipeExtraction.parse(answer)) {
                ExtractionResult.NotARecipe -> jobs.update(failed(ImportError.NO_RECIPE))
                ExtractionResult.Unreadable -> jobs.update(failed(ImportError.UNREADABLE))
                is ExtractionResult.Recipe -> {
                    val draft = page?.let { p ->
                        result.draft.copy(
                            title = p.title,
                            author = p.author ?: result.draft.author,
                            servings = p.servings?.coerceIn(1, 50) ?: result.draft.servings,
                            prepMinutes = p.prepMinutes ?: result.draft.prepMinutes,
                            cookMinutes = p.cookMinutes ?: result.draft.cookMinutes,
                            steps = p.steps.ifEmpty { result.draft.steps }
                        )
                    } ?: result.draft
                    val recipeId = running.recipeId ?: UUID.randomUUID().toString()
                    writeRecipe(
                        id = recipeId,
                        draft = draft,
                        status = RecipeStatus.DRAFT,
                        sourceType = source.type,
                        sourceUrl = source.url,
                        sourceText = running.sharedText,
                        createdAt = now()
                    )
                    jobs.update(running.copy(status = ImportStatus.NEEDS_REVIEW, recipeId = recipeId, errorCode = null, updatedAt = now()))
                }
            }
        } catch (e: CancellationException) {
            // WorkManager stopped us; leave the job queued so it runs again.
            jobs.update(running.copy(status = ImportStatus.QUEUED, updatedAt = now()))
            throw e
        }
    }

    /** The user confirmed the reviewed recipe: it joins the library. */
    suspend fun saveReviewed(recipeId: String, draft: RecipeDraft) {
        val existing = recipes.details(recipeId)?.recipe
        writeRecipe(
            id = recipeId,
            draft = draft,
            status = RecipeStatus.READY,
            sourceType = existing?.sourceType ?: RecipeSourceType.MANUAL,
            sourceUrl = existing?.sourceUrl,
            sourceText = existing?.sourceText,
            createdAt = existing?.createdAt ?: now(),
            keep = existing
        )
    }

    suspend fun finishImport(jobId: String) {
        val job = jobs.get(jobId) ?: return
        jobs.update(job.copy(status = ImportStatus.DONE, updatedAt = now()))
    }

    suspend fun delete(recipeId: String) = recipes.delete(recipeId)

    /** "Delete all data": every recipe, import and cook log. */
    suspend fun clearAll() = withContext(Dispatchers.IO) { db.clearAllTables() }

    suspend fun setFavorite(recipeId: String, favorite: Boolean) = recipes.setFavorite(recipeId, favorite, now())

    /**
     * Logs [servings] of the recipe in the diary as one meal (with its ingredients), through the
     * diary's own path, so it reaches Health Connect like any other meal. False when the diary
     * refused it (an active fast) or the recipe has no nutrition yet.
     */
    suspend fun logToDiary(recipeId: String, servings: Double, meal: MealType): Boolean {
        val details = recipes.details(recipeId) ?: return false
        val entry = diaryEntryFor(details, servings, meal) ?: return false
        if (!addDiaryEntry(entry)) return false
        recipes.logCooked(
            RecipeCookLogEntity(
                id = UUID.randomUUID().toString(),
                recipeId = recipeId,
                foodEntryId = entry.id.toString(),
                servings = servings,
                cookedAt = now()
            )
        )
        return true
    }

    private suspend fun writeRecipe(
        id: String,
        draft: RecipeDraft,
        status: RecipeStatus,
        sourceType: RecipeSourceType,
        sourceUrl: String?,
        sourceText: String?,
        createdAt: Long,
        keep: RecipeEntity? = null
    ) {
        val ingredients = draft.ingredients.mapIndexed { i, ing -> ing.toRow(id, i) }
        val nutrition = servingNutrition(draft.ingredients, draft.servings)
        val recipe = RecipeEntity(
            id = id,
            title = draft.title.trim().ifEmpty { "Ricetta" },
            servings = draft.servings.coerceIn(1, 50),
            prepMinutes = draft.prepMinutes,
            cookMinutes = draft.cookMinutes,
            sourceType = sourceType,
            sourceUrl = sourceUrl,
            sourceAuthor = draft.author,
            sourceText = sourceText,
            status = status,
            kcalPerServing = nutrition.kcal,
            proteinPerServing = nutrition.protein,
            carbsPerServing = nutrition.carbs,
            fatPerServing = nutrition.fat,
            nutritionBasis = nutrition.basis,
            allergens = draft.ingredients.flatMap { it.allergens }.distinct(),
            hasUnmatched = draft.ingredients.any { it.name == null },
            isFavorite = keep?.isFavorite ?: false,
            timesCooked = keep?.timesCooked ?: 0,
            lastCookedAt = keep?.lastCookedAt,
            createdAt = createdAt,
            updatedAt = now()
        )
        val steps = draft.steps.mapIndexed { i, text -> RecipeStepEntity(id, i, text) }
        recipes.save(recipe, ingredients, steps)
    }

    companion object {
        fun servingNutrition(ingredients: List<DraftIngredient>, servings: Int): ServingNutrition {
            val known = ingredients.filter { it.kcal != null }
            if (known.isEmpty()) return ServingNutrition(null, null, null, null, NutritionBasis.UNKNOWN)
            val n = servings.coerceAtLeast(1).toDouble()
            fun per(total: Double) = Math.round(total / n * 10.0) / 10.0
            return ServingNutrition(
                kcal = (known.sumOf { it.kcal ?: 0 } / n).roundToInt(),
                protein = per(known.sumOf { it.protein ?: 0.0 }),
                carbs = per(known.sumOf { it.carbs ?: 0.0 }),
                fat = per(known.sumOf { it.fat ?: 0.0 }),
                basis = NutritionBasis.AI_ESTIMATE
            )
        }

        fun diaryEntryFor(details: RecipeWithDetails, servings: Double, meal: MealType): FoodEntry? {
            val r = details.recipe
            val kcal = r.kcalPerServing ?: return null
            if (servings <= 0.0 || !servings.isFinite()) return null
            val share = servings / r.servings.coerceAtLeast(1)
            val lines = details.ingredients.filter { it.kcal != null }.map { ing ->
                MealIngredient(
                    name = ing.name?.replaceFirstChar { it.titlecase() } ?: ing.rawText,
                    grams = (ing.grams ?: 0.0) * share,
                    calories = ((ing.kcal ?: 0) * share).roundToInt(),
                    protein = (ing.protein ?: 0.0) * share,
                    carbs = (ing.carbs ?: 0.0) * share,
                    fat = (ing.fat ?: 0.0) * share,
                    aiAllergens = ing.allergens
                )
            }
            val gramsKnown = details.ingredients.all { it.grams != null || it.unit == "to_taste" || it.isOptional }
            return FoodEntry(
                name = r.title,
                calories = (kcal * servings).roundToInt(),
                protein = (r.proteinPerServing ?: 0.0) * servings,
                carbs = (r.carbsPerServing ?: 0.0) * servings,
                fat = (r.fatPerServing ?: 0.0) * servings,
                emoji = "🍳",
                source = FoodSource.MANUAL,
                mealType = meal,
                servingSizeGrams = lines.sumOf { it.grams }.takeIf { gramsKnown && it > 0.0 },
                ingredients = lines,
                aiAllergens = r.allergens
            )
        }

        /** Last resort for pages without schema.org data: the page's words, without markup. */
        internal fun visibleText(html: String): String = html
            .replace(Regex("(?is)<(script|style|noscript|svg|nav|footer|header)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace(Regex("&[a-z]+;|&#\\d+;"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(RecipeExtraction.MAX_INPUT_CHARS)
    }
}

private fun DraftIngredient.toRow(recipeId: String, position: Int) = RecipeIngredientEntity(
    id = UUID.randomUUID().toString(),
    recipeId = recipeId,
    position = position,
    rawText = text,
    name = name,
    quantity = quantity,
    unit = unit,
    grams = grams,
    isOptional = optional,
    kcal = kcal,
    protein = protein,
    carbs = carbs,
    fat = fat,
    allergens = allergens
)

/** The stored rows back as an editable draft, for the review screen. */
fun RecipeWithDetails.toDraft(): RecipeDraft = RecipeDraft(
    title = recipe.title,
    author = recipe.sourceAuthor,
    servings = recipe.servings,
    prepMinutes = recipe.prepMinutes,
    cookMinutes = recipe.cookMinutes,
    ingredients = ingredients.map {
        DraftIngredient(
            text = it.rawText, name = it.name, quantity = it.quantity, unit = it.unit, grams = it.grams,
            optional = it.isOptional, kcal = it.kcal, protein = it.protein, carbs = it.carbs, fat = it.fat,
            allergens = it.allergens
        )
    },
    steps = steps.map { it.text }
)
