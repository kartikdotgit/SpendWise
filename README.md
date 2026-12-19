# SpendWise

**SpendWise** is a native, offline-first personal finance app for Android built with Kotlin, Jetpack Compose, and Material 3 Expressive. It brings together your everyday spending, bank balances, credit card bills, fixed deposits, budgets, loans, and shared expenses in one private place on your phone — offline-first by default with zero tracking and zero ads, plus optional opt-in cloud sync via your own Supabase backend.

<p align="center">
  <a href="https://github.com/kartikdotgit/SpendWise/releases/latest">
    <img src="https://img.shields.io/badge/Download-Latest%20Release%20(v3.0.2)-blue?style=for-the-badge&logo=android" alt="Download Latest Published Release v3.0.2" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Offline--First-Local%20Room%20DB-black?style=for-the-badge" alt="Offline-First Local Room DB" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-PolyForm%20Noncommercial%201.0.0-orange?style=for-the-badge" alt="License: PolyForm Noncommercial 1.0.0" />
  </a>
</p>

---

## A Quick Look Inside

SpendWise adapts naturally to **Light**, **Dark**, and **OLED True Black** modes, using Android's dynamic Material You colors and expressive motion.

| Dashboard (Light) | Dashboard (Dark) | Analytics — Categories (Light) | Analytics — Trends (Dark) |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/dashboard_light.png" width="210" alt="Dashboard in Light mode" /> | <img src="docs/screenshots/dashboard_dark.png" width="210" alt="Dashboard in Dark mode" /> | <img src="docs/screenshots/spending_categories_light.png" width="210" alt="Category breakdown donut chart in Light mode" /> | <img src="docs/screenshots/spending_expenses_dark.png" width="210" alt="Spending trend chart in Dark mode" /> |

---

## Why SpendWise?

Most finance apps either ask you to hand over bank credentials to a remote server or bury simple daily tracking behind cluttered menus. SpendWise takes a quieter approach:

- **Your numbers stay yours:** All accounts, transactions, statements, and backups live locally in an on-device SQLite database. Nothing leaves your phone unless you export a backup file or explicitly sign in and opt in to Cloud Sync in Settings.
- **Exact to the paisa:** Every rupee amount is stored internally in integer paise (`Long`) so transfers, splits, and running balances never drift from floating-point rounding.
- **Built for real Indian banking workflows:** Track zero-balance and minimum-balance savings accounts, fixed deposits, credit card billing cycles, Slice Small Finance Bank daily interest schedules, and native PDF statements from Indian banks.

---

## Features

### Your Financial Home at a Glance

Open SpendWise and you immediately see how everything fits together. The **Dashboard** puts your live **Net Worth** front and center alongside month-over-month trend indicators for spending, income, savings, and credit card dues.

If a credit card statement cycle has closed and still has an unpaid balance, a **Pending Bill** card appears right on the dashboard showing the exact statement window and billed amount — excluding newer unbilled swipes made after the statement date. Tapping **Pay Now** clears the card bill from your chosen bank account without counting the repayment as a new expense.

Scrolling down reveals your **Trailing 7 Days Spending** curve, your **Top Budgets** with wavy progress bars, and your latest **Recent Activity**. Tapping the Net Worth card opens a full **Net Worth Breakdown** comparing today's assets and liabilities against the same date last month.

<p align="center">
  <img src="docs/screenshots/dashboard_scroll_light.png" width="230" alt="Trailing 7 Days chart and Top Budgets" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/net_worth_dark.png" width="230" alt="Net Worth calculation breakdown" />
</p>

---

### Understand Where Your Money Goes

The **Spending** tab combines visual analytics with fast transaction search so you never have to dig for a receipt.

- **Interactive Analytics:** Switch between the **Expenses** trend chart and the **Categories** donut breakdown across **Week**, **Month**, or **Year** windows, or step backward and forward through previous periods. In **Categories**, choose **Expense** or **Income** and tap a slice to inspect its amount and percentage. Long-press the donut to browse every category.
- **Instant Search & Multi-Filters:** Filter your feed by keyword, category, payment account, date preset (Today, Yesterday, This Week, This Month, Last Month, or a custom range), amount range, or transaction type (**All**, **Income**, **Expense**).
- **Smooth Browsing:** Transactions load week by week with quick **Load More** / **Load All** controls so long histories stay fast.

