# Changelog

All notable changes to **SpendWise** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [3.1.0-dev.12] - 2026-12-19

> Phase 4.3B Batch 7 (hoist `AmountRangeDraftState` out of `ModalBottomSheet` so invalid crossed-bounds drafts survive configuration/state restoration) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Hoisted `AmountRangeDraftState` (`rememberSaveable`) from `SpendingFiltersSheetContent` inside `ModalBottomSheet`'s dialog window to `SpendingScreen`, preventing invalid amount-range drafts and inline validation messages from being lost on state restoration (`SpendingScreenUiTest#a5_filterSheet_retainsOpenSheetAndInvalidDraftAcrossStateRestoration`).
- Toggled off `FilterAccount_NonCash` directly in `SpendingScreenUiTest#nonCashProvenanceAndOverflowUnavailable_propagateThroughRowsViewerAndDonut` (single-chip state intentionally hides `"Clear all"`).

## [3.1.0-dev.11] - 2026-12-19

> Phase 4.3B Batch 6 (physical Vivo 1917 `366703f1` qualification fixes for shared-expense edit preservation, active DB settlement-link preview, save double-submit guard, settle-up re-review button label, duplicate wallet review label, `#96` widget clipping/truncation, and `AutoboxingStateCreation` lint hint) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Added `inferInitialSplitDetails` so legacy/repository shared expenses stored with asymmetric `mySharePaise` and blank `splitDetails` open as `SplitMethod.CUSTOM` with preserved participant shares instead of silently resetting owed debt to an equal split (`RoomEditorTest#ir04_openSharedExpenseEditorSyncsParticipantsOnExternalRename`).
- Kept `isDbSettlementLinkActive` true when `initialLinkPersonId` matches the active `dbLinkedPerson?.id`, preventing existing mixed-direction settlements from rendering as unlinked previews (`AddEditTransactionUiTest#settlementLink_mixedDirectionAndUnavailable_renderExactRemainingAndBlockSave`).
- Kept `AddTransactionScreen` `isSubmitting` latched on `Result.success` so synchronous saves cannot be double-submitted before navigation pops the screen, while still resetting on failure or active cancellation (`AddEditTransactionUiTest#expenseCreation_validatesZeroAmount_andGuardsDoubleSubmit`).
- Guarded `SettleBalanceBottomSheet`'s `"Confirm & Round off"` label behind `!requiresReReview` so an unreviewed external direction reversal keeps `"Confirm (...)"` disabled behind the re-review banner, and replaced `mutableStateOf(0)` with `mutableIntStateOf(0)` for `retryStateRevision` to clear the `AutoboxingStateCreation` lint hint (`LedgerFlowUiTest`).
- Removed duplicate `"Review wallet"` text from `SpendingTransactionComponents` `metadataLine` when the `"Review wallet"` pill badge is rendered (`SpendingScreenUiTest#nonCashProvenanceAndOverflowUnavailable_propagateThroughRowsViewerAndDonut`).
- Tightened compact `ReviewDraftsWidget` vertical padding/gaps at `fontScale > 1.15f` and fitted card label/amount font sizes using `estimateWidgetTextWidthEm` + `fitWidgetLabelSp` so neither `₹50` vertical clipping (`#96`) nor `"Paid ₹•••• to Bob"` ellipsis truncation occurs on `220×112dp` / `300×164dp` widgets.
- Aligned `SpendingScreenUiTest.a5_filterSheet_retainsOpenSheetAndInvalidDraftAcrossStateRestoration` with `hasAnyAncestor(hasTestTag(...)) and hasSetTextAction()` and scrolled `SpendingLazyColumn` before asserting off-fold round-off cards in `PrivacyMaskingUiTest`.

## [3.1.0-dev.10] - 2026-12-19

> Phase 4.3B Batch 5 (`F14` atomic Dashboard Room snapshots, `F08` / `R9` Spending linked-person token & delete target guard, and async stale-row test contract alignment) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Added `DashboardAtomicSnapshot` backed by `Room.invalidationTracker.createFlow` + single `database.withTransaction` reads (`BudgetDao.getAll`, `LoanDao.getAll`, `PendingTransactionDao.getPendingCount`; Room schema 29 unchanged) so `DashboardViewModel` and `Overlay.NET_WORTH_BREAKDOWN` never combine mixed table commits or recalculate from separate `FinanceViewModel` streams (`F14`).
- Added optional `expectedRevision` matching and `isAtomicSnapshot` signaling on `DashboardUiState.Ready` (`F14`).
- Tokenized `SpendingScreen`'s async `linkedSettlementByTxId` calculation with a generation token, guarded viewer Edit/Delete and open delete confirmation against stale generations, read errors, or same-ID transaction replacements (`F08`), and updated `SpendingScreenUiTest.a5_largeDataset_guardsStaleActions_handlesReadRetry_andSupportsABASwitch` to assert stale cards are withheld while updating (`R9`).

## [3.1.0-dev.9] - 2026-12-19

> Phase 4.3B Batch 4 (`F01`, `F09` / `R8`, `F17` hidden period search counts, `ReadRecovery` factory/pending-retry fixes, overlay hydration gates, and widget masking/refresh ordering) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Security
- Threaded `amountsHidden` into `buildSpendingPeriodOptions` / `buildSpendingPeriodOptionsCancellable` and blocked malformed raw `splitDetails` fallback search while hidden so numeric queries cannot leak hidden counts through the period sheet or accessibility text (`F01`).
- Cleared unedited prefilled settlement amounts when Hide Amounts switches on and masked unedited settlement confirmation/round-off preview text (`F01`).
- Extended currency-masking regexes for Unicode whitespace (`\u00A0`, `\u202F`), sign-after-symbol (`₹-123.45`, `₹+42`), >2 decimal digits (`₹1.234`), embedded tokens inside generated person suffixes, and widget foreign-currency labels (`INR`, `Rs.`, `USD`, `$`) without altering stored text or ordinary notes (`F17`).

### Fixed
- Synchronized `UserProfilePreferences.setAmountsHidden` / `isAmountsHidden` with a monotonic `privacyGeneration` counter (also bumped on `BiometricPreferences.setEnabled`), made `loadReviewDrafts` fail closed to masked/locked if privacy or lock state changes mid-query, and serialized `SpendTrackWidgetUpdater` refreshes with a `Mutex`, monotonic generation key, and per-widget error isolation (`F17`).
- Wrapped `ResilientReadStream` `sourceFactory()` inside `flow { emitAll(...) }` so synchronous throws transition to `ERROR` with `retry() == true`, kept `_errorMessage` set while a retry is in flight until fresh data emits, moved `DashboardViewModel` `retrying`/`hasLoadedOnce` updates after `buildReadyState` succeeds, and gated `EDIT_TRANSACTION` and `PERSON_LEDGER_DETAIL` on required account/people snapshots and read errors (`F09`, `R8`).

## [3.1.0-dev.8] - 2026-12-19

