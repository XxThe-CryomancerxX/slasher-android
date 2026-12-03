package com.slasher.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import android.util.Base64;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateFactory;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.json.JSONObject;

final class SlasherAccountDialog {
    private enum Step { LOGIN, REGISTER, RECOVERY }
    private static final long RESEND_DELAY_MS = 60_000;
    private static final Executor REQUESTS = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final SharedPreferences settings;
    private final StagingSessionStore sessions;
    private AlertDialog dialog;
    private LinearLayout fields;
    private TextView status;
    private String email = "";
    private volatile String accessToken;
    private StagingConnection config;

    SlasherAccountDialog(Activity activity) {
        this.activity = activity;
        settings = activity.getSharedPreferences("slasher_staging_account", Activity.MODE_PRIVATE);
        sessions = new StagingSessionStore(settings);
        try {
            String bundled = BuildConfig.SLASHER_ACCOUNT_CONNECTION;
            String saved = !bundled.isEmpty()
                    ? new String(Base64.decode(bundled, Base64.DEFAULT), StandardCharsets.UTF_8)
                    : BuildConfig.DEBUG ? settings.getString("connection", "") : "";
            if (!saved.isEmpty()) config = parseConfiguration(saved);
        } catch (Exception invalidSavedConfiguration) {
            settings.edit().remove("connection").apply();
        }
    }

    void show() {
        if (dialog != null && dialog.isShowing()) return;
        if (config == null) {
            if (BuildConfig.DEBUG) {
                configureServer();
            } else {
                new AlertDialog.Builder(activity).setTitle("Conta Slasher")
                        .setMessage("Este APK ainda não tem a conexão do servidor Slasher.")
                        .setPositiveButton("Fechar", null).show();
            }
            return;
        }
        restoreSession();
    }

    private void restoreSession() {
        StagingConnection target = config;
        form("Conta Slasher", "Restaurando sua sessão.");
        Runnable restore = () -> run(() -> resumeSession(target, accessToken), reply -> {
            if (reply.has("profile")) {
                signedIn(reply);
            } else {
                login(reply.optBoolean("expired") ? "A sessão expirou. Entre novamente." : "");
            }
        });
        link("Remover sessão deste aparelho", () -> run(() -> {
            clearSession();
            return Jsons.of();
        }, reply -> login("Sessão removida deste aparelho.")));
        open("Tentar novamente", restore);
        restore.run();
    }

    void restoreOnLaunch() {
        StagingConnection target = config;
        if (target == null || !AccountStore.state(activity).optBoolean("authenticated")) return;
        REQUESTS.execute(() -> {
            try {
                JSONObject session = resumeSession(target, null);
                accessToken = session.optString("accessToken", null);
            } catch (IOException | GeneralSecurityException | org.json.JSONException offline) {
                // Keep the selected device library available while the API is unreachable.
            }
        });
    }

    private JSONObject resumeSession(StagingConnection target, String access)
            throws IOException, GeneralSecurityException, org.json.JSONException {
        if (access != null) {
            try {
                JSONObject profile = request(target, "/v1/me", null, access);
                return Jsons.of("profile", profile, "accessToken", access);
            } catch (ApiError denied) {
                if (denied.code != 401) throw denied;
            }
        }
        String token = sessions.read(target.binding);
        if (token == null) {
            clearSession();
            return Jsons.of();
        }
        try {
            return saveSession(target, post(target, "/v1/auth/refresh", Jsons.of("refreshToken", token)));
        } catch (ApiError denied) {
            if (denied.code != 401) throw denied;
            clearSession();
            return Jsons.of("expired", true);
        }
    }

    private void clearSession() throws IOException {
        accessToken = null;
        sessions.clear();
        if (!AccountStore.signOutSlasher(activity)) throw new IOException("Could not clear local account");
    }

    private void login(String message) {
        accessToken = null;
        credentials(Step.LOGIN, message.isEmpty() ? "Entre com seu e-mail e sua senha." : message);
    }

