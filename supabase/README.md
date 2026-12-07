# SpendWise Cloud Sync — Supabase Setup

Cloud Sync is strictly **opt-in** (`OFF` by default). Raw PDFs, SMS/notification text, muted sender rules, listener logs, and import history stay strictly on-device and are never uploaded.

## 1. Create a Supabase Project
1. Sign in to [Supabase](https://supabase.com/) and create a new project.
2. In **Authentication -> Providers -> Email**, ensure Email + Password sign-in is enabled.
   - For local testing without email verification friction, you may optionally disable **Confirm email** under Email provider settings.

## 2. Apply the Database Migration
1. Open **SQL Editor** in your Supabase dashboard.
2. Paste and run the full contents of [`001_spendwise_cloud_sync.sql`](migrations/001_spendwise_cloud_sync.sql).
3. Verify in **Database -> Tables** that all 13 synced tables (`accounts`, `categories`, `transactions`, `budgets`, `loans`, `owed`, `settlement_allocations`, `people`, `card_payments`, `fixed_deposits`, `recurring_transactions`, `recurring_occurrences`, `merchant_rules`) exist with RLS enabled.

## 3. Configure Local Keys (`local.properties`)
Add your Supabase Project URL and **anon / publishable** key to `local.properties` (already gitignored):

```properties
SUPABASE_URL=https://YOUR_PROJECT_REF.supabase.co
SUPABASE_ANON_KEY=YOUR_SUPABASE_ANON_KEY
```

Never commit `local.properties` or use the `service_role` key in the Android app.

## 4. Build the Side-by-Side Test APK
```bash
./gradlew assembleCloudTest
```
Install `app/build/outputs/apk/cloudTest/app-cloudTest.apk` alongside offline SpendWise (`com.spendtrack.app`).