> Phase 4.3B Batch 3 (`F15` / `R3`, `R4`, `F16` / `R5` confirmation re-review isolation, lost-acknowledgement retry identity, strict card deep-link binding, and rename + share redistribution conflict detection) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Preserved unrelated warnings in `SettleBalanceBottomSheet`, `LoanRepaymentDialog`, and `CardPaymentScreen` when switching an account, transaction link, or card selector instead of copying live state over `acknowledgedContext` / `acknowledgedBalances`, and stopped `CardPaymentScreen` from substituting another card or transferring `initialAmountPaise` when `initialCardId` is absent (`F15`, `R3`).
- Keyed `SettlementRetryTokenCache` on immutable `SettlementIntentKey` instead of mutable account/pending balances, added `rememberSaveable` state persistence (`saveState`/`restoreState` with `verify()`) across Activity recreation, refused silent payload changes while a previous attempt is uncertain (`SettlementPendingAttemptBanner` + explicit `"Discard Unconfirmed Attempt"`), and kept intentional post-success equal-value receipts distinct (`F15`, `R4`).
- Detected external same-total share redistributions occurring concurrently with a proven `PersonEntity.id` rename in `reconcileExternalParticipantUpdate` instead of silently advancing the saved baseline (`F16`, `R5`).

## [3.1.0-dev.7] - 2026-12-19

> Phase 4.3B Batch 2 (`F04` / `R6`, `F02` / `R7` historical overflow propagation, `Long.MIN_VALUE` formatting safety, and paired-group cash allocation reconciliation) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Propagated `historicalAccountsNeedsReview` and `snapshotAccountsNeedsReview` from `DashboardViewModel` into `NetWorthCalculator.calculate` so unrepresentable past-month balances produce explicit `needsReview` / `Unavailable` instead of trusted zero (`F04`, `R6`).
- Added exact `BigInteger` fallback inside `NetWorthCalculator.reconstructHistoricalAccountsChecked` when intermediate `Long` deltas overflow, preserving exact representable results on cancellation and failing closed only when final balances exceed `Long` bounds (`F04`).
- Fixed `kotlin.math.abs(Long.MIN_VALUE)` corruption in `CurrencyFormatter.formatIndianMoney`, `formatIndianWholeRupees`, and `SpendingTransactionComponents` via `formatIndianMoneyMagnitude` (`F04`).
- Reconciled paired round-off cash-leg allocations (`txAllocSigned - origCarrySigned`) against `tx.amountPaise` (under-roundoff / write-off) and `origPending` (overpayment round-off) in `SettlementLinkPreviewCalculator` for both income and expense directions (`F02`, `R7`).

## [3.1.0-dev.6] - 2026-12-19

> Queue A batch A8 (`F10`, `F12`, `F19` version parser overflow fix, release-documentation reconciliation, and integrated build/lint verification) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Rejected explicitly supplied out-of-range patch numbers in `SemanticVersion.parse` (`AppVersionChecker.kt`) instead of coercing overflow to `0`, returning `UnableToCheck` for unrepresentable tags (`F19`, `#91`).
- Separated the latest published production release (`v3.0.2` / `SpendWise.v3.0.2.apk`) from the unreleased `develop` checkpoint (`3.1.0-dev.6`, `versionCode = 28`) in `README.md` and fixed the repository issue-tracker link (`F12`, `#95`).

## [3.1.0-dev.5] - 2026-12-19

> Queue A batch A7 (`F13`, `F17` widget compact-scale fit and Hide Amounts policy propagation) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Added `fitWidgetLabelSp` in `WidgetComponents` and applied font-scale-aware sizing inside compact `ReviewDraftsWidget` badge (`60dp` cookie) and `QuickActionsWidget` tiles (`40dp` cell) so `"To review"` and `"Expense"` fit on one line without ellipsis at 1.0×, 1.3×, and 2.0× while preserving full widget geometry and all `WidgetLayoutTest` assertions (`F13`, `#96`).
- Propagated app-wide Hide Amounts privacy masking to `ReviewDraftsUiState` (checked before and after DB query alongside biometric lock), `ReviewDraftsWidget` (redacting amount to `₹••••`, masking embedded amounts in merchant labels, and setting `"Amount hidden"` accessibility description), and `UserProfilePreferences.setAmountsHidden` via `SpendTrackWidgetUpdater.requestRefreshAsync` so stale `RemoteViews` refresh immediately (`F17`, `#101`).

## [3.1.0-dev.4] - 2026-12-19

> Queue A batch A5 (`F08`, `F09`, `F14` coherent generation state, bounded read-failure retry, hydration-safe overlays, draft restoration, and hidden/outgoing layer isolation) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Keyed Spending async derivations and period options to an O(1) generation token with lightweight off-main placeholders (`computingSpendingPresentation`) and cancellation checks across `buildSpendingWalletEffects`, category filtering, sorting, date grouping, and period aggregation; disabled stale row/donut interactions and suppressed stale monetary totals while recalculating (`F08`).
- Added `ResilientReadStream` with generic sanitized error copy and coalesced idempotent retry across `FinanceViewModel` streams and `DashboardViewModel` (`DashboardUiState.Error`), wired retry UI on Dashboard, Spending, and secondary overlays, and guarded `EDIT_TRANSACTION`, `EDIT_ACCOUNT`, `EDIT_LOAN`, and `PERSON_LEDGER_DETAIL` against premature dismissal during hydration or read errors (`F09`).
- Preserved open Spending filter/period/custom-range sheets and uncommitted invalid amount-range drafts across recreation (`rememberSaveable` + `lastExternalRange`), isolated hidden, locked, and outgoing animated layers from pointer/focus/semantics input with focus clearing on foreground transitions, and required coherent matching source snapshots in `Overlay.NET_WORTH_BREAKDOWN` without `orEmpty()` partial mixing (`F14`).

## [3.1.0-dev.3] - 2026-12-19

> Queue A batch A4 (`F02`, `F03`, `F04` displayed calculation reconciliation, allocation wallet-effect provenance, and checked-arithmetic overflow safety) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Added `SettlementLinkPreviewCalculator` to reconstruct signed pre-edit counterparty positions and net settlement effects across mixed-direction obligations, current and legacy carries, later repayments, and paired group waivers/round-offs counted once, blocking saves with an `Unavailable` review state when linked obligation history is missing or inconsistent (`F02`).
- Threaded the immutable `WalletEffect` map across `SpendingFilterState`, `TransactionDateFilter`, `SpendingTransactionComponents`, `SpendingScreen`, and `SpendTrackApp` so non-cash filtering, search (`"Non-cash"` vs `"Review wallet"`), counts, period options, transaction rows, and viewer details follow authoritative allocation provenance without misclassifying `AMBIGUOUS` links as non-cash or stripping source account associations (`F03`).
- Introduced `CheckedMoney` checked-arithmetic helpers and propagated explicit `Unavailable` / `needsReview` states (and suppressed invalid trends/actions) through `PersonalLedgerCalculator`, `NetWorthCalculator`, `NetWorthBreakdownScreen`, `DashboardViewModel`, `DashboardScreen`, `SavingsCalculator`, `SpendingChartsCalculator`, `FinanceCharts`, `SpendingAnalyticsCard`, `SpendingFilterState`, `SpendingTransactionComponents`, and `SpendingPeriodBottomSheet` (`F04`).

