package com.apoorvdarshan.calorietracker.kitchen.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.apoorvdarshan.calorietracker.AppContainer
import com.apoorvdarshan.calorietracker.R
import com.apoorvdarshan.calorietracker.kitchen.ShareOutcome
import com.apoorvdarshan.calorietracker.kitchen.data.ImportStatus
import com.apoorvdarshan.calorietracker.kitchen.data.NutritionBasis
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeStatus
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeWithDetails
import com.apoorvdarshan.calorietracker.kitchen.toDraft
import com.apoorvdarshan.calorietracker.models.AllergenAnalysis
import com.apoorvdarshan.calorietracker.models.MealType
import com.apoorvdarshan.calorietracker.ui.navigation.BottomNavScrollPadding
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Fork (BulkHealt): the Recipes tab. Library, imports waiting for review, recipe page. */
@Composable
fun KitchenScreen(container: AppContainer) {
    val kitchen = container.kitchen
    var openRecipeId by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var showPaste by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { kitchen.resumeInterrupted() }

    val recipeId = openRecipeId
    if (recipeId != null) {
        BackHandler { if (editing) editing = false else openRecipeId = null }
        RecipePage(
            container = container,
            recipeId = recipeId,
            editing = editing,
            onEdit = { editing = it },
            onClose = { openRecipeId = null; editing = false }
        )
        return
    }

    val recipes by kitchen.library().collectAsState(initial = emptyList())
    val imports by kitchen.openImports().collectAsState(initial = emptyList())

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    stringResource(R.string.kitchen_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }
            if (imports.isNotEmpty()) {
                item { Text(stringResource(R.string.kitchen_to_review), style = MaterialTheme.typography.titleMedium) }
                items(imports, key = { "job-" + it.id }) { job ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            if (job.status == ImportStatus.NEEDS_REVIEW && job.recipeId != null) {
                                Text(stringResource(R.string.kitchen_review_title), style = MaterialTheme.typography.titleMedium)
                                Text(job.sharedUrl ?: job.sharedText.orEmpty().take(80), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                    TextButton(onClick = { scope.launch { kitchen.cancelImport(job.id) } }) {
                                        Text(stringResource(R.string.kitchen_discard))
                                    }
                                    Button(onClick = {
                                        scope.launch { kitchen.finishImport(job.id) }
                                        openRecipeId = job.recipeId
                                        editing = true
                                    }) { Text(stringResource(R.string.kitchen_edit)) }
                                }
                            } else {
                                ImportStatusPanel(
                                    job = job,
                                    onRetry = { scope.launch { kitchen.retry(job.id) } },
                                    onRetryWithText = { text -> scope.launch { kitchen.retryWithText(job.id, text) } },
                                    onCancel = { scope.launch { kitchen.cancelImport(job.id) } }
                                )
                            }
                        }
                    }
                }
            }
            if (recipes.isEmpty() && imports.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.kitchen_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            }
            items(recipes, key = { it.id }) { recipe ->
                RecipeCard(recipe, onClick = { openRecipeId = recipe.id; editing = false })
            }
            item { Spacer(Modifier.height(BottomNavScrollPadding + 56.dp)) }
        }
        ExtendedFloatingActionButton(
            onClick = { showPaste = true },
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text(stringResource(R.string.kitchen_add_text)) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = BottomNavScrollPadding - 32.dp)
        )
    }

    if (showPaste) {
        PasteRecipeDialog(
            onDismiss = { showPaste = false },
            onImport = { text ->
                showPaste = false
                scope.launch {
                    when (val outcome = kitchen.share(text, null, null)) {
                        is ShareOutcome.AlreadySaved -> openRecipeId = outcome.recipeId
                        is ShareOutcome.Queued -> Unit
                    }
                }
            }
        )
    }
}

@Composable
private fun RecipeCard(recipe: RecipeEntity, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(recipe.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (recipe.isFavorite) Icon(Icons.Filled.Favorite, null, tint = MaterialTheme.colorScheme.primary)
            }
            val details = listOfNotNull(
                recipe.kcalPerServing?.let { stringResource(R.string.kitchen_per_serving, it) },
                totalMinutes(recipe)?.let { stringResource(R.string.kitchen_minutes, it) },
                recipe.sourceAuthor?.let { stringResource(R.string.kitchen_by_author, it) }
            )
            if (details.isNotEmpty()) {
                Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun totalMinutes(recipe: RecipeEntity): Int? =
    listOfNotNull(recipe.prepMinutes, recipe.cookMinutes).takeIf { it.isNotEmpty() }?.sum()

@Composable
private fun PasteRecipeDialog(onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kitchen_add_text)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.kitchen_paste_hint)) },
                minLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onImport(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.kitchen_import)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.kitchen_cancel)) } }
    )
}

