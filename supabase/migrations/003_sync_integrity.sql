-- SpendWise Cloud Sync Integrity & Schema Parity Migration (003)
-- Idempotent migration for Supabase Postgres (safe to re-run).
-- Non-destructive: soft-deletes duplicate active rows (never hard-DELETEs) before creating partial unique indexes.

BEGIN;

-- 1. Schema Parity with Room v27 DTOs
-- Allow standalone imported credit card repayments (sourceAccountId = 0 -> source_account_sync_id = NULL).
ALTER TABLE public.card_payments
    ALTER COLUMN source_account_sync_id DROP NOT NULL;

-- Ensure recurring TRANSFER schedules allow NULL category_sync_id (idempotent alignment with 002).
ALTER TABLE public.recurring_transactions
    ALTER COLUMN category_sync_id DROP NOT NULL;

-- 2. Normalize blank string tokens to NULL so partial unique indexes never index empty strings
UPDATE public.categories
SET external_key = NULL
WHERE external_key IS NOT NULL AND BTRIM(external_key) = '';

UPDATE public.transactions
SET external_hash = NULL
WHERE external_hash IS NOT NULL AND BTRIM(external_hash) = '';

UPDATE public.transactions
SET settlement_group_id = NULL
WHERE settlement_group_id IS NOT NULL AND BTRIM(settlement_group_id) = '';

-- 3. Non-destructive deduplication of active rows (keep latest server_updated_at, soft-delete older duplicates)