    private void configureServer() {
        form("Configurar servidor Slasher", "Cole o conteúdo do arquivo de conexão fornecido pelo administrador.");
        EditText entry = input("Configuração do servidor", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 4096);
        entry.setSingleLine(false);
        entry.setMinLines(3);
        entry.setMaxLines(6);
        open("Salvar conexão", () -> {
            String value = entry.getText().toString().trim();
            StagingConnection next;
            try {
                next = parseConfiguration(value);
            } catch (Exception invalid) {
                status.setText("Confira o endereço HTTPS e o certificado no arquivo de conexão.");
                return;
            }
            run(() -> {
                clearSession();
                if (!settings.edit().putString("connection", value).commit()) {
                    throw new IOException("Could not save staging connection");
                }
                return Jsons.of();
            }, reply -> {
                email = "";
                config = next;
                login("");
            });
        });
    }

    private void credentials(Step step, String description) {
        form(step == Step.REGISTER ? "Criar Conta Slasher"
                : step == Step.RECOVERY ? "Recuperar Conta Slasher" : "Entrar na Conta Slasher",
                description);
        EditText address = input("E-mail", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 254);
        address.setText(email);
        EditText password = step == Step.RECOVERY ? null : password("Senha (mínimo de 12 caracteres)");
        if (step == Step.LOGIN) {
            link("Criar conta", () -> credentials(Step.REGISTER,
                    "Cadastre seu e-mail e confirme o código de seis dígitos."));
            link("Esqueci minha senha", () -> credentials(Step.RECOVERY,
                    "Solicite um código para redefinir sua senha."));
            if (BuildConfig.DEBUG && BuildConfig.SLASHER_ACCOUNT_CONNECTION.isEmpty()) {
                link("Configurar servidor", this::configureServer);
            }
        } else {
            link("Voltar para entrar", () -> login(""));
        }
        open(step == Step.LOGIN ? "Entrar" : "Solicitar código", () -> {
            email = address.getText().toString().trim();
            String secret = password == null ? "" : password.getText().toString();
            if (email.isEmpty() || (password != null && secret.length() < 12)) {
                status.setText("Confira o e-mail e a senha.");
                return;
            }
            JSONObject data = Jsons.of("email", email);
            if (password != null) {
                Jsons.put(data, "password", secret);
                password.setText("");
            }
            String route = step == Step.REGISTER ? "register" : step == Step.RECOVERY ? "recovery" : "login";
            StagingConnection target = config;
            run(() -> post(target, "/v1/auth/" + route, data), reply -> verify(step, reply.getString("challengeId")));
        });
    }

    private void verify(Step step, String challenge) {
        if (!challenge.matches("[a-zA-Z0-9_-]{43}")) {
            throw new IllegalArgumentException("Invalid challenge ID");
        }
        String route = "/v1/auth/challenges/" + challenge;
        form("Confirme o código", "Digite o código de seis dígitos. Ele é válido por cinco minutos.");
        EditText code = input("Código", InputType.TYPE_CLASS_NUMBER, 6);
        EditText replacement = step == Step.RECOVERY ? password("Nova senha") : null;
        StagingConnection target = config;
        Button resend = link("Reenviar código", () -> {});
        resend.setOnClickListener(view -> run(() -> post(target, route + "/resend", Jsons.of()), reply -> {
            waitToResend(resend);
            code.setText("");
            status.setText("Se a conta estiver apta, um novo código será enviado.");
        }));
        open("Confirmar", () -> {
            String digits = code.getText().toString();
            if (!digits.matches("[0-9]{6}") || (replacement != null && replacement.length() < 12)) {
                status.setText("Confira o código e os campos do formulário.");
                return;
            }
            JSONObject data = Jsons.of("code", digits);
            if (replacement != null) Jsons.put(data, "newPassword", replacement.getText().toString());
            run(() -> {
                JSONObject reply = post(target, route + "/verify", data);
                return step == Step.LOGIN ? saveSession(target, reply) : reply;
            }, reply -> {
                if (step == Step.LOGIN) {
                    signedIn(reply);
                } else {
                    login(step == Step.REGISTER
                            ? "E-mail confirmado. Entre com a sua senha."
                            : "Senha redefinida. Entre com a nova senha.");
                }
            });
        });
        waitToResend(resend);
    }

