-- Supabase PostgreSQL migration: Store SHA-256 raw payload digest alongside Razorpay event_id on payment_webhook_events
-- Additive migration: leaves migration 009 and existing tables untouched

ALTER TABLE payment_webhook_events
    ADD COLUMN IF NOT EXISTS payload_digest VARCHAR(64);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'public.payment_webhook_events'::regclass
          AND conname = 'uq_webhook_events_payload_digest'
    ) THEN
        ALTER TABLE payment_webhook_events
            ADD CONSTRAINT uq_webhook_events_payload_digest UNIQUE (payload_digest);
    END IF;
END $$;
