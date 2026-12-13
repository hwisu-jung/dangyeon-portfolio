package com.example.data.food

import android.content.Context
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class FoodNutritionItem(
    val name: String,
    val calories: String,
    val basis: String
) {
    val id: String = "$name|$calories|$basis"
}

data class FoodSearchResult(
    val totalCount: Int,
    val items: List<FoodNutritionItem>
)

object FoodNutritionRepository {
    private const val ASSET_NAME = "food_nutrition.tsv"

    private data class SearchableFood(
        val item: FoodNutritionItem,
        val searchKey: String
    )

    @Volatile
    private var cachedFoods: List<SearchableFood>? = null

    suspend fun search(
        context: Context,
        rawQuery: String,
        limit: Int = 100
    ): FoodSearchResult = withContext(Dispatchers.IO) {
        val query = normalizeForSearch(rawQuery)
        if (query.isBlank()) return@withContext FoodSearchResult(0, emptyList())

        var totalCount = 0
        val seenFoodNames = mutableSetOf<String>()
        val exactMatches = mutableListOf<FoodNutritionItem>()
        val prefixMatches = mutableListOf<FoodNutritionItem>()
        val otherMatches = mutableListOf<FoodNutritionItem>()

        loadFoods(context).forEach { food ->
            coroutineContext.ensureActive()
            if (!food.searchKey.contains(query)) return@forEach
            if (!seenFoodNames.add(food.searchKey)) return@forEach

            totalCount += 1
            when {
                food.searchKey == query && exactMatches.size < limit -> exactMatches += food.item
                food.searchKey.startsWith(query) && prefixMatches.size < limit -> {
                    prefixMatches += food.item
                }
                otherMatches.size < limit -> otherMatches += food.item
            }
        }

        FoodSearchResult(
            totalCount = totalCount,
            items = (exactMatches + prefixMatches + otherMatches).take(limit)
        )
    }

    private fun loadFoods(context: Context): List<SearchableFood> {
        cachedFoods?.let { return it }

        return synchronized(this) {
            cachedFoods ?: context.assets.open(ASSET_NAME)
                .bufferedReader(Charsets.UTF_8)
                .useLines { lines ->
                    lines.drop(1).mapNotNull { line ->
                        val columns = line.split('\t', limit = 4)
                        if (columns.size < 3) return@mapNotNull null

                        val foodName = cleanFoodName(columns[0])
                        if (foodName.isBlank()) return@mapNotNull null

                        FoodNutritionItem(
                            name = foodName,
                            calories = columns[1],
                            basis = columns[2]
                        ).let { item ->
                            SearchableFood(item, normalizeForSearch(foodName))
                        }
                    }.toList()
                }
                .also { cachedFoods = it }
        }
    }

    fun cleanFoodName(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
        val withoutPrefix = normalized.substringAfter('_', normalized)
        return withoutPrefix
            .map { character ->
                if (character.isLetterOrDigit() || character.isWhitespace()) character else ' '
            }
            .joinToString("")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    fun normalizeForSearch(value: String): String = Normalizer
        .normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.KOREA)
        .filter { it.isLetterOrDigit() }
}