    private void waitToResend(Button resend) {
        resend.setEnabled(false);
        resend.setText("Reenviar após 60 segundos");
        resend.postDelayed(() -> {
            resend.setText("Reenviar código");
            resend.setEnabled(true);
        }, RESEND_DELAY_MS);
    }

    private JSONObject saveSession(StagingConnection target, JSONObject reply)
            throws IOException, GeneralSecurityException, org.json.JSONException {
        JSONObject profile = reply.getJSONObject("profile");
        profile.getString("email");
        String token = reply.getString("refreshToken");
        String access = reply.getString("accessToken");
        try {
            sessions.save(target.binding, token);
            if (!AccountStore.acceptSlasher(activity, target.origin, profile)) {
                sessions.clear();
                throw new IOException("Could not save the Slasher profile");
            }
        } catch (IOException | GeneralSecurityException failure) {
            try {
                post(target, "/v1/auth/logout", Jsons.of("refreshToken", token));
            } catch (IOException | org.json.JSONException ignored) {
                // Do not report a signed-in session if the credential could not be saved.
            }
            throw failure;
        }
        return Jsons.of("profile", profile, "accessToken", access);
    }

    private void signedIn(JSONObject session) throws org.json.JSONException {
        String sessionEmail = session.getJSONObject("profile").getString("email");
        accessToken = session.getString("accessToken");
        form("Conta Slasher conectada", sessionEmail);
        StagingConnection target = config;
        open("Sair", () -> run(() -> {
            String token = sessions.read(target.binding);
            if (token != null) post(target, "/v1/auth/logout", Jsons.of("refreshToken", token));
            clearSession();
            return Jsons.of();
        }, reply -> login("Você saiu da Conta Slasher.")));
    }