-- 3a. Categories sharing the same active external_key (clear external_key when tombstoning)
WITH ranked_categories AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, external_key
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.categories
    WHERE external_key IS NOT NULL
      AND deleted_at IS NULL
)
UPDATE public.categories c
SET
    deleted_at = COALESCE(c.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(c.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    external_key = NULL
FROM ranked_categories r
WHERE c.sync_id = r.sync_id
  AND r.rn > 1;

-- 3b. Empty unreferenced duplicate starter "Cash" / "Cash Wallet" accounts (preserve any non-zero / referenced account)
WITH cash_candidates AS (
    SELECT
        a.sync_id,
        a.user_id,
        a.balance_paise,
        a.server_updated_at,
        a.updated_at,
        (
            EXISTS (
                SELECT 1 FROM public.transactions t
                WHERE t.user_id = a.user_id AND t.deleted_at IS NULL
                  AND (t.account_sync_id = a.sync_id OR t.destination_account_sync_id = a.sync_id)
            ) OR EXISTS (
                SELECT 1 FROM public.recurring_transactions r
                WHERE r.user_id = a.user_id AND r.deleted_at IS NULL
                  AND (r.account_sync_id = a.sync_id OR r.destination_account_sync_id = a.sync_id)
            ) OR EXISTS (
                SELECT 1 FROM public.fixed_deposits f
                WHERE f.user_id = a.user_id AND f.deleted_at IS NULL
                  AND f.linked_account_sync_id = a.sync_id
            ) OR EXISTS (
                SELECT 1 FROM public.card_payments cp
                WHERE cp.user_id = a.user_id AND cp.deleted_at IS NULL
                  AND (cp.source_account_sync_id = a.sync_id OR cp.card_account_sync_id = a.sync_id)
            ) OR EXISTS (
                SELECT 1 FROM public.accounts child
                WHERE child.user_id = a.user_id AND child.deleted_at IS NULL
                  AND child.parent_account_sync_id = a.sync_id
            )
        ) AS has_refs
    FROM public.accounts a
    WHERE a.deleted_at IS NULL
      AND a.is_credit_card = FALSE
      AND LOWER(REGEXP_REPLACE(BTRIM(a.name), '\s+', ' ', 'g')) IN ('cash', 'cash wallet')
),
ranked_cash AS (
    SELECT
        sync_id,
        balance_paise,
        has_refs,
        ROW_NUMBER() OVER (
            PARTITION BY user_id
            ORDER BY has_refs DESC, (balance_paise <> 0) DESC, server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM cash_candidates
)
UPDATE public.accounts a
SET
    deleted_at = COALESCE(a.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(a.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_cash r
WHERE a.sync_id = r.sync_id
  AND r.rn > 1
  AND r.balance_paise = 0
  AND r.has_refs = FALSE;

-- 3c. Active transactions with duplicate external_hash
WITH ranked_tx_hashes AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, external_hash
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.transactions
    WHERE external_hash IS NOT NULL
      AND deleted_at IS NULL
)
UPDATE public.transactions t
SET
    deleted_at = COALESCE(t.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(t.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_tx_hashes r
WHERE t.sync_id = r.sync_id
  AND r.rn > 1;

-- 3d. Active budgets with duplicate (user_id, category_sync_id, month_key)
WITH ranked_budgets AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, category_sync_id, month_key
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.budgets
    WHERE deleted_at IS NULL
)
UPDATE public.budgets b
SET
    deleted_at = COALESCE(b.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(b.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_budgets r
WHERE b.sync_id = r.sync_id
  AND r.rn > 1;

-- 3e. Active owed rows with duplicate linked_transaction_sync_id
WITH ranked_owed_links AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, linked_transaction_sync_id
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.owed
    WHERE linked_transaction_sync_id IS NOT NULL
      AND deleted_at IS NULL
)
UPDATE public.owed o
SET
    deleted_at = COALESCE(o.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(o.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_owed_links r
WHERE o.sync_id = r.sync_id
  AND r.rn > 1;

-- 3f. Active settlement allocations with duplicate (user_id, settlement_transaction_sync_id, owed_sync_id)
WITH ranked_allocs AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, settlement_transaction_sync_id, owed_sync_id
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.settlement_allocations
    WHERE deleted_at IS NULL
)
UPDATE public.settlement_allocations sa
SET
    deleted_at = COALESCE(sa.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(sa.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_allocs r
WHERE sa.sync_id = r.sync_id
  AND r.rn > 1;

-- 3g. Active people with duplicate (user_id, normalized_name)
WITH ranked_people AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, normalized_name
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.people
    WHERE deleted_at IS NULL
)
UPDATE public.people p
SET
    deleted_at = COALESCE(p.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(p.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_people r
WHERE p.sync_id = r.sync_id
  AND r.rn > 1;

-- 3h. Active recurring_occurrences with duplicate (user_id, schedule_sync_id, occurrence_epoch_day)
WITH ranked_occurrences AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, schedule_sync_id, occurrence_epoch_day
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.recurring_occurrences
    WHERE deleted_at IS NULL
)
UPDATE public.recurring_occurrences ro
SET
    deleted_at = COALESCE(ro.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(ro.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_occurrences r
WHERE ro.sync_id = r.sync_id
  AND r.rn > 1;

-- 3i. Active merchant_rules with duplicate (user_id, normalized_merchant)
WITH ranked_rules AS (
    SELECT
        sync_id,
        ROW_NUMBER() OVER (
            PARTITION BY user_id, normalized_merchant
            ORDER BY server_updated_at DESC, updated_at DESC, sync_id DESC
        ) AS rn
    FROM public.merchant_rules
    WHERE deleted_at IS NULL
)
UPDATE public.merchant_rules mr
SET
    deleted_at = COALESCE(mr.deleted_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT),
    updated_at = GREATEST(mr.updated_at, (EXTRACT(EPOCH FROM clock_timestamp()) * 1000)::BIGINT)
FROM ranked_rules r
WHERE mr.sync_id = r.sync_id
  AND r.rn > 1;

-- 4. Partial unique indexes on active rows (deleted_at IS NULL) matching Room & repository invariants
CREATE UNIQUE INDEX IF NOT EXISTS uidx_categories_user_external_key
    ON public.categories (user_id, external_key)
    WHERE external_key IS NOT NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_transactions_user_external_hash
    ON public.transactions (user_id, external_hash)
    WHERE external_hash IS NOT NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_budgets_user_category_month
    ON public.budgets (user_id, category_sync_id, month_key)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_owed_user_linked_tx
    ON public.owed (user_id, linked_transaction_sync_id)
    WHERE linked_transaction_sync_id IS NOT NULL AND deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_settlement_allocations_user_tx_owed
    ON public.settlement_allocations (user_id, settlement_transaction_sync_id, owed_sync_id)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_people_user_normalized_name
    ON public.people (user_id, normalized_name)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_recurring_occurrences_user_schedule_day
    ON public.recurring_occurrences (user_id, schedule_sync_id, occurrence_epoch_day)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_merchant_rules_user_normalized
    ON public.merchant_rules (user_id, normalized_merchant)
    WHERE deleted_at IS NULL;

COMMIT;
