package com.apoorvdarshan.calorietracker.kitchen.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/*
 * Fork (BulkHealt): the kitchen database. Reference: replica/schema.sql and replica/architecture.md.
 * Version 1 holds what the first slice needs (recipes, import queue, cook log, ingredient
 * dictionary). Pantry, dislikes and aliases arrive with their own migration.
 *
 * ids are UUID strings, *At columns are epoch millis (UTC).
 */

enum class RecipeSourceType { INSTAGRAM, TIKTOK, YOUTUBE, WEB, SCREENSHOT, TEXT, MANUAL }

enum class RecipeStatus { DRAFT, READY }

enum class NutritionBasis { COMPUTED, AI_ESTIMATE, MANUAL, UNKNOWN }

enum class ImportStatus { QUEUED, EXTRACTING, NEEDS_REVIEW, DONE, FAILED, CANCELLED }

enum class IngredientSource { SEED, AI, USER, OPENFOODFACTS }

@Entity(
    tableName = "ingredient",
    indices = [Index(value = ["normalized_name"], unique = true), Index("category")]
)
data class IngredientEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    val category: String = "other",
    val shelf: String = "pantry",
    @ColumnInfo(name = "is_basic") val isBasic: Boolean = false,
    val allergens: List<String> = emptyList(),
    @ColumnInfo(name = "kcal_100g") val kcal100g: Double? = null,
    @ColumnInfo(name = "protein_100g") val protein100g: Double? = null,
    @ColumnInfo(name = "carbs_100g") val carbs100g: Double? = null,
    @ColumnInfo(name = "fat_100g") val fat100g: Double? = null,
    @ColumnInfo(name = "grams_per_unit") val gramsPerUnit: Double? = null,
    val source: IngredientSource = IngredientSource.AI,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "recipe",
    indices = [
        Index("source_url"),
        Index(value = ["status", "updated_at"]),
        Index("kcal_per_serving"),
        Index(value = ["is_favorite", "last_cooked_at"])
    ]
)
data class RecipeEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String? = null,
    val servings: Int = 2,
    @ColumnInfo(name = "prep_minutes") val prepMinutes: Int? = null,
    @ColumnInfo(name = "cook_minutes") val cookMinutes: Int? = null,
    @ColumnInfo(name = "cover_image_filename") val coverImageFilename: String? = null,
    @ColumnInfo(name = "source_type") val sourceType: RecipeSourceType = RecipeSourceType.MANUAL,
    @ColumnInfo(name = "source_url") val sourceUrl: String? = null,
    @ColumnInfo(name = "source_author") val sourceAuthor: String? = null,
    @ColumnInfo(name = "source_text") val sourceText: String? = null,
    val status: RecipeStatus = RecipeStatus.READY,
    @ColumnInfo(name = "kcal_per_serving") val kcalPerServing: Int? = null,
    @ColumnInfo(name = "protein_per_serving") val proteinPerServing: Double? = null,
    @ColumnInfo(name = "carbs_per_serving") val carbsPerServing: Double? = null,
    @ColumnInfo(name = "fat_per_serving") val fatPerServing: Double? = null,
    @ColumnInfo(name = "nutrition_basis") val nutritionBasis: NutritionBasis = NutritionBasis.UNKNOWN,
    val allergens: List<String> = emptyList(),
    @ColumnInfo(name = "has_unmatched") val hasUnmatched: Boolean = false,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    @ColumnInfo(name = "times_cooked") val timesCooked: Int = 0,
    @ColumnInfo(name = "last_cooked_at") val lastCookedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "recipe_ingredient",
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class, parentColumns = ["id"], childColumns = ["recipe_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = IngredientEntity::class, parentColumns = ["id"], childColumns = ["ingredient_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index(value = ["recipe_id", "position"], unique = true), Index("ingredient_id")]
)
data class RecipeIngredientEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    val position: Int,
    /** The line as the creator wrote it ("2 spicchi d'aglio"). */
    @ColumnInfo(name = "raw_text") val rawText: String,
    @ColumnInfo(name = "ingredient_id") val ingredientId: String? = null,
    /** Plain ingredient name from extraction ("aglio"), used until the dictionary match exists. */
    val name: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val grams: Double? = null,
    @ColumnInfo(name = "is_optional") val isOptional: Boolean = false,
    val kcal: Int? = null,
    val protein: Double? = null,
    val carbs: Double? = null,
    val fat: Double? = null,
    val allergens: List<String> = emptyList()
)

@Entity(
    tableName = "recipe_step",
    primaryKeys = ["recipe_id", "position"],
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class, parentColumns = ["id"], childColumns = ["recipe_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class RecipeStepEntity(
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    val position: Int,
    val text: String
)

@Entity(
    tableName = "recipe_cook_log",
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class, parentColumns = ["id"], childColumns = ["recipe_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["recipe_id", "cooked_at"]), Index(value = ["food_entry_id"], unique = true)]
)
data class RecipeCookLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
    /** FoodEntry UUID in the DataStore diary; no foreign key is possible across stores. */
    @ColumnInfo(name = "food_entry_id") val foodEntryId: String,
    val servings: Double,
    @ColumnInfo(name = "cooked_at") val cookedAt: Long
)

@Entity(
    tableName = "import_job",
    foreignKeys = [
        ForeignKey(
            entity = RecipeEntity::class, parentColumns = ["id"], childColumns = ["recipe_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index(value = ["status", "created_at"]), Index("recipe_id")]
)
data class ImportJobEntity(
    @PrimaryKey val id: String,
    val status: ImportStatus = ImportStatus.QUEUED,
    @ColumnInfo(name = "shared_url") val sharedUrl: String? = null,
    @ColumnInfo(name = "shared_text") val sharedText: String? = null,
    @ColumnInfo(name = "shared_image_files") val sharedImageFiles: List<String> = emptyList(),
    @ColumnInfo(name = "source_package") val sourcePackage: String? = null,
    @ColumnInfo(name = "recipe_id") val recipeId: String? = null,
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    val attempts: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

/** A recipe with its ordered ingredients and steps. */
data class RecipeWithDetails(
    @Embedded val recipe: RecipeEntity,
    @Relation(parentColumn = "id", entityColumn = "recipe_id")
    val ingredientRows: List<RecipeIngredientEntity>,
    @Relation(parentColumn = "id", entityColumn = "recipe_id")
    val stepRows: List<RecipeStepEntity>
) {
    val ingredients: List<RecipeIngredientEntity> get() = ingredientRows.sortedBy { it.position }
    val steps: List<RecipeStepEntity> get() = stepRows.sortedBy { it.position }
}
