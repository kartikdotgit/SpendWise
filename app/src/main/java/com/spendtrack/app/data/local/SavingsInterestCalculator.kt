package com.spendtrack.app.data.local

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.Year
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class InterestCalculationMethod(val displayName: String) {
    DAILY("Daily balance"),
    MONTHLY_AVERAGE("Average monthly balance"),
    QUARTERLY_AVERAGE("Quarterly balance")
}

enum class InterestCreditFrequency(val displayName: String) {
    DAILY("Daily"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly")
}

data class SavingsInterestPeriod(val start: LocalDate, val end: LocalDate)

data class EffectiveInterestRate(
    val effectiveFromEpochDay: Long,
    val annualRateBps: Int,
) {
    constructor(
        effectiveFrom: LocalDate,
        annualRatePercent: BigDecimal,
    ) : this(
        effectiveFromEpochDay = effectiveFrom.toEpochDay(),
        annualRateBps = annualRatePercent
            .multiply(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP)
            .intValueExact(),
    )

    val effectiveFrom: LocalDate
        get() = LocalDate.ofEpochDay(effectiveFromEpochDay)

    val annualRatePercent: BigDecimal
        get() = BigDecimal.valueOf(annualRateBps.toLong(), 2)
}

object SavingsInterestPeriods {
    private val formatter = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)

    fun containing(date: LocalDate, frequency: InterestCreditFrequency): SavingsInterestPeriod = when (frequency) {
        InterestCreditFrequency.DAILY -> SavingsInterestPeriod(date, date)
        InterestCreditFrequency.MONTHLY -> SavingsInterestPeriod(
            date.withDayOfMonth(1), date.with(TemporalAdjusters.lastDayOfMonth())
        )
        InterestCreditFrequency.QUARTERLY -> {
            val startMonth = ((date.monthValue - 1) / 3) * 3 + 1
            val start = date.withMonth(startMonth).withDayOfMonth(1)
            SavingsInterestPeriod(start, start.plusMonths(3).minusDays(1))
        }
    }

    fun lastCompletedThrough(today: LocalDate, frequency: InterestCreditFrequency): LocalDate = when (frequency) {
        InterestCreditFrequency.DAILY -> today.minusDays(1)
        InterestCreditFrequency.MONTHLY -> today.withDayOfMonth(1).minusDays(1)
        InterestCreditFrequency.QUARTERLY -> containing(today, frequency).start.minusDays(1)
    }

    fun description(frequency: InterestCreditFrequency, period: SavingsInterestPeriod): String =
        if (frequency == InterestCreditFrequency.DAILY) "Interest for ${period.end.format(formatter)}"
        else "Interest for ${period.start.format(formatter)} - ${period.end.format(formatter)}"

    fun sliceDailyDescription(accrualDate: LocalDate): String =
        "Interest for ${accrualDate.format(formatter)}"
}

object SavingsInterestCalculator {

