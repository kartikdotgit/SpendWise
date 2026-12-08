# SpendWise Cloud Sync — Supabase Setup

Cloud Sync is strictly **opt-in** (`OFF` by default). Raw PDFs, SMS/notification text, muted sender rules, listener logs, and import history stay strictly on-device and are never uploaded.

## 1. Create a Supabase Project
1. Sign in to [Supabase](https://supabase.com/) and create a new project.
2. In **Authentication -> Providers -> Email**, ensure Email + Password sign-in is enabled.
   - For local testing without email verification friction, you may optionally disable **Confirm email** under Email provider settings.

## 2. Apply the Database Migration
1. Open **SQL Editor** in your Supabase dashboard.
2. For an existing live project, optionally run the read-only [`01_live_audit_readonly.sql`](sql/01_live_audit_readonly.sql) first to inspect duplicates or orphaned links.
3. Paste and run [`001_spendwise_cloud_sync.sql`](migrations/001_spendwise_cloud_sync.sql), followed in order by [`002_recurring_transfer_nullable_category.sql`](migrations/002_recurring_transfer_nullable_category.sql) and [`003_sync_integrity.sql`](migrations/003_sync_integrity.sql) (which drops stale `NOT NULL` constraints on `card_payments.source_account_sync_id`, non-destructively soft-deletes duplicate active rows, and adds active partial unique indexes).
4. After syncing from SpendWise v2.6.0+, run the read-only [`03_post_sync_verification.sql`](sql/03_post_sync_verification.sql) to verify 19 canonical categories, 1 starter Cash wallet, zero duplicate active transactions, and zero orphaned foreign keys.
5. Verify in **Database -> Tables** that all 13 synced tables (`accounts`, `categories`, `transactions`, `budgets`, `loans`, `owed`, `settlement_allocations`, `people`, `card_payments`, `fixed_deposits`, `recurring_transactions`, `recurring_occurrences`, `merchant_rules`) exist with RLS enabled.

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
