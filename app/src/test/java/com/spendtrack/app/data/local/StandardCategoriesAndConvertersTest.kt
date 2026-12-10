package com.spendtrack.app.data.local

import com.spendtrack.app.sync.DefaultCategoryKeys
import com.spendtrack.app.sync.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardCategoriesAndConvertersTest {

    @Test
    fun standardCategories_has19CanonicalEntries_with10ExpenseAnd9Income() {
        assertEquals(19, StandardCategories.ALL.size)
        assertEquals(10, StandardCategories.ALL.count { !it.isIncomeCategory })
        assertEquals(9, StandardCategories.ALL.count { it.isIncomeCategory })
        assertEquals(17, StandardCategories.NON_SYSTEM_STARTER.size)
        assertEquals(2, StandardCategories.SYSTEM_ROUNDOFF.size)
        assertTrue(StandardCategories.SYSTEM_ROUNDOFF.all { it.isSystemCategory })
        assertEquals(
            StandardCategories.ALL.size,
            StandardCategories.ALL.map { it.externalKey }.toSet().size,
        )
    }

    @Test
    fun defaultCategoryKeys_resolvesCanonicalAndLegacyAliases() {
        assertEquals(
            "default_expense_food_dining",
            DefaultCategoryKeys.externalKeyFor("  Food   and  Dining ", isIncomeCategory = false),
        )
        assertEquals(
            "default_expense_food_dining",
            DefaultCategoryKeys.externalKeyFor("Food", isIncomeCategory = false),
        )
        assertEquals(
            "default_expense_bills_utilities",
            DefaultCategoryKeys.externalKeyFor("bills", isIncomeCategory = false),
        )
        assertEquals(
            "default_income_refund",
            DefaultCategoryKeys.externalKeyFor("Refunds", isIncomeCategory = true),
        )
        assertEquals(
            "default_income_interest",
            DefaultCategoryKeys.externalKeyFor("FD Interest", isIncomeCategory = true),
        )

        assertEquals(
            "default_expense_food_dining",
            DefaultCategoryKeys.normalizeExternalKey(" default_expense_food "),
        )
        assertEquals(
            "default_expense_bills_utilities",
            DefaultCategoryKeys.normalizeExternalKey("default_expense_bills"),
        )
        assertEquals(
            "default_income_refund",
            DefaultCategoryKeys.normalizeExternalKey("default_income_refunds"),
        )
        assertEquals(
            "default_income_interest",
            DefaultCategoryKeys.normalizeExternalKey("system_income_fd_interest"),
        )
        assertNull(DefaultCategoryKeys.normalizeExternalKey("   "))

        assertTrue(DefaultCategoryKeys.isCanonicalExternalKey("default_expense_food"))
        assertTrue(DefaultCategoryKeys.isCanonicalExternalKey("system_roundoff_income"))
        assertFalse(DefaultCategoryKeys.isCanonicalExternalKey("user_custom_key"))
    }

    @Test
    fun canonicalKeyFor_requiresSystemFlagsForRoundoffAndOther() {
        assertNull(
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Net Settlement Round-off",
                isIncomeCategory = false,
                isSystemFallback = false,
                isSystemCategory = false,
            ),
        )
        assertEquals(
            "system_roundoff_expense",
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Net Settlement Round-off",
                isIncomeCategory = false,
                isSystemFallback = false,
                isSystemCategory = true,
            ),
        )
        assertNull(
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Other",
                isIncomeCategory = false,
                isSystemFallback = false,
                isSystemCategory = false,
            ),
        )
        assertEquals(
            "default_expense_other",
            DefaultCategoryKeys.canonicalKeyFor(
                name = "Other",
                isIncomeCategory = false,
                isSystemFallback = true,
                isSystemCategory = false,
            ),
        )
    }

    @Test
    fun spendTrackConverters_roundTripsAndRejectsUnknownValuesExplicitly() {
        val converters = SpendTrackConverters()

        for (value in TransactionType.entries) {
            assertEquals(value, converters.stringToTransactionType(converters.transactionTypeToString(value)))
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToTransactionType("UNKNOWN")
        }

        for (value in OwedDirection.entries) {
            assertEquals(value, converters.stringToOwedDirection(converters.owedDirectionToString(value)))
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToOwedDirection("INVALID")
        }

        for (value in FixedDepositStatus.entries) {
            assertEquals(value, converters.stringToFixedDepositStatus(converters.fixedDepositStatusToString(value)))
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToFixedDepositStatus("BOGUS")
        }

        for (value in CompoundingFrequency.entries) {
            assertEquals(value, converters.stringToCompoundingFrequency(converters.compoundingFrequencyToString(value)))
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToCompoundingFrequency("NONE")
        }

        for (value in RecurrenceFrequency.entries) {
            assertEquals(value, converters.stringToRecurrenceFrequency(converters.recurrenceFrequencyToString(value)))
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToRecurrenceFrequency("BIWEEKLY")
        }

        for (value in PendingTransactionStatus.entries) {
            assertEquals(
                value,
                converters.stringToPendingTransactionStatus(converters.pendingTransactionStatusToString(value)),
            )
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToPendingTransactionStatus("LOST")
        }

        for (value in SyncStatus.entries) {
            assertEquals(value, converters.stringToSyncStatus(converters.syncStatusToString(value)))
        }
        assertThrows(SyncInvalidEnumException::class.java) {
            converters.stringToSyncStatus("STALE")
        }
    }

    @Test
    fun sharedExpenseHelper_splitsValidateAndRoundTripJson() {
        val eq = SharedExpenseHelper.calculateEqualSplit(10_000L, listOf("Alice", "Bob", "Carol"))
        assertEquals(3334L, eq["Alice"])
        assertEquals(3333L, eq["Bob"])
        assertEquals(3333L, eq["Carol"])
        assertEquals(10_000L, eq.values.sum())
        assertTrue(SharedExpenseHelper.calculateEqualSplit(0L, listOf("Alice")).isEmpty())
        assertTrue(SharedExpenseHelper.calculateEqualSplit(500L, emptyList()).isEmpty())

        assertTrue(SharedExpenseHelper.validateCustomSplit(10_000L, mapOf("You" to 4000L, "Alice" to 6000L)))
        assertFalse(SharedExpenseHelper.validateCustomSplit(10_000L, mapOf("You" to 4000L, "Alice" to 5999L)))
        assertFalse(SharedExpenseHelper.validateCustomSplit(10_000L, mapOf("You" to -1L, "Alice" to 10_001L)))
        assertFalse(SharedExpenseHelper.validateCustomSplit(0L, mapOf("You" to 0L)))

        val details = SplitDetails(
            payer = "You",
            splitMethod = SplitMethod.CUSTOM,
            participants = listOf("You", "Alice", "Bob"),
            shares = mapOf("You" to 2500L, "Alice" to 4500L, "Bob" to 3000L),
        )
        val decoded = SharedExpenseHelper.deserialize(SharedExpenseHelper.serialize(details))
        assertNotNull(decoded)
        assertEquals(details, decoded)
        assertNull(SharedExpenseHelper.deserialize("   "))
        assertNull(SharedExpenseHelper.deserialize("{not-json"))
    }
}