    private val interestDateRegex = Regex("""(\d{2}-[A-Za-z]{3}-\d{4})""")
    private val interestDateFormatter = DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)
    private val MIN_POSTING_RUPEES = BigDecimal("0.01")

    /** RBI Repo-linked Slice SFB schedule: 5.25% p.a. through 06 Oct 2026, 5.50% p.a. from 07 Oct 2026. */
    val SLICE_INITIAL_EFFECTIVE_DATE: LocalDate = LocalDate.of(2025, 12, 1)
    val SLICE_OCT_2026_EFFECTIVE_DATE: LocalDate = LocalDate.of(2026, 10, 7)
    const val SLICE_PRE_OCT_2026_RATE_BPS: Int = 525
    const val SLICE_OCT_2026_RATE_BPS: Int = 550
    val SLICE_PRE_OCT_2026_RATE_PERCENT: BigDecimal = BigDecimal("5.25")
    val SLICE_OCT_2026_RATE_PERCENT: BigDecimal = BigDecimal("5.50")

    fun isSliceSfbAccount(account: AccountEntity): Boolean =
        SliceAccountPolicy.isSliceAccount(account)

    fun isAutomatedInterestDescription(description: String): Boolean =
        description.startsWith("Interest Cr. for ") || description.startsWith("Interest for ")

    fun defaultSliceRateSchedule(): List<EffectiveInterestRate> = listOf(
        EffectiveInterestRate(SLICE_INITIAL_EFFECTIVE_DATE, SLICE_PRE_OCT_2026_RATE_PERCENT),
        EffectiveInterestRate(SLICE_OCT_2026_EFFECTIVE_DATE, SLICE_OCT_2026_RATE_PERCENT),
    )

    fun defaultSliceRateScheduleSerialized(): String = serializeRateSchedule(defaultSliceRateSchedule())

    fun parseRateSchedule(serialized: String): List<EffectiveInterestRate> {
        if (serialized.isBlank()) return emptyList()
        return serialized.split(";")
            .mapNotNull { token ->
                val parts = token.trim().split(":")
                if (parts.size != 2) return@mapNotNull null
                val datePart = parts[0].trim()
                val bps = parts[1].trim().toIntOrNull() ?: return@mapNotNull null
                val epochDay = datePart.toLongOrNull()
                    ?: runCatching { LocalDate.parse(datePart).toEpochDay() }.getOrNull()
                    ?: runCatching { LocalDate.parse(datePart, interestDateFormatter).toEpochDay() }.getOrNull()
                    ?: return@mapNotNull null
                EffectiveInterestRate(epochDay, bps.coerceAtLeast(0))
            }
            .sortedBy { it.effectiveFromEpochDay }
            .distinctBy { it.effectiveFromEpochDay }
    }

    fun serializeRateSchedule(entries: List<EffectiveInterestRate>): String =
        entries
            .sortedBy { it.effectiveFromEpochDay }
            .distinctBy { it.effectiveFromEpochDay }
            .joinToString(";") { entry ->
                "${LocalDate.ofEpochDay(entry.effectiveFromEpochDay)}:${entry.annualRateBps}"
            }

    fun upsertRateScheduleEntry(
        existingSerialized: String,
        effectiveDate: LocalDate,
        annualRateBps: Int,
        fallbackBaseSchedule: List<EffectiveInterestRate> = defaultSliceRateSchedule()
    ): String {
        val current = parseRateSchedule(existingSerialized).ifEmpty { fallbackBaseSchedule }
            .associateBy { it.effectiveFromEpochDay }
            .toMutableMap()
        current[effectiveDate.toEpochDay()] = EffectiveInterestRate(effectiveDate.toEpochDay(), annualRateBps.coerceAtLeast(0))
        return serializeRateSchedule(current.values.toList())
    }

    fun resolveEffectiveRatePercent(
        history: List<EffectiveInterestRate>,
        accrualDate: LocalDate,
    ): BigDecimal {
        if (history.isEmpty()) return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        val sorted = history.sortedBy { it.effectiveFromEpochDay }
        val epochDay = accrualDate.toEpochDay()
        val active = sorted.lastOrNull { it.effectiveFromEpochDay <= epochDay } ?: sorted.first()
        return active.annualRatePercent
    }

    /**
     * Resolves the annual interest rate in basis points effective on [date] for [account].
     * Slice SFB accounts automatically apply the date-effective RBI Repo schedule unless
     * explicitly overridden with a custom [AccountEntity.interestRateSchedule].
     */
    fun effectiveRateBpsForDate(account: AccountEntity, date: LocalDate): Int {
        if (account.isCreditCard) return 0
        val parsed = parseRateSchedule(account.interestRateSchedule)
        if (parsed.isNotEmpty()) {
            val epochDay = date.toEpochDay()
            val active = parsed.lastOrNull { it.effectiveFromEpochDay <= epochDay }
            if (active != null) return active.annualRateBps
            return if (isSliceSfbAccount(account) && date.isBefore(SLICE_OCT_2026_EFFECTIVE_DATE)) {
                SLICE_PRE_OCT_2026_RATE_BPS
            } else if (isSliceSfbAccount(account)) {
                parsed.first().annualRateBps
            } else {
                account.interestRateBps.coerceAtLeast(0)
            }
        }
        if (isSliceSfbAccount(account)) {
            if (account.interestRateBps <= 0) return 0
            return if (date.isBefore(SLICE_OCT_2026_EFFECTIVE_DATE)) {
                SLICE_PRE_OCT_2026_RATE_BPS
            } else if (account.interestRateBps == SLICE_PRE_OCT_2026_RATE_BPS || account.interestRateBps == SLICE_OCT_2026_RATE_BPS) {
                SLICE_OCT_2026_RATE_BPS
            } else {
                account.interestRateBps
            }
        }
        return account.interestRateBps.coerceAtLeast(0)
    }

    fun effectiveRatePercentForDate(account: AccountEntity, date: LocalDate): BigDecimal =
        BigDecimal.valueOf(effectiveRateBpsForDate(account, date).toLong(), 2)

    fun extractAccrualDate(
        tx: TransactionEntity,
        frequency: InterestCreditFrequency = InterestCreditFrequency.DAILY,
    ): LocalDate? {
        if (tx.type != TransactionType.INCOME) return null
        val fromDesc = parseInterestDate(tx.description)
        if (fromDesc != null) return fromDesc
        if (frequency == InterestCreditFrequency.DAILY &&
            tx.description.contains("interest", ignoreCase = true)
        ) {
            return LocalDate.ofEpochDay(tx.dateEpochDay).minusDays(1)
        }
        return null
    }

    fun expectedPostingEpochDay(
        accrualDate: LocalDate,
        frequency: InterestCreditFrequency,
        today: LocalDate = LocalDate.now(),
    ): Long = when (frequency) {
        InterestCreditFrequency.DAILY -> accrualDate.plusDays(1).toEpochDay()
        InterestCreditFrequency.MONTHLY,
        InterestCreditFrequency.QUARTERLY -> today.toEpochDay()
    }

    /**
     * Extracts and parses the date for which interest was earned from transaction descriptions
     * such as "Interest for 15-Nov-2026", "Interest Cr. for 15-Nov-2026", or
     * "Daily interest cr. for 15-Sep-2026".
     */
    fun parseInterestDate(description: String): LocalDate? {
        val match = interestDateRegex.find(description) ?: return null
        return runCatching { LocalDate.parse(match.value, interestDateFormatter) }.getOrNull()
    }

    /**
     * Checks if a transaction represents an interest credit for a specific date and account,
     * matching both SpendTrack automated entries and bank statement imports (e.g. Slice).
     */
    fun isDuplicateInterest(
        tx: TransactionEntity,
        accountId: Long,
        date: LocalDate,
        frequency: InterestCreditFrequency,
        periodDescription: String
    ): Boolean {
        if (tx.accountId != accountId || tx.type != TransactionType.INCOME) return false
        if (tx.description == periodDescription) return true
        if (frequency == InterestCreditFrequency.DAILY) {
            val descLower = tx.description.lowercase(Locale.ENGLISH)
            if (descLower.contains("interest") && parseInterestDate(tx.description) == date) {
                return true
            }
        }
        return false
    }

    /**
     * Exact verified Slice SFB nominal daily interest formula using end-to-end [BigDecimal] math:
     * DailyInterest(T) = EOD_Balance(T) * AnnualRatePercent(T) / (100 * DaysInYear(T))
     * Uses intermediate scale >= 10 with [RoundingMode.HALF_UP], rounded to scale 2 on final result.
     * Returns 0.00 if EOD_Balance(T) <= 0 or rounded daily interest < ₹0.01.
     */
    fun calculateNominalDailyInterestRupees(
        eodBalanceRupees: BigDecimal,
        annualRatePercent: BigDecimal,
        accrualDate: LocalDate,
    ): BigDecimal {
        if (eodBalanceRupees <= BigDecimal.ZERO || annualRatePercent <= BigDecimal.ZERO) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        }
        val daysInYear = Year.of(accrualDate.year).length()
        val dailyInterestRupees = eodBalanceRupees
            .multiply(annualRatePercent)
            .divide(BigDecimal.valueOf(100L * daysInYear), 16, RoundingMode.HALF_UP)
            .setScale(2, RoundingMode.HALF_UP)

        return if (dailyInterestRupees < MIN_POSTING_RUPEES) {
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        } else {
            dailyInterestRupees
        }
    }

    /**
     * Integer-paise bridge around [calculateNominalDailyInterestRupees] for Room entity storage.
     */
    fun calculateNominalDailyInterestPaise(
        eodBalancePaise: Long,
        annualRateBps: Int,
        date: LocalDate,
    ): Long {
        if (eodBalancePaise <= 0L || annualRateBps <= 0) return 0L
        return calculateNominalDailyInterestRupees(
            eodBalanceRupees = BigDecimal.valueOf(eodBalancePaise, 2),
            annualRatePercent = BigDecimal.valueOf(annualRateBps.toLong(), 2),
            accrualDate = date,
        ).movePointRight(2).longValueExact()
    }

    /**
     * Calculates daily interest for a given balance and annual interest rate in bps:
     * accrual = (balancePaise * interestRateBps) / (10000 * daysInYear) + subPaisaRemainder
     *
     * Round to nearest integer paisa (HALF_UP).
     * Remainder is kept bounded in [-0.5, 0.5] to prevent truncation loss
     * without any risk of accumulating historical drift or huge numbers.
     */
    fun calculateDailyInterestPaise(
        balancePaise: Long,
        interestRateBps: Int,
        daysInYear: Int = 365,
        subPaisaRemainder: Double = 0.0
    ): Pair<Long, Double> {
        if (balancePaise <= 0L || interestRateBps <= 0) return Pair(0L, 0.0)

        val rate = BigDecimal(interestRateBps).divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
        val dayAccrual = BigDecimal(balancePaise)
            .multiply(rate)
            .divide(BigDecimal(daysInYear), 12, RoundingMode.HALF_UP)
            .add(BigDecimal.valueOf(subPaisaRemainder))

        val payoutPaise = dayAccrual.setScale(0, RoundingMode.HALF_UP).toLong()
        val newRemainder = dayAccrual.subtract(BigDecimal.valueOf(payoutPaise)).toDouble()
            .coerceIn(-0.5, 0.5)

        return Pair(maxOf(0L, payoutPaise), newRemainder)
    }

    /**
     * Recomputes the bounded `[-0.5, 0.5]` sub-paisa carryover remaining after an already-posted
     * non-Slice daily interest credit so subsequent days accrue without truncation drift.
     */
    fun calculateSubPaisaRemainderAfterExistingCredit(
        balancePaise: Long,
        account: AccountEntity,
        accrualDate: LocalDate,
        existingAmountPaise: Long,
    ): Double {
        if (balancePaise <= 0L) return 0.0
        val annualRateBps = effectiveRateBpsForDate(account, accrualDate)
        if (annualRateBps <= 0) return 0.0
        val rate = BigDecimal(annualRateBps).divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
        val accrual = BigDecimal(balancePaise)
            .multiply(rate)
            .divide(BigDecimal(accrualDate.lengthOfYear()), 12, RoundingMode.HALF_UP)
            .toDouble()
        return (accrual - existingAmountPaise).coerceIn(-0.5, 0.5)
    }

    /**
     * Computes the daily interest payout (in paise) and updated sub-paisa carryover for [accrualDate],
     * choosing Slice nominal rounding or standard fractional carryover uniformly across preview and posting.
     */
    fun calculateDailyAccrualPaiseForAccount(
        account: AccountEntity,
        balancePaise: Long,
        accrualDate: LocalDate,
        isSliceAccount: Boolean,
        subPaisaRemainder: Double = 0.0,
    ): Pair<Long, Double> {
        val rateBps = effectiveRateBpsForDate(account, accrualDate)
        return if (isSliceAccount) {
            calculateNominalDailyInterestPaise(
                eodBalancePaise = balancePaise,
                annualRateBps = rateBps,
                date = accrualDate,
            ) to subPaisaRemainder
        } else {
            calculateDailyInterestPaise(
                balancePaise = balancePaise,
                interestRateBps = rateBps,
                daysInYear = accrualDate.lengthOfYear(),
                subPaisaRemainder = subPaisaRemainder,
            )
        }
    }

    /**
     * Propagates credited daily interest into subsequent reconstructed EOD balances from
     * [postDateEpochDay] through [throughEpochDay] so sequential compounding matches batch catch-up.
     */
    fun propagateCreditedInterest(
        dailyBalances: MutableMap<Long, Long>,
        postDateEpochDay: Long,
        throughEpochDay: Long,
        interestPaise: Long,
    ) {
        for (d in postDateEpochDay..throughEpochDay) {
            dailyBalances[d]?.let { existingBal ->
                dailyBalances[d] = existingBal + interestPaise
            }
        }
    }

    /**
     * Calculates daily interest using month-to-date cumulative sub-paisa carryover:
     * Payout_t = round(sum_{k=1}^t Accrued_k) - sum_{k=1}^{t-1} Payout_k
     */
    fun calculateCumulativeDailyInterestPaise(
        dailyBalances: Map<Long, Long>,
        fallbackBalancePaise: Long,
        interestRateBps: Int,
        targetEpochDay: Long,
        alreadyPaidInMonthPaise: Long
    ): Long {
        if (interestRateBps <= 0) return 0L

        val targetDate = LocalDate.ofEpochDay(targetEpochDay)
        val monthStartDate = targetDate.withDayOfMonth(1)
        val startEpochDay = monthStartDate.toEpochDay()

        if (targetEpochDay < startEpochDay) return 0L

        val rate = BigDecimal(interestRateBps).divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
        var totalAccruedPaise = BigDecimal.ZERO

        for (epochDay in startEpochDay..targetEpochDay) {
            val balance = dailyBalances[epochDay] ?: fallbackBalancePaise
            if (balance > 0L) {
                val date = LocalDate.ofEpochDay(epochDay)
                val daysInYear = date.lengthOfYear()
                val dayAccrual = BigDecimal(balance)
                    .multiply(rate)
                    .divide(BigDecimal(daysInYear), 12, RoundingMode.HALF_UP)
                totalAccruedPaise = totalAccruedPaise.add(dayAccrual)
            }
        }

        val targetCumulativePaise = totalAccruedPaise.setScale(0, RoundingMode.HALF_UP).toLong()
        return (targetCumulativePaise - alreadyPaidInMonthPaise).coerceAtLeast(0L)
    }

    /**
     * Calculates interest for an account over a specific date range using a fixed annual rate in bps.
     */
    fun calculateInterestPaise(
        dailyBalances: Map<Long, Long>,
        fallbackBalancePaise: Long,
        interestRateBps: Int,
        method: InterestCalculationMethod,
        startEpochDay: Long,
        endEpochDay: Long
    ): Long {
        if (interestRateBps <= 0 || endEpochDay < startEpochDay) return 0L
        return calculateInterestPaiseInternal(
            dailyBalances = dailyBalances,
            fallbackBalancePaise = fallbackBalancePaise,
            method = method,
            startEpochDay = startEpochDay,
            endEpochDay = endEpochDay,
            rateBpsForDate = { interestRateBps },
        )
    }

    /**
     * Calculates interest for [account] over a specific date range, evaluating its date-effective
     * rate schedule (even when base [AccountEntity.interestRateBps] is `0`).
     */
    fun calculateInterestPaise(
        dailyBalances: Map<Long, Long>,
        fallbackBalancePaise: Long,
        account: AccountEntity,
        method: InterestCalculationMethod,
        startEpochDay: Long,
        endEpochDay: Long,
    ): Long {
        if (account.isCreditCard || endEpochDay < startEpochDay) return 0L
        return calculateInterestPaiseInternal(
            dailyBalances = dailyBalances,
            fallbackBalancePaise = fallbackBalancePaise,
            method = method,
            startEpochDay = startEpochDay,
            endEpochDay = endEpochDay,
            rateBpsForDate = { date -> effectiveRateBpsForDate(account, date) },
        )
    }

    private fun calculateInterestPaiseInternal(
        dailyBalances: Map<Long, Long>,
        fallbackBalancePaise: Long,
        method: InterestCalculationMethod,
        startEpochDay: Long,
        endEpochDay: Long,
        rateBpsForDate: (LocalDate) -> Int,
    ): Long {
        if (endEpochDay < startEpochDay) return 0L
        val daysCount = (endEpochDay - startEpochDay + 1).toInt()
        if (daysCount <= 0) return 0L

        val daysInYear = BigDecimal(365)

        return when (method) {
            InterestCalculationMethod.DAILY -> {
                var totalInterestPaise = BigDecimal.ZERO
                for (epochDay in startEpochDay..endEpochDay) {
                    val balance = dailyBalances[epochDay] ?: fallbackBalancePaise
                    val date = LocalDate.ofEpochDay(epochDay)
                    val dayRateBps = rateBpsForDate(date)
                    if (balance > 0L && dayRateBps > 0) {
                        val rate = BigDecimal(dayRateBps).divide(BigDecimal(10000), 8, RoundingMode.HALF_UP)
                        val yearDays = date.lengthOfYear()
                        val dailyInterest = BigDecimal(balance)
                            .multiply(rate)
                            .divide(BigDecimal(yearDays), 8, RoundingMode.HALF_UP)
                            .setScale(0, RoundingMode.HALF_UP)
                        totalInterestPaise = totalInterestPaise.add(dailyInterest)
                    }
                }
                totalInterestPaise.setScale(0, RoundingMode.HALF_UP).toLong()
            }
            InterestCalculationMethod.MONTHLY_AVERAGE,
            InterestCalculationMethod.QUARTERLY_AVERAGE -> {
                var weightedBalance = BigDecimal.ZERO
                for (epochDay in startEpochDay..endEpochDay) {
                    val balance = dailyBalances[epochDay] ?: fallbackBalancePaise
                    if (balance > 0L) {
                        val dayRateBps = rateBpsForDate(LocalDate.ofEpochDay(epochDay))
                        if (dayRateBps > 0) {
                            val rate = BigDecimal(dayRateBps).divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
                            weightedBalance = weightedBalance.add(BigDecimal(balance).multiply(rate))
                        }
                    }
                }
                weightedBalance
                    .divide(daysInYear, 8, RoundingMode.HALF_UP)
                    .setScale(0, RoundingMode.HALF_UP)
                    .toLong()
            }
        }
    }

    /**
     * Reconstructs daily end-of-day (23:59:59 IST) closing balances between [startEpochDay] and [endEpochDay].
     * Walks backwards from [currentBalancePaise] as of [todayEpochDay], peeling back any Day D+1
     * (and future-dated) transactions so Day D reflects strictly transactions with dateEpochDay <= D.
     */
    fun reconstructDailyBalances(
        currentBalancePaise: Long,
        todayEpochDay: Long,
        accountTransactions: List<TransactionEntity>,
        startEpochDay: Long,
        endEpochDay: Long
    ): Map<Long, Long> {
        val result = mutableMapOf<Long, Long>()
        if (endEpochDay < startEpochDay) return result

        val netChangeByDay = mutableMapOf<Long, Long>()
        var maxTxEpochDay = todayEpochDay
        for (tx in accountTransactions) {
            if (tx.dateEpochDay > maxTxEpochDay) maxTxEpochDay = tx.dateEpochDay
            val delta = when (tx.type) {
                TransactionType.INCOME -> tx.amountPaise
                TransactionType.EXPENSE -> -tx.amountPaise
                TransactionType.TRANSFER -> {
                    val dstId = tx.destinationAccountId
                    when {
                        // Old single-account import credits applied an income balance delta.
                        dstId == null -> tx.amountPaise
                        dstId <= 0L || dstId == tx.accountId -> 0L
                        else -> -tx.amountPaise
                    }
                }
            }
            netChangeByDay[tx.dateEpochDay] = (netChangeByDay[tx.dateEpochDay] ?: 0L) + delta
        }

        var runningBalance = currentBalancePaise
        for (day in maxTxEpochDay downTo startEpochDay) {
            if (day in startEpochDay..endEpochDay) {
                result[day] = runningBalance
            }
            val dayChange = netChangeByDay[day] ?: 0L
            runningBalance -= dayChange
        }

        return result
    }
}
