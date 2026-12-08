-- SpendWise Cloud Sync — Post-Sync Verification Queries (Read-Only)
-- Safe 100% read-only checks (SELECT only; zero DDL or DML).
-- Run AFTER 003_sync_integrity.sql AND syncing the upgraded v2.6.0 app.

-- 1. Verify 19 canonical categories per user (zero legacy active names, exact record_as_income flags)
SELECT
    user_id,
    COUNT(*) FILTER (WHERE deleted_at IS NULL) AS total_active_categories,
    COUNT(*) FILTER (WHERE deleted_at IS NULL AND external_key IS NOT NULL) AS canonical_keyed_count,
    COUNT(*) FILTER (
        WHERE deleted_at IS NULL
          AND LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')) IN (
              'food', 'bills', 'refunds', 'freelance', 'freelance income', 'other income', 'fd interest'
          )
    ) AS remaining_legacy_active_count,
    COUNT(*) FILTER (
        WHERE deleted_at IS NULL
          AND is_income_category = TRUE
          AND external_key IN ('default_income_redemption', 'default_income_return')
          AND record_as_income = TRUE
    ) AS wrong_redemption_return_flag_count,
    COUNT(*) FILTER (
        WHERE deleted_at IS NULL
          AND external_key IN ('default_expense_other', 'default_income_transfer')
          AND is_system_fallback = FALSE
    ) AS missing_fallback_flag_count
FROM public.categories
GROUP BY user_id
ORDER BY user_id;

-- 2. Verify zero duplicate active Cash starter accounts
SELECT
    user_id,
    COUNT(*) AS active_cash_accounts
FROM public.accounts
WHERE deleted_at IS NULL
  AND is_credit_card = FALSE
  AND LOWER(REGEXP_REPLACE(BTRIM(name), '\s+', ' ', 'g')) IN ('cash', 'cash wallet')
GROUP BY user_id
ORDER BY user_id;

-- 3. Verify zero orphaned / tombstoned foreign keys across all tables
SELECT 'orphan_tx_category' AS check_name, COUNT(*) AS violation_count
FROM public.transactions t
LEFT JOIN public.categories c ON c.sync_id = t.category_sync_id AND c.user_id = t.user_id AND c.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.type <> 'TRANSFER' AND t.category_sync_id IS NOT NULL AND c.sync_id IS NULL
UNION ALL
SELECT 'orphan_tx_account', COUNT(*)
FROM public.transactions t
LEFT JOIN public.accounts a ON a.sync_id = t.account_sync_id AND a.user_id = t.user_id AND a.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.account_sync_id IS NOT NULL AND a.sync_id IS NULL
UNION ALL
SELECT 'orphan_tx_original_expense', COUNT(*)
FROM public.transactions t
LEFT JOIN public.transactions p ON p.sync_id = t.original_expense_sync_id AND p.user_id = t.user_id AND p.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.is_loan_repayment = FALSE AND t.original_expense_sync_id IS NOT NULL AND p.sync_id IS NULL
UNION ALL
SELECT 'orphan_tx_loan_parent', COUNT(*)
FROM public.transactions t
LEFT JOIN public.loans l ON l.sync_id = t.original_expense_sync_id AND l.user_id = t.user_id AND l.deleted_at IS NULL
WHERE t.deleted_at IS NULL AND t.is_loan_repayment = TRUE AND t.original_expense_sync_id IS NOT NULL AND l.sync_id IS NULL
UNION ALL
SELECT 'orphan_budget_category', COUNT(*)
FROM public.budgets b
LEFT JOIN public.categories c ON c.sync_id = b.category_sync_id AND c.user_id = b.user_id AND c.deleted_at IS NULL
WHERE b.deleted_at IS NULL AND c.sync_id IS NULL
UNION ALL
SELECT 'orphan_owed_source_tx', COUNT(*)
FROM public.owed o
LEFT JOIN public.transactions t ON t.sync_id = o.source_transaction_sync_id AND t.user_id = o.user_id AND t.deleted_at IS NULL
WHERE o.deleted_at IS NULL AND o.source_transaction_sync_id IS NOT NULL AND t.sync_id IS NULL
UNION ALL
SELECT 'orphan_owed_linked_tx', COUNT(*)
FROM public.owed o
LEFT JOIN public.transactions t ON t.sync_id = o.linked_transaction_sync_id AND t.user_id = o.user_id AND t.deleted_at IS NULL
WHERE o.deleted_at IS NULL AND o.linked_transaction_sync_id IS NOT NULL AND t.sync_id IS NULL
UNION ALL
SELECT 'orphan_alloc_settlement_tx', COUNT(*)
FROM public.settlement_allocations sa
LEFT JOIN public.transactions t ON t.sync_id = sa.settlement_transaction_sync_id AND t.user_id = sa.user_id AND t.deleted_at IS NULL
WHERE sa.deleted_at IS NULL AND t.sync_id IS NULL
UNION ALL
SELECT 'orphan_alloc_owed', COUNT(*)
FROM public.settlement_allocations sa
LEFT JOIN public.owed o ON o.sync_id = sa.owed_sync_id AND o.user_id = sa.user_id AND o.deleted_at IS NULL
WHERE sa.deleted_at IS NULL AND o.sync_id IS NULL
UNION ALL
SELECT 'orphan_card_payment_card', COUNT(*)
FROM public.card_payments cp
LEFT JOIN public.accounts a ON a.sync_id = cp.card_account_sync_id AND a.user_id = cp.user_id AND a.deleted_at IS NULL
WHERE cp.deleted_at IS NULL AND a.sync_id IS NULL
UNION ALL
SELECT 'orphan_card_payment_tx', COUNT(*)
FROM public.card_payments cp
LEFT JOIN public.transactions t ON t.sync_id = cp.transaction_sync_id AND t.user_id = cp.user_id AND t.deleted_at IS NULL
WHERE cp.deleted_at IS NULL AND cp.transaction_sync_id IS NOT NULL AND t.sync_id IS NULL
UNION ALL
SELECT 'orphan_merchant_rule_category', COUNT(*)
FROM public.merchant_rules mr
LEFT JOIN public.categories c ON c.sync_id = mr.category_sync_id AND c.user_id = mr.user_id AND c.deleted_at IS NULL
WHERE mr.deleted_at IS NULL AND mr.default_type <> 'TRANSFER' AND mr.category_sync_id IS NOT NULL AND c.sync_id IS NULL;

