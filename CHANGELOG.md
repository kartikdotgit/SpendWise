# Changelog

All notable changes to **SpendWise** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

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