<p align="center">
  <img src="docs/screenshots/spending_expenses_light.png" width="230" alt="Spending analytics in Light mode" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/spending_categories_dark.png" width="230" alt="Monthly category donut chart in Dark mode" />
</p>

---

### Fast Everyday Logging, Splits & Recurring Schedules

Adding an entry takes just a few taps from the floating `+` button. You can log **Expenses**, **Income**, or **Account Transfers** (which move money between your own accounts without skewing monthly spend or earnings).

- **Shared Expenses & Splits:** Paying for dinner or a trip? Turn on **Shared expense**, pick people from your directory (or add someone on the spot), and split equally or enter custom amounts per person. SpendWise records only your share as your expense and automatically updates what others owe you in the Personal Ledger.
- **Exclude Pass-Through Payments:** Booked a flight or made a purchase for work that will be reimbursed? Mark it **Exclude from calculations** so it stays in your ledger without distorting your personal charts or budgets.
- **Recurring Schedules:** Flip **Make Recurring** on any expense, income, or transfer to repeat it daily, weekly, monthly, or yearly. SpendWise automatically posts due entries and lets you pause, edit, or review upcoming dates anytime.

<p align="center">
  <img src="docs/screenshots/add_transaction_light.png" width="230" alt="Add Transaction screen" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/recurring_dark.png" width="230" alt="Recurring transactions screen" />
</p>

---

### Accounts, Credit Cards, Savings Interest & Fixed Deposits

Manage all your bank accounts, cash wallets, credit cards, and term deposits under **Accounts** and **Fixed Deposits**:

- **Bank Accounts & Minimum Balance (AMB):** Track live balances, masked account numbers, default transaction accounts, and monthly minimum balance requirements (or mark zero-AMB accounts explicitly).
- **Credit Card Tracking & 30% Utilization Guide:** Keep track of statement cycle days, payment due days, total limits, and a visual **30% recommended stop** marker on each card's utilization bar.
- **Savings Interest Engine:** Configure annual interest rates and calculation methods (**Daily balance**, **Average monthly balance**, or **Quarterly balance**) with automatic or one-tap ledger posting. Slice Small Finance Bank accounts also support date-effective repo-linked rate schedules using exact `BigDecimal` daily compounding.
- **Fixed Deposits:** Log active or already-running FDs with Monthly, Quarterly, Half-yearly, or Yearly compounding. SpendWise computes estimated maturity value, counts active principal toward your Net Worth, and matures deposits when their term ends.

<p align="center">
  <img src="docs/screenshots/accounts_light.png" width="230" alt="Accounts and credit cards screen" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/fixed_deposits_dark.png" width="230" alt="Fixed Deposits screen" />
</p>

---

### Loans & Personal Ledger

The **Ledger** tab keeps both formal loans and informal IOUs organized in one place.

- **Structured Loans:** Track car, home, personal, or education loans with remaining principal, interest rate, monthly EMI, next due date, paid progress, repayment history, and a toggle to include or exclude each loan from Net Worth.
- **Personal Ledger, Square Off & Settlement Linking:** All money owed to you and owed by you is consolidated cleanly per person. Record partial or full repayments directly into an account, tap **Square Off** when balances cancel out, link settlements to specific shared transactions (with 14-day ranking and FIFO allocations), and track **Net Settlement Round-off** differences automatically.

<p align="center">
  <img src="docs/screenshots/ledger_light.png" width="230" alt="Personal Ledger in Light mode" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/ledger_dark.png" width="230" alt="Personal Ledger in Dark mode" />
</p>

---

### Monthly Budgets, Reminders & Category Control

Set monthly caps for any expense category and keep tabs on your pace throughout the month. Budget limits automatically carry over when a new month starts while your spending progress resets to zero, and any category that crosses 100% highlights clearly without hiding the actual amount spent.

- **Custom Categories (Expense & Income):** Create, edit, or safely disable categories without breaking past transactions. For income categories like *Refunds* or *Returns*, you can turn off **Record as income** so money coming back reduces net outflow instead of inflating monthly earnings.
- **Local Due Reminders:** WorkManager checks upcoming credit card due dates and loan EMIs offline and sends reminders at your chosen lead times (such as 10 days and 5 days before the due date), escalating urgent due dates to a Live Update / Hyper Island pill with **Pay Now** and **Dismiss** actions and cancelling automatically once settled.

<p align="center">
  <img src="docs/screenshots/budgets_dark.png" width="230" alt="Monthly budgets screen" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/dashboard_scroll_dark.png" width="230" alt="Dashboard budgets and recent activity in Dark mode" />
