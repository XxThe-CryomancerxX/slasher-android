# Slasher accounts and migration

For hosted 4.0.2 username accounts and library sync, use the [PythonAnywhere setup guide](PYTHONANYWHERE-SETUP.md). The Windows email setup below documents the previous preview.

The username API uses `POST /v1/auth/username/register`, `login`, `recover`, `link` and `recovery-code` under that prefix. Linking requires the current legacy session and password. New accounts receive single-use recovery codes and use the same access and refresh session routes as previous accounts. The server stores salted password hashes and keyed recovery code digests.

`POST /v1/library/sync` accepts a bearer token and a JSON body with `cursor` and `operations`. The account is derived from the session. The server keeps the latest operation for each portable item, including deletion markers, and returns `cursor`, `operations` and `more`. Portable media references keep stable links and fingerprints. Device addresses and file bytes stay out of the sync payload.

The private Slasher 4.0 preview uses the owner's Windows machine as its account server. Android uses an HTTPS Tailscale origin bundled at build time or imported from the operator's connection file. All registrations use a code to verify email ownership. A new account can also opt in to an email code for each new sign-in session. Upgrading the server preserves two-step verification for existing accounts.

## API contract

Use HTTPS and JSON. Release builds require a provisioned connection. The Android client stores the refresh credential encrypted with an Android Keystore key. Keep access tokens in memory and avoid logging request bodies, credentials, or responses.

| Method and path | Behavior |
| --- | --- |
| POST /v1/auth/register | Accept `email`, `password`, and an optional boolean `twoFactor`. Return a generic accepted response and an opaque verification challenge. Older clients omit the boolean and enroll automatically. |
| POST /v1/auth/login | With `sessionResponse: true`, return a session for verified accounts that opted out of two-step verification, or an opaque challenge for enrolled accounts. Unverified, unknown, or incorrect credentials receive the same response. Older clients still use an emailed code. |
| POST /v1/auth/challenges/{id}/verify | Verify a code for its original purpose and atomically consume the challenge. A login challenge issues a session. Registration verifies the email. Recovery permits a single password reset. |
| POST /v1/auth/challenges/{id}/resend | Rate-limit retries and replace the previous code atomically. |
| POST /v1/auth/recovery | Respond generically and issue a challenge for eligible accounts. Recovery revokes active sessions after a reset and preserves any required login verification. |
| POST /v1/auth/refresh | Accept a JSON `refreshToken`. Return a new refresh token, access token, access lifetime and profile. Reuse of a rotated token revokes its session family. |
| POST /v1/auth/logout | Revoke the session family using the JSON `refreshToken` or a bearer access token. |
| GET /v1/me | Return the authenticated profile and security settings. |
| POST /v1/me/security | Require a bearer session and current `password`. Accept a boolean `twoFactor` and send a code to the verified address. Confirmation requires the same account's bearer session, changes the preference, revokes existing sessions, and returns a replacement session. |

The server generates immutable account IDs and stores account data separately from sessions. Passwords use scrypt with a unique random salt. The server stores a keyed digest of each random code, bound to its challenge ID and purpose. Codes are single-use and have an attempt limit. The private deployment limits requests by address and action and caps the total number of outgoing messages. Anonymous authentication routes return the same response format for missing and registered accounts.

## Preserving existing libraries

The previous device library retains its original identifier. Open **Ajustes → Backup portátil** in the previous installation to export it. Import that ZIP within the verified Slasher account and explicitly approve a merge from a different space. The APK installs alongside the public app. Upgrading an existing private installation keeps its library when both builds use the same signature.

Library data remains local. For data stored only in an older Google Drive backup, restore and export it using the compatible public Slasher build. Cross-device synchronization, self-service deletion, email changes, and public hosting are separate work.

## Local development checks

Run `python -m unittest discover -s scripts/auth-dev -v`. Tests use temporary SQLite databases, a loopback HTTP server, and an in-memory or temporary-file mail adapter. They cover registration, verification, sign-in, resend, recovery, refresh replay, session revocation, and upgrade of the existing session table.

The Python reference uses salted scrypt and binds to loopback. The staging adapter writes mail for synthetic `.invalid` recipients to its protected test outbox. An optional SMTP adapter can send only to a single configured Gmail mailbox. Mail credentials stay in the server operator's Windows DPAPI store. Supply a protected data directory to the adapter. It keeps its SQLite database, OTP signing key and outbox there. Use a disposable directory for tests and keep those files outside source control.

## Windows service and Android build

The existing SlasherServer scheduled task runs under the Windows account that owns the SMTP credential. It starts when that account signs in. It keeps the account database, TLS private key and the SMTP credential under the ACL-protected data directory outside Git. With `--live-mail` the server accepts ordinary email addresses, disables the synthetic outbox and exposes authentication only over its TLS listener. The local HTTP listener is for health checks. Transactional mail uses the configured Gmail SMTP mailbox and Windows DPAPI credential. The mailbox serves as the sender only. Android neither asks for a Google account nor uses Google authentication.

Update the source checkout used by the scheduled task to the 4.0 preview revision using the existing Windows deployment procedure. Stop the task and back up the protected data directory before restarting it with the updated sources and its existing arguments. The server adds the new account preference automatically on startup.

To validate the deployment, check `/healthz` over the existing HTTPS Tailscale route and confirm it returns `mode: slasher` and `accountApi: 2`. Verify registration, both login paths, changing two-step verification, and recovery against a controlled address using the configured SMTP service. For isolated development, run the staging adapter with a separate data directory. Synthetic `.invalid` addresses are available only there.

The private APK can import the operator's existing `Conexao-Slasher.json` through **Configurar servidor**. To ship a copy with the connection already set, use JDK 17 and Android SDK 36 and run this from the checkout on the Windows host.

```powershell
$config = (Get-Content -Raw -LiteralPath 'C:/SlasherServer/Conexao-Slasher.json').Trim()
$env:SLASHER_ACCOUNT_CONNECTION = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($config))
.\gradlew.bat :app:assembleRelease
```

The connection file contains the private network address and the public CA. Keep it outside Git and share it through the private deployment channel. The server install uses `com.slasher.app.server` and has no public update feed. If the previous private APK used a different signing key, use that same key to build 4.0 on Windows, or export a portable backup before replacing the previous private app.

Connect the Android device to the same Tailscale network. A password reset revokes all of that account's active sessions. Signing out while connected revokes the current session. A lost refresh response may require entering the password and a new code again.
