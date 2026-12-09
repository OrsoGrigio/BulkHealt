package com.apoorvdarshan.calorietracker.kitchen

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.apoorvdarshan.calorietracker.FudAIApp

/**
 * Runs one recipe import (page fetch + AI extraction) outside the screen that started it, so
 * leaving the app or a process death does not lose a shared reel. The outcome is written to
 * import_job; this worker itself always succeeds.
 */
class RecipeImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.success()
        val app = applicationContext as? FudAIApp ?: return Result.success()
        app.container.kitchen.runImport(jobId)
        return Result.success()
    }

    companion object {
        private const val KEY_JOB_ID = "jobId"

        fun enqueue(context: Context, jobId: String) {
            val request = OneTimeWorkRequestBuilder<RecipeImportWorker>()
                .setInputData(workDataOf(KEY_JOB_ID to jobId))
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("recipe-import-$jobId", ExistingWorkPolicy.KEEP, request)
        }
    }
}
