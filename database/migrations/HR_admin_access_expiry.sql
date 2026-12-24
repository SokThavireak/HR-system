-- Optional access expiry for HR Admin accounts (null = unlimited; expired accounts are restricted until Super Admin extends)
BEGIN;
ALTER TABLE users ADD COLUMN IF NOT EXISTS access_expires_at TIMESTAMPTZ;
COMMIT;
