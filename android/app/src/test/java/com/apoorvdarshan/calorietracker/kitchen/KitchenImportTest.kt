package com.apoorvdarshan.calorietracker.kitchen

import com.apoorvdarshan.calorietracker.kitchen.data.NutritionBasis
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeIngredientEntity
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeSourceType
import com.apoorvdarshan.calorietracker.kitchen.data.RecipeWithDetails
import com.apoorvdarshan.calorietracker.kitchen.importer.DraftIngredient
import com.apoorvdarshan.calorietracker.kitchen.importer.ExtractionResult
import com.apoorvdarshan.calorietracker.kitchen.importer.RecipeExtraction
import com.apoorvdarshan.calorietracker.kitchen.importer.RecipeJsonLd
import com.apoorvdarshan.calorietracker.kitchen.importer.SharedRecipeSource
import com.apoorvdarshan.calorietracker.models.MealType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KitchenImportTest {

    @Test
    fun sameReelSharedTwiceHasTheSameUrl() {
        val a = SharedRecipeSource.parse("https://www.instagram.com/reel/ABC123/?igsh=xyz&utm_source=ig_web_copy_link")
        val b = SharedRecipeSource.parse("Guarda questa! https://instagram.com/reel/ABC123")
        assertEquals("https://instagram.com/reel/ABC123", a.url)
        assertEquals(a.url, b.url)
        assertEquals(RecipeSourceType.INSTAGRAM, a.type)
    }

    @Test
    fun aBareSocialLinkAsksForTheCaption() {
        assertTrue(SharedRecipeSource.parse("https://www.tiktok.com/@chef/video/123").isBareSocialLink)
        assertTrue(SharedRecipeSource.parse("https://youtu.be/abc?si=tracking").isBareSocialLink)
        val withCaption = SharedRecipeSource.parse(
            "https://www.instagram.com/reel/ABC/\nPasta al tonno: 320 g di spaghetti, 160 g di tonno, 400 g di pomodori, olio, sale, prezzemolo."
        )
        assertFalse(withCaption.isBareSocialLink)
    }

    @Test
    fun recipeSitesAreFetchedAndPlainTextIsNot() {
        val site = SharedRecipeSource.parse("https://www.giallozafferano.it/ricette/Spaghetti-alla-carbonara.html")
        assertEquals(RecipeSourceType.WEB, site.type)
        assertTrue(site.isFetchableWebPage)
        val text = SharedRecipeSource.parse("Torta di mele: 3 uova, 150 g zucchero")
        assertNull(text.url)
        assertEquals(RecipeSourceType.TEXT, text.type)
    }

    @Test
    fun schemaOrgRecipeIsReadFromAGraph() {
        val html = """
            <html><head><script type="application/ld+json">
            {"@context":"https://schema.org","@graph":[{"@type":"WebPage","name":"x"},
             {"@type":["Recipe"],"name":"Spaghetti alla carbonara","author":{"@type":"Person","name":"Giallo Zafferano"},
              "recipeYield":"4 persone","prepTime":"PT10M","cookTime":"PT1H5M",
              "recipeIngredient":["320 g Spaghetti","150 g Guanciale","6 tuorli","50 g Pecorino &amp; pepe"],
              "recipeInstructions":[{"@type":"HowToSection","itemListElement":[{"@type":"HowToStep","text":"Taglia il guanciale."},{"@type":"HowToStep","text":"Cuoci la pasta."}]}],
              "nutrition":{"calories":"650 kcal"}}]}
            </script></head></html>
        """.trimIndent()
        val page = assertNotNullAndGet(RecipeJsonLd.find(html))
        assertEquals("Spaghetti alla carbonara", page.title)
        assertEquals("Giallo Zafferano", page.author)
        assertEquals(4, page.servings)
        assertEquals(10, page.prepMinutes)
        assertEquals(65, page.cookMinutes)
        assertEquals("50 g Pecorino & pepe", page.ingredients.last())
        assertEquals(listOf("Taglia il guanciale.", "Cuoci la pasta."), page.steps)
        assertEquals(650, page.kcalPerServing)
    }

    @Test
    fun pagesWithoutARecipeGiveNothing() {
        assertNull(RecipeJsonLd.find("""<script type="application/ld+json">{"@type":"Article","name":"x"}</script>"""))
        assertNull(RecipeJsonLd.find("<html>niente</html>"))
    }

    @Test
    fun aFencedAnswerWithStringNumbersIsRead() {
        val answer = """
            Ecco la ricetta:
            ```json
            {"is_recipe":true,"title":"Pasta al tonno","author":"@chef","servings":"2","prep_minutes":10,"cook_minutes":"12",
             "ingredients":[
               {"text":"160 g di spaghetti","name":"Spaghetti","quantity":160,"unit":"g","grams":160,"calories":570,"protein":20,"carbs":115,"fat":2.4,"allergens":["wheat","gluten"]},
               {"text":"1/2 cucchiaio di olio","name":"olio","quantity":"1/2","unit":"tbsp","grams":"7","calories":"62","protein":0,"carbs":0,"fat":7},
               {"text":"sale q.b.","name":"sale","unit":"to_taste","grams":5,"calories":0},
               {"text":"latte","name":"latte","unit":"litre"},
               "basilico fresco"
             ],
             "steps":["Cuoci la pasta.",{"text":"Condisci."},""]}
            ```
        """.trimIndent()
        val draft = (RecipeExtraction.parse(answer) as ExtractionResult.Recipe).draft
        assertEquals("Pasta al tonno", draft.title)
        assertEquals("@chef", draft.author)
        assertEquals(2, draft.servings)
        assertEquals(12, draft.cookMinutes)
        assertEquals(5, draft.ingredients.size)
        assertEquals("spaghetti", draft.ingredients[0].name)
        assertEquals(listOf("wheat", "gluten"), draft.ingredients[0].allergens)
        assertEquals(0.5, draft.ingredients[1].quantity!!, 1e-9)
        assertEquals(62, draft.ingredients[1].kcal)
        assertNull("no grams for an amount to taste", draft.ingredients[2].grams)
        assertNull("units outside the list are dropped", draft.ingredients[3].unit)
        assertEquals(listOf("milk"), draft.ingredients[3].allergens)
        assertEquals("basilico fresco", draft.ingredients[4].text)
        assertNull(draft.ingredients[4].name)
        assertEquals(listOf("Cuoci la pasta.", "Condisci."), draft.steps)
    }

    @Test
    fun answersThatAreNotRecipesAreRecognised() {
        assertEquals(ExtractionResult.NotARecipe, RecipeExtraction.parse("""{"is_recipe":false}"""))
        assertEquals(ExtractionResult.NotARecipe, RecipeExtraction.parse("""{"is_recipe":true,"ingredients":[]}"""))
        assertEquals(ExtractionResult.Unreadable, RecipeExtraction.parse("Mi dispiace, non posso."))
    }

    @Test
    fun amountsAreParsedFromFractionsAndCommas() {
        assertEquals(1.5, RecipeExtraction.parseAmount("1 1/2")!!, 1e-9)
        assertEquals(0.25, RecipeExtraction.parseAmount("1/4")!!, 1e-9)
        assertEquals(2.5, RecipeExtraction.parseAmount("2,5")!!, 1e-9)
        assertEquals(200.0, RecipeExtraction.parseAmount("200 g")!!, 1e-9)
        assertNull(RecipeExtraction.parseAmount("q.b."))
    }

    @Test
    fun servingNutritionIsTheKnownLinesDividedByServings() {
        val lines = listOf(
            DraftIngredient("pasta", kcal = 570, protein = 20.0, carbs = 115.0, fat = 2.4),
            DraftIngredient("tonno", kcal = 300, protein = 40.0, carbs = 0.0, fat = 15.0),
            DraftIngredient("sale q.b.")
        )
        val n = KitchenRepository.servingNutrition(lines, servings = 2)
        assertEquals(435, n.kcal)
        assertEquals(30.0, n.protein!!, 1e-9)
        assertEquals(57.5, n.carbs!!, 1e-9)
        assertEquals(8.7, n.fat!!, 1e-9)
        assertEquals(NutritionBasis.AI_ESTIMATE, n.basis)
        assertEquals(NutritionBasis.UNKNOWN, KitchenRepository.servingNutrition(listOf(DraftIngredient("x")), 2).basis)
    }

    @Test
    fun loggingOneAndAHalfServingsScalesTheMealAndItsIngredients() {
        val recipe = RecipeEntity(
            id = "r", title = "Pasta al tonno", servings = 2, kcalPerServing = 435,
            proteinPerServing = 30.0, carbsPerServing = 57.5, fatPerServing = 8.7,
            allergens = listOf("wheat", "fish"), createdAt = 0, updatedAt = 0
        )
        val ingredients = listOf(
            RecipeIngredientEntity("a", "r", 0, "160 g spaghetti", name = "spaghetti", grams = 160.0, kcal = 570, protein = 20.0, carbs = 115.0, fat = 2.4),
            RecipeIngredientEntity("b", "r", 1, "1 scatola di tonno", name = "tonno", grams = 120.0, kcal = 300, protein = 40.0, carbs = 0.0, fat = 15.0),
            RecipeIngredientEntity("c", "r", 2, "sale q.b.", name = "sale", unit = "to_taste")
        )
        val entry = assertNotNullAndGet(
            KitchenRepository.diaryEntryFor(RecipeWithDetails(recipe, ingredients, emptyList()), 1.5, MealType.LUNCH)
        )
        assertEquals("Pasta al tonno", entry.name)
        assertEquals(653, entry.calories)
        assertEquals(45.0, entry.protein, 1e-9)
        assertEquals(MealType.LUNCH, entry.mealType)
        assertEquals(2, entry.ingredients.size)
        assertEquals(120.0, entry.ingredients[0].grams, 1e-9)
        assertEquals(428, entry.ingredients[0].calories)
        assertEquals(210.0, entry.servingSizeGrams!!, 1e-9)
        assertEquals(listOf("wheat", "fish"), entry.aiAllergens)
    }

    @Test
    fun aRecipeWithoutCaloriesIsNotLogged() {
        val recipe = RecipeEntity(id = "r", title = "x", createdAt = 0, updatedAt = 0)
        assertNull(KitchenRepository.diaryEntryFor(RecipeWithDetails(recipe, emptyList(), emptyList()), 1.0, MealType.DINNER))
    }

    @Test
    fun visibleTextDropsScriptsAndTags() {
        val text = KitchenRepository.visibleText("<html><script>var a=1</script><style>p{}</style><p>Uova &amp; farina</p><nav>menu</nav></html>")
        assertEquals("Uova farina", text)
    }

    private fun <T> assertNotNullAndGet(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
