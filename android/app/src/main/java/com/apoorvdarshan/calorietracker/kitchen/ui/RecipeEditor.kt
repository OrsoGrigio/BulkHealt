package com.apoorvdarshan.calorietracker.kitchen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.apoorvdarshan.calorietracker.R
import com.apoorvdarshan.calorietracker.kitchen.KitchenRepository
import com.apoorvdarshan.calorietracker.kitchen.importer.DraftIngredient
import com.apoorvdarshan.calorietracker.kitchen.importer.RecipeDraft
import java.util.Locale
import kotlin.math.roundToInt

/** One editable ingredient row. Grams and kcal are text while typed. */
private class IngredientRow(source: DraftIngredient) {
    val key = nextKey++
    val original = source
    var text by mutableStateOf(source.text)
    var grams by mutableStateOf(source.grams?.let(::formatNumber).orEmpty())
    var kcal by mutableStateOf(source.kcal?.toString().orEmpty())

    /**
     * Back to a draft line. When the user changes the grams of a line the AI estimated, the
     * macros scale with them, so correcting "200 g" to "100 g" halves its calories too.
     */
    fun toDraft(): DraftIngredient {
        val newGrams = grams.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
        val typedKcal = kcal.toIntOrNull()?.takeIf { it >= 0 }
        val oldGrams = original.grams
        val scale = if (newGrams != null && oldGrams != null && oldGrams > 0 && newGrams != oldGrams) newGrams / oldGrams else 1.0
        val kcalChangedByHand = typedKcal != original.kcal
        return original.copy(
            text = text.trim(),
            grams = newGrams,
            kcal = if (kcalChangedByHand) typedKcal else original.kcal?.let { (it * scale).roundToInt() },
            protein = original.protein?.times(scale),
            carbs = original.carbs?.times(scale),
            fat = original.fat?.times(scale),
            // A line the user typed or rewrote has no reliable plain name any more.
            name = original.name?.takeIf { text.contains(it, ignoreCase = true) }
        )
    }
}

private var nextKey = 0L

private fun formatNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.ROOT, "%.1f", value)

/**
 * Review and edit of a recipe. Used after an import (the AI's draft) and from the recipe page.
 * Calories per serving update live from the ingredient lines.
 */
@Composable
fun RecipeEditor(
    draft: RecipeDraft,
    note: String?,
    onSave: (RecipeDraft) -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    var title by remember(draft) { mutableStateOf(draft.title) }
    var servings by remember(draft) { mutableIntStateOf(draft.servings.coerceIn(1, 50)) }
    val rows = remember(draft) { mutableStateListOf<IngredientRow>().apply { addAll(draft.ingredients.map(::IngredientRow)) } }
    var steps by remember(draft) { mutableStateOf(draft.steps.joinToString("\n")) }

    fun current() = draft.copy(
        title = title.trim(),
        servings = servings,
        ingredients = rows.map { it.toDraft() }.filter { it.text.isNotEmpty() },
        steps = steps.lines().map { it.trim() }.filter { it.isNotEmpty() }
    )
    val perServing = KitchenRepository.servingNutrition(current().ingredients, servings).kcal

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (note != null) {
            item { Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        item {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.kitchen_title_field)) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.kitchen_servings), modifier = Modifier.weight(1f))
                IconButton(onClick = { if (servings > 1) servings-- }) { Icon(Icons.Filled.Remove, null) }
                Text(servings.toString(), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { if (servings < 50) servings++ }) { Icon(Icons.Filled.Add, null) }
            }
            Text(
                perServing?.let { stringResource(R.string.kitchen_per_serving, it) }
                    ?: stringResource(R.string.kitchen_no_nutrition),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        item {
            Text(stringResource(R.string.kitchen_ingredients), style = MaterialTheme.typography.titleMedium)
        }
        itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = row.text,
                    onValueChange = { row.text = it },
                    label = { Text(stringResource(R.string.kitchen_ingredient_line)) },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = row.grams,
                    onValueChange = { row.grams = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                    label = { Text(stringResource(R.string.kitchen_grams)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.width(72.dp)
                )
                OutlinedTextField(
                    value = row.kcal,
                    onValueChange = { row.kcal = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.kitchen_kcal)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.width(72.dp)
                )
                IconButton(onClick = { rows.remove(row) }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.kitchen_delete)) }
            }
        }
        item {
            TextButton(onClick = { rows.add(IngredientRow(DraftIngredient(text = ""))) }) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.kitchen_add_ingredient))
            }
        }
        item {
            Text(stringResource(R.string.kitchen_steps), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = steps,
                onValueChange = { steps = it },
                placeholder = { Text(stringResource(R.string.kitchen_steps_hint)) },
                minLines = 4,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
        }
        item {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.kitchen_discard))
                }
                Button(
                    onClick = { onSave(current()) },
                    enabled = title.isNotBlank() && rows.any { it.text.isNotBlank() },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.kitchen_save))
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
