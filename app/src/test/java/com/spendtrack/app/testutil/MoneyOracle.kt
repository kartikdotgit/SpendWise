package com.spendtrack.app.testutil

import java.lang.Math.addExact
import java.lang.Math.negateExact
import java.lang.Math.subtractExact

/** Signed paise for one scenario. Debt is positive outstanding. Due is receivable minus payable. */
internal data class Paise(
    val bank: Long = 0,
    val reserve: Long = 0,
    val cardDebt: Long = 0,
    val due: Long = 0,
    val earned: Long = 0,
    val spent: Long = 0,
    val writeOff: Long = 0,
) {
    fun checkPosting() {
        val wealthChange = addExact(subtractExact(addExact(bank, reserve), cardDebt), due)
        require(wealthChange == subtractExact(subtractExact(earned, spent), writeOff)) {
            "Unbalanced posting: $this"
        }
    }

    operator fun plus(other: Paise) = Paise(
        bank = addExact(bank, other.bank),
        reserve = addExact(reserve, other.reserve),
        cardDebt = addExact(cardDebt, other.cardDebt),
        due = addExact(due, other.due),
        earned = addExact(earned, other.earned),
        spent = addExact(spent, other.spent),
        writeOff = addExact(writeOff, other.writeOff),
    )

    companion object {
        fun sharedExpense(gross: Long, self: Long, vararg others: Long): Paise {
            require(gross > 0 && self >= 0 && others.all { it >= 0 })
            val due = others.fold(0L, Math::addExact)
            require(addExact(self, due) == gross)
            return Paise(bank = negateExact(gross), due = due, spent = self)
        }

        // Validate a proposed equal split by fairness and priority, without allocating a remainder.
        fun equalExpense(gross: Long, self: Long, vararg others: Long): Paise {
            val effect = sharedExpense(gross, self, *others)
            val shares = listOf(self) + others.toList()
            require(shares.zipWithNext().all { (a, b) -> a >= b })
            require(subtractExact(shares.first(), shares.last()) <= 1)
            return effect
        }

        // Positive cash is received, negative cash is paid. A write-off moves no wallet.
        fun settlement(cash: Long, writeOff: Long = 0) =
            Paise(bank = cash, due = negateExact(addExact(cash, writeOff)), writeOff = writeOff)
    }
}

/** Sum hand-specified effects from the opening facts. Only the intent key identifies a retry. */
internal class MoneyOracle(private val opening: Paise) {
    data class Snapshot(
        val totals: Paise,
        val postings: Map<String, Paise> = emptyMap(),
        val reversed: Set<String> = emptySet(),
    )

    var snapshot = Snapshot(opening)
        private set

    fun post(key: String, effect: Paise): Paise {
        val prior = snapshot.postings[key]
        if (prior != null) {
            require(prior == effect) { "Conflicting delivery for $key" }
            return snapshot.totals
        }
        return publish(snapshot.postings + (key to effect))
    }

    fun edit(key: String, effect: Paise): Paise {
        require(key in snapshot.postings && key !in snapshot.reversed)
        return publish(snapshot.postings + (key to effect))
    }

    fun reverse(key: String): Paise {
        require(key in snapshot.postings)
        return publish(snapshot.postings, snapshot.reversed + key)
    }

    private fun publish(postings: Map<String, Paise>, reversed: Set<String> = snapshot.reversed): Paise {
        // Validate the whole candidate first. A rejected command cannot consume an identity.
        var totals = opening
        for ((key, effect) in postings) {
            if (key in reversed) continue
            effect.checkPosting()
            totals += effect
        }
        snapshot = Snapshot(totals, postings, reversed)
        return totals
    }
}
