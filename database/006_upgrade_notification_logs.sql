-- Supabase PostgreSQL migration for Smart Library Management System - Phase 8: Automated Email Notifications
-- Preserves existing notification_logs records, backfills notification_date from sent_at,
-- and updates constraints for daily reminders and delivery outcome tracking.

ALTER TABLE notification_logs
    DROP CONSTRAINT IF EXISTS uq_notification_logs_borrowing_type,
    DROP CONSTRAINT IF EXISTS chk_notification_logs_type;

-- Add notification_date initially as nullable without a default so existing rows can be backfilled accurately
ALTER TABLE notification_logs
    ADD COLUMN IF NOT EXISTS notification_date DATE,
    ADD COLUMN IF NOT EXISTS delivery_status VARCHAR(20) NOT NULL DEFAULT 'SENT',
    ADD COLUMN IF NOT EXISTS error_message VARCHAR(500);

-- Backfill existing records using their original sent_at date in Asia/Kolkata, safely handling NULL sent_at values
UPDATE notification_logs
SET notification_date = COALESCE(
    (sent_at AT TIME ZONE 'Asia/Kolkata')::date,
    (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Kolkata')::date
)
WHERE notification_date IS NULL;

-- Enforce Asia/Kolkata default and NOT NULL only after backfilling existing records
ALTER TABLE notification_logs
    ALTER COLUMN notification_date SET DEFAULT ((CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Kolkata')::date),
    ALTER COLUMN notification_date SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_notification_logs_type'
    ) THEN
        ALTER TABLE notification_logs
            ADD CONSTRAINT chk_notification_logs_type CHECK (
                notification_type IN (
                    'BORROWING_CONFIRMATION',
                    'RETURN_CONFIRMATION',
                    'DUE_SOON_REMINDER',
                    'DUE_DATE_REMINDER',
                    'OVERDUE_NOTICE'
                )
            );
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_notification_logs_delivery_status'
    ) THEN
        ALTER TABLE notification_logs
            ADD CONSTRAINT chk_notification_logs_delivery_status CHECK (
                delivery_status IN ('SENT', 'FAILED', 'SKIPPED')
            );
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_notification_logs_date
    ON notification_logs (notification_date);

CREATE INDEX IF NOT EXISTS idx_notification_logs_delivery_status
    ON notification_logs (delivery_status);

-- Prevent duplicate successful emails per borrowing, type, and calendar date while allowing retries after failures
CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_logs_sent_daily
    ON notification_logs (borrowing_id, notification_type, notification_date)
    WHERE delivery_status = 'SENT';
