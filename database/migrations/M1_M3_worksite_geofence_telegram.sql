-- M1-M3 Additive Schema Migration (PostgreSQL)
-- Preserves all existing roles, user accounts, and historical attendance records.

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
        SELECT 1 FROM pg_constraint WHERE conname = 'uk_attendance_user_date'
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