## [3.1.0-dev.2] - 2026-12-19

> Queue A batch A3 (`F15`, `F16` open-form and confirmation presentation protection) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Fixed
- Bound settlement, loan repayment, and card-payment confirmation sheets by stable `AccountEntity.id` instead of list index so account reordering never substitutes accounts and account removal blocks confirmation cleanly (`F15`).
- Added explicit re-review banners (`SettlementReReviewBanner` and card/loan equivalents) when settlement direction reverses, pending balances or account balances refresh, or target entries disappear, and kept sheets/editors open on interruption or refusal while reusing one idempotent `SettlementCommand.syncId` per reviewed submission (`F15`).
- Protected dirty unequal custom shares in `AddTransactionScreen` across external updates using `SplitSyncController` and `reconcileExternalParticipantUpdate`, preserving edits across proven `PersonEntity.id` renames while raising non-destructive conflict prompts (`SplitConflictBanner`) on unproven 1-out/1-in replacements or external share edits (`F16`).

## [3.1.0-dev.1] - 2026-12-18

> Queue A batch A2 (`F01` privacy disclosure remediation) on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Security
- Closed passive monetary disclosures under Hide Amounts (`F01`) across generated round-off and zero-cash write-off descriptions, transaction cards/viewers/ledger history, paired-transaction delete confirmation copy, Spending custom amount-range filter chips and accessibility actions/slider state, Spending numeric search probing, statement import previews and interest-mismatch labels, and empty Custom card-payment placeholders without mutating stored database records.

## [3.1.0-dev] - 2026-12-18

> Pre-release development integration checkpoint on `develop` (`production` remains unchanged at `3.0.2` / `17`).

### Added
- Consolidated the complete Phase 3.7 Material 3 Expressive UI/UX and performance refinement series from `ui/refinement` (`b95f1ff`) into `develop`, including Connected Bands account/card shells, Redesigned Spending & Filters, Ledger Material 3 Expressive carousel hero, Settings simplification, global financial privacy masking, persistent navigation, subtle motion, nested carousel gesture isolation, Dashboard scroll reversal fixes, in-app GitHub release version checker, and the 51-test UI/performance parity JVM suite plus Android instrumentation suites.

### Changed
- Reconciled semantic integration conflicts across `PersonalLedgerCalculator`, `FinanceViewModel`, `SpendTrackApp`, `NetWorthCalculator`, `LedgerComponents`, `LedgerAndLoansScreens`, `AddTransactionScreen`, `CategoryBreakdownDonutUiTest`, and UI instrumentation suites so financial invariants take precedence while preserving all accepted UI and performance optimisations.
- Bumped pre-release development version metadata from `3.0.6` (`versionCode = 21`) to `3.1.0-dev` (`versionCode = 22`) while keeping `cloudTest` (`com.spendtrack.app.cloud`, `spendwise_cloud.db`), Room schema `29`, portable backup `v1`, and release signing configuration unchanged.

### Fixed
- Retained all existing financial safety engineering (`TEST-01`–`TEST-04`, `FIN-01` settlement confirmation identity, `FIN-02` wallet provenance, `FIN-26` overpayment carry-forward corrections, and `FIN-03` partial implementation + open identity regressions).

## [3.0.6] - 2026-12-15

### Fixed
- Renaming a person in Personal Ledger now atomically propagates across linked settlement allocations alongside people, obligations, shared transaction splits, and shared recurring schedules while keeping wallet balances, obligation principals, repaid totals, and settlement identities intact.
- Live settlement linking, receipt editing, transaction editor display, Personal Ledger consolidation, and historical Net Worth reconstruction resolve linked obligation identities (`owedId`) before copied allocation display names, and open transaction editors sync participant lists on external renames while guarding against stale shared-expense overwrites.
- Ambiguous renames that collide with existing counterparty records across people, obligations, allocations, or shared expenses/schedules—or that encounter pre-existing divergent historical allocations—are explicitly rejected without merging counterparties or silently rewriting historical records.

## [3.0.5] - 2026-12-15

### Fixed
- Restored allocation-before-obligation write ordering inside `SettlementLedgerManager.applyPlan` so settlement confirmation and linking record allocations before updating obligation balances within the same atomic Room transaction.

## [3.0.4] - 2026-12-14

### Fixed
- Net Settlement counts verified legacy overpayments in the correct direction and applies payments to the outstanding balances. It blocks unsupported wallet changes and asks you to reverse dependent settlements before changing an overpayment.

## [3.0.3] - 2026-12-14

### Fixed
- Linking, editing or reversing a settlement now preserves whether the original payment changed the wallet. Excluded non-cash receipts no longer create a debit in balance history or on deletion. SpendWise refuses changes when the wallet effect cannot be verified.

## Unreleased development build 3.0.2 (17) - 2026-12-14

### Fixed
- Equal settlement payments now post separately. Retrying a confirmation no longer changes the wallet or allocations twice, or recreates a reversed payment.

## [3.0.2] - 2026-12-15

### Changed
- Moved Expense and Income into the Category Breakdown header and removed the rows beneath the donut so filters and transactions appear higher on the Spending screen.
- The donut shows the total and period by default. Tap a slice to see the category, amount and percentage. Tap it again or tap the centre to return to the total.
- Long-press the donut to inspect small categories, or use the next and previous category actions with TalkBack.

## [3.0.1] - 2026-12-11

### Fixed
- Centered the Review Drafts count above a softer cookie badge, filled the remaining space with the draft card, and gave the amount stronger emphasis.
- Made Quick Actions tiles fill equal cells with consistent spacing and refined the widget shapes and light and dark colors.

## [3.0.0] - 2026-12-11

### Breaking Changes
- Retired the Overview, Quick Actions, Quick Capture, All Cards Limit Gauge, and Credit Card Limit Gauge widgets. Add their replacements from the Android widget picker after upgrading.

### Added
- Added two Material 3 Expressive home-screen widgets with responsive layouts and light and dark palettes.
- Review Drafts shows the pending count and links directly to the latest draft. Quick Actions opens Expense, Income, Transfer, and Owed forms in one tap.

## [2.6.3] - 2026-12-10

### Fixed
- Restored Android 16 Live Updates promotion requests and made Auto fall back to HyperOS Focus when the Android notification or channel is ineligible.
- Corrected HyperOS Focus timeout units and reopen values, validated payload resources before attaching them, and used foreground broadcasts for Focus actions.
- Made Live Updates diagnostics show the attempted engine, fallback reason, and observed Android promotion state. Notification settings now open the relevant channel directly when supported.

## [2.6.2] - 2026-12-10

