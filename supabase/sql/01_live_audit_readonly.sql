-- SpendWise Cloud Sync — Live Supabase Read-Only Audit
-- Safe 100% read-only diagnostic queries (SELECT only; zero DDL or DML).
-- Run in Supabase SQL Editor BEFORE applying 003_sync_integrity.sql or syncing v2.6.0.

-- 1. Active vs tombstoned row counts across all 13 synced tables
SELECT table_name, user_id, active_rows, tombstoned_rows, total_rows
FROM (
    SELECT 'accounts' AS table_name, user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL) AS active_rows, COUNT(*) FILTER (WHERE deleted_at IS NOT NULL) AS tombstoned_rows, COUNT(*) AS total_rows FROM public.accounts GROUP BY user_id
    UNION ALL
    SELECT 'categories', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.categories GROUP BY user_id
    UNION ALL
    SELECT 'transactions', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.transactions GROUP BY user_id
    UNION ALL
    SELECT 'budgets', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.budgets GROUP BY user_id
    UNION ALL
    SELECT 'loans', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.loans GROUP BY user_id
    UNION ALL
    SELECT 'owed', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.owed GROUP BY user_id
    UNION ALL
    SELECT 'settlement_allocations', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.settlement_allocations GROUP BY user_id
    UNION ALL
    SELECT 'people', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.people GROUP BY user_id
    UNION ALL
    SELECT 'card_payments', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.card_payments GROUP BY user_id
    UNION ALL
    SELECT 'fixed_deposits', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.fixed_deposits GROUP BY user_id
    UNION ALL
    SELECT 'recurring_transactions', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.recurring_transactions GROUP BY user_id
    UNION ALL
    SELECT 'recurring_occurrences', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.recurring_occurrences GROUP BY user_id
    UNION ALL
    SELECT 'merchant_rules', user_id, COUNT(*) FILTER (WHERE deleted_at IS NULL), COUNT(*) FILTER (WHERE deleted_at IS NOT NULL), COUNT(*) FROM public.merchant_rules GROUP BY user_id
) counts
ORDER BY user_id, table_name;

-- 2. Live Postgres column nullability & partial unique index parity check
SELECT table_name, column_name, is_nullable, data_type
FROM information_schema.columns
WHERE table_schema = 'public'
  AND (
      (table_name = 'card_payments' AND column_name = 'source_account_sync_id') OR
      (table_name = 'recurring_transactions' AND column_name = 'category_sync_id')
  )
ORDER BY table_name, column_name;

SELECT tablename, indexname, indexdef
FROM pg_indexes
WHERE schemaname = 'public'
  AND tablename IN (
      'accounts', 'categories', 'transactions', 'budgets', 'owed',
      'settlement_allocations', 'people', 'card_payments',
      'recurring_occurrences', 'merchant_rules'
  )
ORDER BY tablename, indexname;

-- 3. Duplicate active accounts (e.g. multiple "Cash" / "Cash Wallet" starter wallets)
SELECT
    user_id,
    LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')) AS normalized_name,
    is_credit_card,
    COUNT(*) AS active_count,
    ARRAY_AGG(sync_id ORDER BY server_updated_at DESC, updated_at DESC) AS sync_ids,
    ARRAY_AGG(balance_paise ORDER BY server_updated_at DESC, updated_at DESC) AS balances_paise
FROM public.accounts
WHERE deleted_at IS NULL
GROUP BY user_id, LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')), is_credit_card
HAVING COUNT(*) > 1;

-- 4. Active categories inventory & anomalies (legacy names, null external_key, wrong record_as_income, duplicates)
SELECT
    user_id,
    sync_id,
    name,
    is_income_category,
    is_system_fallback,
    is_system_category,
    record_as_income,
    external_key,
    updated_at,
    server_updated_at,
    CASE
        WHEN LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')) IN ('food', 'bills', 'refunds', 'freelance', 'freelance income', 'other income', 'fd interest')
            THEN 'LEGACY_CATEGORY_TO_CONSOLIDATE'
        WHEN is_income_category = TRUE AND LOWER(BTRIM(name)) IN ('redemption', 'return') AND record_as_income = TRUE
            THEN 'FIX_RECORD_AS_INCOME_TO_FALSE'
        WHEN external_key IS NULL AND LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')) IN (
            'other', 'bills and utilities', 'food and dining', 'groceries', 'investment',
            'loan repayment', 'net settlement round-off', 'rent', 'shopping', 'transport',
            'cashback', 'dividend', 'interest', 'redemption', 'refund', 'return', 'salary', 'transfer'
        )
            THEN 'MISSING_CANONICAL_EXTERNAL_KEY'
        ELSE 'OK_OR_CUSTOM'
    END AS audit_status
