# Slasher accounts and migration

Slasher accounts will use a private API configured for each build environment. The production API origin, server, database, sender domain, and mail provider are owner decisions. Google sign-in and Drive restore remain available during development and migration.

## API contract

Use HTTPS and JSON. Production builds must disable registration and sign-in until the configured server passes the release checks below. The Android client will store only a refresh credential protected with an Android Keystore key. Keep access tokens in memory and avoid logging request bodies, credentials, or responses.

| Method and path | Behavior |
| --- | --- |
| POST /v1/auth/register | Accept an email and password. Return a generic accepted response and an opaque verification challenge. |
| POST /v1/auth/login | Verify the password. Return a short-lived login challenge for accounts enrolled in email verification. Issue a session only after the code succeeds. |
| POST /v1/auth/challenges/{id}/verify | Verify a code for its original purpose and atomically consume the challenge. A login challenge issues a session. Registration verifies the email. Recovery permits a single password reset. |
| POST /v1/auth/challenges/{id}/resend | Rate-limit retries and replace the previous code atomically. |
| POST /v1/auth/recovery | Respond generically and issue a challenge for eligible accounts. Recovery revokes active sessions after a reset and preserves any required login verification. |
| POST /v1/auth/refresh | Accept a JSON `refreshToken`. Return a new refresh token, access token, access lifetime and profile. Reuse of a rotated token revokes its session family. |
| POST /v1/auth/logout | Revoke the session family using the JSON `refreshToken` or a bearer access token. |
| GET /v1/me | Return the authenticated profile and security settings. |
| PATCH /v1/me/security | Require fresh authentication. Changing email requires verifying the new address before activation. |
| DELETE /v1/me | Require fresh authentication and explicit confirmation. Remove server account data and revoke sessions. |
| POST /v1/library/sync | Accept bounded batches of operations and a cursor. Derive the owner from the session and reject cross-account identifiers. |

Use a generated, immutable account ID. Store credential hashes, verified email, profile and verification preferences separately from sessions. Store verification challenges with purpose, owner, attempt count, expiration and consumed state. Hash the password with Argon2id. Store only a keyed digest of each random OTP, bound to its challenge ID and purpose. Apply attempt limits per challenge and throttles per account, IP, and destination. Apply the same public response format to requests for missing and registered accounts.

## Preserving existing libraries

Audit the Google identity, Drive restore, backup import, and account-scoped database paths together. Keep each current scope readable. Prove control of the source account with a recently verified Google identity token tied to its immutable subject. Require a valid Slasher session and recent verification of the destination account. Never link based on the displayed email.

Preview the merge before writing and keep a portable backup until migration is confirmed. Reuse logical track IDs and operation IDs for retries and duplicate handling. Merge playlist membership by stable member IDs and retain deletions. Preserve signed-in listening history without counting the same event twice. Keep device URIs and media files local. Defer cross-device synchronization until the backend can enforce ownership and replay-safe cursors on every request.

## Local development checks

Run `python -m unittest discover -s scripts/auth-dev -v`. Tests use temporary SQLite databases, a loopback HTTP server, and an in-memory or temporary-file mail adapter. They cover registration, verification, sign-in, resend, recovery, refresh replay, session revocation, and upgrade of the existing session table.

The Python reference uses salted scrypt and binds to loopback. The staging adapter writes mail for synthetic `.invalid` recipients to its protected test outbox. An optional SMTP adapter can send only to a single configured Gmail mailbox. Mail credentials stay in the server operator's Windows DPAPI store. Supply a protected data directory to the adapter. It keeps its SQLite database, OTP signing key and outbox there. Use a disposable directory for tests and keep those files outside source control.

## Private Android preview

Build with JDK 17 and Android SDK 36.

```powershell
.\gradlew.bat :app:assembleDebug -PslasherStagingBuild=true
```

Install the debug APK with application ID `com.slasher.app.staging`. This build requires the corresponding staging backend. The stable build uses the public release feed and the existing Google sign-in. Staging builds leave public update checks disabled.

The connection file is JSON with `version` set to `1`, the staging HTTPS `origin`, and a `ca` containing the base64 DER encoding of the test CA when using port 8443. Keep the CA private key on the server. Use an HTTPS Tailscale hostname for private device testing. For emulator testing use `https://localhost:8443`, a test TLS certificate for `localhost`, and `adb reverse tcp:8443 tcp:<server-tls-port>`. The app verifies both the certificate and hostname.

1. Open the account menu, tap **Conta Slasher de teste**, and save the connection the operator provided.
2. Register with an assigned test address and a disposable password. Use the registration code to confirm the address, then sign in with the separate sign-in code. Each code is valid for five minutes and resend is available after 60 seconds.
3. Reopen the account menu after restarting Slasher to restore the session. The test backend uses 15-minute access tokens and a 30-day maximum session lifetime. If the connection is unavailable, use **Tentar novamente**.
4. Use **Sair** while connected to revoke the session on the server. **Remover sessão deste aparelho** deletes the local credential when the server is unavailable. Use **Esqueci minha senha** to reset the password and revoke existing sessions for the account.

If the server rotates a credential but the app closes or loses the connection before saving the reply, the next restore can require signing in again with a fresh code.

For existing staging installations, back up the SQLite database before updating the server. The adapter adds tables for session families and refresh credentials while preserving the existing accounts and access sessions. If you roll back to the previous staging server, revoke the preview sessions by removing their rows from `sessions` using the digests in `session_access`, then clearing `refresh_tokens` while the server is stopped. The preview dialog verifies account sessions independently of the app's Google library scope. Use the stable app for Google library access and avoid real passwords and private listening data in staging.

## Owner inputs and release gates

1. Provide the production HTTPS API hostname, hosting and database access, and a deployment method.
2. Select an owned sender domain and transactional mail service. Verify the domain with the provider and publish its SPF, DKIM and DMARC records. Store credentials in the deployment secret store.
3. Test registration, login verification and recovery with the branded sender. Check delivery, expired and replayed codes, superseded codes, rate limits, and failed delivery. Keep development mail delivery isolated.
4. Test account authorization and Google migration on a backend staging environment. Confirm that local playlists, history and preferences are preserved on success and rollback.
5. Agree on enrollment. The proposed default is email verification for new registrations and optional two-step login after verification. Keep Google available until migration and recovery pass end-to-end checks.

Production account provisioning, an official sender, account deletion, security settings, Google account migration and cross-device library synchronization still require the production configuration and validation above.
