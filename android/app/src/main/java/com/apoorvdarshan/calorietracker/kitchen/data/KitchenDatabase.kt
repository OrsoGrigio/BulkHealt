package com.apoorvdarshan.calorietracker.kitchen.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import java.util.Locale

/** Enums are stored as lowercase names ("instagram", "needs_review"), as in replica/schema.sql. */
class KitchenConverters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter fun fromList(value: List<String>): String = json.encodeToString(value)
    @TypeConverter fun toList(value: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(value) }.getOrDefault(emptyList())

    @TypeConverter fun fromSource(value: RecipeSourceType): String = value.name.lowercase(Locale.ROOT)
    @TypeConverter fun toSource(value: String): RecipeSourceType = enumOr(value, RecipeSourceType.MANUAL)

    @TypeConverter fun fromStatus(value: RecipeStatus): String = value.name.lowercase(Locale.ROOT)
    @TypeConverter fun toStatus(value: String): RecipeStatus = enumOr(value, RecipeStatus.DRAFT)

    @TypeConverter fun fromBasis(value: NutritionBasis): String = value.name.lowercase(Locale.ROOT)
    @TypeConverter fun toBasis(value: String): NutritionBasis = enumOr(value, NutritionBasis.UNKNOWN)

    @TypeConverter fun fromImport(value: ImportStatus): String = value.name.lowercase(Locale.ROOT)
    @TypeConverter fun toImport(value: String): ImportStatus = enumOr(value, ImportStatus.FAILED)

    @TypeConverter fun fromIngredientSource(value: IngredientSource): String = value.name.lowercase(Locale.ROOT)
    @TypeConverter fun toIngredientSource(value: String): IngredientSource = enumOr(value, IngredientSource.USER)

    private inline fun <reified T : Enum<T>> enumOr(value: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) } ?: fallback
}

@Dao
interface RecipeDao {
    @Query("SELECT * FROM recipe WHERE status = 'ready' ORDER BY is_favorite DESC, updated_at DESC")
    fun observeReady(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipe WHERE status = 'draft' ORDER BY updated_at DESC")
    fun observeDrafts(): Flow<List<RecipeEntity>>

    @Transaction
    @Query("SELECT * FROM recipe WHERE id = :id")
    fun observeDetails(id: String): Flow<RecipeWithDetails?>

    @Transaction
    @Query("SELECT * FROM recipe WHERE id = :id")
    suspend fun details(id: String): RecipeWithDetails?

    @Query("SELECT * FROM recipe WHERE source_url = :url LIMIT 1")
    suspend fun findBySourceUrl(url: String): RecipeEntity?

    @Upsert suspend fun upsert(recipe: RecipeEntity)

    @Query("DELETE FROM recipe_ingredient WHERE recipe_id = :recipeId")
    suspend fun deleteIngredients(recipeId: String)

    @Query("DELETE FROM recipe_step WHERE recipe_id = :recipeId")
    suspend fun deleteSteps(recipeId: String)

    @Insert suspend fun insertIngredients(rows: List<RecipeIngredientEntity>)
    @Insert suspend fun insertSteps(rows: List<RecipeStepEntity>)

    /** Writes a recipe with its whole ingredient and step lists, replacing the previous ones. */
    @Transaction
    suspend fun save(recipe: RecipeEntity, ingredients: List<RecipeIngredientEntity>, steps: List<RecipeStepEntity>) {
        upsert(recipe)
        deleteIngredients(recipe.id)
        deleteSteps(recipe.id)
        if (ingredients.isNotEmpty()) insertIngredients(ingredients)
        if (steps.isNotEmpty()) insertSteps(steps)
    }

    @Query("DELETE FROM recipe WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE recipe SET is_favorite = :favorite, updated_at = :now WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, now: Long)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCookLog(row: RecipeCookLogEntity)

    @Query("UPDATE recipe SET times_cooked = times_cooked + 1, last_cooked_at = :now WHERE id = :id")
    suspend fun markCooked(id: String, now: Long)

    @Transaction
    suspend fun logCooked(row: RecipeCookLogEntity) {
        insertCookLog(row)
        markCooked(row.recipeId, row.cookedAt)
    }
}

@Dao
interface ImportJobDao {
    @Insert suspend fun insert(job: ImportJobEntity)
    @Update suspend fun update(job: ImportJobEntity)

    @Query("SELECT * FROM import_job WHERE id = :id")
    suspend fun get(id: String): ImportJobEntity?

    @Query("SELECT * FROM import_job WHERE id = :id")
    fun observe(id: String): Flow<ImportJobEntity?>

    /** Jobs still worth showing: running, waiting for review, or failed and retryable. */
    @Query("SELECT * FROM import_job WHERE status IN ('queued','extracting','needs_review','failed') ORDER BY created_at DESC")
    fun observeOpen(): Flow<List<ImportJobEntity>>

    /** A process death leaves jobs in 'extracting'; they are queued again at startup. */
    @Query("UPDATE import_job SET status = 'queued', updated_at = :now WHERE status = 'extracting'")
    suspend fun requeueInterrupted(now: Long): Int

    @Query("SELECT id FROM import_job WHERE status = 'queued'")
    suspend fun queuedIds(): List<String>
}

@Database(
    entities = [
        IngredientEntity::class,
        RecipeEntity::class,
        RecipeIngredientEntity::class,
        RecipeStepEntity::class,
        RecipeCookLogEntity::class,
        ImportJobEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(KitchenConverters::class)
abstract class KitchenDatabase : RoomDatabase() {
    abstract fun recipes(): RecipeDao
    abstract fun importJobs(): ImportJobDao

    companion object {
        const val FILE_NAME = "kitchen.db"

        // Never fallbackToDestructiveMigration: losing someone's recipe library is the worst bug
        // this feature can have. Every schema change ships with a migration and a test.
        fun build(context: Context): KitchenDatabase =
            Room.databaseBuilder(context.applicationContext, KitchenDatabase::class.java, FILE_NAME)
                .build()
    }
}