</p>

---

### Local PDF Statement Importer

Skip manual typing at the end of the month. Under **Settings → Data → Import statement**, pick one or more native PDF statements and SpendWise parses everything locally on your device using PDFBox:

- **Supported Formats:** Auto-detects **HDFC Savings**, **ICICI Savings**, **ICICI Credit Card / Amazon Pay**, **SBI Savings**, **Kotak Savings**, **Slice Savings**, **Slice Credit Card**, and **Slice Atom**.
- **Clean & Smart Parsing:** Normalizes messy UPI/POS narrations into readable merchant names, suggests categories automatically, flags duplicate transactions against your existing history, merges matching cross-account debits and credits into single transfers, and reconciles opening/closing balances.
- **Review Before Saving:** Inspect every parsed line item, edit merchants, amounts, categories, or types (`Expense`, `Income`, `Transfer`), and commit only what you approve.

---

### Offline Notification Auto-Draft Capture

Optionally capture transaction alerts directly on-device as drafts from allowlisted Indian banking, UPI, and SMS apps — with zero cloud processing:

- **Smart Deduplication & Self-Transfer Pairing:** Detects duplicate alerts, pairs opposite-leg self-transfers across accounts, matches merchant categories automatically, and can pre-match strong settlement candidates.
- **Hyper Island & Android 16+ Live Updates:** Surfaces unified pending draft pills, multi-PDF import progress (`ProgressStyle`), and urgent due reminders natively on Xiaomi HyperOS Hyper Island and Android 16+ Live Updates (with full biometric lock redaction and standard fallback on all other devices).

---

### Home Screen Widgets

SpendWise includes two Material 3 Expressive home-screen widgets:

- **Review Drafts (4×2)** shows the pending count and latest draft. Tap the draft to review it, or use the arrow to view the full queue. App Lock hides draft details on the home screen.
- **Quick Actions (2×2)** opens the Expense, Income, Transfer, and Owed forms from a grid of distinct shapes.

Both widgets use Material You colors on Android 12 and later, with light and dark fallback palettes. Add the new widgets from the Android widget picker after upgrading.

---

### Privacy, Appearance & Effortless Backups

Everything in **Settings** is searchable and organized with quick filter chips (**All**, **Money**, **Preferences**, **Data**):

- **Biometric Lock:** Protect the app with fingerprint or face unlock (`BiometricPrompt`) and block system screenshots/recents previews (`FLAG_SECURE`) while locked.
- **Light, Dark & True Black Themes:** Follow your system theme or pick **Light**, **Dark**, or **True Black** (`#000000` surfaces for AMOLED screens).
- **Navigation Bar Customization:** In **Settings → Appearance**, switch between the compact **Floating pill** navigation bar and a docked **Material bar** (`NavigationBar` + `ExtendedFloatingActionButton`), and customize 3–5 pinned navigation shortcuts (with **Home** anchored first).
- **Nightly & Manual JSON Backups:** SpendWise saves automatic nightly JSON backups inside private app storage (keeping the last 30 days), and lets you export or atomically restore a portable backup anytime through Android's native file picker.

<p align="center">
  <img src="docs/screenshots/settings_dark.png" width="230" alt="Settings screen" />
  &nbsp;&nbsp;&nbsp;
  <img src="docs/screenshots/accounts_dark.png" width="230" alt="Accounts screen in Dark mode" />
</p>

---

## Download & Install

