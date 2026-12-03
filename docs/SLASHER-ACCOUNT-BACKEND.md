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
| POST /v1/auth/refresh | Rotate the refresh credential. Reuse of a rotated token revokes its session family. |
| POST /v1/auth/logout | Revoke the authenticated session. |
| GET /v1/me | Return the authenticated profile and security settings. |
| PATCH /v1/me/security | Require fresh authentication. Changing email requires verifying the new address before activation. |
| DELETE /v1/me | Require fresh authentication and explicit confirmation. Remove server account data and revoke sessions. |
| POST /v1/library/sync | Accept bounded batches of operations and a cursor. Derive the owner from the session and reject cross-account identifiers. |

Use a generated, immutable account ID. Store credential hashes, verified email, profile and verification preferences separately from sessions. Store verification challenges with purpose, owner, attempt count, expiration and consumed state. Hash the password with Argon2id. Store only a keyed digest of each random OTP, bound to its challenge ID and purpose. Apply attempt limits per challenge and throttles per account, IP, and destination. Apply the same public response format to requests for missing and registered accounts.

## Preserving existing libraries

Audit the Google identity, Drive restore, backup import, and account-scoped database paths together. Keep each current scope readable. Prove control of the source account with a recently verified Google identity token tied to its immutable subject. Require a valid Slasher session and recent verification of the destination account. Never link based on the displayed email.

Preview the merge before writing and keep a portable backup until migration is confirmed. Reuse logical track IDs and operation IDs for retries and duplicate handling. Merge playlist membership by stable member IDs and retain deletions. Preserve signed-in listening history without counting the same event twice. Keep device URIs and media files local. Defer cross-device synchronization until the backend can enforce ownership and replay-safe cursors on every request.

## Local development checks

Run `python3 -m unittest discover -s scripts/auth-dev -v`. This starts no web server. The tests use a temporary SQLite database and an in-memory email outbox that accepts only `.invalid` recipients. They exercise the core registration, password, one-time challenge, recovery and session rules. The reference hashes passwords with scrypt using a random salt. It does not provide a production HTTP adapter, refresh-token rotation, account deletion, an Android sign-in or code screen, outbound SMTP, or Google account migration.

## Owner inputs and release gates

1. Provide the production HTTPS API hostname, hosting and database access, and a deployment method.
2. Select an owned sender domain and transactional mail service. Verify the domain with the provider and publish its SPF, DKIM and DMARC records. Store credentials in the deployment secret store.
3. Test registration, login verification and recovery with the branded sender. Check delivery, expired and replayed codes, superseded codes, rate limits, and failed delivery. Keep development mail delivery isolated.
4. Test account authorization and Google migration on a backend staging environment. Confirm that local playlists, history and preferences are preserved on success and rollback.
5. Agree on enrollment. The proposed default is email verification for new registrations and optional two-step login after verification. Keep Google available until migration and recovery pass end-to-end checks.

This contract describes a future integration. Production account provisioning, sender verification, and live email verification require the owner inputs above.