### Changed
- Moved Indian currency formatting, Personal Ledger calculations, and settlement matching into the shared domain package.
- Upgraded Room schema to v28 (`MIGRATION_27_28`), rebuilding `people.normalizedName` and `recurring_occurrences.(scheduleId, occurrenceEpochDay)` indexes non-uniquely to align with Postgres `WHERE deleted_at IS NULL` partial unique indexes and enable seamless tombstone revival across local operations and cloud sync pulls (`SyncStatus.nextOnRevive`).
- Switched cloud sync pushes to a two-phase tombstone-first pipeline (`deletedAt IS NOT NULL` pushed and acknowledged before active rows across `PUSH_BATCH_SIZE = 150` chunks) to eliminate `23505` natural-key collisions when recreating deleted rows.
- Replaced SQLite `strftime('%s', 'now') * 1000` in `TransactionDao.updateRecordAsIncomeForCategory` with an explicit bound `:nowMs` parameter stamped deterministically from `FinanceRepository`.
- Replaced silent `EXPENSE` / `OWED_TO_ME` enum coercion with strict parsing (`parseEnumStrict` / `SyncInvalidEnumException`) across `SpendTrackConverters`, `SyncEntityMapper`, and `BackupRepository.restore()` (surfacing sync corruption as `SyncOutcome.PermanentFailure`).
- Updated manual SAF backup export in `MainActivity` to stream directly off the main thread on `Dispatchers.IO` after document creation instead of caching plaintext `pending_backup.json` in `cacheDir`.

- Made Compose flow collection lifecycle-aware, centralized reduced-motion detection, and cached chart drawing resources, merchant matching, and widget gauge bitmaps.
- Batched sync lookups and recurring Slice interest updates, replaced repository table scans with scoped queries, and reused consistent Room snapshots during data health repair.
- Streamed bounded statement PDFs through PDFBox using temporary disk storage.

### Fixed
- Preserved active forms under App Lock and waited for Room before restoring editors and ledger details. Restored the OTP email and resend deadline after process death.
- Routed Spending links to the Spending screen even when its tab is unpinned.
- Cancelled pending auth requests on exit, kept busy sheets open, and closed the profile editor after a successful save.
- Rejected monetary overflow, handled out-of-range transaction dates, restricted card suffixes to digits, and excluded disabled and system categories from new budgets.
- Recorded settlement overpayments as open IOUs in the opposite direction and repaired legacy inverted carry-overs through Data Health. Shared Expenses and Personal Ledger now agree on balances and person names with repeated spaces.
- Rolled back in-place settlement allocations for historical Net Worth and used month-end balances for past-month Net Worth, Savings, and Credit Card Dues.
- Resolved the transaction editor's category after categories load, restored the previous calculation exclusion when clearing a staged settlement link, and saved recurring edits in one database transaction.
- Used four weekly buckets when averaging spending for a 28-day February.
- Stripped Slice PDF footer text from transaction narrations, normalized daily interest with trailing text, required whole-word CRED matching, and excluded interest from transfer pairing. Removed unreachable Slice CSV parsing and the dead card-parser `Spends` branch.
- Kept imported transfers two-legged: unresolved incoming bank transfers use Income with the Transfer category/review cue, and standalone card repayments use a linked income credit. Preserved matched bank-to-card payment records, enforced Slice Atom restrictions, and corrected legacy single-leg transfer deletion and daily balance reconstruction.
- Applied date-effective savings rate schedules to monthly and quarterly postings even with a zero base rate, and used balance-affecting settlement flags when reconstructing balances.
- Hardened bank/credit markers and running-balance inference across PDF parsers, retained later SBI pages, sorted statement end-of-day balances chronologically, and keyed file mappings by URI so duplicate display names remain distinct.
- Made duplicate detection direction- and destination-aware with one-to-one consumption across exact and fuzzy matches, preserving refunds and repeated same-day purchases. Corrected import review/edit type rendering, filtered disabled/system categories, and validated transfer/card destinations.
- Prevented Pass 2 and cross-page `postPullLinkFixups` in `SyncEngine` from overwriting local `PENDING_UPDATE` `parentAccountId` or `originalExpenseId` unlinks.
- Fixed exact 500-row pull pagination stalls by persisting `sync_metadata.lastServerUpdatedAt` on empty final pages when `cursorServerUpdatedAt > initialCursor`, and isolated global sync errors/completions under the dedicated `__global__` metadata row instead of polluting `ACCOUNTS`.
- Reconciled local-winning account balances after remote `FIXED_DEPOSITS` and `SETTLEMENT_ALLOCATIONS` pulls (`applyWinningAccountBalanceDeltas`) and propagated `localWinningAccountIds` into `pushTableWithConflictRetry`.
- Serialized `BackupRepository.restore()` against `SyncExecutionLock.mutex` after cancelling and awaiting WorkManager sync work (`WorkManagerSyncCoordinator.cancelAndAwaitSync`), preserved standalone `CardPaymentEntity` rows with `sourceAccountId == 0L`, validated `originalExpenseId` against both `restoredTxIds` and `restoredLoanIds`, enforced `amountPaise >= 0L` on pending drafts, deduplicated backup `people` by normalized name, and included `recurringTransactions` in historical person backfill.
- Hardened `DailyBackupManager.performDailyBackup` to write `.tmp` files, flush/sync and validate JSON structure cleanly, and atomically rename before pruning old backups.
- Rethrew `kotlinx.coroutines.CancellationException` across suspend catch blocks and workers (`DailyBackupManager`, `CloudAuthManager`, `SyncWorker`, `ImportRepository`, `ImportViewModel`, `ReminderWorker`, `FinanceViewModel`, `DataHealthRepairManager`) and removed defensive `runCatching` wrappers from unconditional Room queries.
- Added domain validation guards across `FinanceRepository` and `FixedDepositAndRecurringManager` (amounts, categories, destination accounts, FD/recurring schedules), detached child `originalExpenseId` links when deleting parent transactions or loans (`deleteLoan` wrapped atomically in `withTransaction`), synchronized `_authState` mutations in `CloudAuthManager` via `stateMutex`, added `InvalidKeyException` handling to `KeystoreSessionManager.isPermanentSessionCorruption`, and awaited `SupabaseClient.close()` in `SupabaseClientProvider.clear()`.
- Guarded `IslandCapabilities.detect` with an inline `Build.VERSION.SDK_INT >= 36` check before `canPostPromotedSafe(context)` and isolated `Notification.EXTRA_REQUEST_PROMOTED_ONGOING` / `Notification.Builder.setRequestPromotedOngoing(true)` inside an API 36.1 (`Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1`) helper in `LiveUpdateNotificationHelper` to clear Android Lint `[NewApi]` / `[InlinedApi]` issues and avoid API 36.0 ART verification overhead.

- Captured each bundled bank alert independently, kept SHA-256 notification snapshots after draft dismissal and date edits (Room v29), and tightened transfer fusion and finalized-transaction matching.
- Prioritized credit and refund cues over generic payment wording and filtered scheduled auto-debit mandate notices.
- Restored biometric unlock callbacks across activity recreation and enabled device-credential fallback on Android 8 through 10, with Class 2 biometric support alongside device credentials on Android 11 and later.
- Kept HyperOS compact actions in sync, isolated legacy draft IDs, caught up on reminder lead days missed in Doze, and canceled all reminder types when disabled.
- Refreshed widgets at local date rollover and surfaced data errors without showing zero balances.
- Opened Spending from widgets and Analytics while its navigation tab is unpinned. App Lock now hides the active screen behind a secure overlay and preserves unsaved form input.

