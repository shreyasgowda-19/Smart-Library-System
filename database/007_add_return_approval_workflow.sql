-- Supabase PostgreSQL schema for Smart Library Management System - Phase 7: Fine Payment & Admin Return Approval Workflow
-- Preserves all existing borrowings records and matches updated Borrowing entity & BorrowingStatus enum

ALTER TABLE borrowings
    ADD COLUMN IF NOT EXISTS return_request_date DATE,
    ADD COLUMN IF NOT EXISTS return_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS return_approved_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS return_approved_by_id BIGINT;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_borrowings_status'
    ) THEN
        ALTER TABLE borrowings DROP CONSTRAINT chk_borrowings_status;
    END IF;

    ALTER TABLE borrowings
        ADD CONSTRAINT chk_borrowings_status
            CHECK (status IN ('ISSUED', 'RETURN_REQUESTED', 'RETURNED', 'OVERDUE'));

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_borrowings_return_approved_by'
    ) THEN
        ALTER TABLE borrowings
            ADD CONSTRAINT fk_borrowings_return_approved_by
                FOREIGN KEY (return_approved_by_id) REFERENCES users (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_borrowings_return_request_date'
    ) THEN
        ALTER TABLE borrowings
            ADD CONSTRAINT chk_borrowings_return_request_date
                CHECK (return_request_date IS NULL OR return_request_date >= issue_date);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_borrowings_return_request_date ON borrowings (return_request_date);
CREATE INDEX IF NOT EXISTS idx_borrowings_return_approved_by_id ON borrowings (return_approved_by_id);
