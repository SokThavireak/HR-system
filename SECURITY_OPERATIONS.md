# Security Operations & Deployment-Owner Runbook

This runbook documents the deployment-owner actions required alongside the F05 and F03 application hardening changes.

## 1. Required Production Environment Variables (F05)

The backend refuses to start if any of the following variables are missing, blank, or insecure:

| Property | Environment Variable | Requirement |
| --- | --- | --- |
| `spring.datasource.url` | `SPRING_DATASOURCE_URL` (or `NEON_DATABASE_URL`) | Required JDBC URL |
| `spring.datasource.username` | `SPRING_DATASOURCE_USERNAME` (or `NEON_DB_USER`) | Required DB username |
| `spring.datasource.password` | `SPRING_DATASOURCE_PASSWORD` (or `NEON_DB_PASSWORD`) | Required DB password |
| `app.jwt.secret` | `APP_JWT_SECRET` (or `JWT_SECRET`) | Required, >= 32 UTF-8 bytes, must not match retired default |

Optional demo seeding variables (must remain disabled in production):

- `APP_DEMO_SEED_ENABLED=false` (default)
- `APP_DEMO_SEED_RESET_DB=false` (default)

## 2. Deployment-Owner Secret Rotation Actions (F05)

Because literal database credentials and a static JWT signing secret were previously committed in tracked configuration and helper scripts, the deployment owner must complete these out-of-band actions:

1. **Rotate Database Credentials**
   - Generate a new strong password for every PostgreSQL / Neon role previously configured with the retired default password.
   - Update the secret store / deployment platform (`SPRING_DATASOURCE_PASSWORD` / `NEON_DB_PASSWORD` / connection string).
   - Revoke or terminate idle sessions using the old credentials if supported by the database provider.
2. **Rotate JWT Signing Secret**
   - Generate a fresh random >= 256-bit secret (for example: `openssl rand -base64 48`).
   - Set `APP_JWT_SECRET` in the deployment secret manager and restart the backend.
   - All tokens signed with the previous secret are immediately rejected; active users will re-authenticate.
3. **Audit Logs and Secret Exposure**
   - Confirm production log aggregation does not retain `.env` contents, SQL bind values (`SPRING_JPA_SHOW_SQL=false`), or debug Spring Security dumps (`SECURITY_LOG_LEVEL=INFO`).
   - Decide whether to purge historical commits containing the retired defaults (note: rotation above is mandatory regardless of git history cleanup).

## 3. Identifying and Remediating Previously Seeded Accounts (F03)

Prior versions of `DataSeeder` automatically created demo accounts on startup using embedded shared passwords and `@hrms.local` addresses. On existing databases, the deployment owner should audit and clean up these accounts:

### 3.1 Identify Potentially Seeded Accounts

```sql
SELECT u.id, u.employee_id, u.email, u.first_name, u.last_name, u.active, u.created_at,
       STRING_AGG(r.name, ', ') AS roles
FROM users u
LEFT JOIN user_roles ur ON ur.user_id = u.id
LEFT JOIN roles r ON r.id = ur.role_id
WHERE u.email LIKE '%@hrms.local'
   OR u.employee_id IN ('000001', '888888', '999999')
   OR (u.employee_id BETWEEN '000002' AND '000051')
GROUP BY u.id, u.employee_id, u.email, u.first_name, u.last_name, u.active, u.created_at
ORDER BY u.id;
```

### 3.2 Check for Duplicate Password Hashes (Optional Indicator of Shared Seeded Passwords)

Note that BCrypt uses random salts, so identical plaintext passwords produce different hashes unless the same precomputed hash string was reused (as `DataSeeder` did in a single run):

```sql
SELECT password, COUNT(*) AS account_count, ARRAY_AGG(email) AS emails
FROM users
GROUP BY password
HAVING COUNT(*) > 1;
```

### 3.3 Remediate Seeded Accounts

1. **Provision real HR administrator accounts** with unique, strong passwords before removing or disabling any seeded admin account.
2. **Disable or delete unused demo accounts** (for example, `viewer@hrms.local`, `employee@hrms.local`, and fictional `@hrms.local` employee rows):
   ```sql
   UPDATE users
   SET active = false
   WHERE email LIKE '%@hrms.local';
   ```
3. **Force password rotation** for any legitimate account that was initialized during earlier deployments, and verify `APP_DEMO_SEED_ENABLED` is `false` in all non-demo environments.
