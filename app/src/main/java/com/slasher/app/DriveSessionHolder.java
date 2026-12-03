// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Process-scoped memory-only holder for Drive sessions.
 * Tokens are NEVER persisted - they only exist in memory during the process lifetime.
 * Used by DriveSyncWorker for background sync when the process is still alive.
 */
public final class DriveSessionHolder {
    private static final AtomicReference<AuthorizedDriveSession> SESSION = new AtomicReference<>();

    private DriveSessionHolder() { }

    /**
     * Stores the authorized session for background sync.
     * Called from MainActivity after successful Drive authorization.
     */
    public static void setSession(AuthorizedDriveSession session) {
        if (session != null) {
            SESSION.set(session);
        }
    }

    /**
     * Clears the stored session.
     * Called on sign out, account switch, or Drive disconnect.
     */
    public static void clearSession() {
        SESSION.set(null);
    }

    /**
     * Gets the current session if valid and not expired.
     * Returns null if no session, expired, or subject mismatch.
     */
    public static AuthorizedDriveSession getValidSession(String currentSubject) {
        AuthorizedDriveSession session = SESSION.get();
        return session != null && session.subject.equals(currentSubject) && !session.isExpired() ? session : null;
    }

    /**
     * Checks if there's a session (regardless of expiry).
     */
    public static boolean hasSession() {
        return SESSION.get() != null;
    }
}