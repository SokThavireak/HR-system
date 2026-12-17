-- Run after M1_M3_worksite_geofence_telegram.sql and before deploying the API.
-- Unattributed legacy logs and departments stay private until ownership is known.
BEGIN;
SET LOCAL lock_timeout = '5s';

ALTER TABLE roles DROP CONSTRAINT IF EXISTS roles_name_check;
ALTER TABLE roles ADD CONSTRAINT roles_name_check CHECK (
    name IN ('ROLE_SUPER_ADMIN', 'ROLE_SUPER_ADMIN_VIEWER', 'ROLE_HR_ADMIN', 'ROLE_HR_VIEWER', 'ROLE_EMPLOYEE')
);

ALTER TABLE activity_logs ADD COLUMN IF NOT EXISTS worksite_id bigint REFERENCES worksites(id);
ALTER TABLE departments ADD COLUMN IF NOT EXISTS worksite_id bigint REFERENCES worksites(id);
CREATE INDEX IF NOT EXISTS idx_activity_site_time ON activity_logs (worksite_id, timestamp DESC);

-- Replace the old global unique name rule while preserving uniqueness within a site.
DO $$
DECLARE
    old_key text;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid = 'departments'::regclass
                   AND conname = 'uq_department_site_name') THEN
        ALTER TABLE departments ADD CONSTRAINT uq_department_site_name UNIQUE (worksite_id, name);
    END IF;
    FOR old_key IN SELECT conname FROM pg_constraint WHERE conrelid = 'departments'::regclass
        AND contype = 'u' AND pg_get_constraintdef(oid) = 'UNIQUE (name)'
    LOOP
        EXECUTE format('ALTER TABLE departments DROP CONSTRAINT %I', old_key);
    END LOOP;
END $$;
COMMIT;
