package com.spendtrack.app.data.reliability

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendtrack.app.testutil.Paise
import com.spendtrack.app.ui.transactions.AddTransactionScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun ir18_unlinkThenBackLeavesTheSavedGraphUntouched() = roomTest {
        val ledger = ledger()
        val owed = ledger.dinner()
        val id = ledger.collect(owed, 1_000)
        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val people = listOf(db.people().getByNormalizedName("ava")!!)
        val obligations = db.owed().getAll()
        val links = db.settlementAllocations().getAll()
        val initial = ledger.tx(id)
        val before = db.snapshot()
        val editing = mutableStateOf(true)
        var saved = false
        // Use the real editor and wait for its dispatched repository command before Back.
        // No MainActivity, app database, worker or live ViewModel.
        compose.setContent {
            if (editing.value) AddTransactionScreen(
                accounts = accounts, categories = categories, initial = initial,
                people = people, owedEntries = obligations, linkedSettlementAllocations = links,
                onSaved = { saved = true }, onCancel = { editing.value = false },
                onUnlinkSettlement = { target ->
                    assertEquals(id, target)
                    runBlocking(Dispatchers.IO) { assertTrue(repo.unlinkTransactionFromSettlement(target)) }
                },
            )
        }
        compose.onNodeWithText("Unlink").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performScrollTo().performClick()
        compose.waitForIdle()
        assertFalse(editing.value)
        assertFalse(saved)
        val after = ledger.mark("Unlink then Back")
        assertEquals("Canceled editor changed the saved settlement", before.digest(), (after as Snapshot).digest())
        assertEquals(before, after)
    }

    @Test fun ir04_staleEditorResolvesRenamedCounterpartyWithoutTouchingReusedOldName() = roomTest {
        val ledger = ledger()
        val beaOwedId = dinner()
        checkMoney()
        assertEquals(4_000L, db.accounts().getById(1L)!!.balancePaise)

        val receiptId = ledger.collect(beaOwedId, 1_000)
        oracle.post("collect", Paise.settlement(1_000))
        checkMoney()
        assertEquals(5_000L, db.accounts().getById(1L)!!.balancePaise)

        val avaId = db.people().getByNormalizedName("ava")!!.id
        val staleInitial = ledger.tx(receiptId)

        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val initialState = mutableStateOf(staleInitial)
        val peopleState = mutableStateOf(runBlocking { db.people().observeAll().first() })
        val obligationsState = mutableStateOf(runBlocking { db.owed().getAll() })
        val linksState = mutableStateOf(runBlocking { db.settlementAllocations().getAll() })
        val linkedOwedState = mutableStateOf(runBlocking { db.owed().getById(beaOwedId) })
        var saved = false

        compose.setContent {
            AddTransactionScreen(
                accounts = accounts,
                categories = categories,
                initial = initialState.value,
                people = peopleState.value,
                owedEntries = obligationsState.value,
                linkedSettlement = linkedOwedState.value,
                linkedSettlementAllocations = linksState.value,
                onSaved = { error("Expected onSavedWithSettlementLink") },
                onSavedWithSettlementLink = { updated, _ ->
                    runBlocking(Dispatchers.IO) {
                        repo.updateTransaction(updated)
                    }
                    saved = true
                },
                onCancel = {},
            )
        }

        compose.onNodeWithText("Linked to Ava").assertExists()

        // External rename Ava -> Bea followed by creating a separate new "Ava" with her own obligation.
        val newAvaOwedId = runBlocking(Dispatchers.IO) {
            repo.renamePerson(avaId, "Bea")
            val avaTxId = repo.addTransaction(
                expense(3_000).copy(description = "Coffee", isShared = true, mySharePaise = 1_000, sharedWith = "Ava")
            )
            oracle.post("ava2", Paise.sharedExpense(3_000, 1_000, 2_000))
            checkMoney()
            assertEquals(2_000L, db.accounts().getById(1L)!!.balancePaise)
            val newAvaOwed = db.owed().getBySourceTransactionId(avaTxId).single()
            val beaOwedPrefix = db.owed().getById(beaOwedId)!!
            assertEquals("Bea", beaOwedPrefix.personName)
            assertEquals(3_000L, beaOwedPrefix.amountPaise)
            assertEquals(1_000L, beaOwedPrefix.repaidAmountPaise)
            assertEquals("Ava", newAvaOwed.personName)
            assertEquals(2_000L, newAvaOwed.amountPaise)
            assertEquals(0L, newAvaOwed.repaidAmountPaise)
            peopleState.value = db.people().observeAll().first()
            obligationsState.value = db.owed().getAll()
            linkedOwedState.value = db.owed().getById(beaOwedId)
            // Keep stale copied allocation personName ("Ava") in UI snapshot to prove owedId resolution wins.
            linksState.value = db.settlementAllocations().getByTransactionId(receiptId).map { it.copy(personName = "Ava") }
            newAvaOwed.id
        }

        compose.waitForIdle()
        compose.onNodeWithText("Linked to Bea").assertExists()

        compose.onNodeWithText("10.00").performScrollTo().performTextReplacement("15.00")
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(saved)

        oracle.post("editReceipt", Paise.settlement(500))
        checkMoney()
        assertEquals(2_500L, db.accounts().getById(1L)!!.balancePaise)
        ledger.allocations(receiptId, beaOwedId to 1_500L, name = "Bea")
        val beaPerson = db.people().getById(avaId)!!
        val newAvaPerson = db.people().getByNormalizedName("ava")!!
        val beaOwed = db.owed().getById(beaOwedId)!!
        val newAvaOwed = db.owed().getById(newAvaOwedId)!!
        assertEquals("Bea", beaPerson.name)
        assertEquals("Ava", newAvaPerson.name)
        assertNotEquals(beaPerson.id, newAvaPerson.id)
        assertEquals(beaOwedId, beaOwed.id)
        assertEquals("Bea", beaOwed.personName)
        assertEquals(2_500L, beaOwed.amountPaise)
        assertEquals(1_500L, beaOwed.repaidAmountPaise)
        assertEquals("Bea", db.transactions().getById(beaOwed.sourceTransactionId!!)!!.sharedWith)
        assertEquals(newAvaOwedId, newAvaOwed.id)
        assertEquals("Ava", newAvaOwed.personName)
        assertEquals(2_000L, newAvaOwed.amountPaise)
        assertEquals(0L, newAvaOwed.repaidAmountPaise)
        assertEquals("Ava", db.transactions().getById(newAvaOwed.sourceTransactionId!!)!!.sharedWith)
        assertEquals("Bea", db.settlementAllocations().getByTransactionId(receiptId).single().personName)
        reopen(db.snapshot())
    }

    @Test fun ir04_openSharedExpenseEditorSyncsParticipantsOnExternalRename() = roomTest {
        val ledger = ledger()
        val dinnerOwedId = dinner()
        checkMoney()
        val dinnerTxId = db.owed().getById(dinnerOwedId)!!.sourceTransactionId!!
        val avaId = db.people().getByNormalizedName("ava")!!.id
        val staleDinner = ledger.tx(dinnerTxId)

        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val initialState = mutableStateOf(staleDinner)
        val peopleState = mutableStateOf(runBlocking { db.people().observeAll().first() })
        val participantsState = mutableStateOf(listOf("Ava"))
        val obligationsState = mutableStateOf(runBlocking { db.owed().getAll() })
        var saved = false

        compose.setContent {
            AddTransactionScreen(
                accounts = accounts,
                categories = categories,
                initial = initialState.value,
                owedParticipants = participantsState.value,
                people = peopleState.value,
                owedEntries = obligationsState.value,
                onSaved = { updated ->
                    runBlocking(Dispatchers.IO) { repo.updateTransaction(updated) }
                    saved = true
                },
                onSavedWithSettlementLink = { updated, _ ->
                    runBlocking(Dispatchers.IO) { repo.updateTransaction(updated) }
                    saved = true
                },
                onCancel = {},
            )
        }

        assertTrue(compose.onAllNodesWithText("Ava").fetchSemanticsNodes().isNotEmpty())

        runBlocking(Dispatchers.IO) {
            repo.renamePerson(avaId, "Bea")
            val preRefusalSnapshot = db.snapshot()
            // Verify stale shared-expense snapshot save cannot revert renamed counterparty.
            try {
                repo.updateTransaction(staleDinner.copy(description = "Stale Overwrite"))
                fail("Expected stale shared expense update to be rejected")
            } catch (e: IllegalStateException) {
                assertEquals(
                    "This shared expense changed since the editor opened. Refresh before saving.",
                    e.message,
                )
            }
            assertSnapshotEquals("editor.staleRefusal", preRefusalSnapshot, db.snapshot())
            initialState.value = db.transactions().getById(dinnerTxId)!!
            peopleState.value = db.people().observeAll().first()
            participantsState.value = peopleState.value.map { it.name }
            obligationsState.value = db.owed().getAll()
        }

        compose.waitForIdle()
        compose.onAllNodesWithText("Ava").assertCountEquals(0)
        assertTrue(compose.onAllNodesWithText("Bea").fetchSemanticsNodes().isNotEmpty())

        compose.onNodeWithText("Dinner").performScrollTo().performTextReplacement("Team Dinner")
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(saved)

        checkMoney()
        val updatedTx = db.transactions().getById(dinnerTxId)!!
        val updatedOwed = db.owed().getById(dinnerOwedId)!!
        assertEquals("Team Dinner", updatedTx.description)
        assertEquals("Bea", updatedTx.sharedWith)
        assertEquals("Bea", updatedOwed.personName)
        assertEquals(4_000L, updatedOwed.amountPaise)
        assertNull(db.people().getByNormalizedName("ava"))
        reopen(db.snapshot())
    }

    @Test
    fun f16_unequalCustomSharesRenameConcurrentReceiptAndRefusal_preserveDraftAndExactDeltas() = roomTest {
        val dinnerOwedId = dinner() // 6_000 expense: myShare=2_000, Ava=4_000; bank=4_000
        checkMoney()
        val dinnerTxId = db.owed().getById(dinnerOwedId)!!.sourceTransactionId!!
        val avaId = db.people().getByNormalizedName("ava")!!.id

        val accounts = db.accounts().getAll()
        val categories = db.categories().getAll()
        val initialState = mutableStateOf(db.transactions().getById(dinnerTxId)!!)
        val peopleState = mutableStateOf(runBlocking { db.people().observeAll().first() })
        val participantsState = mutableStateOf(listOf("Ava"))
        val obligationsState = mutableStateOf(runBlocking { db.owed().getAll() })
        var refuseFirstSave = true
        var saveCompleted = false

        compose.setContent {
            AddTransactionScreen(
                accounts = accounts,
                categories = categories,
                initial = initialState.value,
                owedParticipants = participantsState.value,
                people = peopleState.value,
                owedEntries = obligationsState.value,
                onSaved = {},
                onSavedResult = { updated ->
                    if (refuseFirstSave) {
                        refuseFirstSave = false
                        Result.failure(IllegalStateException("Transient save refusal"))
                    } else {
                        runBlocking(Dispatchers.IO) {
                            repo.updateTransaction(updated)
                        }
                        saveCompleted = true
                        Result.success(Unit)
                    }
                },
                onSavedWithSettlementLink = { _, _ -> },
                onSavedWithSettlementLinkResult = { updated, _ ->
                    if (refuseFirstSave) {
                        refuseFirstSave = false
                        Result.failure(IllegalStateException("Transient save refusal"))
                    } else {
                        runBlocking(Dispatchers.IO) {
                            repo.updateTransaction(updated)
                        }
                        saveCompleted = true
                        Result.success(Unit)
                    }
                },
                onCancel = {},
            )
        }

        // User switches to Custom Split and edits unequal custom shares: You = 35.00 (3_500), Ava = 25.00 (2_500)
        // while total transaction is 60.00 (6_000).
        compose.onNodeWithText("Custom Split").performScrollTo().performClick()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().performTextReplacement("35")
        compose.onNodeWithTag("CustomShareInput_Ava").performScrollTo().performTextReplacement("25")

        // External concurrent operations: rename Ava -> Bea + concurrent receipt of 1_500 paise.
        runBlocking(Dispatchers.IO) {
            repo.renamePerson(avaId, "Bea")
            repo.settleOwed(dinnerOwedId, 1_500L, 1L, day + 1)
            oracle.post("concurrentReceipt", Paise.settlement(1_500L))
            checkMoney() // bank = 5_500, due = 2_500
            peopleState.value = db.people().observeAll().first()
            participantsState.value = peopleState.value.map { it.name }
            obligationsState.value = db.owed().getAll()
            initialState.value = db.transactions().getById(dinnerTxId)!!
        }
        compose.waitForIdle()

        // Proven rename migrated Bea's dirty custom share without overwriting You=35 / Bea=25.
        compose.onNodeWithTag("SplitConflictBanner").assertDoesNotExist()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().assert(hasText("35"))
        compose.onNodeWithTag("CustomShareInput_Bea").performScrollTo().assert(hasText("25"))

        // First save refused: editor stays open with dirty shares and displays save error banner.
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertFalse(saveCompleted)
        compose.onNodeWithTag("TransactionSaveErrorBanner").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("CustomShareInput_You").performScrollTo().assert(hasText("35"))

        // Retry save succeeds cleanly against Room and produces exact post-save deltas:
        // Custom share puts Bea at 2_500 original owed, minus 1_500 concurrent receipt = 1_000 remaining due!
        compose.onNodeWithText("Save Changes").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(saveCompleted)

        oracle.post("customSplitEdit", Paise(due = -1_500L, spent = 1_500L))
        checkMoney() // bank = 5_500, due = 1_000
        val updatedTx = db.transactions().getById(dinnerTxId)!!
        val updatedOwed = db.owed().getById(dinnerOwedId)!!
        assertEquals(3_500L, updatedTx.mySharePaise)
        assertEquals("Bea", updatedTx.sharedWith)
        assertEquals("Bea", updatedOwed.personName)
        assertEquals(2_500L, updatedOwed.originalAmountPaise)
        assertEquals(1_500L, updatedOwed.repaidAmountPaise)
        assertEquals(1_000L, updatedOwed.amountPaise)
        reopen(db.snapshot())
    }
}
