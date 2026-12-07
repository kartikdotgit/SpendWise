-- Allow recurring TRANSFER schedules (local categoryId = 0) to sync without a category
ALTER TABLE public.recurring_transactions
    ALTER COLUMN category_sync_id DROP NOT NULL;
