// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.accounts.Account;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import com.google.api.services.drive.DriveScopes;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Obtains Drive permission separately from sign-in and binds access to the verified account. */
final class DriveAuthorizer implements AutoCloseable {
    static final int CONSENT_REQUEST = 17;
    private static final String OPENID = "openid";
    private static final String PROFILE = "https://www.googleapis.com/auth/userinfo.profile";
    private final Activity activity;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Attempt pending;
    private boolean closed;

    interface Listener {
        void ready(AuthorizedDriveSession session);
        void unavailable(String message);
    }

    private static final class Attempt {
        final String subject;
        final Listener listener;

        Attempt(String subject, Listener listener) {
            this.subject = subject;
            this.listener = listener;
        }
    }

    DriveAuthorizer(Activity activity) {
        this.activity = activity;
    }

    void connect(String scope, boolean interactive, Listener listener) {
        String subject = AccountStore.getSubject(activity);
        if (closed || pending != null || subject == null || !AccountStore.scopeForSubject(subject).equals(scope)) return;
        Attempt attempt = new Attempt(subject, listener);
        pending = attempt;
        try {
            Identity.getAuthorizationClient(activity).authorize(request(AccountStore.state(activity)))
                    .addOnSuccessListener(result -> {
                        if (!current(attempt)) return;
                        if (!result.hasResolution()) {
                            verify(attempt, result);
                        } else if (interactive && result.getPendingIntent() != null) {
                            try {
                                activity.startIntentSenderForResult(result.getPendingIntent().getIntentSender(),
                                        CONSENT_REQUEST, null, 0, 0, 0);
                            } catch (Exception unavailable) {
                                unavailable(attempt, "Não foi possível abrir a autorização do Google Drive.");
                            }
                        } else {
                            unavailable(attempt, "Autorize o Google Drive para recuperar sua biblioteca e histórico.");
                        }
                    })
                    .addOnFailureListener(error -> unavailable(attempt, "Não foi possível conectar ao Google Drive. Tente novamente."));
        } catch (RuntimeException failure) {
            unavailable(attempt, "Não foi possível conectar ao Google Drive. Tente novamente.");
        }
    }

    void onActivityResult(int resultCode, Intent data) {
        Attempt attempt = pending;
        if (!current(attempt)) return;
        if (resultCode != Activity.RESULT_OK || data == null) {
            unavailable(attempt, "Autorize o Google Drive quando quiser recuperar sua biblioteca e histórico.");
            return;
        }
        try {
            verify(attempt, Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data));
        } catch (Exception failure) {
            unavailable(attempt, "Não foi possível confirmar a autorização do Google Drive.");
        }
    }

    private void verify(Attempt attempt, AuthorizationResult result) {
        worker.execute(() -> {
            try {
                AuthorizedDriveSession session = verifiedSession(attempt.subject, result);
                activity.runOnUiThread(() -> {
                    if (!current(attempt)) return;
                    pending = null;
                    attempt.listener.ready(session);
                });
            } catch (Exception failure) {
                activity.runOnUiThread(() -> unavailable(attempt,
                        "Não foi possível confirmar o acesso ao Drive desta conta Google."));
            }
        });
    }

    static AuthorizedDriveSession refresh(Context context, String expectedSubject) throws Exception {
        if (!expectedSubject.equals(AccountStore.getSubject(context))) return null;
        AuthorizationResult result = Tasks.await(Identity.getAuthorizationClient(context)
                .authorize(request(AccountStore.state(context))), 25, TimeUnit.SECONDS);
        return result.hasResolution() ? null : verifiedSession(expectedSubject, result);
    }

    private static AuthorizationRequest request(JSONObject accountState) {
        AuthorizationRequest.Builder request = AuthorizationRequest.builder()
                .setRequestedScopes(Arrays.asList(new Scope(DriveScopes.DRIVE_APPDATA),
                        new Scope(OPENID), new Scope(PROFILE)));
        JSONObject profile = accountState.optJSONObject("user");
        String email = profile == null ? "" : profile.optString("email");
        if (!email.isEmpty()) request.setAccount(new Account(email, "com.google"));
        return request.build();
    }

    private static AuthorizedDriveSession verifiedSession(String expectedSubject, AuthorizationResult result)
            throws Exception {
        String token = result.getAccessToken();
        if (token == null || token.isEmpty() || !result.getGrantedScopes().contains(DriveScopes.DRIVE_APPDATA)) {
            throw new IOException("Acesso ao Drive não concedido.");
        }
        HttpURLConnection connection = (HttpURLConnection)
                new URL("https://openidconnect.googleapis.com/v1/userinfo").openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            byte[] buffer = new byte[2048];
            for (int count; (count = in.read(buffer)) != -1;) {
                if (response.size() + count > 16384) throw new IOException("Resposta de identidade inválida.");
                response.write(buffer, 0, count);
            }
            return bind(expectedSubject, new JSONObject(response.toString(StandardCharsets.UTF_8.name())).optString("sub"),
                    token, System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(45));
        } finally {
            connection.disconnect();
        }
    }

    static AuthorizedDriveSession bind(String expectedSubject, String subject, String token, long expiry) {
        if (expectedSubject == null || expectedSubject.isEmpty() || !expectedSubject.equals(subject)) {
            throw new SecurityException("Conta do Drive diferente da conta do Slasher.");
        }
        return AuthorizedDriveSession.create(subject, token, expiry);
    }

    void cancel() { pending = null; }

    private boolean current(Attempt attempt) {
        return attempt != null && pending == attempt && !closed
                && !activity.isFinishing() && !activity.isDestroyed()
                && attempt.subject.equals(AccountStore.getSubject(activity));
    }

    private void unavailable(Attempt attempt, String message) {
        if (!current(attempt)) return;
        pending = null;
        attempt.listener.unavailable(message);
    }

    @Override public void close() {
        closed = true;
        cancel();
        worker.shutdownNow();
    }
}
