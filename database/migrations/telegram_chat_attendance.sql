-- Apply before deploying the bot when Hibernate schema updates are disabled.
ALTER TABLE telegram_account_links
    ADD COLUMN IF NOT EXISTS last_message_id BIGINT,
    ADD COLUMN IF NOT EXISTS location_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS pending_action VARCHAR(255);
