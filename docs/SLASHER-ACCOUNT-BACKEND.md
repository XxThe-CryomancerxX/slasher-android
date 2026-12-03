# Slasher accounts and migration

Slasher 3.6 uses the owner's Windows machine as its private account server. Android uses an HTTPS Tailscale origin configured at build time. The account provider is Slasher, with a separate registration code and mandatory email verification whenever a new sign-in session is created.

## API contract

Use HTTPS and JSON. Release builds require a provisioned connection. The Android client stores the refresh credential encrypted with an Android Keystore key. Keep access tokens in memory and avoid logging request bodies, credentials, or responses.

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

The server generates immutable account IDs and stores account data separately from sessions. Passwords use scrypt with a unique random salt. The server stores a keyed digest of each random code, bound to its challenge ID and purpose. Codes are single-use and have an attempt limit. The private deployment limits requests by address and action and caps the total number of outgoing messages. Anonymous authentication routes return the same response format for missing and registered accounts.

## Preserving existing libraries

The previous device library retains its original identifier. Open **Ajustes → Backup portátil** before signing in to export it. Import that ZIP within the verified Slasher account and explicitly approve a merge from a different space. The app keeps the previous database intact and uses a verified Slasher account ID for the new space. Sign out of Slasher to return to the previous local library when one exists.

Library data remains local. For data stored only in an older Google Drive backup, restore and export it using a compatible earlier Slasher build before moving to 3.6. Cross-device synchronization, self-service deletion, email changes and public hosting are separate work.

## Local development checks

Run `python -m unittest discover -s scripts/auth-dev -v`. Tests use temporary SQLite databases, a loopback HTTP server, and an in-memory or temporary-file mail adapter. They cover registration, verification, sign-in, resend, recovery, refresh replay, session revocation, and upgrade of the existing session table.

The Python reference uses salted scrypt and binds to loopback. The staging adapter writes mail for synthetic `.invalid` recipients to its protected test outbox. An optional SMTP adapter can send only to a single configured Gmail mailbox. Mail credentials stay in the server operator's Windows DPAPI store. Supply a protected data directory to the adapter. It keeps its SQLite database, OTP signing key and outbox there. Use a disposable directory for tests and keep those files outside source control.

## Windows service and Android build

The existing SlasherServer scheduled task runs under the Windows account that owns the SMTP credential. It starts when that account signs in. It keeps the account database, TLS private key and the SMTP credential under the ACL-protected data directory outside Git. With `--live-mail` the server accepts ordinary email addresses, disables the synthetic outbox and exposes authentication only over its TLS listener. The local HTTP listener is for health checks. Transactional mail uses the configured Gmail SMTP mailbox and Windows DPAPI credential. The mailbox serves as the sender only. Android neither asks for a Google account nor uses Google authentication.

To validate a deployment, check `/healthz` over the existing HTTPS Tailscale route and confirm it returns `mode: slasher`. Verify registration, login and recovery against a controlled address using the configured SMTP service. For isolated development, run the staging adapter with a separate data directory. Synthetic `.invalid` addresses are available only there.

Use JDK 17 and Android SDK 36. Run this from the checkout on the Windows host to build the Android release APK for the private network.

```powershell
$config = (Get-Content -Raw -LiteralPath 'C:/SlasherServer/Conexao-Slasher.json').Trim()
$env:SLASHER_ACCOUNT_CONNECTION = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($config))
.\gradlew.bat :app:assembleRelease -PslasherServerInstall=true
```

The connection file contains the private network address and the public CA. Keep it outside Git. Release builds take the configured origin and trust root from the build. The server install uses `com.slasher.app.server` and can be installed alongside the public app. It does not query the public APK updater. An in-place update of the public installation requires a build signed with the original public signing key.

Connect the Android device to the same Tailscale network. A password reset revokes all of that account's active sessions. Signing out while connected revokes the current session. A lost refresh response may require entering the password and a new code again.