### Security
- Re-rendered active draft and reminder notifications when App Lock changes, blocked background draft actions while locked, and masked card counts, limits, and configuration in widgets.
- Replaced hardcoded personal names, account last-4 suffixes, and sample UTR tokens in `NotificationDraftScreens` (`NotificationAutoDraftSettingsScreen` and `TestParserSandboxScreen`) with generic synthetic placeholders.

## [2.6.1] - 2026-12-09

### Fixed
- Added a page-1 Slice Credit Card fallback detection branch in `StatementDetector` when literal `"SLICE"` text is absent due to graphical logos (matching `"CREDIT CARD STATEMENT"`, `"REFUNDS & REPAYMENTS"`, and `"MONIES"`) while continuing to route ICICI Bank and Amazon Pay Credit Card statements to `ICICI_CREDIT_CARD`.

### Security
- Fixed an inline `Authorization: Bearer <token>` redaction leak in `SyncErrorSanitizer` (`SyncRemoteTransport`) by redacting optional `Bearer`/`Basic` credentials and bracketed header values inside `Authorization` and `apikey` patterns before standalone `Bearer` token cleanup without swallowing surrounding error context.

### Changed
- Replaced the legacy unit test suite and raw statement fixtures with 29 pure-JVM unit test suites (`121` tests) backed by an in-memory Room/SQLite contract harness, 11 zero-PII synthetic statement fixtures, and expanded v2.6.0 sync-reversion and category-tombstone coverage.

## [2.6.0] - 2026-12-08

### Added
- Standardized categories onto 19 canonical Expense and Income definitions (`StandardCategories`) with deterministic `externalKey` mappings, exact `recordAsIncome` flags (`false` for `Redemption` and `Return`), and Room schema v27 (`MIGRATION_26_27`) consolidating legacy categories (`Food`, `Bills`, `Refunds`, `Freelance`, `Freelance Income`, `Other income`, `FD Interest`), budget slot collisions, and orphaned references.
- Added fail-closed foreign-key serialization (`MappedPushRow.Deferred`) across accounts, transactions, owed rows, card payments, and merchant rules so rows missing a mapped parent defer cleanly instead of pushing null foreign keys remotely.
- Added `OrphanedCategoryReferenceItem` scanning and one-tap repair in `DataHealthAudit`, `DataHealthRepairManager`, and `DataHealthAuditScreen`.
- Added read-only audit and verification SQL scripts ([`supabase/sql/01_live_audit_readonly.sql`](supabase/sql/01_live_audit_readonly.sql), [`supabase/sql/03_post_sync_verification.sql`](supabase/sql/03_post_sync_verification.sql)) alongside idempotent Postgres migration [`supabase/migrations/003_sync_integrity.sql`](supabase/migrations/003_sync_integrity.sql).

### Changed
- Standardized the income fallback category to `Transfer` (`default_income_transfer`) across starter seeding, categorization, notification auto-drafts, spending charts, cloud pull healing, and backup restore.
- Rebuilt `index_owed_linkedTransactionId` and `index_settlement_allocations_settlementTransactionId_owedId` as non-unique indices in Room schema v27 while enforcing active-row partial unique indexes (`WHERE deleted_at IS NULL`) in Supabase.
- Made `CardPaymentRemoteDto.sourceAccountSyncId` and Postgres `card_payments.source_account_sync_id` nullable and updated standalone credit card statement imports to persist a paired `TRANSFER` transaction (`accountId = 0`).

### Fixed
- Prevented cloud sync duplication and startup race conditions using a shared non-reentrant `SyncExecutionLock`, `initialPullCompleted` gating for authenticated startup/worker jobs, debounced work cancellation on immediate sync requests, `updatedAt = 0L` starter rows with natural-key `"Cash"` matching, and deterministic `externalHash` generation across interest, FD maturity, recurring, PDF import, and notification draft writes.
- Prevented double-applied account balances during initial pull by applying remote transaction balance deltas only to locally dirty accounts that win LWW (`remoteWins == false`), and fixed standalone `settleOwed` deletions to restore both `OwedEntity` and `AccountEntity.balancePaise` (`keepInAccountBalance = true`, `SettlementAllocationEntity` with `affectedAccountBalance = true`).
- Fixed net and round-off settlement carry-over `isSettlement` rows to link via `linkedTransactionId`, emit `OWED` sync mutations, compute post-allocation remainders even when open majority IOUs exist, and delete cleanly on settlement removal; revived soft-deleted `owed` / `settlement_allocations` tombstones safely on unlink -> re-link.
- Guarded paired round-off settlement cash transactions against amount, type, account, or unlink mutations in `FinanceRepository`, `AddTransactionScreen`, and `DataHealthRepairManager` while preserving safe metadata and date edits, and added guarded Tier 1 / Tier 2 `LegacySettlementFallbackResolver` detection and LIFO reversal for legacy pre-v22 unallocated settlements.
- Split `TRANSACTIONS` sync pushes into parent-first and child-second passes, restricted `owed` natural-key fallback matching to active rows (`deletedAt IS NULL`), preserved `PENDING_UPDATE` / `PENDING_DELETE` status across `SyncEngine.adoptSyncMetadata`, and normalized/healed tombstoned category references on active transactions and merchant rules.
- Preserved sync identity and provenance (`syncId`, `syncStatus`, `updatedAt`, `serverUpdatedAt`, `deletedAt`, `externalHash`) across edits in `AddTransactionScreen`, `FixedDepositsScreen`, `FinanceRepository`, and `FixedDepositAndRecurringManager`, emitted `TRANSACTIONS` sync notifications on non-cash round-off inserts, and keyed `SpendingAnalyticsCard`'s category donut by slice category/amount composition.
- Hardened `smartDeleteEntity` to write `PENDING_DELETE` tombstones when Cloud Sync is enabled (preventing hard-delete vs. in-flight push resurrections), updated `SyncEngine.markChunkSyncedIfUnchanged` to retain `serverUpdatedAt` while preserving `PENDING_DELETE` on in-flight mutations (plus defensive tombstone pushes if a row vanishes mid-push), and guarded `FinanceRepository.deleteCategory` against deleting categories referenced by dirty tombstones.

## [2.5.2] - 2026-12-07

### Fixed
- Moved the percentage trend pill in Dashboard 2x2 KPI cards (`SmallMetric`) up into a top header row right-aligned opposite the card title (`Arrangement.SpaceBetween`) and removed inline tier shrinking (`compactValueStyle` / `tightValueStyle`), giving amounts a full-width row underneath with a uniform base font size and tabular numerals across all four cards (`This Month`, `Income`, `Savings`, `Card Dues`).

## [2.5.1] - 2026-12-07

