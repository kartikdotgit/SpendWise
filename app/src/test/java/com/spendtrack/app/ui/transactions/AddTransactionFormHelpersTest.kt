package com.spendtrack.app.ui.transactions

import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SplitMethod
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AddTransactionFormHelpersTest {

    @Test
    fun filterSelectableCategories_filtersByTypeAndPreservesExistingDisabledInEditMode() {
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false, isDisabled = false),
            CategoryEntity(id = 2L, name = "Legacy Transport", isIncomeCategory = false, isDisabled = true),
            CategoryEntity(id = 3L, name = "Unused Expense", isIncomeCategory = false, isDisabled = true),
            CategoryEntity(id = 4L, name = "Salary", isIncomeCategory = true, isDisabled = false),
            CategoryEntity(id = 5L, name = "Old Bonus", isIncomeCategory = true, isDisabled = true),
        )

        val newExpense = filterSelectableCategories(categories, isIncome = false, initialCategoryId = null)
        assertEquals(listOf(1L), newExpense.map { it.id })

        val editLegacyExpense = filterSelectableCategories(categories, isIncome = false, initialCategoryId = 2L)
        assertEquals(listOf(1L, 2L), editLegacyExpense.map { it.id })

        val newIncome = filterSelectableCategories(categories, isIncome = true, initialCategoryId = null)
        assertEquals(listOf(4L), newIncome.map { it.id })

        val editDisabledIncome = filterSelectableCategories(categories, isIncome = true, initialCategoryId = 5L)
        assertEquals(listOf(4L, 5L), editDisabledIncome.map { it.id })
    }

    @Test
    fun resolveCategoryIndex_resolvesDirectIdNameFallbackAndDefault() {
        val categories = listOf(
            CategoryEntity(id = 1L, name = "Groceries", isIncomeCategory = false),
            CategoryEntity(id = 2L, name = "Other", isIncomeCategory = false),
            CategoryEntity(id = 3L, name = "Salary", isIncomeCategory = true),
            CategoryEntity(id = 4L, name = "OTHER", isIncomeCategory = true),
        )

        assertEquals(1, resolveCategoryIndex(categories, isIncome = false, initialCategoryId = 2L))
        // Fallback by case-insensitive name when switching from expense id=2 ("Other") to income
        assertEquals(1, resolveCategoryIndex(categories, isIncome = true, initialCategoryId = 2L))
        assertEquals(0, resolveCategoryIndex(categories, isIncome = false, initialCategoryId = 999L))
        assertEquals(0, resolveCategoryIndex(emptyList(), isIncome = false, initialCategoryId = null))
    }

    @Test
    fun formatTxAmountDisplay_respectsPrivacyMasking() {
        assertEquals("₹1,250.50", formatTxAmountDisplay(125_050L, amountsHidden = false))
        assertEquals("₹••••", formatTxAmountDisplay(125_050L, amountsHidden = true))
        assertEquals("₹0.00", formatTxAmountDisplay(0L, amountsHidden = false))
        assertEquals("₹••••", formatTxAmountDisplay(0L, amountsHidden = true))
    }

    @Test
    fun reconcileExternalParticipantUpdate_preservesDirtyCustomSharesOnProvenRename() {
        val result = reconcileExternalParticipantUpdate(
            lastSyncedParticipants = setOf("You", "Ava"),
            lastSyncedShares = mapOf("You" to "500.00", "Ava" to "500.00"),
            trackedPersonIds = mapOf("ava" to 7L),
            baselineAmountPaise = 1_000_00L,
            latestParticipants = setOf("You", "Bea"),
            latestShares = mapOf("You" to "500.00", "Bea" to "500.00"),
            latestAmountPaise = 1_000_00L,
            latestPeople = listOf(PersonEntity(id = 7L, name = "Bea", normalizedName = "bea")),
            currentSelectedParticipants = setOf("You", "Ava"),
            currentCustomShares = mapOf("You" to "700.00", "Ava" to "300.00"),
            isCustomSharesDirty = true,
        )

        assertNull(result.conflict)
        assertEquals(setOf("You", "Bea"), result.nextSelectedParticipants)
        assertEquals("700.00", result.nextCustomShares["You"])
        assertEquals("300.00", result.nextCustomShares["Bea"])
        assertEquals(null, result.nextCustomShares["Ava"])
        assertEquals(7L, result.nextTrackedPersonIds["bea"])
    }

    @Test
    fun reconcileExternalParticipantUpdate_raisesConflictWithoutOverwriteOnUnprovenReplacementOrExternalEdit() {
        // Replacement: Ava still exists in directory and Bea has a different PersonEntity.id
        val replaced = reconcileExternalParticipantUpdate(
            lastSyncedParticipants = setOf("You", "Ava"),
            lastSyncedShares = mapOf("You" to "500.00", "Ava" to "500.00"),
            trackedPersonIds = mapOf("ava" to 7L),
            baselineAmountPaise = 1_000_00L,
            latestParticipants = setOf("You", "Bea"),
            latestShares = mapOf("You" to "500.00", "Bea" to "500.00"),
            latestAmountPaise = 1_000_00L,
            latestPeople = listOf(
                PersonEntity(id = 7L, name = "Ava", normalizedName = "ava"),
                PersonEntity(id = 8L, name = "Bea", normalizedName = "bea"),
            ),
            currentSelectedParticipants = setOf("You", "Ava"),
            currentCustomShares = mapOf("You" to "650.00", "Ava" to "350.00"),
            isCustomSharesDirty = true,
        )

        assertNotNull(replaced.conflict)
        assertEquals(SplitExternalConflictKind.PARTICIPANT_REPLACED, replaced.conflict?.kind)
        assertEquals(setOf("You", "Ava"), replaced.nextSelectedParticipants)
        assertEquals(mapOf("You" to "650.00", "Ava" to "350.00"), replaced.nextCustomShares)

        // External share edit while dirty
        val sharesChanged = reconcileExternalParticipantUpdate(
            lastSyncedParticipants = setOf("You", "Ava"),
            lastSyncedShares = mapOf("You" to "500.00", "Ava" to "500.00"),
            trackedPersonIds = mapOf("ava" to 7L),
            baselineAmountPaise = 1_000_00L,
            latestParticipants = setOf("You", "Ava"),
            latestShares = mapOf("You" to "400.00", "Ava" to "600.00"),
            latestAmountPaise = 1_000_00L,
            latestPeople = listOf(PersonEntity(id = 7L, name = "Ava", normalizedName = "ava")),
            currentSelectedParticipants = setOf("You", "Ava"),
            currentCustomShares = mapOf("You" to "650.00", "Ava" to "350.00"),
            isCustomSharesDirty = true,
        )

        assertNotNull(sharesChanged.conflict)
        assertEquals(SplitExternalConflictKind.EXTERNAL_SHARES_CHANGED, sharesChanged.conflict?.kind)
        assertEquals(mapOf("You" to "650.00", "Ava" to "350.00"), sharesChanged.nextCustomShares)
    }

    @Test
    fun reconcileExternalParticipantUpdate_raisesConflictOnProvenRenamePlusSameTotalShareRedistribution() {
        val result = reconcileExternalParticipantUpdate(
            lastSyncedParticipants = setOf("A", "You"),
            lastSyncedShares = mapOf("A" to "40.00", "You" to "20.00"),
            trackedPersonIds = mapOf("a" to 1L),
            baselineAmountPaise = 6_000L,
            latestParticipants = setOf("B", "You"),
            latestShares = mapOf("B" to "30.00", "You" to "30.00"),
            latestAmountPaise = 6_000L,
            latestPeople = listOf(PersonEntity(id = 1L, name = "B", normalizedName = "b")),
            currentSelectedParticipants = setOf("A", "You"),
            currentCustomShares = mapOf("A" to "35.00", "You" to "25.00"),
            isCustomSharesDirty = true,
        )

        assertNotNull("Same-total redistribution during rename must raise conflict", result.conflict)
        assertEquals(SplitExternalConflictKind.EXTERNAL_SHARES_CHANGED, result.conflict?.kind)
        // User's dirty shares are preserved under the proven renamed person while baseline remains unresolved.
        assertEquals(setOf("You", "B"), result.nextSelectedParticipants)
        assertEquals(mapOf("You" to "25.00", "B" to "35.00"), result.nextCustomShares)
        assertEquals(setOf("A", "You"), result.nextLastSyncedParticipants)
        assertEquals(mapOf("A" to "40.00", "You" to "20.00"), result.nextLastSyncedShares)
    }

    @Test
    fun inferInitialSplitDetails_preservesAsymmetricLegacyShareWithoutSplitJson() {
        val asymmetric = TransactionEntity(
            id = 10L,
            dateEpochDay = 20_000L,
            description = "Dinner",
            amountPaise = 6_000L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
            isShared = true,
            mySharePaise = 2_000L,
            sharedWith = "Ava",
            splitDetails = "",
        )
        val inferred = inferInitialSplitDetails(asymmetric)
        assertNotNull(inferred)
        assertEquals(SplitMethod.CUSTOM, inferred!!.splitMethod)
        assertEquals(listOf("You", "Ava"), inferred.participants)
        assertEquals(mapOf("You" to 2_000L, "Ava" to 4_000L), inferred.shares)

        val equal = asymmetric.copy(mySharePaise = 3_000L)
        assertEquals(SplitMethod.EQUAL, inferInitialSplitDetails(equal)!!.splitMethod)

        val multi = asymmetric.copy(sharedWith = "Ava, Ben", amountPaise = 9_000L, mySharePaise = 2_000L)
        val owed = listOf(
            OwedEntity(id = 1L, personName = "Ava", amountPaise = 4_000L, originalAmountPaise = 4_000L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 10L),
            OwedEntity(id = 2L, personName = "Ben", amountPaise = 3_000L, originalAmountPaise = 3_000L, direction = OwedDirection.OWED_TO_ME, sourceTransactionId = 10L),
        )
        val inferredMulti = inferInitialSplitDetails(multi, owed)
        assertNotNull(inferredMulti)
        assertEquals(SplitMethod.CUSTOM, inferredMulti!!.splitMethod)
        assertEquals(mapOf("You" to 2_000L, "Ava" to 4_000L, "Ben" to 3_000L), inferredMulti.shares)

        // Mismatched linked obligation sum returns null instead of inventing shares.
        assertNull(inferInitialSplitDetails(multi, owed.take(1)))
    }
}
