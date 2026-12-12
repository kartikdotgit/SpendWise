package com.spendtrack.app.testutil

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyOracleTest {
    @Test
    fun bankIncomeAndExpense_changeCashInOppositeDirections() {
        val ledger = MoneyOracle(Paise(bank = 10_000))
        assertEquals(12_000L, ledger.post("salary", Paise(bank = 2_000, earned = 2_000)).bank)
        assertEquals(
            Paise(bank = 9_500, earned = 2_000, spent = 2_500),
            ledger.post("rent", Paise(bank = -2_500, spent = 2_500)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ledger.post("wrong sign", Paise(bank = 1, spent = 1))
        }
    }

    @Test
    fun cardPurchaseIncreasesDebt_andCreditReducesIt() {
        val ledger = MoneyOracle(Paise(cardDebt = 10_000))
        assertEquals(14_000L, ledger.post("purchase", Paise(cardDebt = 4_000, spent = 4_000)).cardDebt)
        assertEquals(
            Paise(cardDebt = 12_500, spent = 2_500),
            ledger.post("partial return", Paise(cardDebt = -1_500, spent = -1_500)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ledger.post("wrong sign", Paise(cardDebt = -1, spent = 1))
        }
    }

    @Test
    fun transfersMoveBothLegsWithoutIncomeOrSpend_andReverseOnce() {
        val opening = Paise(bank = 10_000, reserve = 500, cardDebt = 3_000)
        val ledger = MoneyOracle(opening)
        val moved = ledger.post("save", Paise(bank = -700, reserve = 700))
        assertEquals(Paise(bank = 9_300, reserve = 1_200, cardDebt = 3_000), moved)
        assertEquals(
            Paise(bank = 8_300, reserve = 1_200, cardDebt = 2_000),
            ledger.post("pay card", Paise(bank = -1_000, cardDebt = -1_000)),
        )
        assertEquals(moved, ledger.reverse("pay card"))
        assertEquals(moved, ledger.reverse("pay card"))
        assertEquals(opening, ledger.reverse("save"))
    }

    @Test
    fun equalSplitConservesEveryPaisa_andGivesEarlierParticipantsTheRemainder() {
        // Ordered shares are self, Ava, Bea. 101 = 3 × 33 + 2. Even 2 paise must balance.
        assertEquals(Paise(bank = -101, spent = 34, due = 67), Paise.equalExpense(101, 34, 34, 33))
        assertEquals(Paise(bank = -2, spent = 1, due = 1), Paise.equalExpense(2, 1, 1, 0))
        assertThrows(IllegalArgumentException::class.java) { Paise.equalExpense(101, 34, 33, 33) }
        assertThrows(IllegalArgumentException::class.java) { Paise.equalExpense(101, 33, 34, 34) }
        assertThrows(IllegalArgumentException::class.java) { Paise.equalExpense(101, 35, 33, 33) }
    }

    @Test
    fun paymentsAndReceiptsReduceSignedDue_includingOppositeCarry() {
        val ledger = MoneyOracle(Paise(bank = 10_000, due = 3_000))
        // Collect 5,000 against 3,000. The excess is now owed back.
        assertEquals(Paise(bank = 15_000, due = -2_000), ledger.post("in", Paise.settlement(5_000)))
        assertEquals(Paise(bank = 13_000), ledger.post("out", Paise.settlement(-2_000)))
        assertEquals(Paise(bank = 15_000, due = -2_000), ledger.reverse("out"))
    }

    @Test
    fun signedWriteOffsCloseBothDirectionsWithoutCreatingCash() {
        val opening = Paise(bank = 10_000, due = 1_100)
        val ledger = MoneyOracle(opening)
        assertEquals(
            Paise(bank = 10_900, writeOff = 200),
            ledger.post("partial", Paise.settlement(cash = 900, writeOff = 200)),
        )
        assertEquals(opening, ledger.reverse("partial"))
        val payable = MoneyOracle(Paise(bank = 10_000, due = -100))
        assertEquals(
            Paise(bank = 10_000, writeOff = -100),
            payable.post("waived", Paise.settlement(cash = 0, writeOff = -100)),
        )
    }

    @Test
    fun equalConfirmationsAreDistinct_retriesAndReversalAreIdempotent() {
        val ledger = MoneyOracle(Paise(bank = 10_000))
        assertEquals(
            Paise(bank = 4_000, due = 4_000, spent = 2_000),
            ledger.post("dinner", Paise.sharedExpense(6_000, 2_000, 4_000)),
        )
        val receipt = Paise.settlement(2_000)
        val first = Paise(bank = 6_000, due = 2_000, spent = 2_000)
        assertEquals(first, ledger.post("A", receipt))
        val once = ledger.snapshot
        ledger.post("A", receipt)
        assertEquals(once, ledger.snapshot)
        assertEquals(Paise(bank = 8_000, spent = 2_000), ledger.post("B", receipt))
        val twice = ledger.snapshot
        assertEquals(setOf("dinner", "A", "B"), twice.postings.keys)
        ledger.post("B", receipt)
        ledger.post("A", receipt)
        assertEquals(twice, ledger.snapshot)
        assertEquals(first, ledger.reverse("B"))
        assertEquals(setOf("B"), ledger.snapshot.reversed)
        assertEquals(first, ledger.reverse("B"))
        assertEquals(first, ledger.post("B", receipt))
    }

    @Test
    fun noOpEditPreservesThePosting_andChangedEditReplacesIt() {
        val ledger = MoneyOracle(Paise(bank = 10_000))
        ledger.post("debit", Paise(bank = -1_000, spent = 1_000))
        val before = ledger.snapshot
        ledger.edit("debit", Paise(bank = -1_000, spent = 1_000))
        assertEquals(before, ledger.snapshot)
        assertEquals(Paise(bank = 8_500, spent = 1_500), ledger.edit("debit", Paise(bank = -1_500, spent = 1_500)))
        assertEquals(Paise(bank = 10_000), ledger.reverse("debit"))
    }

    @Test
    fun conflictingDeliveryAndUnbalancedEditLeaveTheOriginalIntact() {
        val ledger = MoneyOracle(Paise(bank = 4_000, due = 4_000))
        ledger.post("A", Paise.settlement(2_000))
        val before = ledger.snapshot
        assertThrows(IllegalArgumentException::class.java) { ledger.post("A", Paise.settlement(1_000)) }
        assertEquals(before, ledger.snapshot)
        assertThrows(IllegalArgumentException::class.java) { ledger.edit("A", Paise(due = -2_000)) }
        assertEquals(before, ledger.snapshot)
    }

    @Test
    fun checkedBoundsRejectOverflowWithoutConsumingKeysOrApplyingOneLeg() {
        val ledger = MoneyOracle(Paise(bank = Long.MAX_VALUE, reserve = Long.MAX_VALUE))
        val before = ledger.snapshot
        assertThrows(ArithmeticException::class.java) { ledger.post("A", Paise(bank = 1, earned = 1)) }
        assertEquals(before, ledger.snapshot)
        assertThrows(ArithmeticException::class.java) { ledger.post("A", Paise(bank = -1, reserve = 1)) }
        assertEquals(before, ledger.snapshot)
        assertEquals(Long.MAX_VALUE - 1, ledger.post("A", Paise(bank = -1, spent = 1)).bank)

        val lower = MoneyOracle(Paise(bank = Long.MIN_VALUE))
        val untouched = lower.snapshot
        assertThrows(ArithmeticException::class.java) { lower.post("B", Paise(bank = -1, spent = 1)) }
        assertEquals(untouched, lower.snapshot)
        assertThrows(ArithmeticException::class.java) { Paise.settlement(Long.MIN_VALUE) }
        assertThrows(ArithmeticException::class.java) { Paise.sharedExpense(Long.MAX_VALUE, 1, Long.MAX_VALUE) }
    }
}