### Fixed
- Preserved `syncId`, `externalHash`, and `externalKey` across `BackupRepository` exports and restores while resetting `sync_metadata` cursors, preventing duplicate cloud uploads after restore.
- Updated `FinanceRepository` person creation and auto-ensure helpers to restore soft-deleted `PersonEntity` records via `getPersonByNormalizedNameIncludingDeleted` instead of colliding on `people.normalizedName`.
- Updated `NotificationDraftRepository` duplicate alert checks against finalized transactions to require matching normalized `upiReference` or significant merchant token overlap rather than broad time-window matching.
- Excluded `settlement_allocations`, `owed.linkedTransactionId`, and non-loan refund rows from `TransactionDao.updateRecordAsIncomeForCategory` so category report-toggle updates never corrupt settled ledger state.
- Rejected self-transfers (`destinationAccountId == accountId`) across `FinanceRepository`, `ImportRepository`, and transfer destination pickers (`SliceAccountPolicy`).
- Restricted automated FD maturity and savings interest category lookup (`SpendTrackDatabase.ensureIncomeCategory`) strictly to income categories.
- Prevented `SyncEngine.pullTable` from advancing pull cursors past unresolved child rows with missing parent FKs, and extended two-pass `parentAccountId` / `originalExpenseId` linking across pull pages.
- Fixed category canonical key assignment during `MIGRATION_25_26` and reconciled cross-device `(categoryId, monthKey)` budget duplicates via `uidx_budgets_user_category_month` and local pre-push deduplication.
- Aligned `CreditCardBillCalculator.calculatePendingBill` with `affectsAccountBalance()` and outgoing card transfers.
- Differentiated password-protected, oversized (>50 MB), and unreadable PDF failures via sealed `PdfExtractionResult` in `PdfTextExtractor` and `ImportViewModel`.

### Security
- Sanitized sync error logging in `SyncRemoteTransport` and `SyncEngine` so raw `Throwable` stack traces or tokens are never written to `Log.e`.
- Kept automatic nightly JSON backups strictly inside private internal app storage (`filesDir/SpendWise Backups`) instead of shared external storage.

### Performance & Maintenance
- Skipped redundant startup `performDailyBackup` rewrites when today's backup file already exists, gated historical person backfill behind a one-time flag, hoisted `DateTimeFormatter` constants in `TransactionDateFilter`, and moved `SpendingScreen` search filtering and settlement-label resolution onto `Dispatchers.Default`.
- Replaced full-table `observeAll().first()` loads in `FinanceRepository` and `SettlementLedgerManager` with targeted Room DAO queries (`TransactionDao`, `OwedDao`, `CategoryDao`, `RecurringTransactionDao`).
- Updated `README.md` to accurately reflect offline-first defaults with optional opt-in Supabase cloud sync and removed unreferenced scratch files from the repository root.

## [2.5.0] - 2026-12-07

### Added
- **Optional Cloud Sync (Off by default)** via Supabase (`supabase/migrations/001_spendwise_cloud_sync.sql`), Keystore-backed session persistence (`KeystoreSessionManager`), cross-account conflict protection, and Material 3 **Cloud Sync (Optional)** settings card (`CloudSyncSettingsSection`).
- **Material 3 Expressive Profile & Auth Screens** (`ProfileScreen`, `LoginScreen`, `SignUpScreen`, `EmailOtpScreen`) backed by `AuthViewModel`, `ProfileViewModel`, and local-only `UserProfilePreferences` (`displayName` + initials badge), plus shared `ExpressiveSwitch`, `ExpressiveSplitActionBar`, `ExpressiveAuthTextField`, and `ExpressiveOtpInputRow` components.
- 6-digit Email Confirmation OTP verification (`OtpType.Email.SIGNUP`), 45s resend cooldown (`resendSignupOtp`), inline email change during signup confirmation, password reset email request (`resetPasswordForEmail`), and local-first display name updates (`updateDisplayName` + best-effort `full_name` metadata sync).
- Room schema v26 (`MIGRATION_25_26`) adding UUIDv7 `syncId`, `syncStatus`, `updatedAt`, `serverUpdatedAt`, and soft-delete `deletedAt` columns across all 13 synced tables plus local `sync_metadata`, while keeping notification logs, pending drafts, muted sender rules, import history, and raw statement/SMS/notification payloads strictly on-device.
- Local-first `Pull -> Reconcile -> Push` sync engine (`SyncEngine`) with single-flight `Mutex`, topological push ordering including self-referential `AccountEntity.parentAccountId` and `TransactionEntity.originalExpenseId`, keyset pagination across 500-row pages, natural-key matching preserving local primary keys, LWW conflict resolution, soft-delete tombstones, 150-row batched upserts with in-flight edit protection, `23505` conflict pull-reconcile retry, and single `401` session refresh handling.
- `WorkManagerSyncCoordinator` and `SyncWorker` providing debounced (`4s`, `REPLACE`) mutation syncs, immediate foreground/manual (`KEEP`) syncs, 6-hour periodic syncs when enabled and connected, live `SyncUiState` status (`isSyncing`, pending count, relative last synced time, error banner, **Sync Now** button), and conditional home widget updates (`SpendTrackWidgetUpdater.updateAll`) when pulled changes touch accounts, transactions, or card payments.

### Fixed
- Hardened cloud sync natural-key and parent-reference handling: normalized blank `externalKey`, `externalHash`, and `settlementGroupId` values to `null`, prevented custom categories from claiming canonical seeded keys, deduplicated natural keys during `MIGRATION_25_26` and backup restore, and reset per-table pull cursors on `23505` unique conflict retries.
- Allowed recurring `TRANSFER` schedules without a category (`categoryId = 0`) to sync cleanly via nullable `recurring_transactions.category_sync_id` (`supabase/migrations/002_recurring_transfer_nullable_category.sql` and updated `001_spendwise_cloud_sync.sql`).
- Added `SyncErrorSanitizer`, 30-second Ktor/OkHttp request timeouts, and UI banner surfacing for sanitized sync errors and deferred rows missing synced parent records.

## [2.4.0] - 2026-12-06

### Added
- Dynamic Island–style notifications via **Android 16+ Live Updates** (`POST_PROMOTED_NOTIFICATIONS`, `EXTRA_REQUEST_PROMOTED_ONGOING`, `setShortCriticalText`, `Notification.ProgressStyle`) and **Xiaomi HyperOS Hyper Island** structured templates (`io.github.d4viddf:hyperisland_kit:0.4.5` behind `HyperOsIslandAdapter`) with clean fallback to standard notifications everywhere else.
- Dedicated silent channels (`spendtrack_live_updates` at `IMPORTANCE_DEFAULT` and `spendtrack_draft_pills` at `IMPORTANCE_HIGH`) so HyperOS island floating pills and Android 16 promoted ongoing chips render without channel-importance suppression.
- Single-ID unified draft queue notification (`700_001`) transitioning cleanly across `0 → 1 → 2+ → 1 → 0` states with quick actions (**Save**, **Edit**, **Dismiss**, or **Review All**, **Save Latest**, **Dismiss Latest**), eliminating duplicate cards.
- Live `ProgressStyle` / Hyper Island progress pill (`700_002`) for multi-PDF statement analysis, parsing, and import commits in `ImportViewModel`.
- Throttled active-shade SMS/Email backfill burst progress pill (`700_003`) in `SpendWiseNotificationListenerService` when `>= 3` eligible active notifications are scanned on listener connect, deferring intermediate `700_001` Draft Queue posts until completion and guaranteeing cleanup in `try / finally`.
- Urgent credit card & loan due Live Update / Hyper Island pills (`800_000 + cardId`, `900_000 + loanId`) in `ReminderWorker` with **Pay Now** deep-link (`Overlay.CARD_PAYMENT`), **Dismiss / Unpin** (`ReminderActionReceiver`), and automatic dismissal when a card bill or loan is settled.
- Fixed Deposit pre-maturity countdown pills (`950_000 + fdId`, `FD 1d` / `Due 1d`) and automatic maturity-day credit replacement pills (`FD now` / `Due now`, `"FD matured & credited"`) with **View FD** deep-link, **Dismiss**, 24-hour auto-timeout, and clear-on-tap/dismiss behavior.
- Upcoming Weekly/Monthly/Yearly Recurring & SIP debit Live Update / Hyper Island pills (`960_000 + recurringId`, `SIP 1d` / `Auto 1d` / `SIP now` / `Due now`, skipping daily schedules) with **View Schedule** deep-link, one-tap **Pause** (`ReminderActionReceiver.ACTION_PAUSE_RECURRING`), **Dismiss**, and automatic cancellation when posted, paused, or deleted.
- **Hyper Island & Live Updates** diagnostics and configuration card inside Auto-Draft Settings showing live `canPostPromotedNotifications()`, `hasPromotableCharacteristics()`, detected HyperOS version, engine mode selector (`Auto`, `Force HyperOS Focus`, `Android Live Updates Only`), OS settings deep-links, and two non-destructive test triggers (`700_901` instant pill and `700_902` 3-step progress cycle) with a toggleable 3-second minimize countdown (`LiveUpdateNotificationHelper.testRunnerState`) that survives app backgrounding/locking.

