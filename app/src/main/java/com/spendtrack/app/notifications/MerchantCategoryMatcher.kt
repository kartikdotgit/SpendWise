package com.spendtrack.app.notifications

import android.content.Context
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.MerchantRuleDao
import com.spendtrack.app.data.local.TransactionType
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class CategoryMatchSource(val label: String) {
    LEARNED_RULE("Learned Rule"),
    KEYWORD_DICTIONARY("Keyword Map"),
    NONE("Uncategorized")
}

data class CategorySuggestion(
    val categoryId: Long?,
    val categoryName: String?,
    val source: CategoryMatchSource,
    val learnedType: TransactionType? = null
)

object MerchantRuleNormalizer {
    private val vpaRegex = Regex("""@[A-Za-z0-9._-]+""")
    private val prefixRegex = Regex("""^(?:upi[-/:]?|mr\.?\s+|mrs\.?\s+|ms\.?\s+)""", RegexOption.IGNORE_CASE)

    private val nonMerchantCharacters = Regex("""[^A-Za-z0-9\s&'\-]""")
    private val whitespace = Regex("""\s+""")

    fun normalizeKey(merchantName: String): String {
        var text = merchantName.trim()
        if (text.isBlank()) return ""
        text = vpaRegex.replace(text, "")
        text = prefixRegex.replace(text, "")
        text = text.replace(nonMerchantCharacters, " ")
        text = text.replace(whitespace, " ").trim().lowercase(Locale.ROOT)
        return text
    }
}

data class KeywordRule(
    val categoryCandidates: List<String>,
    val keywords: List<String>
) {
    private val matchers = keywords.mapNotNull { rawKeyword ->
        val keyword = rawKeyword.trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val wholeWord = keyword.length <= 4 && !keyword.contains(' ') && !keyword.contains('-')
        val pattern = "\\b${Regex.escape(keyword)}" + if (wholeWord) "\\b" else ""
        KeywordMatcher(Regex(pattern, RegexOption.IGNORE_CASE), keyword.takeUnless { wholeWord })
    }

    internal fun matches(text: String): Boolean = matchers.any { matcher ->
        matcher.pattern.containsMatchIn(text) || matcher.substring?.let { text.contains(it, ignoreCase = true) } == true
    }

    private data class KeywordMatcher(val pattern: Regex, val substring: String?)
}

class KeywordDictionary(
    val expenseRules: List<KeywordRule>,
    val incomeRules: List<KeywordRule>
) {
    fun matchCategory(
        merchantName: String,
        rawText: String,
        type: TransactionType,
        categories: List<CategoryEntity>
    ): CategoryEntity? {
        if (type == TransactionType.TRANSFER) return null
        val isIncome = type == TransactionType.INCOME
        val eligibleCategories = categories.filter { !it.isDisabled && it.isIncomeCategory == isIncome }
        if (eligibleCategories.isEmpty()) return null

        val rules = if (isIncome) incomeRules else expenseRules
        // Strip app attribution tails before fallback scanning rawText
        val sanitizedRawText = rawText.replace(appAttribution, " ")

        // 1. Prefer cleaned merchantName match first so merchant wins over app/bank tokens
        findMatchingCategory(merchantName, rules, eligibleCategories)?.let { return it }
        // 2. Fallback to sanitized rawText for cues like "dosa", "thali", "petrol", "electricity"
        return findMatchingCategory(sanitizedRawText, rules, eligibleCategories)
    }

    private fun findMatchingCategory(
        text: String,
        rules: List<KeywordRule>,
        eligibleCategories: List<CategoryEntity>
    ): CategoryEntity? {
        if (text.isBlank()) return null
        for (rule in rules) {
            if (rule.matches(text)) {
                val matchedCat = resolveCandidateCategory(rule.categoryCandidates, eligibleCategories)
                if (matchedCat != null) return matchedCat
            }
        }
        return null
    }

    private fun resolveCandidateCategory(
        candidates: List<String>,
        eligibleCategories: List<CategoryEntity>
    ): CategoryEntity? {
        for (candidate in candidates) {
            val exact = eligibleCategories.firstOrNull { it.name.equals(candidate, ignoreCase = true) }
            if (exact != null) return exact
        }
        return null
    }

    companion object {
        private const val ASSET_NAME = "merchant_keywords.json"

        private val appAttribution = Regex("""\b(?:on|via|using)\s+(?:google\s+pay|gpay|phonepe|paytm|bhim|cred|supermoney|slice|amazon\s+pay)\b""", RegexOption.IGNORE_CASE)
        private var bundledDictionary: KeywordDictionary? = null

        @Synchronized
        fun load(context: Context?): KeywordDictionary {
            bundledDictionary?.let { return it }
            val jsonText = readAssetJson(context) ?: return KeywordDictionary(emptyList(), emptyList())
            return parseJson(jsonText).also { bundledDictionary = it }
        }

        internal fun parseJson(jsonText: String): KeywordDictionary {
            return runCatching {
                val root = JSONObject(jsonText)
                fun parseRuleArray(key: String): List<KeywordRule> {
                    val arr = root.optJSONArray(key) ?: return emptyList()
                    return List(arr.length()) { i ->
                        val obj = arr.getJSONObject(i)
                        val cats = obj.optJSONArray("categoryCandidates")?.let { ca ->
                            List(ca.length()) { ca.getString(it) }
                        }.orEmpty()
                        val kws = obj.optJSONArray("keywords")?.let { ka ->
                            List(ka.length()) { ka.getString(it) }
                        }.orEmpty()
                        KeywordRule(cats, kws)
                    }
                }
                KeywordDictionary(
                    expenseRules = parseRuleArray("expenseRules"),
                    incomeRules = parseRuleArray("incomeRules")
                )
            }.getOrElse { KeywordDictionary(emptyList(), emptyList()) }
        }

        private fun readAssetJson(context: Context?): String? {
            if (context != null) {
                runCatching {
                    return context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
                }
            }
            // JVM unit test fallbacks
            listOf(
                File("app/src/main/assets/$ASSET_NAME"),
                File("src/main/assets/$ASSET_NAME")
            ).firstOrNull { it.exists() }?.let { file ->
                return runCatching { file.readText() }.getOrNull()
            }
            return KeywordDictionary::class.java.classLoader
                ?.getResourceAsStream(ASSET_NAME)
                ?.bufferedReader()
                ?.use { it.readText() }
        }
    }
}