@Composable
private fun RecipePage(
    container: AppContainer,
    recipeId: String,
    editing: Boolean,
    onEdit: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val kitchen = container.kitchen
    val details by remember(recipeId) { kitchen.recipe(recipeId) }.collectAsState(initial = null)
    val profile by container.profileRepository.profile.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Int?>(null) }
    var showLog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val d = details ?: return

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = { if (editing) onEdit(false) else onClose() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.kitchen_close))
            }
            Spacer(Modifier.weight(1f))
            if (!editing) {
                IconButton(onClick = { scope.launch { kitchen.setFavorite(recipeId, !d.recipe.isFavorite) } }) {
                    Icon(
                        if (d.recipe.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = stringResource(R.string.kitchen_favorite)
                    )
                }
                IconButton(onClick = { onEdit(true) }) { Icon(Icons.Filled.Edit, stringResource(R.string.kitchen_edit)) }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, stringResource(R.string.kitchen_delete)) }
            }
        }
        if (editing || d.recipe.status == RecipeStatus.DRAFT) {
            Text(stringResource(R.string.kitchen_review_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            RecipeEditor(
                draft = d.toDraft(),
                note = stringResource(R.string.kitchen_review_note),
                onSave = { draft ->
                    scope.launch {
                        kitchen.saveReviewed(recipeId, draft)
                        onEdit(false)
                    }
                },
                onDiscard = {
                    if (d.recipe.status == RecipeStatus.DRAFT) {
                        scope.launch { kitchen.delete(recipeId); onClose() }
                    } else onEdit(false)
                },
                modifier = Modifier.padding(top = 8.dp)
            )
            return@Column
        }
        RecipeContent(d, profile?.allergenSensitivities.orEmpty(), message, onLog = { showLog = true })
    }

    if (showLog) {
        LogRecipeDialog(
            recipe = d.recipe,
            onDismiss = { showLog = false },
            onLog = { servings, meal ->
                showLog = false
                scope.launch {
                    message = if (kitchen.logToDiary(recipeId, servings, meal)) R.string.kitchen_logged else R.string.kitchen_log_failed
                }
            }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.kitchen_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { kitchen.delete(recipeId); onClose() }
                }) { Text(stringResource(R.string.kitchen_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.kitchen_cancel)) } }
        )
    }
}

@Composable
private fun RecipeContent(d: RecipeWithDetails, sensitivities: List<String>, message: Int?, onLog: () -> Unit) {
    val context = LocalContext.current
    val r = d.recipe
    val matched = remember(d, sensitivities) {
        sensitivities.filter { s ->
            d.ingredients.any { ing ->
                AllergenAnalysis.mentionsAny(listOf(s), ing.rawText) ||
                    (ing.name != null && AllergenAnalysis.mentionsAny(listOf(s), ing.name)) ||
                    ing.allergens.any { id -> AllergenAnalysis.mentionsAny(listOf(s), id) }
            }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(r.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            r.sourceAuthor?.let { Text(stringResource(R.string.kitchen_by_author, it), style = MaterialTheme.typography.bodyMedium) }
            r.sourceUrl?.let { url ->
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }) { Text(stringResource(R.string.kitchen_open_source)) }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        r.kcalPerServing?.let { stringResource(R.string.kitchen_per_serving, it) }
                            ?: stringResource(R.string.kitchen_no_nutrition),
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (r.kcalPerServing != null) {
                        Text(
                            stringResource(R.string.kitchen_macros, r.proteinPerServing ?: 0.0, r.carbsPerServing ?: 0.0, r.fatPerServing ?: 0.0),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (r.nutritionBasis == NutritionBasis.AI_ESTIMATE) {
                            Text(stringResource(R.string.kitchen_estimate_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text("${stringResource(R.string.kitchen_servings)}: ${r.servings}", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onLog, enabled = r.kcalPerServing != null, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.kitchen_log))
                    }
                    message?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
        }
        if (matched.isNotEmpty() || r.hasUnmatched || sensitivities.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (matched.isNotEmpty()) {
                            Text(stringResource(R.string.kitchen_allergen_warning, matched.joinToString(", ")), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        if (r.hasUnmatched) Text(stringResource(R.string.kitchen_allergen_unverified), color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(stringResource(R.string.kitchen_allergen_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
        item { Text(stringResource(R.string.kitchen_ingredients), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
        items(d.ingredients, key = { it.id }) { ing ->
            Row(Modifier.fillMaxWidth()) {
                Text("• " + ing.rawText, modifier = Modifier.weight(1f))
                ing.kcal?.let { Text("$it kcal", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (d.steps.isNotEmpty()) {
            item { Text(stringResource(R.string.kitchen_steps), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            items(d.steps, key = { "step-" + it.position }) { step ->
                Text("${step.position + 1}. ${step.text}")
            }
        }
        item { Spacer(Modifier.height(BottomNavScrollPadding)) }
    }
}

@Composable
private fun LogRecipeDialog(recipe: RecipeEntity, onDismiss: () -> Unit, onLog: (Double, MealType) -> Unit) {
    var servings by remember { mutableDoubleStateOf(1.0) }
    var meal by remember { mutableStateOf(MealType.currentMeal) }
    val kcal = ((recipe.kcalPerServing ?: 0) * servings).roundToInt()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kitchen_log_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (servings > 0.5) servings -= 0.5 }) { Text("−") }
                    Text(
                        stringResource(R.string.kitchen_log_servings, String.format(Locale.getDefault(), "%.1f", servings), kcal),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { if (servings < 10) servings += 0.5 }) { Text("+") }
                }
                Text(stringResource(R.string.kitchen_meal), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER, MealType.SNACK).forEach { m ->
                        FilterChip(selected = meal == m, onClick = { meal = m }, label = { Text(stringResource(m.displayNameRes)) })
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { onLog(servings, meal) }) { Text(stringResource(R.string.kitchen_log)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.kitchen_cancel)) } }
    )
}