FROM public.categories
WHERE deleted_at IS NULL
ORDER BY user_id, is_income_category, name, sync_id;

SELECT
    user_id,
    LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')) AS normalized_name,
    is_income_category,
    COUNT(*) AS active_count,
    ARRAY_AGG(sync_id ORDER BY server_updated_at DESC) AS sync_ids
FROM public.categories
WHERE deleted_at IS NULL
GROUP BY user_id, LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')), is_income_category
HAVING COUNT(*) > 1;

-- 5. Suspicious duplicate active transactions (exact external_hash duplicates & exact ledger-signature collisions)
SELECT
    user_id,
    external_hash,
    COUNT(*) AS active_count,
    ARRAY_AGG(sync_id ORDER BY server_updated_at DESC) AS sync_ids
FROM public.transactions
WHERE deleted_at IS NULL
  AND external_hash IS NOT NULL
GROUP BY user_id, external_hash
HAVING COUNT(*) > 1;

SELECT
    user_id,
    account_sync_id,
    date_epoch_day,
    amount_paise,
    type,
    LOWER(REGEXP_REPLACE(BTRIM(description), '\s+', ' ', 'g')) AS normalized_desc,
    COUNT(*) AS same_day_identical_count,
    ARRAY_AGG(sync_id ORDER BY server_updated_at DESC, updated_at DESC) AS sync_ids,
    ARRAY_AGG(external_hash ORDER BY server_updated_at DESC, updated_at DESC) AS external_hashes
FROM public.transactions
WHERE deleted_at IS NULL
GROUP BY
    user_id,
    account_sync_id,
    date_epoch_day,
    amount_paise,
    type,
    LOWER(REGEXP_REPLACE(BTRIM(description), '\s+', ' ', 'g'))
HAVING COUNT(*) > 1
ORDER BY user_id, date_epoch_day DESC, amount_paise DESC;

-- 6. Stored balance vs active wallet ledger net per account (drift inspection)
WITH ledger_effects AS (
    SELECT
        t.user_id,
        t.account_sync_id AS acct_sync_id,
        SUM(
            CASE
                WHEN t.affects_wallet_balance = FALSE OR t.is_settlement_roundoff = TRUE THEN 0
                WHEN t.is_excluded_from_reports = TRUE
                     AND t.is_loan_repayment = FALSE
                     AND t.keep_in_account_balance = FALSE
                     AND (t.original_expense_sync_id IS NULL OR t.is_loan_repayment = TRUE)
                     AND NOT EXISTS (
                         SELECT 1 FROM public.settlement_allocations sa
                         WHERE sa.user_id = t.user_id
                           AND sa.settlement_transaction_sync_id = t.sync_id
                           AND sa.deleted_at IS NULL
                           AND sa.affected_account_balance = TRUE
                     )
                     AND NOT EXISTS (
                         SELECT 1 FROM public.owed o
                         WHERE o.user_id = t.user_id
                           AND o.linked_transaction_sync_id = t.sync_id
                           AND o.deleted_at IS NULL
                     )
                    THEN 0
                WHEN t.type = 'INCOME' THEN CASE WHEN a.is_credit_card THEN -t.amount_paise ELSE t.amount_paise END
                WHEN t.type = 'EXPENSE' THEN CASE WHEN a.is_credit_card THEN t.amount_paise ELSE -t.amount_paise END
                WHEN t.type = 'TRANSFER' THEN CASE WHEN a.is_credit_card THEN t.amount_paise ELSE -t.amount_paise END
                ELSE 0
            END
        ) AS out_delta
    FROM public.transactions t
    JOIN public.accounts a ON a.sync_id = t.account_sync_id AND a.user_id = t.user_id
    WHERE t.deleted_at IS NULL
    GROUP BY t.user_id, t.account_sync_id
),
dest_effects AS (
    SELECT
        t.user_id,
        t.destination_account_sync_id AS acct_sync_id,
        SUM(
            CASE
                WHEN t.type <> 'TRANSFER' OR t.affects_wallet_balance = FALSE OR t.is_settlement_roundoff = TRUE THEN 0
                ELSE CASE WHEN a.is_credit_card THEN -t.amount_paise ELSE t.amount_paise END
            END
        ) AS in_delta
    FROM public.transactions t
    JOIN public.accounts a ON a.sync_id = t.destination_account_sync_id AND a.user_id = t.user_id
    WHERE t.deleted_at IS NULL
    GROUP BY t.user_id, t.destination_account_sync_id
)
SELECT
    a.user_id,
    a.sync_id,
    a.name,
    a.is_credit_card,
    a.balance_paise AS stored_balance_paise,
    COALESCE(le.out_delta, 0) + COALESCE(de.in_delta, 0) AS ledger_net_paise,
    a.balance_paise - (COALESCE(le.out_delta, 0) + COALESCE(de.in_delta, 0)) AS implied_opening_paise