### Changed
- Added `IslandCompactFormatter` to keep Android 16 `shortCriticalText` and HyperOS `smallIsland` / compact pills strictly within 7 characters (`450`, `1,250`, `12.5k`, `1.5L`, `2·1,340`, `HDFC 1d`, `FD 1d`, `FD now`, `SIP 1d`, `Auto 1d`, `Due now`, `1/3`, `2/5`), stripping redundant `₹` symbols wherever paired with `ic_notif_rupee` while retaining full `₹` formatting in expanded notification titles and bodies.
- Redesigned loan editing into a dedicated full-screen `EditLoanScreen` (`Scaffold` with `TopAppBar`, destructive `Delete` action, single-line currency inputs with `₹` prefixes, `Include in net worth` `Switch`, and pinned **Save Changes** CTA without the redundant summary card or segmented repayment switch), and split loan **Repay** into a dedicated `LoanRepaySheet` modal bottom sheet.
- Redesigned account editing from the centered `Manage account` dialog into a dedicated full-screen `EditAccountScreen` (`Overlay.EDIT_ACCOUNT`) matching `EditLoanScreen` (`Scaffold` with `TopAppBar`, top-right destructive `Delete` action with confirmation dialog, `Details` / `Balance` / conditional `Card Terms` & `Interest` / `Settings` sections, `₹`-prefixed currency inputs, single-line `Last 4 digits (optional)` label, dark-container `Interest posting frequency` segmented selector, `Default account` & `Mark as Slice Atom` switch cards, and pinned **Save Changes** pill CTA).
- Updated SpendWise adaptive, monochrome, widget, and legacy `mdpi`–`xxxhdpi` launcher icons to a flat Material 3 Expressive 12-lobed pillowy scalloped pastel periwinkle (`#C2CEFF`, `59.2dp` outer diameter) badge with a compact, bold, pill-rounded geometric `#161B2E` `₹` symbol (`27.2dp` height, `4.4dp` stroke) centered inside the `72dp` safe zone on a `#161B2E` midnight indigo background (with an `evenOdd` cutout monochrome layer for themed icons).
- Removed custom bundled fonts and font selection preferences so typography uses the native system font family with preserved weight hierarchy and scaling.

### Security
- Full `BiometricPreferences` redaction across Android 16 `shortCriticalText`, HyperOS `smallIslandArea` / `bigIslandArea` pills, unified draft queue notifications, urgent card/loan/FD/recurring reminders, and active-shade backfill sync progress when App Lock is enabled.

### Fixed
- Restored crisp `10.dp` equilateral triangle vectors (`TrendTriangleUpVector` / `TrendTriangleDownVector`), tightened `SmallMetric` KPI amount sizing (`15.5.sp`, `-0.3.sp` tracking, tabular numerals) with `onSizeChanged` width measurement, safety buffer, and `TextAutoSize.StepBased` fallback (avoiding `SubcomposeLayout` inside `IntrinsicSize.Max` rows) so 10-character amounts like `Savings` fit cleanly alongside `▲ 139%` without ellipsizing, and unified `MetricTrendPill` onto an opaque `surfaceContainerLow`-composited container across all 5 Dashboard KPI cards (matching the indigo `Net Worth` pill to the lower KPI pills).
- Removed the horizontal dashed average reference line and its Y-axis label from `SmoothLineAreaChart` on both Dashboard **Trailing 7 Days Spending** and Spending **Expenses** charts.
- Restored `FloatingControls` above unconsumed `navigationBarsPadding()` with an `18.dp` bottom margin and a vertically centered `64.dp`–`68.dp` squircle `+` FAB (`20.dp`–`22.dp` corner radius, `26.dp`–`28.dp` icon, `12.dp` spacing) across all pinned tabs.
- Moved the Ledger loan card edit action into the card header beside the `% Paid` pill and stacked `EMI` and `Due` on two non-truncating lines opposite `Repay`.
- Fixed Live Alert / Island Pill expanded action layout: filtered out redundant body-tap `"Open"` actions on Android 16 Promoted Live Updates & standard notifications, skipped redundant `BigTextStyle` padding on single-line alerts, and styled HyperOS Focus `textButton` pills (`Dismiss` secondary muted left, `Open` primary filled right) using `addHiddenAction`.
- Restored semantic `primaryContainer` / `errorContainer` badge tinting in `DataHealthAuditScreen` via parameterized `ExpressiveCountBadge` colors, aligned bottom navigation bar insets across `SpendingScreen`, `SettingsHomeScreen`, `NetWorthBreakdownScreen`, and `SettingsSubScreens`, prevented duplicate TalkBack focus and disabled-row press scaling in `SettingsSubScreens` (with `key(dest.route)` state preservation), made the `DashboardScreen` pending-bill pill clickable with overflow protection and tabular hero numerals, replaced light-only hex colors with theme-aware `SpendTrackThemeTokens.semanticColors`, fixed `SpendTrackMotion.routeTransition` direction for custom pinned tabs, and mirrored `FloatingControls` pill offset for RTL with contextual FAB labels.
- Restored `LocalIndication.current` press/focus feedback across interactive rows and cards (preserving visible state indication when Reduced Motion disables `pressScale`), distinguished overlay open/dismiss/sub-overlay push/pop transitions in `SpendTrackMotion.overlayTransition`, smoothed bottom chrome (`MaterialNavigationBar`, `ExtendedFloatingActionButton`, `FloatingControls`) with reduced-motion-aware `AnimatedVisibility` and matching `CircleShape` / `8.dp` floating pill & FAB surface tokens (hiding the floating `+` FAB on `Settings`), tightened `SettingsHomeScreen` reduced-motion guards and inner `animateContentSize` scopes with animated filter chip styling and split-button `pressScale`, expanded nav-reorder arrows, chart period stepper buttons, and transaction delete controls to `48.dp` interactive touch targets with overflow protection on `"Customize nav bar icons"`, and aligned `SquareOffConfirmDialog` expressive tokens and `themes.xml` (`sans-serif`).

