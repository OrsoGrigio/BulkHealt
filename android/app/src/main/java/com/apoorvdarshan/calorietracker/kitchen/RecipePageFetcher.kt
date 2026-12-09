package com.apoorvdarshan.calorietracker.kitchen

import com.apoorvdarshan.calorietracker.BuildConfig
import com.apoorvdarshan.calorietracker.services.ai.FoodAnalysisService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Downloads a recipe web page the user shared, to read its schema.org data. Only ordinary web
 * pages: social video links are never fetched (see SharedRecipeSource.isBareSocialLink).
 */
object RecipePageFetcher {
    private const val MAX_BYTES = 3L * 1024 * 1024

    private val client: OkHttpClient by lazy {
        FoodAnalysisService.defaultClient.newBuilder()
            .callTimeout(20, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "BulkHealt/${BuildConfig.VERSION_NAME} (Android; recipe import)")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body
            val type = body.contentType()?.subtype.orEmpty()
            if (type.isNotEmpty() && "html" !in type) throw IOException("Not a web page: $type")
            val source = body.source()
            source.request(MAX_BYTES)
            val bytes = minOf(source.buffer.size, MAX_BYTES)
            source.buffer.readString(bytes, body.contentType()?.charset() ?: Charsets.UTF_8)
        }
    }
}