    private void form(String title, String description) {
        if (dialog != null) dialog.dismiss();
        fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * activity.getResources().getDisplayMetrics().density);
        fields.setPadding(padding, padding / 2, padding, 0);
        TextView explanation = new TextView(activity);
        explanation.setText(description);
        fields.addView(explanation);
        status = new TextView(activity);
        status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        fields.addView(status);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(fields);
        dialog = new AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(scroll)
                .setNegativeButton("Fechar", null)
                .setPositiveButton("Continuar", null)
                .create();
    }

    private EditText input(String label, int type, int maxLength) {
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setHint(label);
        field.setInputType(type);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(maxLength)});
        field.setSaveEnabled(false);
        field.setImportantForAutofill(EditText.IMPORTANT_FOR_AUTOFILL_NO);
        fields.addView(field);
        return field;
    }

    private EditText password(String label) {
        return input(label, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 256);
    }

    private Button link(String label, Runnable action) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setOnClickListener(view -> {
            if (dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled()) action.run();
        });
        fields.addView(button);
        return button;
    }

    private void open(String label, Runnable submit) {
        dialog.setButton(AlertDialog.BUTTON_POSITIVE, label, (view, which) -> {});
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> submit.run());
    }

    private interface OnReply {
        void accept(JSONObject reply) throws Exception;
    }

    private interface Work {
        JSONObject run() throws IOException, GeneralSecurityException, org.json.JSONException;
    }

    private void run(Work work, OnReply next) {
        AlertDialog active = dialog;
        Button submit = active.getButton(AlertDialog.BUTTON_POSITIVE);
        if (!submit.isEnabled()) return;
        submit.setEnabled(false);
        status.setText("Conectando ao servidor…");
        REQUESTS.execute(() -> {
            JSONObject reply;
            String failure;
            try {
                reply = work.run();
                failure = null;
            } catch (GeneralSecurityException storageFailure) {
                reply = null;
                failure = "O Android não conseguiu proteger a sessão. Entre novamente.";
            } catch (org.json.JSONException invalidResponse) {
                reply = null;
                failure = "O servidor retornou uma resposta inválida.";
            } catch (IOException unavailable) {
                reply = null;
                failure = unavailable instanceof ApiError
                        ? unavailable.getMessage() : "Confira a conexão com o servidor Slasher e tente novamente.";
            }
            JSONObject response = reply;
            String error = failure;
            activity.runOnUiThread(() -> {
                if (dialog != active || !active.isShowing() || activity.isDestroyed()) return;
                submit.setEnabled(true);
                status.setText(error == null ? "" : error);
                if (response != null) {
                    try {
                        next.accept(response);
                    } catch (Exception invalid) {
                        status.setText("O servidor retornou uma resposta inválida.");
                    }
                }
            });
        });
    }

    private static JSONObject post(StagingConnection target, String route, JSONObject data)
            throws IOException, org.json.JSONException {
        return request(target, route, data, null);
    }

    private static JSONObject request(StagingConnection target, String route, JSONObject data, String access)
            throws IOException, org.json.JSONException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(target.origin + route)
                .openConnection();
        try {
            if (target.tls != null) connection.setSSLSocketFactory(target.tls.getSocketFactory());
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(25000);
            if (access != null) connection.setRequestProperty("Authorization", "Bearer " + access);
            if (data != null) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                byte[] body = data.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(body.length);
                connection.setDoOutput(true);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int statusCode = connection.getResponseCode();
            if (statusCode == 401) throw new ApiError(statusCode, "Código inválido ou expirado. Confira e tente novamente.");
            if (statusCode == 400) throw new ApiError(statusCode, "Confira o endereço de e-mail e os dados informados.");
            if (statusCode == 404) throw new ApiError(statusCode, "A rota de contas está indisponível no servidor.");
            if (statusCode < 200 || statusCode >= 300) throw new IOException("Slasher staging server error");
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = new byte[4096];
                int length = 0;
                int count;
                while (length < bytes.length && (count = input.read(bytes, length, bytes.length - length)) != -1) {
                    length += count;
                }
                if (length == bytes.length) throw new IOException("Unexpected response size");
                return new JSONObject(new String(bytes, 0, length, StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    private static StagingConnection parseConfiguration(String value)
            throws IOException, GeneralSecurityException, org.json.JSONException {
        JSONObject json = new JSONObject(value);
        if (json.optInt("version") != 1) throw new IOException("Unknown configuration version");
        String origin = json.getString("origin");
        boolean loopback = origin.equals("https://localhost:8443");
        if (!loopback && !origin.matches("https://[a-z0-9-]+\\.[a-z0-9-]+\\.ts\\.net(?::8443)?")) {
            throw new IOException("Expected a Tailscale or loopback HTTPS origin");
        }
        String encoded = json.optString("ca");
        if (encoded.isEmpty() && !origin.endsWith(":8443")) return new StagingConnection(origin, "", null);
        if (!encoded.matches("[A-Za-z0-9+/=]{1,3072}")) throw new IOException("Invalid staging CA");
        byte[] der = Base64.decode(encoded, Base64.DEFAULT);
        X509Certificate ca = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
        ca.checkValidity();
        if (ca.getBasicConstraints() < 0) throw new IOException("Expected a CA certificate");
        KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null, null);
        trust.setCertificateEntry("slasher-staging", ca);
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return new StagingConnection(origin, encoded, context);
    }

    private static final class StagingConnection {
        private final String origin;
        private final String binding;
        private final SSLContext tls;

        private StagingConnection(String origin, String ca, SSLContext tls) {
            this.origin = origin;
            this.binding = origin + "\n" + ca;
            this.tls = tls;
        }
    }

    private static final class ApiError extends IOException {
        private final int code;

        private ApiError(int code, String message) {
            super(message);
            this.code = code;
        }
    }
}