-- 4. Verify zero unique constraint duplicates across active rows and confirm all partial indexes exist
SELECT 'dup_active_tx_external_hash' AS check_name, COUNT(*) AS violation_count
FROM (
    SELECT user_id, external_hash FROM public.transactions
    WHERE deleted_at IS NULL AND external_hash IS NOT NULL
    GROUP BY user_id, external_hash HAVING COUNT(*) > 1
) x
UNION ALL
SELECT 'dup_active_owed_linked_tx', COUNT(*)
FROM (
    SELECT user_id, linked_transaction_sync_id FROM public.owed
    WHERE deleted_at IS NULL AND linked_transaction_sync_id IS NOT NULL
    GROUP BY user_id, linked_transaction_sync_id HAVING COUNT(*) > 1
) x
UNION ALL
SELECT 'dup_active_people_name', COUNT(*)
FROM (
    SELECT user_id, normalized_name FROM public.people
    WHERE deleted_at IS NULL
    GROUP BY user_id, normalized_name HAVING COUNT(*) > 1
) x
UNION ALL
SELECT 'dup_active_same_day_identical_tx', COUNT(*)
FROM (
    SELECT user_id, account_sync_id, date_epoch_day, amount_paise, type, LOWER(REGEXP_REPLACE(BTRIM(description), '\s+', ' ', 'g'))
    FROM public.transactions
    WHERE deleted_at IS NULL
    GROUP BY user_id, account_sync_id, date_epoch_day, amount_paise, type, LOWER(REGEXP_REPLACE(BTRIM(description), '\s+', ' ', 'g'))
    HAVING COUNT(*) > 1
) x;

SELECT indexname, tablename
FROM pg_indexes
WHERE schemaname = 'public'
  AND indexname IN (
      'uidx_categories_user_external_key',
      'uidx_transactions_user_external_hash',
      'uidx_budgets_user_category_month',
      'uidx_owed_user_linked_tx',
      'uidx_settlement_allocations_user_tx_owed',
      'uidx_people_user_normalized_name',
      'uidx_recurring_occurrences_user_schedule_day',
      'uidx_merchant_rules_user_normalized'
  )
ORDER BY indexname;
