-- M1-M3 Additive Schema Migration (PostgreSQL)
-- Preserves all existing roles, user accounts, and historical attendance records.

-- Apply while writes are stopped. Run psql with ON_ERROR_STOP=1.
-- Do not merge duplicate employee/day records without a separate reconciliation.
BEGIN;
LOCK TABLE roles, users, attendance IN SHARE ROW EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM attendance GROUP BY user_id, date HAVING COUNT(*) > 1) THEN
        RAISE EXCEPTION 'Reconcile duplicate attendance days before migration';
    END IF;
END $$;

ALTER TABLE roles DROP CONSTRAINT IF EXISTS roles_name_check;
ALTER TABLE roles ADD CONSTRAINT roles_name_check CHECK (
    name IN ('ROLE_EMPLOYEE','ROLE_HR_VIEWER','ROLE_HR_ADMIN','ROLE_SUPER_ADMIN')
);

-- 1. Ensure ROLE_SUPER_ADMIN exists (also ensured by RoleInitializer on startup)
INSERT INTO roles (name, description)
VALUES ('ROLE_SUPER_ADMIN', 'Super Administrator with worksite and HR provisioning access')
ON CONFLICT (name) DO NOTHING;

-- 2. Worksites table (M1)
CREATE TABLE IF NOT EXISTS worksites (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL UNIQUE,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    geofence_radius_meters DOUBLE PRECISION NOT NULL DEFAULT 100.0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

-- 3. Nullable worksite assignment on users (existing users remain unassigned until assigned by Super Admin)
ALTER TABLE users
    ADD COLUMN IF NOT EXISTS worksite_id BIGINT REFERENCES worksites(id);

-- 4. Attendance geofence snapshots, idempotency keys, source, and optimistic lock version (M2)
ALTER TABLE attendance
    ADD COLUMN IF NOT EXISTS check_in_worksite_id BIGINT,
    ADD COLUMN IF NOT EXISTS check_in_worksite_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS check_in_distance_meters DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS check_in_accuracy_meters DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS check_in_idempotency_key VARCHAR(128),
    ADD COLUMN IF NOT EXISTS check_out_worksite_id BIGINT,
    ADD COLUMN IF NOT EXISTS check_out_worksite_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS check_out_distance_meters DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS check_out_accuracy_meters DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS check_out_idempotency_key VARCHAR(128),
    ADD COLUMN IF NOT EXISTS source VARCHAR(32),
    ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;

-- Enforce at most one attendance row per user per date
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conrelid = 'attendance'::regclass AND conname = 'uk_attendance_user_date'
    ) THEN
        ALTER TABLE attendance
            ADD CONSTRAINT uk_attendance_user_date UNIQUE (user_id, date);
    END IF;
END $$;

-- 5. Telegram single-use link tokens & 1:1 account links (M3)
CREATE TABLE IF NOT EXISTS telegram_link_tokens (
    id BIGSERIAL PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL REFERENCES users(id),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS telegram_account_links (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE REFERENCES users(id),
    telegram_user_id BIGINT NOT NULL UNIQUE,
    telegram_username VARCHAR(100),
    linked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    active BOOLEAN NOT NULL DEFAULT TRUE
);

UPDATE attendance SET version = 0 WHERE version IS NULL;
ALTER TABLE attendance ALTER COLUMN version SET NOT NULL;

-- Session records retain a hashed proof after revocation to prevent re-exchange.
CREATE TABLE IF NOT EXISTS telegram_sessions (
    id BIGSERIAL PRIMARY KEY,
    proof_hash VARCHAR(64) NOT NULL UNIQUE,
    session_hash VARCHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    link_id BIGINT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS attendance_corrections (
    id BIGSERIAL PRIMARY KEY,
    version BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES users(id),
    employee_id VARCHAR(255) NOT NULL,
    site_id BIGINT NOT NULL REFERENCES worksites(id),
    requester_id BIGINT NOT NULL REFERENCES users(id),
    decider_id BIGINT REFERENCES users(id),
    requested_at TIMESTAMPTZ NOT NULL,
    decided_at TIMESTAMPTZ,
    reason VARCHAR(255) NOT NULL,
    status VARCHAR(255) NOT NULL,
    original_id BIGINT,
    original_version BIGINT,
    before_in TIMESTAMP,
    before_out TIMESTAMP,
    after_in TIMESTAMP NOT NULL,
    after_out TIMESTAMP NOT NULL
);

COMMIT;
