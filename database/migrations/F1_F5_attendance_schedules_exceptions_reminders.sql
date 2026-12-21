-- F1-F5 Additive Schema Migration (PostgreSQL)
-- Adds worksite time zones, dated work schedules (including overnight shifts),
-- attendance schedule snapshots & single-open-shift protection, employee correction
-- workflow columns with idempotency, and durable missed-checkout reminder tracking.
-- Preserves all existing roles, user accounts, worksites, and historical attendance rows.
-- Safe to run multiple times with psql -X -v ON_ERROR_STOP=1.

BEGIN;

LOCK TABLE worksites, users, attendance, attendance_corrections IN SHARE ROW EXCLUSIVE MODE;

-- 1. Worksite IANA time zone (F4 / F2 / F1)
ALTER TABLE worksites
    ADD COLUMN IF NOT EXISTS timezone VARCHAR(64) NOT NULL DEFAULT 'Asia/Phnom_Penh';

-- 2. Employee Telegram reminder consent preference (F5: TRUE + consent_at = opted-in, FALSE = opted-out, NULL = unset)
-- Drop any inherited default/not-null from earlier drafts and clear legacy inherited TRUE values
-- that lack an explicit consent timestamp, while preserving explicit FALSE opt-outs and post-upgrade opt-ins.
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS telegram_reminders_enabled BOOLEAN,
    ADD COLUMN IF NOT EXISTS telegram_reminders_consent_at TIMESTAMPTZ;
ALTER TABLE users
    ALTER COLUMN telegram_reminders_enabled DROP DEFAULT,
    ALTER COLUMN telegram_reminders_enabled DROP NOT NULL;
UPDATE users
SET telegram_reminders_enabled = NULL
WHERE telegram_reminders_enabled = TRUE
  AND telegram_reminders_consent_at IS NULL;

-- 3. Dated work schedules supporting overnight shifts (F4)
CREATE TABLE IF NOT EXISTS work_schedules (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    worksite_id BIGINT NOT NULL REFERENCES worksites(id),
    start_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_date DATE NOT NULL,
    end_time TIME NOT NULL,
    timezone VARCHAR(64) NOT NULL,
    scheduled_start_at TIMESTAMPTZ NOT NULL,
    scheduled_end_at TIMESTAMPTZ NOT NULL,
    grace_minutes INTEGER NOT NULL DEFAULT 30,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_work_schedules_end_after_start CHECK (scheduled_end_at > scheduled_start_at),
    CONSTRAINT chk_work_schedules_grace_nonneg CHECK (grace_minutes >= 0)
);

CREATE INDEX IF NOT EXISTS idx_work_schedules_user_window
    ON work_schedules (user_id, active, scheduled_start_at, scheduled_end_at);

CREATE INDEX IF NOT EXISTS idx_work_schedules_site_date
    ON work_schedules (worksite_id, start_date);

-- 4. Attendance additive schedule snapshot & UTC instant columns (F1 / F4 / F2)
-- Existing rows keep NULL schedule_id and are never flagged as overdue.
ALTER TABLE attendance
    ADD COLUMN IF NOT EXISTS schedule_id BIGINT REFERENCES work_schedules(id),
    ADD COLUMN IF NOT EXISTS scheduled_start_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS scheduled_end_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS grace_minutes INTEGER,
    ADD COLUMN IF NOT EXISTS worksite_timezone VARCHAR(64),
    ADD COLUMN IF NOT EXISTS clock_in_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS clock_out_at TIMESTAMPTZ;

-- Guard against duplicate open shifts across midnight while preserving historical closed rows
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM attendance
        WHERE clock_in_time IS NOT NULL AND clock_out_time IS NULL
        GROUP BY user_id HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION 'Reconcile multiple open shifts for the same user before migration';
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_attendance_one_open_shift
    ON attendance (user_id)
    WHERE clock_in_time IS NOT NULL AND clock_out_time IS NULL;

-- 5. Employee correction workflow & idempotency columns (F3)
ALTER TABLE attendance_corrections
    ADD COLUMN IF NOT EXISTS workday DATE,
    ADD COLUMN IF NOT EXISTS requester_role VARCHAR(40),
    ADD COLUMN IF NOT EXISTS hr_reviewer_id BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS hr_reviewed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS hr_review_note VARCHAR(255),
    ADD COLUMN IF NOT EXISTS decision_note VARCHAR(255),
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);

UPDATE attendance_corrections
SET workday = CAST(after_in AS DATE)
WHERE workday IS NULL AND after_in IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_attendance_correction_user_idem
    ON attendance_corrections (user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- 6. Durable missed-checkout reminder delivery tracking (F5)
CREATE TABLE IF NOT EXISTS missed_checkout_reminders (
    id BIGSERIAL PRIMARY KEY,
    attendance_id BIGINT NOT NULL UNIQUE REFERENCES attendance(id),
    user_id BIGINT NOT NULL REFERENCES users(id),
    worksite_id BIGINT REFERENCES worksites(id),
    schedule_id BIGINT REFERENCES work_schedules(id),
    workday DATE NOT NULL,
    status VARCHAR(32) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    claimed_by VARCHAR(100),
    claimed_at TIMESTAMPTZ,
    sent_at TIMESTAMPTZ,
    last_attempt_at TIMESTAMPTZ,
    next_retry_at TIMESTAMPTZ,
    last_outcome_code VARCHAR(64),
    last_error_summary VARCHAR(255),
    telegram_message_id BIGINT,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_missed_checkout_reminders_status_retry
    ON missed_checkout_reminders (status, next_retry_at);

COMMIT;
