-- Private demo sign-in is disabled until an operator grants access to one
-- verified Telegram account. Delete its row to disable future quick sign-ins.
CREATE TABLE IF NOT EXISTS telegram_demo_access (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    telegram_user_id BIGINT NOT NULL UNIQUE CHECK (telegram_user_id > 0)
);