/**
 * Two-tier offline category resolver:
 * Tier 1 (Highest Priority): User-learned merchant_rules table.
 * Tier 2 (Fallback): Bundled merchant_keywords.json resolved against user categories.
 */
class MerchantCategoryMatcher(
    private val dictionary: KeywordDictionary
) {
    suspend fun resolveSuggestion(
        merchantName: String,
        rawText: String,
        type: TransactionType,
        categories: List<CategoryEntity>,
        merchantRuleDao: MerchantRuleDao,
        skipTier1: Boolean = false
    ): CategorySuggestion {
        val normalizedKey = MerchantRuleNormalizer.normalizeKey(merchantName)

        // Tier 1: User-learned merchant memory
        if (!skipTier1 && normalizedKey.isNotBlank()) {
            val learnedRule = merchantRuleDao.getByMerchant(normalizedKey)
            if (learnedRule != null) {
                if (learnedRule.defaultType == TransactionType.TRANSFER) {
                    return CategorySuggestion(
                        categoryId = null,
                        categoryName = null,
                        source = CategoryMatchSource.LEARNED_RULE,
                        learnedType = TransactionType.TRANSFER
                    )
                }
                val isIncome = type == TransactionType.INCOME
                val directCat = categories.firstOrNull {
                    it.id == learnedRule.categoryId &&
                        !it.isDisabled &&
                        it.isIncomeCategory == isIncome
                }
                val resolvedSameDirection = directCat ?: run {
                    val learnedCat = categories.firstOrNull { it.id == learnedRule.categoryId }
                    if (learnedCat != null) {
                        categories.firstOrNull {
                            !it.isDisabled &&
                                it.isIncomeCategory == isIncome &&
                                it.name.equals(learnedCat.name, ignoreCase = true)
                        }
                    } else null
                }
                if (resolvedSameDirection != null) {
                    return CategorySuggestion(
                        categoryId = resolvedSameDirection.id,
                        categoryName = resolvedSameDirection.name,
                        source = CategoryMatchSource.LEARNED_RULE,
                        learnedType = if (learnedRule.defaultType == type) learnedRule.defaultType else type
                    )
                }
            }
        }

        // Tier 2: Bundled Indian keyword dictionary
        val keywordCategory = dictionary.matchCategory(
            merchantName = merchantName,
            rawText = rawText,
            type = type,
            categories = categories
        )
        if (keywordCategory != null) {
            return CategorySuggestion(
                categoryId = keywordCategory.id,
                categoryName = keywordCategory.name,
                source = CategoryMatchSource.KEYWORD_DICTIONARY,
                learnedType = null
            )
        }

        return CategorySuggestion(
            categoryId = null,
            categoryName = null,
            source = CategoryMatchSource.NONE,
            learnedType = null
        )
    }
}