## [2.3.0] - 2026-12-06

### Added
- Appearance settings options to switch the bottom navigation bar between **Floating pill** and a docked **Material bar** (`Scaffold` + `NavigationBar` + `ExtendedFloatingActionButton`), customize 3–5 bottom navigation tabs from 12 destinations (**Home**, **Transactions**, **Ledger**, **Settings**, **Drafts** with pending badge, **Budgets**, **Accounts**, **FDs**, **Analytics**, **Import**, **Recurring**, **Health**), and choose the app font from **System UI**, **Inter**, **Roboto**, **Plus Jakarta Sans**, **DM Sans**, **Manrope**, **Poppins**, and **Nunito** with live previews.
- Full metadata-only loan editing (`FinanceRepository.updateLoanDetails`) and segmented **Edit Details** | **Record Repayment** mode inside `Manage Loan` (editing loan name, total principal, live-synced paid/outstanding principal, interest rate, EMI, tenure, interest paid, due date, and net worth inclusion without mutating `transactions` or `accounts`), plus a quick **Repay** action on active loan cards.
- Dedicated `AnalyticsScreen` route hosting `SpendingAnalyticsCard` when pinned to the bottom navigation bar.
- Offline email notification ingestion (`EmailNotificationParser`) for Gmail, Outlook, Samsung Email, K-9 Mail, Thunderbird, Proton Mail, and Yahoo Mail with strict two-stage noise filtering, `EXTRA_SUB_TEXT` stripping, `FLAG_GROUP_SUMMARY` skipping, and missing-preview Gmail setup hints.
- Unified `NotificationSourceChannel` / `ParsedTransactionSignal` model and atomic multi-source `DraftFusionEngine` combining App, SMS, and Email alerts into single enriched drafts with source provenance chips (`Email`, `App + Email`, `App + SMS + Email`), user-edit preservation, and anti-false-merge guards.
- Email Notifications toggle, monitored email client toggles, and Email Alert sandbox preset in Auto-Draft Settings.
- **Mark as Slice Atom** account setting (`ListItem` + `Switch`) for Slice savings accounts, automatically linking `parentAccountId` to the primary non-Atom Slice savings account.
- Centralized `SliceAccountPolicy.canReceiveTransaction` validation and Income, Draft Approval, and Transfer UI picker guardrails so Slice Atom pockets only receive internal transfers from a non-Atom Slice savings account or automated system interest credits.

### Changed
- Migrated Room database non-destructively from `version = 22` to `version = 25`, adding `upiReference`, `sourceChannels`, `sourceCount`, `lastMergedAtEpochMs`, `isUserEdited`, and `notificationKey` to `pending_transactions` and `isSliceAtom` / `parentAccountId` to `accounts` with full JSON backup round-trip and legacy backup compatibility.
- Updated notification, SMS, and email parsers (`OfflineTransactionParser`, `EmailNotificationParser`) and `DraftFusionEngine` so external Slice credits and debits always resolve to the main non-Atom Slice savings account while explicit internal Slice self-transfers match Slice Atom pockets.
- Removed the Slice SFB repo-rate note from the Manage Account dialog.

### Fixed
- Fixed DM Sans typography rendering at its 9pt caption optical size default by pinning standard `opsz = 14` (and enabling `FontWeight.Black`) in `Theme.kt`, and propagated the active Compose `FontFamily` into `LineAreaChartSupport.kt` canvas Y-axis/average `Paint` labels.
- Fixed cross-app duplicate draft creation when bank, UPI, SMS, or email apps post simultaneous alerts: serialized the entire check → `withTransaction` merge/insert → notification flow under a shared coroutine `Mutex`, unconditionally skipped Android `FLAG_GROUP_SUMMARY` notifications, enabled UTR-first and ±2-minute `(type, amount, accountId)` deduplication ignoring merchant/category/source differences (while blocking conflicting non-null UTRs and distinct same-package `sbn.key`s), checked finalized `transactions` to prevent recreating already-approved transactions, merged longer/cleaner counterparty names and missing fields without overwriting resolved values, and updated draft notifications in place via a stable `draft.id.toInt()` notification ID.
- Replaced remaining non-null `!!` assertions in `LedgerAndLoansScreens.kt` and `SpendingScreen.kt` with null-safe handling.

## [2.2.0] - 2026-12-05

### Added
- Offline notification auto-draft capture with deduplication, quick actions, self-transfer detection, opposite-leg pairing, transfer draft UI, and listener event logging.
- Manual settlement-to-transaction linking with 14-day ranking and FIFO settlement allocations.
- Settlement round-off support and protected `Net Settlement Round-off` system categories.
- Cold-start Dashboard skeleton screen with unified hydration gate.

### Changed
- Modularized repository managers (`FixedDepositAndRecurringManager`, `SavingsInterestEngine`, `SettlementLedgerManager`, `DataHealthRepairManager`) and UI screens (`DashboardScreen`, `AccountsCategoriesBudgetsScreens`, `LedgerAndLoansScreens`, `SpendingScreen`, `CardPaymentScreen`, `SettingsHomeScreen`).
- Updated interactive line-area spending charts, sculpted donut chart, motion craft, and interest / net settlement transaction description formats.
- Migrated Room database non-destructively to schema `version = 22`.

### Fixed
- Remediated Slice SFB daily interest gap, SAF backup truncation, FIFO settlement allocation edge cases, category direction mismatches, and data health audit checks.
- Improved live Slice notification capture, merchant cleanup, notification listener rebind hardening, and Sandbox header insets.
- Applied security hardening across backup, draft capture, and notification listener flows.

## [2.1.1] - 2026-11-27

### Added
- Automatic nightly database backups in private app storage with 30-day retention.
- Minimum monthly balance (`AMB 0`) support, return income toggle, category-level record-as-income, weekly spending pagination (`Load More` / `Load All`), and credit card limit gauge widgets.

### Changed
- Rebranded to **SpendWise** under the PolyForm Noncommercial 1.0.0 license and updated README and screenshots.
- Updated Slice SFB interest engine with `BigDecimal` precision and modernized Settings / Chrome-style Material 3 Expressive UI.

### Fixed
- Aligned Fixed Deposits header and card typography with Recurring Transactions.
- Fixed pending credit card bill calculations, daily compounding catch-up mechanics, credit card payment navigation bar obstruction, and audit findings.

## [2.1.0] - 2026-11-17

### Added
- Material 3 widgets and tactile motion tokens with origin-aware scale transitions.

### Fixed
- Fixed backup restore crash, PDF stream leak, and P0/P1 security/transfer/pagination issues.
- Added import history to backup/restore, centralized currency formatting, and enabled R8 release minification.

## [2.0.0] - 2026-10-31

### Added
- Initial `v2.0` signed release baseline.
