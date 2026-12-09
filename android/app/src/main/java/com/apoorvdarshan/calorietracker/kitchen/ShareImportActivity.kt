package com.apoorvdarshan.calorietracker.kitchen

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.apoorvdarshan.calorietracker.FudAIApp
import com.apoorvdarshan.calorietracker.MainActivity
import com.apoorvdarshan.calorietracker.R
import com.apoorvdarshan.calorietracker.kitchen.data.ImportStatus
import com.apoorvdarshan.calorietracker.kitchen.ui.ImportStatusPanel
import com.apoorvdarshan.calorietracker.kitchen.ui.RecipeEditor
import com.apoorvdarshan.calorietracker.ui.theme.AppThemeColor
import com.apoorvdarshan.calorietracker.ui.theme.FudAITheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Fork (BulkHealt): target of "Share" from Instagram, TikTok, YouTube, a browser or any app that
 * shares text. Queues the import, then shows progress, the review, or what to do next.
 */
class ShareImportActivity : AppCompatActivity() {
    private var outcome by mutableStateOf<ShareOutcome?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FudAIApp).container
        savedInstanceState?.getString(STATE_JOB)?.let { outcome = ShareOutcome.Queued(it) }
        savedInstanceState?.getString(STATE_RECIPE)?.let { outcome = ShareOutcome.AlreadySaved(it) }
        if (outcome == null) {
            val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)
            val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
            if (text.isNullOrBlank() && subject.isNullOrBlank()) {
                finish()
                return
            }
            val sourcePackage = referrer?.takeIf { it.scheme == "android-app" }?.host
            lifecycleScope.launch { outcome = container.kitchen.share(text, subject, sourcePackage) }
        }
        lifecycleScope.launch {
            val appearance = container.prefs.appearanceMode.first()
            val themeKey = container.prefs.appThemeColor.first()
            setContent {
                val dark = when (appearance) {
                    "light" -> false
                    "dark", "darkGray" -> true
                    else -> isSystemInDarkTheme()
                }
                FudAITheme(darkTheme = dark, themeColor = AppThemeColor.fromKey(themeKey), grayDarkTheme = appearance == "darkGray") {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                            ShareImportContent(container.kitchen, outcome, onOpenApp = ::openApp, onClose = ::finish)
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        when (val o = outcome) {
            is ShareOutcome.Queued -> outState.putString(STATE_JOB, o.jobId)
            is ShareOutcome.AlreadySaved -> outState.putString(STATE_RECIPE, o.recipeId)
            null -> Unit
        }
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private companion object {
        const val STATE_JOB = "kitchenImportJob"
        const val STATE_RECIPE = "kitchenExistingRecipe"
    }
}

@Composable
private fun ShareImportContent(
    kitchen: KitchenRepository,
    outcome: ShareOutcome?,
    onOpenApp: () -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    when (outcome) {
        null -> CircularProgressIndicator()
        is ShareOutcome.AlreadySaved -> Finished(R.string.kitchen_already_saved, onOpenApp, onClose)
        is ShareOutcome.Queued -> {
            val job by remember(outcome.jobId) { kitchen.importJob(outcome.jobId) }.collectAsState(initial = null)
            val current = job ?: return
            var saved by remember { mutableStateOf(false) }
            when {
                saved || current.status == ImportStatus.DONE -> Finished(R.string.kitchen_saved, onOpenApp, onClose)
                current.status == ImportStatus.CANCELLED -> LaunchedEffect(Unit) { onClose() }
                current.status == ImportStatus.NEEDS_REVIEW && current.recipeId != null -> {
                    val details by remember(current.recipeId) { kitchen.recipe(current.recipeId) }.collectAsState(initial = null)
                    val d = details ?: return
                    Text(stringResource(R.string.kitchen_review_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    RecipeEditor(
                        draft = d.toDraft(),
                        note = stringResource(R.string.kitchen_review_note),
                        onSave = { draft ->
                            scope.launch {
                                kitchen.saveReviewed(current.recipeId, draft)
                                kitchen.finishImport(current.id)
                                saved = true
                            }
                        },
                        onDiscard = { scope.launch { kitchen.cancelImport(current.id) } },
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                else -> {
                    ImportStatusPanel(
                        job = current,
                        onRetry = { scope.launch { kitchen.retry(current.id) } },
                        onRetryWithText = { text -> scope.launch { kitchen.retryWithText(current.id, text) } },
                        onCancel = { scope.launch { kitchen.cancelImport(current.id) } }
                    )
                    if (current.status != ImportStatus.FAILED) {
                        OutlinedButton(onClick = onClose, modifier = Modifier.padding(top = 16.dp)) {
                            Text(stringResource(R.string.kitchen_close))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Finished(message: Int, onOpenApp: () -> Unit, onClose: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(message), style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.kitchen_close)) }
            Button(onClick = onOpenApp, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.kitchen_open_app)) }
        }
    }
}
