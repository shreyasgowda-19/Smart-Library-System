-- Supabase PostgreSQL migration: Add USN login identity and mandatory first-login password change support to users
-- Additive migration: preserves all existing users (ADMIN, LIBRARIAN, STUDENT), borrowings, fines, and payment records untouched

ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS usn VARCHAR(30),
    ADD COLUMN IF NOT EXISTS is_usn_provisional BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS must_change_password BOOLEAN NOT NULL DEFAULT FALSE;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.users'::regclass
          AND conname = 'chk_users_usn_non_blank'
    ) THEN
        ALTER TABLE public.users
            ADD CONSTRAINT chk_users_usn_non_blank
                CHECK (usn IS NULL OR LENGTH(TRIM(usn)) > 0);
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_usn_upper
    ON public.users (UPPER(usn))
    WHERE usn IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_users_must_change_password
    ON public.users (must_change_password)
    WHERE must_change_password = TRUE;
