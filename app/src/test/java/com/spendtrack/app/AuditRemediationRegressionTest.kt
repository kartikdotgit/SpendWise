package com.spendtrack.app

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.spendtrack.app.data.local.*
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.data.repository.DataHealthAuditor
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.importer.classification.Categorizer
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.duplicate.DuplicateDetector
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.importer.parser.SliceSavingsParser
import com.spendtrack.app.importer.parser.StatementParser
import com.spendtrack.app.importer.repository.ImportRepository
import com.spendtrack.app.importer.ui.ImportState
import com.spendtrack.app.importer.ui.ImportViewModel
import com.spendtrack.app.notifications.*
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.transactions.filterSelectableCategories
import com.spendtrack.app.ui.transactions.resolveCategoryIndex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.util.concurrent.Executor

class AuditRemediationRegressionTest {

    // -------------------------------------------------------------------------
    // Test 1: SliceInterestGapHealingAndDateShiftTest
    // -------------------------------------------------------------------------
    @Test
    fun sliceInterestGapHealing_fills25DayHoleDespiteWatermarkAhead_andFixesShiftedDates() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)

        val interestCatId = db.categories().insert(
            CategoryEntity(id = 8L, name = "Interest", isIncomeCategory = true, recordAsIncome = true)
        )
        val foodCatId = db.categories().insert(
            CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false)
        )
        val today = LocalDate.of(2026, 12, 1) // epoch 20788
        val oct31 = LocalDate.of(2026, 10, 31)
        val nov04 = LocalDate.of(2026, 11, 4)
        val nov05 = LocalDate.of(2026, 11, 5)
        val nov09 = LocalDate.of(2026, 11, 9)
        val nov29 = LocalDate.of(2026, 11, 29)
        val nov30 = LocalDate.of(2026, 11, 30)

        // Slice SFB account with RBI schedule & watermark already at 30-Nov (20787)
        val sliceId = db.accounts().insert(
            AccountEntity(
                id = 2L,
                name = "Slice SFB - 7164",
                balancePaise = 1_000_000L, // ₹10,000.00
                interestRateBps = 550,
                interestCalculationMethod = InterestCalculationMethod.DAILY.name,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = nov30.toEpochDay(),
                interestRateSchedule = "1970-01-01:525;2026-10-07:550",
            )
        )
        // Sibling Slice Atom account with empty interestRateSchedule and a date-shifted daily interest tx (#59)
        val atomId = db.accounts().insert(
            AccountEntity(
                id = 3L,
                name = "Slice Atom - EF",
                balancePaise = 400_000L,
                interestRateBps = 550,
                interestCalculationMethod = InterestCalculationMethod.DAILY.name,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = nov30.toEpochDay(),
                interestRateSchedule = "",
            )
        )

        // Existing boundary interest credits on Slice SFB: 31-Oct..04-Nov + 30-Nov (leaving 05-Nov..29-Nov missing!)
        var accrual = oct31
        while (!accrual.isAfter(nov04)) {
            db.transactions().insert(
                TransactionEntity(
                    dateEpochDay = accrual.plusDays(1).toEpochDay(),
                    description = SavingsInterestPeriods.sliceDailyDescription(accrual),
                    amountPaise = 151L,
                    categoryId = interestCatId,
                    accountId = sliceId,
                    type = TransactionType.INCOME,
                    isStatementVerified = true,
                )
            )
            accrual = accrual.plusDays(1)
        }
        // Statement-verified 30-Nov posting on 01-Dec
        db.transactions().insert(
            TransactionEntity(
                dateEpochDay = nov30.plusDays(1).toEpochDay(),
                description = SavingsInterestPeriods.sliceDailyDescription(nov30),
                amountPaise = 151L,
                categoryId = interestCatId,
                accountId = sliceId,
                type = TransactionType.INCOME,
                isStatementVerified = true,
            )
        )

        // Shifted tx on Slice Atom: keep all 30 normal days (31-Oct..30-Nov excl. 09-Nov) + shifted #59 (09-Nov stamped 11-Nov)
        var atomAccrual = oct31
        while (!atomAccrual.isAfter(nov30)) {
            if (atomAccrual != nov09) {
                db.transactions().insert(
                    TransactionEntity(
                        dateEpochDay = atomAccrual.plusDays(1).toEpochDay(),
                        description = SavingsInterestPeriods.sliceDailyDescription(atomAccrual),
                        amountPaise = 61L,
                        categoryId = interestCatId,
                        accountId = atomId,
                        type = TransactionType.INCOME,
                        isStatementVerified = true,
                    )
                )
            }
            atomAccrual = atomAccrual.plusDays(1)
        }
        val shiftedAtomTxId = db.transactions().insert(
            TransactionEntity(
                id = 59L,
                dateEpochDay = nov09.plusDays(2).toEpochDay(),
                description = "Interest for 09-Nov-2026",
                amountPaise = 61L,
                categoryId = interestCatId,
                accountId = atomId,
                type = TransactionType.INCOME,
            )
        )

        // Check preview detects exact 25 missing accrual days (05-Nov..29-Nov) despite watermark == 20787
        val preview = repo.previewMissingDailyInterest(sliceId, today = today)
        assertEquals(25, preview.missingDays.size)
        assertEquals(nov05, preview.missingDays.first().accrualDate)
        assertEquals(nov29, preview.missingDays.last().accrualDate)
        assertTrue(preview.totalMissingInterestPaise > 0L)
        assertEquals(preview.currentBalancePaise + preview.totalMissingInterestPaise, preview.projectedBalancePaise)

        // Automatic processDueSavingsInterest must heal all 25 missing Slice SFB gap days (and never duplicate existing days)
        val healedCount = repo.processDueSavingsInterest(today)
        assertEquals(25, healedCount)
        assertEquals(1_000_000L + preview.totalMissingInterestPaise, db.accounts().getById(sliceId)!!.balancePaise)
        assertEquals(nov30.toEpochDay(), db.accounts().getById(sliceId)!!.lastInterestPostingEpochDay)

        val sliceInterestRows = db.transactions().observeAll().first()
            .filter { it.accountId == sliceId && it.type == TransactionType.INCOME && SavingsInterestCalculator.isAutomatedInterestDescription(it.description) }
        // 5 (31-Oct..04-Nov) + 25 (05-Nov..29-Nov) + 1 (30-Nov) = 31 days
        assertEquals(31, sliceInterestRows.size)
        sliceInterestRows.forEach { row ->
            val parsedAccrual = SavingsInterestCalculator.parseInterestDate(row.description)!!
            assertEquals(parsedAccrual.plusDays(1).toEpochDay(), row.dateEpochDay)
        }

        // Running again is strictly idempotent
        assertEquals(0, repo.processDueSavingsInterest(today))

        // Backdated expense + recalculation must preserve isStatementVerified rows cleanly
        repo.addTransaction(
            TransactionEntity(
                dateEpochDay = nov29.toEpochDay(),
                description = "Late Coffee",
                amountPaise = 10_000L,
                categoryId = foodCatId,
                accountId = sliceId,
                type = TransactionType.EXPENSE,
            )
        )
        repo.recalculateSliceInterestFrom(sliceId, nov29.toEpochDay(), today)
        val verifiedNov30AfterRecalc = db.transactions().observeAll().first()
            .single { it.accountId == sliceId && it.description == "Interest for 30-Nov-2026" }
        assertTrue("Verified statement row must not be deleted or overwritten", verifiedNov30AfterRecalc.isStatementVerified)
        assertEquals(151L, verifiedNov30AfterRecalc.amountPaise)

        // Reconcile/backfill on Atom aligns shifted tx #59 back to 10-Nov-2026 (20767)
        val atomResult = repo.recalculateAndBackfillInterest(atomId, fixShiftedDates = true, today = today)
        assertEquals(1, atomResult.fixedDateCount)
        assertEquals(nov09.plusDays(1).toEpochDay(), db.transactions().getById(shiftedAtomTxId)!!.dateEpochDay)

        // Unsorted / pre-Oct-7 rate schedule check
        val unsortedSliceAcc = db.accounts().getById(sliceId)!!.copy(interestRateSchedule = "2026-10-07:550;1970-01-01:525")
        assertEquals(525, SavingsInterestCalculator.effectiveRateBpsForDate(unsortedSliceAcc, LocalDate.of(2026, 10, 6)))
        assertEquals(550, SavingsInterestCalculator.effectiveRateBpsForDate(unsortedSliceAcc, LocalDate.of(2026, 10, 7)))
    }

    // -------------------------------------------------------------------------
    // Test 2: SafBackupTruncationAndSanitizeTest
    // -------------------------------------------------------------------------
    @Test
    fun safBackupTruncation_eliminatesTrailingBytes_andRestoreRecoversCorruptedPrefix() = runBlocking {
        val srcDb = AuditTestDatabase()
        srcDb.accountsList.add(AccountEntity(id = 2L, name = "Slice SFB - 7164", balancePaise = 1_526_533L))
        srcDb.categoriesList.add(CategoryEntity(id = 16L, name = "Return", isIncomeCategory = true, recordAsIncome = false))

        val cleanExport = BackupRepository(srcDb).export()
        val validatedBytes = BackupRepository.prepareValidatedUtf8Bytes(cleanExport)
        assertEquals(cleanExport.toByteArray(Charsets.UTF_8).size, validatedBytes.size)
        assertTrue(cleanExport.contains("\"version\": 1"))

        // Verify truncating file overwrite leaves zero trailing bytes when replacing a larger file
        val tempFile = File.createTempFile("spendtrack_saf_test", ".json")
        try {
            tempFile.writeText("{\"stale\":\"larger_payload\"}" + "X".repeat(2500))
            FileOutputStream(tempFile, true).use { fos ->
                fos.channel.truncate(0L)
                fos.write(validatedBytes)
                fos.flush()
            }
            assertEquals(validatedBytes.size.toLong(), tempFile.length())
            assertFalse(BackupRepository.inspectBackupText(tempFile.readText()).hadTrailingGarbage)

            // Verify SAF helper contract in MainActivity.kt uses writeSafBackupTruncated / "wt"
            val mainActivitySrc = listOf(
                File("src/main/java/com/spendtrack/app/MainActivity.kt"),
                File("app/src/main/java/com/spendtrack/app/MainActivity.kt"),
            ).first { it.exists() }.readText()
            assertTrue(mainActivitySrc.contains("BackupRepository.writeSafBackupTruncated"))
        } finally {
            tempFile.delete()
        }

        // Simulate exact trailing-garbage corruption (valid root '}' + 2388 trailing bytes)
        val trailingGarbage = "057e40adbd1bf0ebd62c3eabb171629e3dd\",\n      \"format\": \"SLICE_SAVINGS\"" + "9".repeat(2318)
        val corruptedBackup = cleanExport + trailingGarbage
        val inspection = BackupRepository.inspectBackupText(corruptedBackup)
        assertTrue(inspection.hadTrailingGarbage)
        assertEquals(trailingGarbage.toByteArray(Charsets.UTF_8).size, inspection.trailingByteCount)

        val destDb = AuditTestDatabase()
        val strictFailure = runCatching { BackupRepository(destDb).restore(corruptedBackup, sanitizeTrailingGarbage = false) }
        assertTrue("Strict restore must fail when trailing garbage exists", strictFailure.isFailure)

        BackupRepository(destDb).restore(corruptedBackup, sanitizeTrailingGarbage = true)
        assertEquals(1, destDb.accountsList.size)
        assertEquals(1_526_533L, destDb.accountsList.single().balancePaise)
        assertEquals(16L, destDb.categoriesList.single().id)
    }

    // -------------------------------------------------------------------------
    // Test 3: PeerSettlementFifoAtomicityTest
    // -------------------------------------------------------------------------
    @Test
    fun peerSettlementFifoAtomicity_settlesOpenOwedFifoSetsExpenseLinkAndIsIdempotentWithZeroPkChurn() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 12, 1)

        val sliceId = db.accounts().insert(AccountEntity(id = 2L, name = "Slice SFB - 7164", balancePaise = 100_000L))
        val foodCatId = db.categories().insert(CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false))
        val returnIncomeCatId = db.categories().insert(CategoryEntity(id = 16L, name = "Return", isIncomeCategory = true, recordAsIncome = false))
        val yashId = repo.createPerson("Yash M.")
        val sanketId = repo.createPerson("Sanket K.")

        // Shared expense #184: Veg Thali ₹290 split -> Yash owes ₹90 (id #31), Sanket owes ₹90 (id #30)
        val splitDetails = SharedExpenseHelper.serialize(
            SplitDetails(
                payer = "You",
                splitMethod = SplitMethod.CUSTOM,
                participants = listOf("You", "Sanket K.", "Yash M."),
                shares = mapOf("You" to 11_000L, "Sanket K." to 9_000L, "Yash M." to 9_000L),
            )
        )
        val vegThaliId = repo.addTransaction(
            TransactionEntity(
                id = 184L,
                dateEpochDay = today.toEpochDay(),
                description = "Veg Thali",
                amountPaise = 29_000L,
                categoryId = foodCatId,
                accountId = sliceId,
                type = TransactionType.EXPENSE,
                isShared = true,
                mySharePaise = 11_000L,
                sharedWith = "Sanket K., Yash M.",
                splitDetails = splitDetails,
            )
        )
        val yashOpenBefore = db.owedList.single { it.personName == "Yash M." }
        assertEquals(9_000L, yashOpenBefore.amountPaise)
        assertEquals(0L, yashOpenBefore.repaidAmountPaise)
        val owedCountBefore = db.owedList.size
        val owedIdsBefore = db.owedList.map { it.id }

        // Auto-drafted UPI repayment pending draft #8 (+₹90 from Yash Sunil Mhaske)
        val draftId = db.pendingTransactions().insert(
            PendingTransactionEntity(
                id = 8L,
                rawTitle = "UPI received",
                rawText = "You got ₹90 from Yash Sunil Mhaske in Slice SFB XX7164",
                sourcePackage = "indwin.c3.shareapp",
                postedAt = 1_796_133_414_677L,
                amountPaise = 9_000L,
                type = TransactionType.INCOME,
                merchantName = "Payment from Yash M.",
                matchedAccountId = sliceId,
                suggestedCategoryId = returnIncomeCatId,
                status = PendingTransactionStatus.PENDING,
            )
        )

        val draftRepo = NotificationDraftRepository(
            database = db,
            dictionary = KeywordDictionary(emptyList(), emptyList()),
            financeRepository = repo,
        )
        val approved = draftRepo.approveDraft(draftId, fallbackDefaultAccountId = sliceId, linkSettlementPersonId = yashId)
        assertTrue(approved is ApproveResult.Approved)
        val txId = (approved as ApproveResult.Approved).transactionId

        // 1. Owed row settled directly in place (FIFO) without duplicate isSettlement row
        val yashAfter = db.owed().getById(yashOpenBefore.id)!!
        assertEquals(0L, yashAfter.amountPaise)
        assertEquals(9_000L, yashAfter.repaidAmountPaise)
        assertFalse(yashAfter.isSettlement)
        assertEquals(owedCountBefore, db.owedList.size)
        assertEquals(owedIdsBefore, db.owedList.map { it.id })

        // 2. SettlementAllocationEntity links tx -> owed #31
        val allocs = db.settlementAllocations().getByTransactionId(txId)
        assertEquals(1, allocs.size)
        assertEquals(yashOpenBefore.id, allocs.single().owedId)
        assertEquals(9_000L, allocs.single().appliedPaise)

        // 3. Linked tx has originalExpenseId=184, isExcluded=true, recordAsIncome=false, keepInAccountBalance=false
        val linkedTx = db.transactions().getById(txId)!!
        assertEquals(vegThaliId, linkedTx.originalExpenseId)
        assertTrue(linkedTx.isExcludedFromCalculations)
        assertFalse(linkedTx.recordAsIncome)
        assertFalse(linkedTx.keepInAccountBalance)
        assertEquals(100_000L - 29_000L + 9_000L, db.accounts().getById(sliceId)!!.balancePaise)

        // 4. Re-running settlement linking / UI update state sync is strictly idempotent (zero PK churn)
        repo.linkTransactionToSettlement(txId, yashId, excludeFromCalculations = true)
        repo.updateTransactionAndLinkSettlement(linkedTx, yashId)
        assertEquals(owedCountBefore, db.owedList.size)
        assertEquals(owedIdsBefore, db.owedList.map { it.id })
        assertEquals(1, db.settlementAllocations().getByTransactionId(txId).size)

        // Multi-entry FIFO test on Sanket: another ₹50 shared/manual owed + ₹110 payment
        val manualSanketId = repo.addOwed(
            OwedEntity(personName = "Sanket K.", amountPaise = 5_000L, direction = OwedDirection.OWED_TO_ME, note = "Auto", originalAmountPaise = 5_000L)
        ).let { db.owedList.last().id }
        val sanketPayTxId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = today.plusDays(1).toEpochDay(),
                description = "Sanket K.",
                amountPaise = 11_000L,
                categoryId = returnIncomeCatId,
                accountId = sliceId,
                type = TransactionType.INCOME,
            )
        )
        repo.linkTransactionToSettlement(sanketPayTxId, sanketId)
        val sanketSummaries = PersonalLedgerCalculator.consolidateByPerson(db.owedList, db.settlementAllocationsList)
            .single { it.normalizedName == "sanket k." }
        assertEquals(3_000L, sanketSummaries.netAmountPaise) // 90 + 50 - 110 = 30
        val sanketManualAfter = db.owed().getById(manualSanketId)!!
        assertEquals(3_000L, sanketManualAfter.amountPaise)
        assertEquals(2_000L, sanketManualAfter.repaidAmountPaise)

        // Unlinking restores both Sanket owed rows accurately without touching bank balance
        val balBeforeUnlink = db.accounts().getById(sliceId)!!.balancePaise
        assertTrue(repo.unlinkTransactionFromSettlement(sanketPayTxId))
        assertEquals(balBeforeUnlink, db.accounts().getById(sliceId)!!.balancePaise)
        assertEquals(14_000L, PersonalLedgerCalculator.consolidateByPerson(db.owedList).single { it.normalizedName == "sanket k." }.netAmountPaise)
    }

    // -------------------------------------------------------------------------
    // Test 4: CategoryDirectionStrictValidationTest
    // -------------------------------------------------------------------------
    @Test
    fun categoryDirectionValidation_rejectsMismatchesSyncsRecordAsIncomeAndMigratesReturn() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)

        val sliceId = db.accounts().insert(AccountEntity(id = 2L, name = "Slice SFB", balancePaise = 50_000L))
        val returnExpenseCat = CategoryEntity(id = 14L, name = "Return", isIncomeCategory = false, isDisabled = true, recordAsIncome = true)
        val returnIncomeCat = CategoryEntity(id = 16L, name = "Return", isIncomeCategory = true, isDisabled = false, recordAsIncome = false)
        val salaryCat = CategoryEntity(id = 15L, name = "Salary", isIncomeCategory = true, recordAsIncome = true)
        val foodCat = CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false)
        db.categories().insertAll(listOf(returnExpenseCat, returnIncomeCat, salaryCat, foodCat))

        // 1. Domain validation rejects INCOME tx with EXPENSE 'Return' (14) and EXPENSE tx with INCOME 'Return' (16)
        assertTrue(
            runCatching {
                repo.addTransaction(
                    TransactionEntity(
                        dateEpochDay = 20758L,
                        description = "Payment from Shubhankar D.",
                        amountPaise = 10_000L,
                        categoryId = 14L,
                        accountId = sliceId,
                        type = TransactionType.INCOME,
                    )
                )
            }.isFailure
        )
        assertTrue(
            runCatching {
                repo.addTransaction(
                    TransactionEntity(
                        dateEpochDay = 20758L,
                        description = "Lunch",
                        amountPaise = 5_000L,
                        categoryId = 16L,
                        accountId = sliceId,
                        type = TransactionType.EXPENSE,
                    )
                )
            }.isFailure
        )

        // 2. Saving valid INCOME with cat 16 ('Return', recordAsIncome=false) syncs recordAsIncome=false
        val validIncomeId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20758L,
                description = "Payment from Shubhankar D.",
                amountPaise = 10_000L,
                categoryId = 16L,
                accountId = sliceId,
                type = TransactionType.INCOME,
                recordAsIncome = true,
            )
        )
        assertFalse(db.transactions().getById(validIncomeId)!!.recordAsIncome)

        // Updating valid INCOME -> EXPENSE cat 14 fails; changing INCOME Salary -> INCOME Return syncs recordAsIncome=false
        val salaryTxId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20759L,
                description = "Bonus",
                amountPaise = 20_000L,
                categoryId = 15L,
                accountId = sliceId,
                type = TransactionType.INCOME,
            )
        )
        assertTrue(db.transactions().getById(salaryTxId)!!.recordAsIncome)
        assertTrue(runCatching { repo.updateTransaction(db.transactions().getById(salaryTxId)!!.copy(categoryId = 14L)) }.isFailure)
        repo.updateTransaction(db.transactions().getById(salaryTxId)!!.copy(categoryId = 16L))
        assertFalse(db.transactions().getById(salaryTxId)!!.recordAsIncome)

        // 3. UI pickers, MerchantCategoryMatcher (Tier 1 & Tier 2), & Categorizer strictly filter direction
        val incomeSelectable = filterSelectableCategories(db.categoriesList, isIncome = true, initialCategoryId = 14L)
        assertTrue(incomeSelectable.all { it.isIncomeCategory })
        val resolvedReturnIdx = resolveCategoryIndex(db.categoriesList, isIncome = true, initialCategoryId = 14L)
        assertEquals(16L, incomeSelectable[resolvedReturnIdx].id)

        db.merchantRules().upsert(MerchantRuleEntity("sanket", categoryId = 14L, defaultType = TransactionType.EXPENSE))
        val suggestion = MerchantCategoryMatcher(KeywordDictionary(emptyList(), emptyList()))
            .resolveSuggestion("Sanket", "Received ₹90", TransactionType.INCOME, db.categoriesList, db.merchantRules())
        assertEquals(16L, suggestion.categoryId)

        val importerCat = Categorizer.categorize(
            NormalizedTransaction(
                dateEpochDay = 20760L,
                amountPaise = 9_000L,
                direction = Direction.CREDIT,
                rawNarration = "Refund from Swiggy",
                normalizedMerchant = "Swiggy",
                referenceNumber = null,
                transactionType = ImporterTransactionType.REFUND,
                sourceAccountId = sliceId,
                sourceFilename = "slice.pdf",
                parserIdentifier = "SLICE_SAVINGS_V1",
                duplicateFingerprint = "fp",
            ),
            db.categoriesList,
        )
        assertEquals(16L, importerCat?.id)

        // 4. MIGRATION_20_21 verifies non-destructive Return remap SQL
        val sqls = mutableListOf<String>()
        val fakeSqlite = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                sqls += args[0] as String
            }
            null
        } as SupportSQLiteDatabase
        DatabaseProvider.MIGRATION_20_21.migrate(fakeSqlite)
        assertTrue(sqls.any { it.contains("ADD COLUMN `isStatementVerified`") })
        assertTrue(sqls.any { it.contains("ADD COLUMN `transactionId`") })
        assertTrue(sqls.any { it.contains("CREATE TABLE IF NOT EXISTS `settlement_allocations`") })
        assertTrue(sqls.any { it.contains("UPDATE `transactions`") && it.contains("LOWER(TRIM(c1.name)) = LOWER(TRIM(c2.name))") })
    }

    // -------------------------------------------------------------------------
    // Test 5: DataIntegrityAuditAndSelfTransferDedupTest (+ Statement Import)
    // -------------------------------------------------------------------------
    @Test
    fun dataHealthAuditRepairsAllCorruptions_andCrossPackageSelfTransferAndSliceImportWorkCleanly() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 12, 1)

        // Seed realistic accounts matching audit findings
        db.accountsList.add(
            AccountEntity(
                id = 2L,
                name = "Slice SFB - 7164",
                balancePaise = 1_523_699L,
                interestRateBps = 550,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name,
                lastInterestPostingEpochDay = LocalDate.of(2026, 11, 30).toEpochDay(),
                interestRateSchedule = "1970-01-01:525;2026-10-07:550",
            )
        )
        db.accountsList.add(AccountEntity(id = 12L, name = "HDFC Bank - 9642", balancePaise = 500_000L, interestRateBps = 250))
        db.accountsList.add(AccountEntity(id = 13L, name = "Slice Credit Card - 4831", maskedNumber = "4831", balancePaise = 152_500L, isCreditCard = true))

        db.categoriesList.addAll(
            listOf(
                CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false),
                CategoryEntity(id = 8L, name = "Interest", isIncomeCategory = true, recordAsIncome = true),
                CategoryEntity(id = 14L, name = "Return", isIncomeCategory = false, isDisabled = true, recordAsIncome = true),
                CategoryEntity(id = 16L, name = "Return", isIncomeCategory = true, isDisabled = false, recordAsIncome = false),
            )
        )

        // Bug A: Missing 25 daily interest credits on Slice SFB (keep 31-Oct..04-Nov + 30-Nov)
        for (d in LocalDate.of(2026, 10, 31).toEpochDay()..LocalDate.of(2026, 11, 4).toEpochDay()) {
            db.transactionsList.add(
                TransactionEntity(
                    id = d,
                    dateEpochDay = d + 1L,
                    description = SavingsInterestPeriods.sliceDailyDescription(LocalDate.ofEpochDay(d)),
                    amountPaise = 15L,
                    categoryId = 8L,
                    accountId = 2L,
                    type = TransactionType.INCOME,
                )
            )
        }
        db.transactionsList.add(
            TransactionEntity(
                id = 197L,
                dateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
                description = "Interest for 30-Nov-2026",
                amountPaise = 232L,
                categoryId = 8L,
                accountId = 2L,
                type = TransactionType.INCOME,
            )
        )

        // Bug B: 4 INCOME transactions mapped to EXPENSE category 14 ('Return')
        listOf(15L to 20758L, 21L to 20759L, 27L to 20760L, 29L to 20761L).forEach { (txId, epoch) ->
            db.transactionsList.add(
                TransactionEntity(
                    id = txId,
                    dateEpochDay = epoch,
                    description = "Payment from Peer",
                    amountPaise = 9_000L,
                    categoryId = 14L,
                    accountId = 2L,
                    type = TransactionType.INCOME,
                    recordAsIncome = true,
                )
            )
        }

        // Bug C: Duplicate isSettlement=true owed id:34 leaving open owed id:31 unsettled, tx #194 with keepInAccountBalance=true
        db.transactionsList.add(
            TransactionEntity(id = 184L, dateEpochDay = 20788L, description = "Veg Thali", amountPaise = 29_000L, categoryId = 1L, accountId = 2L, isShared = true)
        )
        db.transactionsList.add(
            TransactionEntity(
                id = 194L,
                dateEpochDay = 20788L,
                description = "Payment from Yash M.",
                amountPaise = 9_000L,
                categoryId = 16L,
                accountId = 2L,
                type = TransactionType.INCOME,
                isExcludedFromCalculations = true,
                recordAsIncome = false,
                keepInAccountBalance = true,
            )
        )
        db.owedList.add(OwedEntity(id = 31L, personName = "Yash M.", amountPaise = 9_000L, direction = OwedDirection.OWED_TO_ME, note = "Veg Thali", sourceTransactionId = 184L, originalAmountPaise = 9_000L))
        db.owedList.add(OwedEntity(id = 34L, personName = "Yash M.", amountPaise = 9_000L, direction = OwedDirection.OWED_TO_ME, note = "Payment from Yash M.", originalAmountPaise = 9_000L, repaidAmountPaise = 9_000L, linkedTransactionId = 194L, isSettlement = true, dateEpochDay = 20788L))

        // Bug D: Orphaned recurringOccurrence id:1 referencing deleted transactionId:70
        db.recurringOccurrencesList.add(RecurringOccurrenceEntity(id = 1L, scheduleId = 1L, occurrenceEpochDay = 20772L, transactionId = 70L))

        // Bug E: cardPayment id:2 (₹6,976.80) missing matching TRANSFER transaction
        db.cardPaymentsList.add(CardPaymentEntity(id = 2L, cardAccountId = 13L, sourceAccountId = 12L, amountPaise = 697_680L, dateEpochDay = 20778L))

        // Run Data Health Audit
        val initialAudit = repo.auditDataHealth(today)
        assertFalse(initialAudit.isHealthy)
        assertEquals(1, initialAudit.interestIssues.size)
        assertEquals(25, initialAudit.interestIssues.single().missingDaysCount)
        assertEquals(4, initialAudit.categoryMismatches.size)
        assertEquals(1, initialAudit.orphanedRecurringOccurrences.size)
        assertEquals(1, initialAudit.unpairedCardPayments.size)
        assertTrue(initialAudit.malformedOwedRows.isNotEmpty())
        assertTrue(initialAudit.flaggedBalanceAudits.isNotEmpty())

        // Run One-Tap Repair (must NOT auto-backfill truly unmatched cardPayment id:2)
        val repairSummary = repo.repairDataHealth(today)
        assertEquals(4, repairSummary.categoryMismatchesFixed)
        assertTrue(repairSummary.malformedOwedFixed >= 1)
        assertEquals(1, repairSummary.orphanedOccurrencesRemoved)
        assertEquals(0, repairSummary.cardPaymentsPaired)
        assertEquals(25, repairSummary.interestDaysBackfilled)

        // Post-repair audit has only the unresolved unmatched card payment remaining
        val midAudit = repo.auditDataHealth(today)
        assertEquals(1, midAudit.unpairedCardPayments.size)
        assertEquals(2L, midAudit.unpairedCardPayments.single().cardPayment.id)

        // Explicitly backfill the unmatched card payment via per-item action
        val backfilledTxId = repo.backfillUnpairedCardPayment(2L)
        assertNotNull(backfilledTxId)

        // Post-backfill audit is 100% healthy
        val postAudit = repo.auditDataHealth(today)
        assertTrue("Expected zero remaining audit issues after repair", postAudit.isHealthy)

        // Verify exact repaired state
        listOf(15L, 21L, 27L, 29L).forEach { id ->
            val tx = db.transactions().getById(id)!!
            assertEquals(16L, tx.categoryId)
            assertFalse(tx.recordAsIncome)
        }
        val repairedOwed31 = db.owed().getById(31L)!!
        assertEquals(0L, repairedOwed31.amountPaise)
        assertEquals(9_000L, repairedOwed31.repaidAmountPaise)
        assertNull(db.owed().getById(34L))
        val repairedTx194 = db.transactions().getById(194L)!!
        assertEquals(184L, repairedTx194.originalExpenseId)
        assertFalse(repairedTx194.keepInAccountBalance)
        assertTrue(db.recurringOccurrencesList.isEmpty())
        val repairedCp = db.cardPaymentsList.single()
        assertEquals(backfilledTxId, repairedCp.transactionId)
        val pairedTransfer = db.transactions().getById(repairedCp.transactionId!!)!!
        assertEquals(TransactionType.TRANSFER, pairedTransfer.type)
        assertEquals(697_680L, pairedTransfer.amountPaise)
        // Balances of HDFC (12) and Slice CC (13) were NOT double-mutated when inserting audit transfer
        assertEquals(500_000L, db.accounts().getById(12L)!!.balancePaise)
        assertEquals(152_500L, db.accounts().getById(13L)!!.balancePaise)

        // Also test deleteTransaction atomically deletes linked recurringOccurrences & cardPayment FK row
        val paidCardBeforeDelete = db.cardPaymentsList.single()
        val tempRecTxId = repo.addTransaction(
            TransactionEntity(dateEpochDay = 20780L, description = "Rent", amountPaise = 50_000L, categoryId = 1L, accountId = 12L)
        )
        db.recurringOccurrencesList.add(RecurringOccurrenceEntity(id = 99L, scheduleId = 5L, occurrenceEpochDay = 20780L, transactionId = tempRecTxId))
        repo.deleteTransaction(tempRecTxId)
        assertTrue(db.recurringOccurrences().getByTransactionId(tempRecTxId).isEmpty())
        val paidCardTxId = paidCardBeforeDelete.transactionId!!
        repo.deleteTransaction(paidCardTxId)
        assertNull(db.cardPayments().getByTransactionId(paidCardTxId))

        // Workstream 6a: Cross-package ₹2 self-transfer deduplication within ±120s (MMS + indwin.c3.shareapp + 3rd alert)
        val draftDb = AuditTestDatabase().apply {
            accountsList.add(AccountEntity(id = 2L, name = "Slice SFB - 7164", maskedNumber = "7164", balancePaise = 100_000L))
            accountsList.add(AccountEntity(id = 12L, name = "HDFC Bank - 9642", maskedNumber = "9642", balancePaise = 100_000L))
        }
        val draftRepo = NotificationDraftRepository(
            database = draftDb,
            dictionary = KeywordDictionary(emptyList(), emptyList()),
            financeRepository = FinanceRepository(draftDb),
        )
        val t0 = 1_796_122_478_692L
        val res1 = draftRepo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = t0,
                title = "HDFC Bank",
                text = "Rs. 2.00 debited from HDFC Bank A/c *9642 to Slice SFB A/c XX7164. UPI Ref 133602714152."
            ),
            checkPackageAllowlist = false,
            customAllowlistedPackages = setOf("com.android.mms", "indwin.c3.shareapp"),
        )
        assertTrue(res1 is CaptureResult.Created)

        // Swapped reciprocal alert arrives +520ms later from indwin.c3.shareapp with null UTR
        val res2 = draftRepo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "indwin.c3.shareapp",
                postedAt = t0 + 520L,
                title = "Slice",
                text = "Self transfer of Rs 2.00 from Slice XX7164 to HDFC XX9642"
            ),
            checkPackageAllowlist = false,
            customAllowlistedPackages = setOf("com.android.mms", "indwin.c3.shareapp"),
        )
        assertTrue("Reciprocal cross-package self-transfer within 120s must merge, got $res2", res2 is CaptureResult.Merged)
        assertEquals(1, draftDb.pendingTransactionsList.size)

        // 3rd single-leg SMS +25s later merges cleanly without spawning extra draft
        val res3 = draftRepo.ingestNotification(
            CapturedNotificationInput(
                sourcePackage = "com.android.mms",
                postedAt = t0 + 25_000L,
                title = "SLICEB",
                text = "Slice SFB A/c XX7164 credited with Rs. 2.00"
            ),
            checkPackageAllowlist = false,
            customAllowlistedPackages = setOf("com.android.mms", "indwin.c3.shareapp"),
        )
        assertTrue("3rd leg within 120s must merge into paired TRANSFER, got $res3", res3 is CaptureResult.Merged)
        assertEquals(1, draftDb.pendingTransactionsList.size)
        assertEquals(TransactionType.TRANSFER, draftDb.pendingTransactionsList.single().type)

        // Workstream 6b: SLICE_SAVINGS PDF & CSV import upserts missing interest without duplicates & flags paise mismatch
        val importDb = AuditTestDatabase()
        val sliceImportAcc = AccountEntity(
            id = 2L,
            name = "Slice SFB - 7164",
            balancePaise = 1_296_447L,
            interestRateBps = 550,
            interestRateSchedule = "1970-01-01:525;2026-10-07:550",
        )
        importDb.accountsList.add(sliceImportAcc)
        importDb.categoriesList.add(CategoryEntity(id = 8L, name = "Interest", isIncomeCategory = true, recordAsIncome = true))
        val existingDay01Post = LocalDate.of(2026, 11, 2).toEpochDay()
        importDb.transactionsList.add(
            TransactionEntity(
                id = 10L,
                dateEpochDay = existingDay01Post,
                description = "Interest for 01-Nov-2026",
                amountPaise = 16L,
                categoryId = 8L,
                accountId = 2L,
                type = TransactionType.INCOME,
            )
        )

        val csvStatement = """
            DATE,DETAILS,REF NO.,AMOUNT,BALANCE
            02-Nov-2026,Interest Cr. for 01-Nov-2026,REF01,₹0.16,₹1093.13
            05-Nov-2026,UPI-Credit-XYZ,REF05,₹12000.00,₹12964.47
            06-Nov-2026,Interest Cr. for 05-Nov-2026,REF06,₹1.96,₹12966.43
        """.trimIndent()
        val parser = SliceSavingsParser()
        val viewModel = ImportViewModel(
            ImportRepository(importDb),
            mapOf(StatementFormat.SLICE_SAVINGS to parser) as Map<StatementFormat, StatementParser>
        )
        viewModel.parseStatementText(
            format = StatementFormat.SLICE_SAVINGS,
            text = csvStatement,
            filename = "slice_nov.csv",
            accountId = 2L,
            categories = importDb.categoriesList,
            existingTransactions = importDb.transactionsList,
            account = sliceImportAcc,
        )
        val reviewState = viewModel.state.value as ImportState.Review
        val int01Row = reviewState.batch.transactions.single { it.normalizedMerchant == "Interest for 01-Nov-2026" }
        assertEquals(ImportStatus.DUPLICATE, int01Row.status)
        val int05Row = reviewState.batch.transactions.single { it.normalizedMerchant == "Interest for 05-Nov-2026" }
        assertEquals(ImportStatus.NEW, int05Row.status)
        // Calculated nominal interest on ₹12,964.47 @ 5.50% = ₹1.95 (195p) vs bank ₹1.96 (196p) -> +1p mismatch flagged!
        assertEquals(195L, int05Row.calculatedInterestPaise)
        assertEquals(1L, int05Row.interestMismatchPaise)

        // Commit accepted (including even if duplicate check triggers inside repository): 01-Nov NOT duplicated, 05-Nov inserted verified!
        val accepted = reviewState.batch.transactions.filter { it.status == ImportStatus.NEW }
        val commitRes = ImportRepository(importDb).commitAcceptedBatch(reviewState.batch, accepted)
        assertTrue(commitRes.isSuccess)
        val interestRowsAfterImport = importDb.transactionsList.filter { it.description.startsWith("Interest for ") }
        assertEquals(1, interestRowsAfterImport.count { it.description == "Interest for 01-Nov-2026" })
        assertEquals(1, interestRowsAfterImport.count { it.description == "Interest for 05-Nov-2026" })
        assertEquals(interestRowsAfterImport.size, interestRowsAfterImport.map { it.description }.toSet().size)
        val importedNov05 = interestRowsAfterImport.single { it.description == "Interest for 05-Nov-2026" }
        assertTrue(importedNov05.isStatementVerified)
        assertEquals(196L, importedNov05.amountPaise)
    }

    @Test
    fun deleteStaleCardPaymentAndSilentFkHealAndEditSyncWorkCleanly() = runBlocking {
        val db = AuditTestDatabase().apply {
            accountsList.add(AccountEntity(id = 1L, name = "HDFC Bank", balancePaise = 500_000L))
            accountsList.add(AccountEntity(id = 2L, name = "Slice Bank", balancePaise = 200_000L))
            accountsList.add(AccountEntity(id = 3L, name = "Slice CC", balancePaise = 100_000L, isCreditCard = true))
            categoriesList.add(CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false))
        }
        val repo = FinanceRepository(db)
        val today = LocalDate.of(2026, 12, 2)
        val day1 = LocalDate.of(2026, 11, 20).toEpochDay()
        val day2 = LocalDate.of(2026, 11, 21).toEpochDay()

        // 1. Matched card_payment with null FK + stale unmatched card_payment + self-referential card_payment
        val matchedTxId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = day1,
                description = "Bill Payment: Slice CC",
                amountPaise = 10_000L,
                categoryId = 0L,
                accountId = 2L,
                destinationAccountId = 3L,
                type = TransactionType.TRANSFER,
            )
        )
        val matchedCpId = db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = 3L, sourceAccountId = 2L, amountPaise = 10_000L, dateEpochDay = day1, transactionId = null)
        )
        val staleCpId = db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = 3L, sourceAccountId = 1L, amountPaise = 50_000L, dateEpochDay = day2, transactionId = null)
        )
        val selfCpId = db.cardPayments().insert(
            CardPaymentEntity(cardAccountId = 3L, sourceAccountId = 3L, amountPaise = 5_000L, dateEpochDay = day2, transactionId = null)
        )

        val txCountBefore = db.transactionsList.size
        val hdfcBefore = db.accounts().getById(1L)!!.balancePaise
        val sliceCcBefore = db.accounts().getById(3L)!!.balancePaise

        // repairDataHealth() silently heals matchedCpId FK, skips staleCpId, and ignores selfCpId
        val repairSummary = repo.repairDataHealth(today)
        assertEquals(1, repairSummary.cardPaymentsPaired)
        assertEquals(matchedTxId, db.cardPayments().getById(matchedCpId)!!.transactionId)
        assertNull(db.cardPayments().getById(staleCpId)!!.transactionId)
        assertEquals(txCountBefore, db.transactionsList.size)

        // backfillUnpairedCardPayment rejects self-referential card payment
        val selfBackfill = runCatching { repo.backfillUnpairedCardPayment(selfCpId) }
        assertTrue(selfBackfill.isFailure)

        // Deleting staleCpId removes anomaly without changing account balances or inserting a TRANSFER
        val deleted = repo.deleteUnpairedCardPayment(staleCpId)
        assertTrue(deleted)
        assertNull(db.cardPayments().getById(staleCpId))
        assertEquals(txCountBefore, db.transactionsList.size)
        assertEquals(hdfcBefore, db.accounts().getById(1L)!!.balancePaise)
        assertEquals(sliceCcBefore, db.accounts().getById(3L)!!.balancePaise)
        val auditAfterDelete = repo.auditDataHealth(today)
        assertTrue(auditAfterDelete.unpairedCardPayments.isEmpty())

        // 2. Editing a credit-card TRANSFER updates its CardPaymentEntity; changing to non-card deletes it
        val matchedTx = db.transactions().getById(matchedTxId)!!
        repo.updateTransaction(
            matchedTx.copy(
                accountId = 1L,
                amountPaise = 15_000L,
                dateEpochDay = day2,
            )
        )
        val syncedCp = db.cardPayments().getByTransactionId(matchedTxId)!!
        assertEquals(1L, syncedCp.sourceAccountId)
        assertEquals(3L, syncedCp.cardAccountId)
        assertEquals(15_000L, syncedCp.amountPaise)
        assertEquals(day2, syncedCp.dateEpochDay)

        // Change destination to non-card account -> CardPaymentEntity must be deleted
        repo.updateTransaction(
            db.transactions().getById(matchedTxId)!!.copy(
                destinationAccountId = 2L,
            )
        )
        assertNull(db.cardPayments().getByTransactionId(matchedTxId))
    }

    @Test
    fun backupRepositoryRoundTripsSettlementAllocationsAndRestoresLegacyBackups() = runBlocking {
        val db = AuditTestDatabase().apply {
            accountsList.add(AccountEntity(id = 1L, name = "Slice Bank", balancePaise = 100_000L))
            categoriesList.add(CategoryEntity(id = 1L, name = "Food", isIncomeCategory = false))
            transactionsList.add(
                TransactionEntity(
                    id = 10L,
                    dateEpochDay = 20780L,
                    description = "Net Settlement from Alice",
                    amountPaise = 25_000L,
                    categoryId = 0L,
                    accountId = 1L,
                    type = TransactionType.INCOME,
                    isExcludedFromCalculations = true,
                )
            )
            owedList.add(
                OwedEntity(
                    id = 20L,
                    personName = "Alice",
                    amountPaise = 0L,
                    direction = OwedDirection.OWED_TO_ME,
                    originalAmountPaise = 25_000L,
                    repaidAmountPaise = 25_000L,
                )
            )
            settlementAllocationsList.add(
                SettlementAllocationEntity(
                    id = 1L,
                    settlementTransactionId = 10L,
                    owedId = 20L,
                    appliedPaise = 25_000L,
                    personName = "Alice",
                    direction = OwedDirection.OWED_TO_ME,
                    dateEpochDay = 20780L,
                    affectedAccountBalance = true,
                )
            )
        }
        val backupRepo = BackupRepository(db)
        val exportedJson = backupRepo.export()
        assertTrue(exportedJson.contains("\"settlementAllocations\""))

        val restoredDb = AuditTestDatabase()
        BackupRepository(restoredDb).restore(exportedJson)
        assertEquals(1, restoredDb.settlementAllocationsList.size)
        val restoredAlloc = restoredDb.settlementAllocationsList.single()
        assertEquals(10L, restoredAlloc.settlementTransactionId)
        assertEquals(20L, restoredAlloc.owedId)
        assertEquals(25_000L, restoredAlloc.appliedPaise)
        assertTrue(restoredAlloc.affectedAccountBalance)

        // Legacy backup without settlementAllocations key restores cleanly as empty list
        val legacyJson = org.json.JSONObject(exportedJson).apply { remove("settlementAllocations") }.toString()
        val legacyRestoredDb = AuditTestDatabase()
        BackupRepository(legacyRestoredDb).restore(legacyJson)
        assertTrue(legacyRestoredDb.settlementAllocationsList.isEmpty())
        assertEquals(1, legacyRestoredDb.accountsList.size)
        assertEquals(1, legacyRestoredDb.transactionsList.size)
    }

    @Test
    fun selfTransfer_rejectedInFinanceRepositoryAndImportRepository() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)
        val accId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 50_000L))
        val acc2Id = db.accounts().insert(AccountEntity(name = "SBI", balancePaise = 20_000L))

        var addFailed = false
        try {
            repo.addTransaction(
                TransactionEntity(
                    dateEpochDay = 20_780L,
                    description = "Self transfer",
                    amountPaise = 5_000L,
                    categoryId = 0L,
                    accountId = accId,
                    destinationAccountId = accId,
                    type = TransactionType.TRANSFER,
                )
            )
        } catch (_: IllegalArgumentException) {
            addFailed = true
        }
        assertTrue("Expected self-transfer addTransaction to throw IllegalArgumentException", addFailed)

        val validTxId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Valid transfer",
                amountPaise = 5_000L,
                categoryId = 0L,
                accountId = accId,
                destinationAccountId = acc2Id,
                type = TransactionType.TRANSFER,
            )
        )
        val existing = db.transactions().getById(validTxId)!!

        var updateFailed = false
        try {
            repo.updateTransaction(
                existing.copy(
                    description = "Turn into self-transfer",
                    accountId = accId,
                    destinationAccountId = accId,
                    type = TransactionType.TRANSFER,
                )
            )
        } catch (_: IllegalArgumentException) {
            updateFailed = true
        }
        assertTrue("Expected self-transfer updateTransaction to throw IllegalArgumentException", updateFailed)

        val importRepo = ImportRepository(db)
        val accepted = listOf(
            NormalizedTransaction(
                id = "self-1",
                dateEpochDay = 20_780L,
                amountPaise = 1_000L,
                direction = Direction.DEBIT,
                rawNarration = "SELF XFER",
                normalizedMerchant = "Self",
                referenceNumber = null,
                transactionType = ImporterTransactionType.TRANSFER,
                sourceAccountId = accId,
                destinationAccountId = accId,
                sourceFilename = "stmt.pdf",
                parserIdentifier = "hdfc",
                duplicateFingerprint = "fp-self-1",
                status = ImportStatus.NEW,
                reviewStatus = ReviewStatus.ACCEPTED,
            )
        )
        val batch = ImportBatch(
            files = emptyList(),
            accountMappings = mapOf("stmt.pdf" to accId),
            transactions = accepted,
        )
        val importResult = importRepo.commitAcceptedBatch(batch, accepted)
        assertTrue(
            "Expected self-transfer commitAcceptedBatch to fail with IllegalArgumentException, got $importResult",
            importResult.exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun fdMaturity_ignoresExpenseCategoryNamedFdInterest_andUsesIncomeCategory() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)
        val accId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 10_000L))
        val expenseFdInterestId = db.categories().insert(
            CategoryEntity(name = "FD Interest", isIncomeCategory = false)
        )
        val fdId = repo.addFixedDeposit(
            name = "Tax Saver FD",
            linkedAccountId = accId,
            principalPaise = 5_000L,
            interestRateBps = 700,
            startDateEpochDay = 20_400L,
            maturityDateEpochDay = 20_765L,
            maturityAmountPaise = 5_350L,
            isExisting = true,
        )

        val matured = repo.matureFixedDeposit(fdId)
        assertTrue(matured)
        val creditTx = db.transactionsList.single { it.type == TransactionType.INCOME }
        assertNotEquals(expenseFdInterestId, creditTx.categoryId)
        val pickedCat = db.categoriesList.first { it.id == creditTx.categoryId }
        assertTrue("FD maturity category must be an INCOME category", pickedCat.isIncomeCategory)
    }

    @Test
    fun updateCategory_preservesLinkedSettlementAndNonLoanRefundTransactions() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)
        val accId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 10_000L))
        val incomeCatId = db.categories().insert(
            CategoryEntity(name = "Other Income", isIncomeCategory = true, recordAsIncome = true)
        )
        val cat = db.categories().getById(incomeCatId)!!

        val normalIncomeId = db.transactions().insert(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Bonus",
                amountPaise = 5_000L,
                categoryId = incomeCatId,
                accountId = accId,
                type = TransactionType.INCOME,
                recordAsIncome = true,
            )
        )
        val settlementAllocTxId = db.transactions().insert(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Alice settled",
                amountPaise = 1_000L,
                categoryId = incomeCatId,
                accountId = accId,
                type = TransactionType.INCOME,
                recordAsIncome = false,
            )
        )
        val owedId = db.owed().insert(OwedEntity(personName = "Alice", amountPaise = 0L, direction = OwedDirection.OWED_TO_ME))
        db.settlementAllocations().insert(
            SettlementAllocationEntity(
                settlementTransactionId = settlementAllocTxId,
                owedId = owedId,
                appliedPaise = 1_000L,
                personName = "Alice",
                direction = OwedDirection.OWED_TO_ME,
                dateEpochDay = 20_780L,
            )
        )
        val linkedOwedTxId = db.transactions().insert(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Bob settled direct",
                amountPaise = 800L,
                categoryId = incomeCatId,
                accountId = accId,
                type = TransactionType.INCOME,
                recordAsIncome = false,
            )
        )
        db.owed().insert(
            OwedEntity(
                personName = "Bob",
                amountPaise = 0L,
                direction = OwedDirection.OWED_TO_ME,
                linkedTransactionId = linkedOwedTxId,
            )
        )
        val originalExpenseId = db.transactions().insert(
            TransactionEntity(
                dateEpochDay = 20_779L,
                description = "Amazon",
                amountPaise = 2_000L,
                categoryId = 1L,
                accountId = accId,
                type = TransactionType.EXPENSE,
            )
        )
        val refundTxId = db.transactions().insert(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Amazon Refund",
                amountPaise = 2_000L,
                categoryId = incomeCatId,
                accountId = accId,
                type = TransactionType.INCOME,
                originalExpenseId = originalExpenseId,
                isLoanRepayment = false,
                recordAsIncome = false,
            )
        )

        repo.updateCategory(cat.copy(recordAsIncome = false))

        assertFalse(db.transactions().getById(normalIncomeId)!!.recordAsIncome)
        assertFalse(db.transactions().getById(settlementAllocTxId)!!.recordAsIncome)
        assertFalse(db.transactions().getById(linkedOwedTxId)!!.recordAsIncome)
        assertFalse(db.transactions().getById(refundTxId)!!.recordAsIncome)

        // Flip back to true -> settlement & non-loan refund MUST stay false
        repo.updateCategory(cat.copy(recordAsIncome = true))
        assertTrue(db.transactions().getById(normalIncomeId)!!.recordAsIncome)
        assertFalse(db.transactions().getById(settlementAllocTxId)!!.recordAsIncome)
        assertFalse(db.transactions().getById(linkedOwedTxId)!!.recordAsIncome)
        assertFalse(db.transactions().getById(refundTxId)!!.recordAsIncome)
    }

    @Test
    fun dailyBackupSkipIfTodayExists_preservesExistingTodayFile() = runBlocking {
        val db = AuditTestDatabase()
        db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 10_000L))
        val dir = java.nio.file.Files.createTempDirectory("sw-backup-skip-test").toFile()
        try {
            val today = LocalDate.of(2026, 12, 7)
            val file = File(dir, com.spendtrack.app.data.backup.DailyBackupManager.backupFileName(today))
            file.writeText("{\"sentinel\":true}")

            val skipped = com.spendtrack.app.data.backup.DailyBackupManager.performDailyBackup(
                context = null,
                database = db,
                today = today,
                customBackupDir = dir,
                skipIfTodayExists = true,
            )
            assertTrue(skipped.isSuccess)
            assertEquals("{\"sentinel\":true}", file.readText())

            val forced = com.spendtrack.app.data.backup.DailyBackupManager.performDailyBackup(
                context = null,
                database = db,
                today = today,
                customBackupDir = dir,
                skipIfTodayExists = false,
            )
            assertTrue(forced.isSuccess)
            assertTrue(file.readText().contains("\"accounts\""))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun transactionDateFilter_matchesHoistedFormattedDatesAcrossQueries() {
        val tx = TransactionEntity(
            id = 1L,
            dateEpochDay = LocalDate.of(2026, 12, 7).toEpochDay(),
            description = "Grocery Run",
            amountPaise = 42_500L,
            categoryId = 1L,
            accountId = 1L,
            type = TransactionType.EXPENSE,
        )
        assertTrue(com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "07/12/2026"))
        assertTrue(com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "7 Dec 2026"))
        assertFalse(com.spendtrack.app.ui.spending.TransactionDateFilter.matchesTransactionQuery(tx, "08/12/2026"))
    }

    @Test
    fun targetedDaoQueries_supportRenameDeleteGroupDeleteAndRoundOffSettlement() = runBlocking {
        val db = AuditTestDatabase()
        val repo = FinanceRepository(db)
        val accId = db.accounts().insert(AccountEntity(name = "HDFC", balancePaise = 50_000L))
        val catId = db.categories().insert(CategoryEntity(name = "Food", isIncomeCategory = false))
        val aliceId = repo.createPerson("Alice")

        val sharedTxId = repo.addTransaction(
            TransactionEntity(
                dateEpochDay = 20_780L,
                description = "Dinner",
                amountPaise = 2_000L,
                categoryId = catId,
                accountId = accId,
                type = TransactionType.EXPENSE,
                isShared = true,
                mySharePaise = 1_000L,
                sharedWith = "Alice",
            )
        )
        // Rename via targeted getSharedTransactions + getByCompactPersonName
        repo.renamePerson(aliceId, "Alice Cooper")
        assertTrue(db.owedList.all { it.personName == "Alice Cooper" })
        assertTrue(db.transactions().getById(sharedTxId)!!.sharedWith.contains("Alice Cooper"))

        // deletePerson rejects while shared history exists
        var deleteRejected = false
        try {
            repo.deletePerson(aliceId)
        } catch (_: IllegalArgumentException) {
            deleteRejected = true
        }
        assertTrue(deleteRejected)

        // Round-off settlement uses getByCompactPersonName + getEpochDaysByIds + findByNameAndType
        val result = repo.settlePersonWithRoundOff(
            normalizedPersonName = "alice   cooper",
            actualAmountPaise = 800L,
            accountId = accId,
            dateEpochDay = 20_781L,
        )
        assertNotNull(result.cashTransactionId)
        assertNotNull(result.roundOffTransactionId)
        assertNotNull(result.settlementGroupId)

        // Grouped delete uses getBySettlementGroupId
        repo.deleteTransaction(result.cashTransactionId!!, deleteLinkedSettlementGroup = true)
        assertNull(db.transactions().getById(result.cashTransactionId))
        assertNull(db.transactions().getById(result.roundOffTransactionId!!))
    }

    // -------------------------------------------------------------------------
    // Self-Contained In-Memory Database Test Harness
    // -------------------------------------------------------------------------
    private class AuditTestDatabase : SpendTrackDatabase() {
        private val _peopleDao = InMemoryPersonDao()
        val accountsList = mutableListOf<AccountEntity>()
        val categoriesList = mutableListOf<CategoryEntity>()
        val transactionsList = mutableListOf<TransactionEntity>()
        val owedList = mutableListOf<OwedEntity>()
        val settlementAllocationsList = mutableListOf<SettlementAllocationEntity>()
        val cardPaymentsList = mutableListOf<CardPaymentEntity>()
        val fixedDepositsList = mutableListOf<FixedDepositEntity>()
        val recurringOccurrencesList = mutableListOf<RecurringOccurrenceEntity>()
        val importHistoryList = mutableListOf<ImportHistoryEntity>()
        val pendingTransactionsList = mutableListOf<PendingTransactionEntity>()
        val merchantRulesList = mutableListOf<MerchantRuleEntity>()
        val mutedRulesList = mutableListOf<MutedSenderRuleEntity>()

        private val dummyDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "inTransaction", "isOpen" -> true
                "isWriteAheadLoggingEnabled" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase

        private val dummyHelper = Proxy.newProxyInstance(
            SupportSQLiteOpenHelper::class.java.classLoader,
            arrayOf(SupportSQLiteOpenHelper::class.java)
        ) { _, method, _ ->
            if (method.name == "getWritableDatabase" || method.name == "getReadableDatabase") dummyDb else null
        } as SupportSQLiteOpenHelper

        override val openHelper: SupportSQLiteOpenHelper = dummyHelper

        init {
            val directExecutor = Executor { it.run() }
            RoomDatabase::class.java.declaredFields.forEach { f ->
                f.isAccessible = true
                when (f.name) {
                    "mAllowMainThreadQueries", "allowMainThreadQueries" -> runCatching { f.set(this, true) }
                    "mOpenHelper", "openHelper" -> runCatching { f.set(this, dummyHelper) }
                    "internalTransactionExecutor", "mTransactionExecutor", "transactionExecutor" -> runCatching { f.set(this, directExecutor) }
                    "internalQueryExecutor", "mQueryExecutor", "queryExecutor" -> runCatching { f.set(this, directExecutor) }
                }
            }
        }

        private val _accountsDao = object : AccountDao {
            override fun observeAll(): Flow<List<AccountEntity>> = flowOf(accountsList.toList())
            override suspend fun insert(entity: AccountEntity): Long {
                val id = if (entity.id == 0L) (accountsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                accountsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<AccountEntity>) { accountsList.addAll(entities) }
            override suspend fun getById(id: Long): AccountEntity? = accountsList.firstOrNull { it.id == id }
            override suspend fun update(entity: AccountEntity) {
                val idx = accountsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) accountsList[idx] = entity
            }
            override suspend fun delete(entity: AccountEntity) { accountsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { accountsList.clear() }
            override suspend fun transactionCount(accountId: Long): Int = transactionsList.count { it.accountId == accountId || it.destinationAccountId == accountId }
            override suspend fun recurringCount(accountId: Long): Int = 0
        }

        private val _categoriesDao = object : CategoryDao {
            override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(categoriesList.toList())
            override suspend fun count(): Int = categoriesList.size
            override suspend fun insert(entity: CategoryEntity): Long {
                val id = if (entity.id == 0L) (categoriesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                categoriesList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<CategoryEntity>) { categoriesList.addAll(entities) }
            override suspend fun update(entity: CategoryEntity) {
                val idx = categoriesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) categoriesList[idx] = entity
            }
            override suspend fun delete(entity: CategoryEntity) { categoriesList.removeAll { it.id == entity.id } }
            override suspend fun clear() { categoriesList.clear() }
            override suspend fun transactionCount(categoryId: Long): Int = transactionsList.count { it.categoryId == categoryId }
            override suspend fun budgetCount(categoryId: Long): Int = 0
            override suspend fun recurringCount(categoryId: Long): Int = 0
            override suspend fun getById(id: Long): CategoryEntity? = categoriesList.firstOrNull { it.id == id }
            override suspend fun getByName(name: String): CategoryEntity? = categoriesList.firstOrNull { it.name.equals(name, ignoreCase = true) }
            override suspend fun findByNameAndType(name: String, isIncomeCategory: Boolean): CategoryEntity? =
                categoriesList.firstOrNull {
                    it.deletedAt == null && it.name.trim().equals(name.trim(), ignoreCase = true) && it.isIncomeCategory == isIncomeCategory
                }
        }

        private val _transactionsDao = object : TransactionDao {
            override fun observeAll(): Flow<List<TransactionEntity>> = flowOf(transactionsList.toList())
            override suspend fun insert(entity: TransactionEntity): Long {
                val id = if (entity.id == 0L) (transactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                transactionsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<TransactionEntity>) { transactionsList.addAll(entities) }
            override suspend fun update(entity: TransactionEntity) {
                val idx = transactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) transactionsList[idx] = entity
            }
            override suspend fun delete(entity: TransactionEntity) { transactionsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { transactionsList.clear() }
            override suspend fun getById(id: Long): TransactionEntity? = transactionsList.firstOrNull { it.id == id }
            override suspend fun getByOriginalExpenseId(originalExpenseId: Long): List<TransactionEntity> =
                transactionsList.filter { it.originalExpenseId == originalExpenseId }
            override fun observeDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> =
                flowOf(transactionsList.filter { it.dateEpochDay in startEpochDay..endEpochDay })
            override suspend fun getDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
                transactionsList.filter { it.dateEpochDay in startEpochDay..endEpochDay }
            override fun observeRecent(limit: Int): Flow<List<TransactionEntity>> = flowOf(transactionsList.take(limit))
            override suspend fun getBySettlementGroupId(groupId: String): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && it.settlementGroupId == groupId }
            override suspend fun getSharedTransactions(): List<TransactionEntity> =
                transactionsList.filter { it.deletedAt == null && (it.isShared || it.splitDetails.isNotBlank() || it.sharedWith.isNotBlank()) }
            override suspend fun getEpochDaysByIds(ids: List<Long>): List<TransactionEpochDay> =
                transactionsList.filter { it.deletedAt == null && it.id in ids }.map { TransactionEpochDay(it.id, it.dateEpochDay) }
            override suspend fun updateRecordAsIncomeForCategory(categoryId: Long, recordAsIncome: Boolean) {
                val allocTxIds = settlementAllocationsList.filter { it.deletedAt == null }.map { it.settlementTransactionId }.toSet()
                val owedLinkedTxIds = owedList.filter { it.deletedAt == null }.mapNotNull { it.linkedTransactionId }.toSet()
                val updated = transactionsList.map {
                    if (
                        it.categoryId == categoryId &&
                        it.deletedAt == null &&
                        it.id !in allocTxIds &&
                        it.id !in owedLinkedTxIds &&
                        (it.originalExpenseId == null || it.isLoanRepayment)
                    ) {
                        it.copy(recordAsIncome = recordAsIncome)
                    } else {
                        it
                    }
                }
                transactionsList.clear()
                transactionsList.addAll(updated)
            }
        }

        private val _owedDao = object : OwedDao {
            override fun observeAll(): Flow<List<OwedEntity>> = flowOf(owedList.toList())
            override suspend fun insert(entity: OwedEntity): Long {
                if (entity.linkedTransactionId != null && owedList.any { it.linkedTransactionId == entity.linkedTransactionId }) {
                    throw IllegalStateException("UNIQUE constraint failed: owed.linkedTransactionId")
                }
                val id = if (entity.id == 0L) (owedList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                owedList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<OwedEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: OwedEntity) {
                val idx = owedList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) owedList[idx] = entity
            }
            override suspend fun delete(entity: OwedEntity) { owedList.removeAll { it.id == entity.id } }
            override suspend fun clear() { owedList.clear() }
            override suspend fun deleteForTransaction(transactionId: Long) { owedList.removeAll { it.sourceTransactionId == transactionId } }
            override suspend fun getById(id: Long): OwedEntity? = owedList.firstOrNull { it.id == id }
            override suspend fun getBySourceTransactionId(transactionId: Long): List<OwedEntity> = owedList.filter { it.sourceTransactionId == transactionId }
            override suspend fun getByPerson(personName: String): List<OwedEntity> = owedList.filter { it.personName.equals(personName, ignoreCase = true) }
            override suspend fun getAll(): List<OwedEntity> = owedList.filter { it.deletedAt == null }
            override suspend fun getByCompactPersonName(compactName: String): List<OwedEntity> =
                owedList.filter { it.deletedAt == null && it.personName.replace(" ", "").lowercase() == compactName }
            override suspend fun getByLinkedTransactionId(transactionId: Long): OwedEntity? = owedList.firstOrNull { it.linkedTransactionId == transactionId }
            override suspend fun deleteByLinkedTransactionId(transactionId: Long) { owedList.removeAll { it.linkedTransactionId == transactionId } }
            override suspend fun getAllLinkedTransactionIds(): List<Long> = owedList.mapNotNull { it.linkedTransactionId }
        }

        private val _settlementAllocationsDao = object : SettlementAllocationDao {
            override fun observeAll(): Flow<List<SettlementAllocationEntity>> = flowOf(settlementAllocationsList.toList())
            override suspend fun getAll(): List<SettlementAllocationEntity> = settlementAllocationsList.toList()
            override suspend fun getByTransactionId(transactionId: Long): List<SettlementAllocationEntity> =
                settlementAllocationsList.filter { it.settlementTransactionId == transactionId }
            override suspend fun getByOwedId(owedId: Long): List<SettlementAllocationEntity> =
                settlementAllocationsList.filter { it.owedId == owedId }
            override suspend fun getAllLinkedTransactionIds(): List<Long> =
                settlementAllocationsList.map { it.settlementTransactionId }.distinct()
            override suspend fun insert(entity: SettlementAllocationEntity): Long {
                val id = if (entity.id == 0L) (settlementAllocationsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                settlementAllocationsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<SettlementAllocationEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: SettlementAllocationEntity) {
                val idx = settlementAllocationsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) settlementAllocationsList[idx] = entity
            }
            override suspend fun delete(entity: SettlementAllocationEntity) {
                settlementAllocationsList.removeAll { it.id == entity.id }
            }
            override suspend fun deleteByTransactionId(transactionId: Long) {
                settlementAllocationsList.removeAll { it.settlementTransactionId == transactionId }
            }
            override suspend fun deleteByOwedId(owedId: Long) {
                settlementAllocationsList.removeAll { it.owedId == owedId }
            }
            override suspend fun clear() { settlementAllocationsList.clear() }
        }

        private val _cardPaymentsDao = object : CardPaymentDao {
            override fun observeAll(): Flow<List<CardPaymentEntity>> = flowOf(cardPaymentsList.toList())
            override suspend fun insert(entity: CardPaymentEntity): Long {
                val id = if (entity.id == 0L) (cardPaymentsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                cardPaymentsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<CardPaymentEntity>) { cardPaymentsList.addAll(entities) }
            override suspend fun update(entity: CardPaymentEntity) {
                val idx = cardPaymentsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) cardPaymentsList[idx] = entity
            }
            override suspend fun delete(entity: CardPaymentEntity) {
                cardPaymentsList.removeAll { it.id == entity.id }
            }
            override suspend fun getById(id: Long): CardPaymentEntity? =
                cardPaymentsList.firstOrNull { it.id == id }
            override suspend fun getByTransactionId(transactionId: Long): CardPaymentEntity? =
                cardPaymentsList.firstOrNull { it.transactionId == transactionId }
            override suspend fun deleteById(id: Long): Int =
                if (cardPaymentsList.removeAll { it.id == id }) 1 else 0
            override suspend fun deleteByTransactionId(transactionId: Long) {
                cardPaymentsList.removeAll { it.transactionId == transactionId }
            }
            override suspend fun deleteMatching(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) {
                cardPaymentsList.removeAll { it.cardAccountId == cardId && it.sourceAccountId == sourceId && it.amountPaise == amountPaise && it.dateEpochDay == dateEpochDay }
            }
            override suspend fun clear() { cardPaymentsList.clear() }
        }

        private val _fixedDepositsDao = object : FixedDepositDao {
            override fun observeAll(): Flow<List<FixedDepositEntity>> = flowOf(fixedDepositsList.filter { it.deletedAt == null })
            override suspend fun getById(id: Long): FixedDepositEntity? = fixedDepositsList.firstOrNull { it.id == id && it.deletedAt == null }
            override suspend fun getDueActiveDeposits(todayEpochDay: Long): List<FixedDepositEntity> =
                fixedDepositsList.filter { it.deletedAt == null && it.status == FixedDepositStatus.ACTIVE && it.maturityDateEpochDay <= todayEpochDay }
            override suspend fun activeCountForAccount(accountId: Long): Int =
                fixedDepositsList.count { it.deletedAt == null && it.linkedAccountId == accountId && it.status == FixedDepositStatus.ACTIVE }
            override suspend fun insert(entity: FixedDepositEntity): Long {
                val id = if (entity.id == 0L) (fixedDepositsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                fixedDepositsList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<FixedDepositEntity>) { entities.forEach { insert(it) } }
            override suspend fun update(entity: FixedDepositEntity) {
                val idx = fixedDepositsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) fixedDepositsList[idx] = entity
            }
            override suspend fun delete(entity: FixedDepositEntity) { fixedDepositsList.removeAll { it.id == entity.id } }
            override suspend fun clear() { fixedDepositsList.clear() }
        }

        private val _recurringOccurrencesDao = object : RecurringOccurrenceDao {
            override suspend fun hasOccurrence(scheduleId: Long, occurrenceEpochDay: Long): Boolean =
                recurringOccurrencesList.any { it.scheduleId == scheduleId && it.occurrenceEpochDay == occurrenceEpochDay }
            override suspend fun insert(entity: RecurringOccurrenceEntity): Long {
                val id = if (entity.id == 0L) (recurringOccurrencesList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                recurringOccurrencesList.add(entity.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<RecurringOccurrenceEntity>) { recurringOccurrencesList.addAll(entities) }
            override suspend fun update(entity: RecurringOccurrenceEntity) {
                val idx = recurringOccurrencesList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) recurringOccurrencesList[idx] = entity
            }
            override suspend fun delete(entity: RecurringOccurrenceEntity) {
                recurringOccurrencesList.removeAll { it.id == entity.id }
            }
            override suspend fun forSchedule(scheduleId: Long): List<RecurringOccurrenceEntity> =
                recurringOccurrencesList.filter { it.scheduleId == scheduleId }
            override suspend fun getAll(): List<RecurringOccurrenceEntity> = recurringOccurrencesList.toList()
            override suspend fun getByTransactionId(transactionId: Long): List<RecurringOccurrenceEntity> =
                recurringOccurrencesList.filter { it.transactionId == transactionId }
            override suspend fun deleteByTransactionId(transactionId: Long) {
                recurringOccurrencesList.removeAll { it.transactionId == transactionId }
            }
            override suspend fun deleteForSchedule(scheduleId: Long) {
                recurringOccurrencesList.removeAll { it.scheduleId == scheduleId }
            }
            override suspend fun clear() { recurringOccurrencesList.clear() }
        }

        private val _importHistoryDao = object : ImportHistoryDao {
            override suspend fun insert(history: ImportHistoryEntity): Long {
                val id = if (history.id == 0L) (importHistoryList.maxOfOrNull { it.id } ?: 0L) + 1L else history.id
                importHistoryList.add(history.copy(id = id))
                return id
            }
            override suspend fun insertAll(entities: List<ImportHistoryEntity>) { importHistoryList.addAll(entities) }
            override suspend fun getAll(): List<ImportHistoryEntity> = importHistoryList.toList()
            override suspend fun getByFileHash(hash: String): ImportHistoryEntity? = importHistoryList.firstOrNull { it.fileHash == hash }
            override suspend fun clear() { importHistoryList.clear() }
        }

        private val _pendingDao = object : PendingTransactionDao {
            private val flow = MutableStateFlow<List<PendingTransactionEntity>>(emptyList())
            private fun sync() { flow.value = pendingTransactionsList.toList() }
            override fun observeByStatus(status: PendingTransactionStatus): Flow<List<PendingTransactionEntity>> = flow.map { it.filter { e -> e.status == status } }
            override fun observeAll(): Flow<List<PendingTransactionEntity>> = flow
            override fun observePendingCount(): Flow<Int> = flow.map { it.count { e -> e.status == PendingTransactionStatus.PENDING } }
            override suspend fun getById(id: Long): PendingTransactionEntity? = pendingTransactionsList.firstOrNull { it.id == id }
            override suspend fun findByUtr(utrOrRef: String): PendingTransactionEntity? =
                pendingTransactionsList.firstOrNull { it.utrOrRef?.equals(utrOrRef, ignoreCase = true) == true && (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) }
            override suspend fun findByReferenceInWindow(amountPaise: Long, upiReference: String, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { it.amountPaise == amountPaise && it.postedAt in minPostedAt..maxPostedAt && (it.upiReference?.equals(upiReference, ignoreCase = true) == true || it.utrOrRef?.equals(upiReference, ignoreCase = true) == true) }
            override suspend fun findCandidatesInWindow(amountPaise: Long, type: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) && it.amountPaise == amountPaise && it.type == type && it.postedAt in minPostedAt..maxPostedAt }
            override suspend fun findFusionCandidatesInWindow(amountPaise: Long, type: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { it.amountPaise == amountPaise && it.type == type && it.postedAt in minPostedAt..maxPostedAt }
            override suspend fun findOppositeLegTransferCandidates(amountPaise: Long, oppositeType: TransactionType, minPostedAt: Long, maxPostedAt: Long): List<PendingTransactionEntity> =
                pendingTransactionsList.filter { (it.status == PendingTransactionStatus.PENDING || it.status == PendingTransactionStatus.APPROVED) && it.amountPaise == amountPaise && it.postedAt in minPostedAt..maxPostedAt && (it.type == oppositeType || it.type == TransactionType.TRANSFER) }
            override suspend fun findExactSnapshots(sourcePackage: String, postedAt: Long): List<PendingTransactionEntity> = emptyList()
            override suspend fun insert(entity: PendingTransactionEntity): Long {
                val id = if (entity.id == 0L) (pendingTransactionsList.maxOfOrNull { it.id } ?: 0L) + 1L else entity.id
                pendingTransactionsList.add(entity.copy(id = id))
                sync()
                return id
            }
            override suspend fun insertAll(entities: List<PendingTransactionEntity>) { pendingTransactionsList.addAll(entities); sync() }
            override suspend fun update(entity: PendingTransactionEntity) {
                val idx = pendingTransactionsList.indexOfFirst { it.id == entity.id }
                if (idx >= 0) pendingTransactionsList[idx] = entity
                sync()
            }
            override suspend fun clear() { pendingTransactionsList.clear(); sync() }
        }

        private val _merchantRulesDao = object : MerchantRuleDao {
            override fun observeAll(): Flow<List<MerchantRuleEntity>> = flowOf(merchantRulesList.toList())
            override suspend fun getByMerchant(normalizedMerchant: String): MerchantRuleEntity? = merchantRulesList.firstOrNull { it.normalizedMerchant == normalizedMerchant }
            override suspend fun upsert(rule: MerchantRuleEntity) { merchantRulesList.removeAll { it.normalizedMerchant == rule.normalizedMerchant }; merchantRulesList.add(rule) }
            override suspend fun insertAll(rules: List<MerchantRuleEntity>) { merchantRulesList.addAll(rules) }
            override suspend fun delete(rule: MerchantRuleEntity) { merchantRulesList.remove(rule) }
            override suspend fun clear() { merchantRulesList.clear() }
        }

        private val _mutedDao = object : MutedSenderRuleDao {
            override fun observeAll(): Flow<List<MutedSenderRuleEntity>> = flowOf(mutedRulesList.toList())
            override suspend fun getAll(): List<MutedSenderRuleEntity> = mutedRulesList.toList()
            override suspend fun insert(rule: MutedSenderRuleEntity): Long = 1L
            override suspend fun insertAll(rules: List<MutedSenderRuleEntity>) { mutedRulesList.addAll(rules) }
            override suspend fun deleteById(id: Long) { mutedRulesList.removeAll { it.id == id } }
            override suspend fun clear() { mutedRulesList.clear() }
        }

        @Suppress("UNCHECKED_CAST")
        private inline fun <reified DAO : Any> emptyDao(): DAO =
            Proxy.newProxyInstance(DAO::class.java.classLoader, arrayOf(DAO::class.java)) { _, method, _ ->
                when (method.name) {
                    "observeAll", "observeRecent" -> flowOf(emptyList<Any>())
                    "getAll", "getRecent", "forMonth", "getDueActiveDeposits", "getDueSchedules", "forSchedule",
                    "getBySettlementGroupId", "getSharedTransactions", "getEpochDaysByIds", "getByCompactPersonName", "getSharedSchedules" -> emptyList<Any>()
                    "count", "transactionCount", "budgetCount", "recurringCount", "activeCountForAccount", "activeCount" -> 0
                    "hasOccurrence" -> false
                    else -> null
                }
            } as DAO

        override fun accounts(): AccountDao = _accountsDao
        override fun categories(): CategoryDao = _categoriesDao
        override fun transactions(): TransactionDao = _transactionsDao
        override fun budgets(): BudgetDao = emptyDao()
        override fun loans(): LoanDao = emptyDao()
        override fun owed(): OwedDao = _owedDao
        override fun settlementAllocations(): SettlementAllocationDao = _settlementAllocationsDao
        override fun cardPayments(): CardPaymentDao = _cardPaymentsDao
        override fun fixedDeposits(): FixedDepositDao = _fixedDepositsDao
        override fun recurringTransactions(): RecurringTransactionDao = emptyDao()
        override fun recurringOccurrences(): RecurringOccurrenceDao = _recurringOccurrencesDao
        override fun importHistory(): ImportHistoryDao = _importHistoryDao
        override fun people(): PersonDao = _peopleDao
        override fun pendingTransactions(): PendingTransactionDao = _pendingDao
        override fun merchantRules(): MerchantRuleDao = _merchantRulesDao
        override fun mutedSenderRules(): MutedSenderRuleDao = _mutedDao
        override fun listenerEventLogs(): ListenerEventLogDao = emptyDao()
        override fun syncMetadata(): com.spendtrack.app.sync.SyncMetadataDao = emptyDao()
        override fun syncQueries(): com.spendtrack.app.sync.SyncQueryDao = emptyDao()

        override fun inTransaction(): Boolean = true
        override val isOpen: Boolean = true
        @Deprecated("Deprecated in RoomDatabase")
        override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = dummyHelper
        override fun createInvalidationTracker(): InvalidationTracker =
            InvalidationTracker(this, emptyMap(), emptyMap(), "accounts", "transactions", "owed", "settlement_allocations", "people")
        @Deprecated("Deprecated in RoomDatabase")
        override fun clearAllTables() {}
    }
}