FROM public.accounts a
LEFT JOIN ledger_effects le ON le.user_id = a.user_id AND le.acct_sync_id = a.sync_id
LEFT JOIN dest_effects de ON de.user_id = a.user_id AND de.acct_sync_id = a.sync_id
WHERE a.deleted_at IS NULL
ORDER BY a.user_id, a.name;

-- 7. Orphaned / dangling or tombstoned FK references across active rows
SELECT 'tx_missing_or_tombstoned_category' AS issue, t.user_id, t.sync_id, t.description AS detail
FROM public.transactions t
LEFT JOIN public.categories c ON c.sync_id = t.category_sync_id AND c.user_id = t.user_id AND c.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.type <> 'TRANSFER' AND t.category_sync_id IS NOT NULL AND c.sync_id IS NULL
UNION ALL
SELECT 'tx_missing_or_tombstoned_account', t.user_id, t.sync_id, t.description
FROM public.transactions t
LEFT JOIN public.accounts a ON a.sync_id = t.account_sync_id AND a.user_id = t.user_id AND a.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.account_sync_id IS NOT NULL AND a.sync_id IS NULL
UNION ALL
SELECT 'tx_missing_or_tombstoned_original_expense', t.user_id, t.sync_id, t.description
FROM public.transactions t
LEFT JOIN public.transactions p ON p.sync_id = t.original_expense_sync_id AND p.user_id = t.user_id AND p.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.is_loan_repayment = FALSE AND t.original_expense_sync_id IS NOT NULL AND p.sync_id IS NULL
UNION ALL
SELECT 'tx_missing_or_tombstoned_loan_parent', t.user_id, t.sync_id, t.description
FROM public.transactions t
LEFT JOIN public.loans l ON l.sync_id = t.original_expense_sync_id AND l.user_id = t.user_id AND l.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.is_loan_repayment = TRUE AND t.original_expense_sync_id IS NOT NULL AND l.sync_id IS NULL
UNION ALL
SELECT 'merchant_rule_missing_or_tombstoned_category', m.user_id, m.sync_id, m.normalized_merchant
FROM public.merchant_rules m
LEFT JOIN public.categories c ON c.sync_id = m.category_sync_id AND c.user_id = m.user_id AND c.deleted_at IS NULL
WHERE m.deleted_at IS NULL AND m.default_type <> 'TRANSFER' AND m.category_sync_id IS NOT NULL AND c.sync_id IS NULL
UNION ALL
SELECT 'budget_missing_or_tombstoned_category', b.user_id, b.sync_id, b.month_key
FROM public.budgets b
LEFT JOIN public.categories c ON c.sync_id = b.category_sync_id AND c.user_id = b.user_id AND c.deleted_at IS NULL
WHERE b.deleted_at IS NULL AND c.sync_id IS NULL;

-- 8. Duplicate active keys in owed, settlement_allocations, people, budgets, recurring_occurrences, merchant_rules
SELECT 'dup_owed_linked_tx' AS issue, user_id, linked_transaction_sync_id::text AS conflict_key, COUNT(*) AS cnt
FROM public.owed WHERE deleted_at IS NULL AND linked_transaction_sync_id IS NOT NULL GROUP BY user_id, linked_transaction_sync_id HAVING COUNT(*) > 1
UNION ALL
SELECT 'dup_settlement_alloc', user_id, settlement_transaction_sync_id::text || ':' || owed_sync_id::text, COUNT(*)
FROM public.settlement_allocations WHERE deleted_at IS NULL GROUP BY user_id, settlement_transaction_sync_id, owed_sync_id HAVING COUNT(*) > 1
UNION ALL
SELECT 'dup_people_normalized', user_id, normalized_name, COUNT(*)
FROM public.people WHERE deleted_at IS NULL GROUP BY user_id, normalized_name HAVING COUNT(*) > 1
UNION ALL
SELECT 'dup_budgets_cat_month', user_id, category_sync_id::text || ':' || month_key, COUNT(*)
FROM public.budgets WHERE deleted_at IS NULL GROUP BY user_id, category_sync_id, month_key HAVING COUNT(*) > 1
UNION ALL
SELECT 'dup_recurring_occurrence', user_id, schedule_sync_id::text || ':' || occurrence_epoch_day::text, COUNT(*)
FROM public.recurring_occurrences WHERE deleted_at IS NULL GROUP BY user_id, schedule_sync_id, occurrence_epoch_day HAVING COUNT(*) > 1
UNION ALL
SELECT 'dup_merchant_rule', user_id, normalized_merchant, COUNT(*)
FROM public.merchant_rules WHERE deleted_at IS NULL GROUP BY user_id, normalized_merchant HAVING COUNT(*) > 1;