Grab the latest **published production release** APK directly from the [GitHub Releases](https://github.com/kartikdotgit/SpendWise/releases/latest) page:

1. Download **`SpendWise.v3.0.2.apk`** on your Android device (Android 8.0 / API 26 or newer).
2. Open the downloaded file and allow installation from your browser or file manager if prompted.
3. Launch **SpendWise** — works completely offline out of the box, with optional Cloud Sync in Settings.

> **Development checkpoint (`develop`):** Active pre-release development is currently at **`3.1.0-dev.10`** (`versionCode = 32`, Room schema `v29`, backup format `v1`). It is unreleased and **not** the published APK linked above.

See [CHANGELOG.md](CHANGELOG.md) for version-by-version release notes.

---

## Tech Stack & Project Overview

| Area | Details |
|---|---|
| **Language & UI** | Kotlin `2.4.10`, Jetpack Compose (`BOM 2026.08.00`), Material 3 Expressive (`1.5.0-alpha27`) |
| **Widgets** | Jetpack Glance (`glance-appwidget` & `glance-material3` `1.1.1`) |
| **Persistence** | Room `2.8.4` (SQLite, schema v29) with transactional accounting updates |
| **Background Work** | WorkManager `2.11.0` for reminders, recurring schedules, interest posting & daily backups |
| **Live Notifications** | Android 16+ Live Updates (`ProgressStyle` / Promoted Ongoing) & `hyperisland_kit:0.4.5` |
| **PDF Parsing** | `pdfbox-android` `2.0.27.0` (100% local extraction) |
| **Security** | AndroidX Biometric `1.1.0` + `FLAG_SECURE` |
| **Android SDK** | Min SDK `26` · Target / Compile SDK `37` |
| **Build Tooling** | Android Gradle Plugin `9.4.0` · Gradle `9.6.0` · KSP `2.3.11` · JDK `17` |

### Key Packages

```text
app/src/main/java/com/spendtrack/app/
├── MainActivity.kt                  # Edge-to-edge host, biometric gate, SAF file pickers
├── data/
│   ├── backup/                      # DailyBackupManager (private filesDir/SpendWise Backups, 30-day retention)
│   ├── local/                       # Room database (v29), DAOs, entities, interest calculators, splits
│   └── repository/                  # FinanceRepository, BackupRepository, FD/interest/settlement/audit managers
├── domain/                          # Shared currency formatting, ledger calculations & settlement matching
├── importer/                        # PDF statement detection, bank/CC parsers, normalizer, reconciler & UI
├── notifications/                   # Offline NotificationListenerService, parser, matcher, auto-draft & island/Live Updates
├── reminders/                       # Local WorkManager reminder scheduling, urgent due pills & preferences
├── sync/                            # Optional Supabase cloud sync engine, Keystore auth & WorkManager orchestration
├── ui/
│   ├── SpendTrackApp.kt             # Main navigation shell & shared dialog/sheet orchestration
│   ├── animation/                   # Expressive motion specs & tactile press physics
│   ├── auth/                        # Optional Log In, Sign Up & 6-digit Email OTP screens + AuthViewModel
│   ├── charts/                      # Custom Canvas line/area & category donut charts
│   ├── components/                  # Expressive headers, wavy progress bars, switches, split bars & auth inputs
│   ├── dashboard/                   # DashboardViewModel, skeleton screen, net worth, card bills & top budgets
│   ├── fd/                          # Fixed Deposits management UI
│   ├── haptics/                     # Haptic feedback helpers
│   ├── ledger/                      # Personal ledger consolidation, settlement matching & loan repayment history
│   ├── notifications/               # Notification Auto-Draft queue & listener settings screens
│   ├── profile/                     # Material 3 Expressive Profile screen & ProfileViewModel
│   ├── recurring/                   # Recurring transaction schedules UI
│   ├── screens/                     # Modular Dashboard, Spending, Ledger, Accounts, Settings & Audit screens
│   ├── security/                    # BiometricPrompt lock helper & preferences
│   ├── spending/                    # Date range, month & amount filtering
│   ├── theme/                       # Material 3 Expressive light, dark & true black themes
│   └── transactions/                # Add/Edit transaction & bill-splitting screen
└── widget/                          # Jetpack Glance home screen widgets and refresh logic
```

---

## Building from Source & Testing

### Prerequisites

- Android Studio (or Android SDK platform 37 + build-tools)
- JDK 17

### Build & Test Commands

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Build minified release APK
./gradlew assembleRelease

# Install debug APK on a connected device
./gradlew installDebug
```

---

## Support & Feedback

- Found a bug or have a feature idea? [Open an issue](https://github.com/kartikdotgit/SpendWise/issues/new).
- Want to support development? You can find the UPI details inside **Settings → Help / About → Sponsor**.

---

## License

`Required Notice: Copyright (c) 2026 Kartik Deshpande (https://github.com/kartikdeshpande18/SpendWise)`

SpendWise is **source-available for personal and non-commercial use only** under the **PolyForm Noncommercial License 1.0.0** (see [LICENSE](LICENSE) and [NOTICE](NOTICE)).

- You may download, use, inspect, and modify SpendWise for personal, non-commercial purposes.
- Commercial use, paid redistribution, or monetizing SpendWise or any derivative work by anyone other than the author (`Kartik Deshpande`) is **not permitted**.
