package com.spendtrack.app.ui.spending

import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class TransactionKindFilter { ALL, INCOME, EXPENSE }

data class TransactionAmountRange(val minimumPaise: Long? = null, val maximumPaise: Long? = null) {
    val isActive: Boolean get() = minimumPaise != null || maximumPaise != null
    fun matches(amountPaise: Long): Boolean =
        (minimumPaise == null || amountPaise >= minimumPaise) &&
            (maximumPaise == null || amountPaise <= maximumPaise)
}

enum class DateFilterType {
    ALL_DATES,
    THIS_MONTH,
    LAST_7_DAYS,
    LAST_30_DAYS,
    CUSTOM_RANGE
}

data class TransactionDateFilter(
    val type: DateFilterType = DateFilterType.THIS_MONTH,
    val customStartDateEpochDay: Long? = null,
    val customEndDateEpochDay: Long? = null,
) {
    fun dateRangeEpochDays(today: LocalDate = LocalDate.now()): LongRange? {
        return when (type) {
            DateFilterType.ALL_DATES -> null
            DateFilterType.THIS_MONTH -> {
                val start = today.withDayOfMonth(1).toEpochDay()
                val end = today.withDayOfMonth(today.lengthOfMonth()).toEpochDay()
                start..end
            }
            DateFilterType.LAST_7_DAYS -> {
                val start = (today.toEpochDay() - 6).coerceAtLeast(VALID_EPOCH_DAYS.first)
                val end = today.toEpochDay()
                start..end
            }
            DateFilterType.LAST_30_DAYS -> {
                val start = (today.toEpochDay() - 29).coerceAtLeast(VALID_EPOCH_DAYS.first)
                val end = today.toEpochDay()
                start..end
            }
            DateFilterType.CUSTOM_RANGE -> {
                val start = customStartDateEpochDay ?: return null
                val end = customEndDateEpochDay ?: return null
                start..end
            }
        }
    }

    fun matches(dateEpochDay: Long, today: LocalDate = LocalDate.now()): Boolean {
        val range = dateRangeEpochDays(today) ?: return when (type) {
            DateFilterType.ALL_DATES -> true
            DateFilterType.CUSTOM_RANGE -> {
                val start = customStartDateEpochDay
                val end = customEndDateEpochDay
                when {
                    start == null && end == null -> true
                    start != null && end == null -> dateEpochDay >= start
                    start == null && end != null -> dateEpochDay <= end
                    start != null && end != null -> dateEpochDay in start..end
                    else -> true
                }
            }
            else -> true
        }
        return dateEpochDay in range
    }

    fun label(today: LocalDate = LocalDate.now()): String {
        return when (type) {
            DateFilterType.ALL_DATES -> "All Dates"
            DateFilterType.THIS_MONTH -> "This Month"
            DateFilterType.LAST_7_DAYS -> "Last 7 Days"
            DateFilterType.LAST_30_DAYS -> "Last 30 Days"
            DateFilterType.CUSTOM_RANGE -> {
                val start = customStartDateEpochDay?.let(::dateFromEpochDay)
                val end = customEndDateEpochDay?.let(::dateFromEpochDay)
                if (start != null && end != null) {
                    val startStr = "${start.dayOfMonth} ${start.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}"
                    val endStr = "${end.dayOfMonth} ${end.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())}"
                    "$startStr – $endStr"
                } else {
                    "Custom Range"
                }
            }
        }
    }

    companion object {
        private val VALID_EPOCH_DAYS = LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay()

        private fun dateFromEpochDay(epochDay: Long): LocalDate? =
            if (epochDay in VALID_EPOCH_DAYS) LocalDate.ofEpochDay(epochDay) else null

        private val DD_MM_YYYY_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH)
        private val D_MMM_YYYY_FORMATTER = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

        fun isValidCustomRange(startEpochDay: Long?, endEpochDay: Long?): Boolean {
            return startEpochDay != null && endEpochDay != null &&
                startEpochDay in VALID_EPOCH_DAYS && endEpochDay in VALID_EPOCH_DAYS && startEpochDay <= endEpochDay
        }

        fun matchesTransactionQuery(t: TransactionEntity, query: String): Boolean =
            matchesTransactionQueryWithMeta(t = t, query = query)

        fun matchesTransactionQueryWithMeta(
            t: TransactionEntity,
            query: String,
            categoryName: String? = null,
            accountNames: List<String> = emptyList(),
        ): Boolean {
            val q = query.trim()
            if (q.isEmpty()) return true

            // 1. Description, category name, account / payment method names
            if (t.description.contains(q, ignoreCase = true)) return true
            if (!categoryName.isNullOrBlank() && categoryName.contains(q, ignoreCase = true)) return true
            if (accountNames.any { it.contains(q, ignoreCase = true) }) return true

            // 2. Amount: exact rupees integer, decimal rupees, paise, share
            val rupees = t.amountPaise / 100
            val rupeesDecimal = "%.2f".format(Locale.US, t.amountPaise / 100.0)
            val paiseStr = t.amountPaise.toString()
            if (rupees.toString() == q || rupeesDecimal.contains(q) || paiseStr == q) return true
            t.mySharePaise?.let { share ->
                val shareRupees = share / 100
                val shareDecimal = "%.2f".format(Locale.US, share / 100.0)
                if (shareRupees.toString() == q || shareDecimal.contains(q) || share.toString() == q) return true
            }

            // 3. Shared with & split details
            if (t.sharedWith.contains(q, ignoreCase = true)) return true
            if (t.splitDetails.isNotBlank()) {
                val split = SharedExpenseHelper.deserialize(t.splitDetails)
                if (split != null) {
                    if (split.payer.contains(q, ignoreCase = true)) return true
                    if (split.participants.any { it.contains(q, ignoreCase = true) }) return true
                    if (split.shares.keys.any { it.contains(q, ignoreCase = true) }) return true
                } else if (t.splitDetails.contains(q, ignoreCase = true)) {
                    return true
                }
            }

            // 4. Date matching (ISO, d MMM yyyy, dd/MM/yyyy, month name, day of week)
            dateFromEpochDay(t.dateEpochDay)?.let { date ->
                if (date.toString().contains(q, ignoreCase = true)) return true
                val ddMmYyyy = date.format(DD_MM_YYYY_FORMATTER)
                if (ddMmYyyy.contains(q, ignoreCase = true)) return true
                if (q.length >= 3) {
                    val dMmmYyyy = date.format(D_MMM_YYYY_FORMATTER)
                    val monthName = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                    val dayOfWeek = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                    if (dMmmYyyy.contains(q, ignoreCase = true) ||
                        monthName.contains(q, ignoreCase = true) ||
                        dayOfWeek.contains(q, ignoreCase = true)) return true
                }
            }

            // 5. Transaction type & metadata (exact match or prefix when 4+ characters)
            if (t.type.name.equals(q, ignoreCase = true) || (q.length >= 4 && t.type.name.startsWith(q, ignoreCase = true))) return true
            if (t.isShared && (q.equals("shared", ignoreCase = true) || (q.length >= 4 && "shared".startsWith(q, ignoreCase = true)))) return true
            if (t.isSettlementRoundoff && (
                    q.equals("round-off", ignoreCase = true) ||
                        q.equals("roundoff", ignoreCase = true) ||
                        q.equals("write-off", ignoreCase = true) ||
                        q.equals("writeoff", ignoreCase = true) ||
                        (q.length >= 4 && ("round-off".startsWith(q, ignoreCase = true) || "write-off".startsWith(q, ignoreCase = true)))
                    )
            ) return true
            if (t.isLoanRepayment && (q.equals("loan", ignoreCase = true) || q.equals("repayment", ignoreCase = true) ||
                    (q.length >= 4 && ("loan".startsWith(q, ignoreCase = true) || "repayment".startsWith(q, ignoreCase = true))))) return true

            return false
        }

        fun filterTransactions(
            transactions: List<TransactionEntity>,
            categoryFilter: Long?,
            dateFilter: TransactionDateFilter,
            query: String = "",
            categories: List<CategoryEntity> = emptyList(),
            accounts: List<AccountEntity> = emptyList(),
            today: LocalDate = LocalDate.now(),
            accountFilter: Long? = null,
            kindFilter: TransactionKindFilter = TransactionKindFilter.ALL,
            amountRange: TransactionAmountRange = TransactionAmountRange()
        ): List<TransactionEntity> {
            val range = dateFilter.dateRangeEpochDays(today)
            val isCustomRange = dateFilter.type == DateFilterType.CUSTOM_RANGE
            val trimmedQuery = query.trim()
            val categoryById = if (trimmedQuery.isEmpty() || categories.isEmpty()) null else categories.associateBy { it.id }
            val accountById = if (trimmedQuery.isEmpty() || accounts.isEmpty()) null else accounts.associateBy { it.id }

            return transactions.filter { t ->
                val matchesCategory = categoryFilter == null || (t.type != TransactionType.TRANSFER && t.categoryId == categoryFilter)
                if (!matchesCategory) return@filter false
                val matchesKind = when (kindFilter) {
                    TransactionKindFilter.ALL -> true
                    TransactionKindFilter.INCOME -> t.type == TransactionType.INCOME
                    TransactionKindFilter.EXPENSE -> t.type == TransactionType.EXPENSE
                }
                if (!matchesKind) return@filter false
                if (!amountRange.matches(t.amountPaise)) return@filter false
                val matchesAccount = accountFilter == null || t.accountId == accountFilter || t.destinationAccountId == accountFilter
                if (!matchesAccount) return@filter false

                val matchesDate = when {
                    range != null -> t.dateEpochDay in range
                    isCustomRange -> dateFilter.matches(t.dateEpochDay, today)
                    else -> true
                }
                if (!matchesDate) return@filter false

                if (trimmedQuery.isEmpty()) {
                    true
                } else {
                    val catName = categoryById?.get(t.categoryId)?.name
                    val accNames = if (accountById != null) {
                        buildList(2) {
                            accountById[t.accountId]?.name?.let(::add)
                            t.destinationAccountId?.let { dst -> accountById[dst]?.name?.let(::add) }
                            if (t.isSettlementRoundoff || !t.affectsWalletBalance || t.accountId == 0L) {
                                add("Non-cash")
                            }
                        }
                    } else {
                        emptyList()
                    }
                    matchesTransactionQueryWithMeta(
                        t = t,
                        query = trimmedQuery,
                        categoryName = catName,
                        accountNames = accNames,
                    )
                }
            }
        }

        fun filterForChart(
            transactions: List<TransactionEntity>,
            categoryFilter: Long?,
            dateFilter: TransactionDateFilter,
            today: LocalDate = LocalDate.now(),
            accountFilter: Long? = null,
            kindFilter: TransactionKindFilter = TransactionKindFilter.ALL,
            amountRange: TransactionAmountRange = TransactionAmountRange(),
            includeRoundOffs: Boolean = true,
        ): List<TransactionEntity> {
            val range = dateFilter.dateRangeEpochDays(today)
            val isCustomRange = dateFilter.type == DateFilterType.CUSTOM_RANGE
            return transactions.filter { t ->
                if (t.isExcludedFromCalculations) return@filter false
                if (!includeRoundOffs && t.isSettlementRoundoff) return@filter false
                val matchesCategory = categoryFilter == null || t.categoryId == categoryFilter
                if (!matchesCategory) return@filter false
                val matchesKind = when (kindFilter) {
                    TransactionKindFilter.ALL -> true
                    TransactionKindFilter.INCOME -> t.type == TransactionType.INCOME
                    TransactionKindFilter.EXPENSE -> t.type == TransactionType.EXPENSE
                }
                if (!matchesKind) return@filter false
                if (!amountRange.matches(t.amountPaise)) return@filter false
                if (accountFilter != null && t.accountId != accountFilter && t.destinationAccountId != accountFilter) return@filter false
                when {
                    range != null -> t.dateEpochDay in range
                    isCustomRange -> dateFilter.matches(t.dateEpochDay, today)
                    else -> true
                }
            }
        }
    }
}

