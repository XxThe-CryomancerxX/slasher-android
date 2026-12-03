// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

/**
 * Memory-only authorized Drive session.
 * Contains subject, access token, and expiry - never persisted to disk.
 * Tokens are only valid for the duration of this session object's lifetime.
 */
public final class AuthorizedDriveSession {
    public final String subject;
    public final String accessToken;
    public final long expiryMs;

    private AuthorizedDriveSession(String subject, String accessToken, long expiryMs) {
        this.subject = subject;
        this.accessToken = accessToken;
        this.expiryMs = expiryMs;
    }

    public static AuthorizedDriveSession create(String subject, String accessToken, long expiryMs) {
        if (subject == null || subject.isEmpty()) {
            throw new IllegalArgumentException("Subject cannot be empty");
        }
        if (accessToken == null || accessToken.isEmpty()) {
            throw new IllegalArgumentException("Access token cannot be empty");
        }
        if (expiryMs <= System.currentTimeMillis()) {
            throw new IllegalArgumentException("Expiry must be in the future");
        }
        return new AuthorizedDriveSession(subject, accessToken, expiryMs);
    }

    public boolean isExpired() {
        return System.currentTimeMillis() >= expiryMs;
    }

    public long timeUntilExpiry() {
        return Math.max(0, expiryMs - System.currentTimeMillis());
    }

    @Override
    public String toString() {
        // Never include access token in toString - security requirement
        return "AuthorizedDriveSession{subject='" + subject + "', expiryMs=" + expiryMs + "}";
    }
}