# Google Drive Setup for Slasher 1.0

This document describes how to configure Google Drive synchronization for Slasher 1.0.

## Prerequisites

- Google Cloud Console project
- OAuth 2.0 Web Client ID (already configured in `slasherGoogleWebClientId`)
- Google Drive API enabled

## Google Cloud Console Configuration

### 1. Enable Google Drive API

1. Go to [Google Cloud Console](https://console.cloud.google.com/)
2. Select your project (or create a new one)
3. Navigate to **APIs & Services** → **Library**
4. Search for "Google Drive API" and enable it

### 2. Configure OAuth Consent Screen

1. Go to **APIs & Services** → **OAuth consent screen**
2. Choose **External** user type
3. Fill in required fields:
   - **App name**: Slasher
   - **User support email**: Your email
   - **Developer contact information**: Your email
4. **Scopes**: Add the following scopes:
   - `https://www.googleapis.com/auth/drive.appdata` (Drive app data folder)
   - `https://www.googleapis.com/auth/userinfo.profile` (User profile)
   - `https://www.googleapis.com/auth/userinfo.email` (User email)
5. **Test users**: Add test user emails if in testing mode

### 3. Create OAuth 2.0 Web Client ID

1. Go to **APIs & Services** → **Credentials**
2. Click **Create Credentials** → **OAuth client ID**
3. Application type: **Web application**
4. Name: "Slasher Web Client"
5. **Authorized JavaScript origins**: Add your domain (or `http://localhost` for development)
6. **Authorized redirect URIs**: Add your redirect URI (e.g., `https://yourdomain.com/auth/callback`)
7. Click **Create**
8. Copy the **Client ID** - this is your `slasherGoogleWebClientId`

### 4. Configure Android App (for Google Sign-In)

1. In **Credentials**, click **Create Credentials** → **OAuth client ID**
2. Application type: **Android**
3. Name: "Slasher Android"
4. Package name: `com.slasher.app`
5. SHA-1 certificate fingerprint: Get from your keystore:
   ```bash
   keytool -list -v -keystore your-keystore.jks -alias your-alias
   ```
6. Click **Create**

## Project Configuration

### Set the Web Client ID

The Web Client ID is configured via Gradle property or environment variable:

**Option 1: Gradle property (recommended)**
```bash
# In gradle.properties or via command line
slasherGoogleWebClientId=YOUR_CLIENT_ID.apps.googleusercontent.com
```

**Option 2: Environment variable**
```bash
export SLASHER_GOOGLE_WEB_CLIENT_ID=YOUR_CLIENT_ID.apps.googleusercontent.com
```

The default client ID in `build.gradle` is a placeholder and must be replaced for production.

## Drive Synchronization Architecture

### Scopes Used

| Scope | Purpose |
|-------|---------|
| `drive.appdata` | Private app-specific data folder (hidden from user) |
| `userinfo.profile` | Verify Google account subject (sub claim) |
| `userinfo.email` | Verify email for account identification |

### Data Stored in Drive

- **Sync segments** (`.gz` compressed JSON): Immutable operation logs for convergent sync
- **Folder**: `slasher-sync` in appDataFolder
- **File naming**: `segment-{segmentId}.gz`

### Security Model

1. **No tokens persisted**: Access tokens exist only in memory during active session
2. **Subject binding**: Drive authorization is bound to the Google account subject (`sub` claim)
3. **Account switch protection**: Switching Google accounts invalidates previous Drive lease
4. **Consent separation**: Drive consent is separate from Google sign-in; cancelling Drive consent preserves Google login

## Testing

### Emulator Limitations

The test AVD (`slasher-011`) does **not** have Google Play Services. Real Drive integration testing requires:
- Physical device with Google Play Services
- Or emulator with Google Play Services (API 34+)

### Running Tests

```bash
# Unit tests
rtk proxy ./gradlew :app:testDebugUnitTest --console=plain --max-workers=2

# Connected Android tests (requires device with Play Services)
rtk proxy ./gradlew :app:connectedDebugAndroidTest --console=plain --max-workers=2
```

### Test Assertions

The following behavior assertions are verified in tests:

```java
// Subject mismatch blocks all Drive I/O
assertEquals(0, driveWritesForMismatchedSubject);

// Cancelled Drive consent preserves Google login
assertTrue(cancelledDriveConsent.googleLoginStillValid);

// Tokens never reach bridge, backup, or logs
assertFalse(bridgeStateContainsUniqueAccessTokenSentinel);

// Duplicate uploads deduped by segmentId
assertTrue(duplicateUploadDedupedBySegmentId);

// Pagination and 403 API disabled are actionable
assertTrue(paginationAnd403ApiDisabledAreActionable);
```

## Troubleshooting

### Common Issues

| Issue | Solution |
|-------|----------|
| `DEVELOPER_ERROR` on sign-in | Verify package name and SHA-1 fingerprint match in Cloud Console |
| `API_DISABLED` error | Enable Google Drive API in Cloud Console |
| `INVALID_AUDIENCE` | Verify Web Client ID matches `BuildConfig.GOOGLE_WEB_CLIENT_ID` |
| Consent screen not showing | Add test users in OAuth consent screen config |
| `403 Forbidden` on Drive calls | Check Drive API quota and billing |

### Debug Logging

Enable debug logging for Drive operations:

```java
// In DriveAuthorizer/DriveSegmentApi
android.util.Log.d("SlasherDrive", "Message");
```

## Production Checklist

- [ ] Google Drive API enabled in Cloud Console
- [ ] OAuth consent screen configured with required scopes
- [ ] Web Client ID configured in `slasherGoogleWebClientId`
- [ ] Android OAuth client configured with correct package name and SHA-1
- [ ] Test users added (if in testing mode) or app published to production
- [ ] Verified on physical device with Google Play Services
- [ ] Backup/restore tested with real Drive account

## Security Notes

- **Never commit** Client ID or secrets to version control
- Use Gradle properties or environment variables for configuration
- Access tokens are **never** written to:
  - JavaScript bridge (`MainActivity.Bridge`)
  - Backup archives (`BackupArchive`)
  - Application logs
- Drive authorization is **explicit** - user must consent separately from Google sign-in
- Switching Google accounts **revokes** Drive access automatically