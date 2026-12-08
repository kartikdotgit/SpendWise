-- SpendWise Cloud Sync Schema
-- Idempotent migration for Supabase Postgres + Row-Level Security.
-- Matches Room v27 schema (app/schemas/com.spendtrack.app.data.local.SpendTrackDatabase/27.json).

CREATE OR REPLACE FUNCTION public.set_server_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    now_ms BIGINT := (extract(epoch FROM clock_timestamp()) * 1000)::bigint;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        NEW.server_updated_at := GREATEST(now_ms, COALESCE(OLD.server_updated_at, 0) + 1);
    ELSE
        NEW.server_updated_at := GREATEST(now_ms, 1);
    END IF;
    RETURN NEW;
END;
$$;

-- 1. accounts
CREATE TABLE IF NOT EXISTS public.accounts (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    bank TEXT NOT NULL DEFAULT '',
    masked_number TEXT NOT NULL DEFAULT '',
    balance_paise BIGINT NOT NULL DEFAULT 0,
    is_credit_card BOOLEAN NOT NULL DEFAULT FALSE,
    credit_limit_paise BIGINT,
    statement_cycle_day INTEGER,
    due_day INTEGER,
    minimum_balance_paise BIGINT NOT NULL DEFAULT 0,
    interest_rate_bps INTEGER NOT NULL DEFAULT 0,
    interest_calculation_method TEXT NOT NULL DEFAULT 'DAILY',
    interest_credit_frequency TEXT NOT NULL DEFAULT 'QUARTERLY',
    last_interest_posting_epoch_day BIGINT,
    interest_rate_schedule TEXT NOT NULL DEFAULT '',
    is_slice_atom BOOLEAN NOT NULL DEFAULT FALSE,
    parent_account_sync_id UUID,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_accounts_parent_sync_id
    ON public.accounts (user_id, parent_account_sync_id)
    WHERE parent_account_sync_id IS NOT NULL;

-- 2. categories
CREATE TABLE IF NOT EXISTS public.categories (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    is_income_category BOOLEAN NOT NULL DEFAULT FALSE,
    is_system_fallback BOOLEAN NOT NULL DEFAULT FALSE,
    is_system_category BOOLEAN NOT NULL DEFAULT FALSE,
    color_hex TEXT,
    icon_name TEXT,
    is_disabled BOOLEAN NOT NULL DEFAULT FALSE,
    record_as_income BOOLEAN NOT NULL DEFAULT TRUE,
    external_key TEXT,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_categories_user_external_key
    ON public.categories (user_id, external_key)
    WHERE external_key IS NOT NULL AND deleted_at IS NULL;

-- 3. transactions
CREATE TABLE IF NOT EXISTS public.transactions (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    date_epoch_day BIGINT NOT NULL,
    description TEXT NOT NULL,
    amount_paise BIGINT NOT NULL,
    category_sync_id UUID,
    account_sync_id UUID,
    type TEXT NOT NULL DEFAULT 'EXPENSE',
    is_shared BOOLEAN NOT NULL DEFAULT FALSE,
    my_share_paise BIGINT,
    shared_with TEXT NOT NULL DEFAULT '',
    destination_account_sync_id UUID,
    is_excluded_from_reports BOOLEAN NOT NULL DEFAULT FALSE,
    original_expense_sync_id UUID,
    is_loan_repayment BOOLEAN NOT NULL DEFAULT FALSE,
    split_details TEXT NOT NULL DEFAULT '',
    record_as_income BOOLEAN NOT NULL DEFAULT TRUE,
    keep_in_account_balance BOOLEAN NOT NULL DEFAULT FALSE,
    is_statement_verified BOOLEAN NOT NULL DEFAULT FALSE,
    settlement_group_id TEXT,
    is_settlement_roundoff BOOLEAN NOT NULL DEFAULT FALSE,
    affects_wallet_balance BOOLEAN NOT NULL DEFAULT TRUE,
    original_pending_paise BIGINT,
    actual_settled_paise BIGINT,
    external_hash TEXT,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_transactions_date ON public.transactions (user_id, date_epoch_day);
CREATE INDEX IF NOT EXISTS idx_transactions_account_sync_id ON public.transactions (user_id, account_sync_id);
CREATE INDEX IF NOT EXISTS idx_transactions_dest_account_sync_id ON public.transactions (user_id, destination_account_sync_id);
CREATE INDEX IF NOT EXISTS idx_transactions_category_sync_id ON public.transactions (user_id, category_sync_id);
CREATE INDEX IF NOT EXISTS idx_transactions_original_expense_sync_id ON public.transactions (user_id, original_expense_sync_id);
CREATE INDEX IF NOT EXISTS idx_transactions_settlement_group_id ON public.transactions (user_id, settlement_group_id);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_transactions_user_external_hash
    ON public.transactions (user_id, external_hash)
    WHERE external_hash IS NOT NULL AND deleted_at IS NULL;

-- 4. budgets
CREATE TABLE IF NOT EXISTS public.budgets (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    category_sync_id UUID NOT NULL,
    month_key TEXT NOT NULL,
    limit_paise BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_budgets_category_sync_id ON public.budgets (user_id, category_sync_id);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_budgets_user_category_month
    ON public.budgets (user_id, category_sync_id, month_key)
    WHERE deleted_at IS NULL;

-- 5. loans
CREATE TABLE IF NOT EXISTS public.loans (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    original_principal_paise BIGINT NOT NULL,
    current_outstanding_paise BIGINT NOT NULL,
    interest_rate_bps INTEGER NOT NULL,
    emi_paise BIGINT NOT NULL,
    next_due_epoch_day BIGINT NOT NULL,
    remaining_tenure_months INTEGER NOT NULL,
    principal_paid_paise BIGINT NOT NULL,
    interest_paid_paise BIGINT NOT NULL,
    include_in_net_worth BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);

-- 6. owed
CREATE TABLE IF NOT EXISTS public.owed (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    person_name TEXT NOT NULL,
    amount_paise BIGINT NOT NULL,
    direction TEXT NOT NULL,
    note TEXT NOT NULL DEFAULT '',
    source_transaction_sync_id UUID,
    original_amount_paise BIGINT NOT NULL DEFAULT 0,
    repaid_amount_paise BIGINT NOT NULL DEFAULT 0,
    linked_transaction_sync_id UUID,
    is_settlement BOOLEAN NOT NULL DEFAULT FALSE,
    date_epoch_day BIGINT,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_owed_source_tx_sync_id ON public.owed (user_id, source_transaction_sync_id);
CREATE INDEX IF NOT EXISTS idx_owed_linked_tx_sync_id ON public.owed (user_id, linked_transaction_sync_id);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_owed_user_linked_tx
    ON public.owed (user_id, linked_transaction_sync_id)
    WHERE linked_transaction_sync_id IS NOT NULL AND deleted_at IS NULL;

-- 7. settlement_allocations
CREATE TABLE IF NOT EXISTS public.settlement_allocations (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    settlement_transaction_sync_id UUID NOT NULL,
    owed_sync_id UUID NOT NULL,
    applied_paise BIGINT NOT NULL,
    person_name TEXT NOT NULL,
    direction TEXT NOT NULL,
    date_epoch_day BIGINT NOT NULL,
    affected_account_balance BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_settlement_alloc_tx_sync_id ON public.settlement_allocations (user_id, settlement_transaction_sync_id);
CREATE INDEX IF NOT EXISTS idx_settlement_alloc_owed_sync_id ON public.settlement_allocations (user_id, owed_sync_id);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_settlement_allocations_user_tx_owed
    ON public.settlement_allocations (user_id, settlement_transaction_sync_id, owed_sync_id)
    WHERE deleted_at IS NULL;

-- 8. people
CREATE TABLE IF NOT EXISTS public.people (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    normalized_name TEXT NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_people_normalized_name ON public.people (user_id, normalized_name);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_people_user_normalized_name
    ON public.people (user_id, normalized_name)
    WHERE deleted_at IS NULL;

-- 9. card_payments
CREATE TABLE IF NOT EXISTS public.card_payments (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    card_account_sync_id UUID NOT NULL,
    source_account_sync_id UUID,
    amount_paise BIGINT NOT NULL,
    date_epoch_day BIGINT NOT NULL,
    transaction_sync_id UUID,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_card_payments_card_sync_id ON public.card_payments (user_id, card_account_sync_id);
CREATE INDEX IF NOT EXISTS idx_card_payments_source_sync_id ON public.card_payments (user_id, source_account_sync_id);
CREATE INDEX IF NOT EXISTS idx_card_payments_tx_sync_id ON public.card_payments (user_id, transaction_sync_id);

-- 10. fixed_deposits
CREATE TABLE IF NOT EXISTS public.fixed_deposits (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    linked_account_sync_id UUID NOT NULL,
    principal_paise BIGINT NOT NULL,
    interest_rate_bps INTEGER NOT NULL,
    start_date_epoch_day BIGINT NOT NULL,
    maturity_date_epoch_day BIGINT NOT NULL,
    maturity_amount_paise BIGINT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    compounding_frequency TEXT NOT NULL DEFAULT 'QUARTERLY',
    is_existing BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_fixed_deposits_account_sync_id ON public.fixed_deposits (user_id, linked_account_sync_id);

-- 11. recurring_transactions
CREATE TABLE IF NOT EXISTS public.recurring_transactions (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    description TEXT NOT NULL,
    amount_paise BIGINT NOT NULL,
    category_sync_id UUID,
    account_sync_id UUID NOT NULL,
    type TEXT NOT NULL DEFAULT 'EXPENSE',
    frequency TEXT NOT NULL DEFAULT 'MONTHLY',
    start_date_epoch_day BIGINT NOT NULL,
    end_date_epoch_day BIGINT,
    next_occurrence_epoch_day BIGINT NOT NULL,
    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    is_shared BOOLEAN NOT NULL DEFAULT FALSE,
    my_share_paise BIGINT,
    shared_with TEXT NOT NULL DEFAULT '',
    destination_account_sync_id UUID,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_recurring_tx_category_sync_id ON public.recurring_transactions (user_id, category_sync_id);
CREATE INDEX IF NOT EXISTS idx_recurring_tx_account_sync_id ON public.recurring_transactions (user_id, account_sync_id);
CREATE INDEX IF NOT EXISTS idx_recurring_tx_dest_account_sync_id ON public.recurring_transactions (user_id, destination_account_sync_id);

-- 12. recurring_occurrences
CREATE TABLE IF NOT EXISTS public.recurring_occurrences (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    schedule_sync_id UUID NOT NULL,
    occurrence_epoch_day BIGINT NOT NULL,
    transaction_sync_id UUID NOT NULL,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_recurring_occ_tx_sync_id ON public.recurring_occurrences (user_id, transaction_sync_id);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_recurring_occurrences_user_schedule_day
    ON public.recurring_occurrences (user_id, schedule_sync_id, occurrence_epoch_day)
    WHERE deleted_at IS NULL;

-- 13. merchant_rules
CREATE TABLE IF NOT EXISTS public.merchant_rules (
    sync_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    normalized_merchant TEXT NOT NULL,
    category_sync_id UUID,
    default_type TEXT NOT NULL DEFAULT 'EXPENSE',
    match_count INTEGER NOT NULL DEFAULT 1,
    last_updated_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    server_updated_at BIGINT NOT NULL,
    deleted_at BIGINT
);
CREATE INDEX IF NOT EXISTS idx_merchant_rules_category_sync_id ON public.merchant_rules (user_id, category_sync_id);
CREATE UNIQUE INDEX IF NOT EXISTS uidx_merchant_rules_user_normalized
    ON public.merchant_rules (user_id, normalized_merchant)
    WHERE deleted_at IS NULL;

-- Shared pull-cursor index, server_updated_at trigger, and strict per-user RLS on all 13 synced tables
DO $$
DECLARE
    t TEXT;
    synced_tables TEXT[] := ARRAY[
        'accounts',
        'categories',
        'transactions',
        'budgets',
        'loans',
        'owed',
        'settlement_allocations',
        'people',
        'card_payments',
        'fixed_deposits',
        'recurring_transactions',
        'recurring_occurrences',
        'merchant_rules'
    ];
BEGIN
    FOREACH t IN ARRAY synced_tables LOOP
        EXECUTE format(
            'CREATE INDEX IF NOT EXISTS %I ON public.%I (user_id, server_updated_at)',
            'idx_' || t || '_user_server_updated_at',
            t
        );

        EXECUTE format('DROP TRIGGER IF EXISTS trg_set_server_updated_at ON public.%I', t);
        EXECUTE format(
            'CREATE TRIGGER trg_set_server_updated_at
             BEFORE INSERT OR UPDATE ON public.%I
             FOR EACH ROW
             EXECUTE FUNCTION public.set_server_updated_at()',
            t
        );

        EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', t);

        EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_select_own', t);
        EXECUTE format(
            'CREATE POLICY %I ON public.%I FOR SELECT USING (auth.uid() = user_id)',
            t || '_select_own',
            t
        );

        EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_insert_own', t);
        EXECUTE format(
            'CREATE POLICY %I ON public.%I FOR INSERT WITH CHECK (auth.uid() = user_id)',
            t || '_insert_own',
            t
        );

        EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_update_own', t);
        EXECUTE format(
            'CREATE POLICY %I ON public.%I FOR UPDATE USING (auth.uid() = user_id) WITH CHECK (auth.uid() = user_id)',
            t || '_update_own',
            t
        );

        EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', t || '_delete_own', t);
        EXECUTE format(
            'CREATE POLICY %I ON public.%I FOR DELETE USING (auth.uid() = user_id)',
            t || '_delete_own',
            t
        );
    END LOOP;
END $$;
