package com.slasher.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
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
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.json.JSONObject;

final class SlasherAccountScreen {
    private enum Step { LOGIN, REGISTER, RECOVERY, SECURITY }
    private static final long RESEND_DELAY_MS = 60_000;
    private static final Executor REQUESTS = Executors.newSingleThreadExecutor();
    private static final int BACKGROUND = 0xff080808;
    private static final int TEXT = 0xfffaf6f4;
    private static final int MUTED = 0xffb8b0ad;
    private static final int ACCENT = 0xfff17f60;

    private final Activity activity;
    private final Consumer<View> display;
    private final SharedPreferences settings;
    private final StagingSessionStore sessions;
    private ScrollView screen;
    private LinearLayout fields;
    private TextView status;
    private Button submit;
    private Runnable onBack;
    private boolean required;
    private boolean returnToLibraryAfterLogin;
    private String email = "";
    private volatile String accessToken;
    private StagingConnection config;

    SlasherAccountScreen(Activity activity, Consumer<View> display) {
        this.activity = activity;
        this.display = display;
        settings = activity.getSharedPreferences("slasher_staging_account", Activity.MODE_PRIVATE);
        sessions = new StagingSessionStore(settings);
        try {
            String bundled = BuildConfig.SLASHER_ACCOUNT_CONNECTION;
            String saved = !bundled.isEmpty()
                    ? new String(Base64.decode(bundled, Base64.DEFAULT), StandardCharsets.UTF_8)
                    : settings.getString("connection", "");
            if (!saved.isEmpty()) config = parseConfiguration(saved);
        } catch (Exception invalidSavedConfiguration) {
            settings.edit().remove("connection").apply();
        }
    }

    void show() {
        if (screen != null) return;
        if (config != null && AccountStore.state(activity).optBoolean("authenticated")) restoreSession();
        else {
            returnToLibraryAfterLogin = true;
            login("");
        }
    }

    boolean hasConnection() {
        return config != null;
    }

    void requireSignIn() {
        if (required && screen != null) return;
        required = true;
        returnToLibraryAfterLogin = true;
        login("");
    }

    boolean handleBack() {
        if (screen == null) return false;
        if (submit != null && !submit.isEnabled()) return true;
        if (onBack != null) onBack.run();
        else if (required) activity.finish();
        else close();
        return true;
    }

    private void close() {
        hideKeyboard();
        screen = null;
        required = false;
        returnToLibraryAfterLogin = false;
        display.accept(null);
    }

    private void restoreSession() {
        StagingConnection target = config;
        form("Conta Slasher", "Restaurando sua sessão.");
        Runnable restore = () -> run(() -> resumeSession(target, accessToken), reply -> {
            if (reply.has("profile")) {
                signedIn(reply);
            } else {
                required = BuildConfig.REQUIRE_SLASHER_ACCOUNT;
                returnToLibraryAfterLogin = true;
                login(reply.optBoolean("expired") ? "A sessão expirou. Entre novamente." : "");
            }
        });
        link("Remover sessão deste aparelho", () -> run(() -> {
            clearSession();
            return Jsons.of();
        }, reply -> {
            required = BuildConfig.REQUIRE_SLASHER_ACCOUNT;
            returnToLibraryAfterLogin = true;
            login("Sessão removida deste aparelho.");
        }));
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
        form("Conectar ao servidor", "Cole o endereço HTTPS do PythonAnywhere ou o arquivo de conexão fornecido pelo administrador.");
        backToLogin();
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
                status.setText("Use o endereço HTTPS do PythonAnywhere ou confira o arquivo de conexão.");
                return;
            }
            run(() -> {
                JSONObject health = request(next, "/healthz", null, null);
                if (!"ok".equals(health.optString("status")) || (HostedAccountOrigin.normalize(next.origin) != null
                        && (!"slasher".equals(health.optString("mode")) || health.optInt("accountApi") < 2))) {
                    throw new IOException("Slasher health check failed");
                }
                clearSession();
                if (!settings.edit().putString("connection", value).commit()) {
                    throw new IOException("Could not save staging connection");
                }
                return Jsons.of();
            }, reply -> {
                email = "";
                config = next;
                login("Conexão salva. Entre ou crie sua conta.");
            });
        });
    }

    private void credentials(Step step, String description) {
        form(step == Step.REGISTER ? "Criar Conta Slasher"
                : step == Step.RECOVERY ? "Recuperar Conta Slasher" : "Entrar na Conta Slasher",
                description);
        EditText address = input("E-mail", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 254);
        address.setHint("voce@exemplo.com");
        address.setText(email);
        EditText password = step == Step.RECOVERY ? null : password(step == Step.LOGIN ? "Senha" : "Senha (mínimo de 12 caracteres)");
        CheckBox twoFactor = step == Step.REGISTER ? new CheckBox(activity) : null;
        if (twoFactor != null) {
            twoFactor.setText("Pedir um código a cada novo login");
            twoFactor.setTextColor(TEXT);
            twoFactor.setMinHeight(dp(48));
            fields.addView(twoFactor);
        }
        open(step == Step.LOGIN ? "Entrar" : step == Step.REGISTER ? "Criar conta" : "Solicitar código", () -> {
            rememberEmail(address);
            if (config == null) {
                status.setText("Configure a conexão do servidor antes de continuar.");
                return;
            }
            String secret = password == null ? "" : password.getText().toString();
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                address.setError("Digite um e-mail válido.");
                return;
            }
            if (password != null && secret.codePointCount(0, secret.length()) < 12) {
                password.setError("Use uma senha de pelo menos 12 caracteres.");
                return;
            }
            JSONObject data = Jsons.of("email", email);
            if (password != null) {
                Jsons.put(data, "password", secret);
                password.setText("");
            }
            if (twoFactor != null) Jsons.put(data, "twoFactor", twoFactor.isChecked());
            if (step == Step.LOGIN) Jsons.put(data, "sessionResponse", true);
            String route = step == Step.REGISTER ? "register" : step == Step.RECOVERY ? "recovery" : "login";
            StagingConnection target = config;
            run(() -> {
                if (step == Step.REGISTER && !data.getBoolean("twoFactor")
                        && request(target, "/healthz", null, null).optInt("accountApi") < 2) {
                    throw new ApiError(409, "Atualize o servidor para escolher uma conta sem código de login.");
                }
                JSONObject reply = post(target, "/v1/auth/" + route, data);
                return step == Step.LOGIN && reply.has("profile") ? saveSession(target, reply) : reply;
            }, reply -> {
                if (step == Step.LOGIN && reply.has("profile")) signedIn(reply);
                else verify(step, reply.getString("challengeId"));
            });
        });
        if (step == Step.LOGIN) {
            Button create = link("Criar conta", () -> {
                rememberEmail(address);
                credentials(Step.REGISTER, "Confirme seu e-mail com um código. Escolha se ele também será exigido ao entrar.");
            });
            GradientDrawable outline = new GradientDrawable();
            outline.setColor(BACKGROUND);
            outline.setStroke(dp(1), 0xff494342);
            outline.setCornerRadius(dp(8));
            create.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(0x30ffffff), outline, null));
            link("Esqueci minha senha", () -> {
                rememberEmail(address);
                credentials(Step.RECOVERY, "Solicite um código para redefinir sua senha.");
            });
            JSONObject account = AccountStore.state(activity);
            if (required && !account.optBoolean("authenticated") && account.optBoolean("legacyLibrary")) {
                link("Abrir biblioteca anterior para exportar", this::close);
            } else if (!required) {
                link("Voltar à biblioteca", this::close);
            }
        } else {
            backToLogin();
        }
        if (step == Step.LOGIN && BuildConfig.SLASHER_ACCOUNT_CONNECTION.isEmpty()) {
            link("Configurar servidor", this::configureServer);
        }
    }

    private void rememberEmail(EditText field) {
        email = field.getText().toString().trim();
    }

    private void verify(Step step, String challenge) {
        if (!challenge.matches("[a-zA-Z0-9_-]{43}")) {
            throw new IllegalArgumentException("Invalid challenge ID");
        }
        String route = "/v1/auth/challenges/" + challenge;
        form(step == Step.REGISTER ? "Confirme seu e-mail" : "Confirme o código",
                "Digite o código de seis dígitos enviado por e-mail. Ele vale por cinco minutos.");
        boolean changesSecurity = step == Step.SECURITY;
        boolean returnsSession = step == Step.LOGIN || changesSecurity;
        String bearer = changesSecurity ? accessToken : null;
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
            if (!digits.matches("[0-9]{6}") || (replacement != null
                    && Character.codePointCount(replacement.getText(), 0, replacement.length()) < 12)) {
                status.setText("Confira o código e os campos do formulário.");
                return;
            }
            JSONObject data = Jsons.of("code", digits);
            if (replacement != null) {
                Jsons.put(data, "newPassword", replacement.getText().toString());
                replacement.setText("");
            }
            run(() -> {
                JSONObject reply = request(target, route + "/verify", data, bearer);
                return returnsSession ? saveSession(target, reply) : reply;
            }, reply -> {
                if (returnsSession) {
                    signedIn(reply);
                } else {
                    login(step == Step.REGISTER
                            ? "E-mail confirmado. Entre com a sua senha."
                            : "Senha redefinida. Entre com a nova senha.");
                }
            });
        });
        if (changesSecurity) {
            onBack = this::restoreSession;
            link("Voltar à conta", onBack);
        } else {
            backToLogin();
        }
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
        JSONObject profile = session.getJSONObject("profile");
        String sessionEmail = profile.getString("email");
        accessToken = session.getString("accessToken");
        if (returnToLibraryAfterLogin) {
            close();
            return;
        }
        form("Conta Slasher conectada", sessionEmail);
        StagingConnection target = config;
        open("Sair", () -> run(() -> {
            String token = sessions.read(target.binding);
            if (token != null) post(target, "/v1/auth/logout", Jsons.of("refreshToken", token));
            clearSession();
            return Jsons.of();
        }, reply -> {
            required = BuildConfig.REQUIRE_SLASHER_ACCOUNT;
            returnToLibraryAfterLogin = true;
            login("Você saiu da Conta Slasher.");
        }));
        if (profile.has("twoFactor")) {
            boolean enabled = profile.getBoolean("twoFactor");
            link(enabled ? "Desativar verificação em duas etapas" : "Ativar verificação em duas etapas",
                    () -> changeSecurity(!enabled));
        }
        link("Voltar à biblioteca", this::close);
    }

    private void changeSecurity(boolean enabled) {
        form(enabled ? "Ativar verificação em duas etapas" : "Desativar verificação em duas etapas",
                "Confirme sua senha e o código que enviaremos por e-mail. Isso encerra as outras sessões.");
        EditText password = password("Senha atual");
        StagingConnection target = config;
        String bearer = accessToken;
        open("Enviar código", () -> {
            String secret = password.getText().toString();
            if (secret.codePointCount(0, secret.length()) < 12) {
                password.setError("Confira sua senha.");
                return;
            }
            password.setText("");
            run(() -> request(target, "/v1/me/security", Jsons.of("password", secret, "twoFactor", enabled),
                            bearer),
                    reply -> verify(Step.SECURITY, reply.getString("challengeId")));
        });
        onBack = this::restoreSession;
        link("Voltar à conta", onBack);
    }

    private void form(String title, String description) {
        hideKeyboard();
        onBack = null;
        submit = null;
        screen = new ScrollView(activity);
        screen.setBackgroundColor(BACKGROUND);
        screen.setFillViewport(true);
        FrameLayout inset = new FrameLayout(activity);
        inset.setPadding(dp(24), dp(26), dp(24), dp(28));
        screen.addView(inset);
        fields = new LinearLayout(activity);
        fields.setOrientation(LinearLayout.VERTICAL);
        int width = Math.max(1, activity.getResources().getConfiguration().screenWidthDp - 48);
        inset.addView(fields, new FrameLayout.LayoutParams(dp(Math.min(432, width)),
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        fields.setFocusableInTouchMode(true);
        fields.requestFocus();

        LinearLayout brand = new LinearLayout(activity);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.ic_slasher);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(logo, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView wordmark = text("Slasher", 20, TEXT);
        wordmark.setTypeface(Typeface.DEFAULT_BOLD);
        wordmark.setPaddingRelative(dp(10), 0, 0, 0);
        brand.addView(wordmark);
        add(brand, 0);

        TextView heading = text(title, 29, TEXT);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        add(heading, 24);
        add(text(description, 15, MUTED), 5);
        status = new TextView(activity);
        status.setTextColor(ACCENT);
        status.setTextSize(14);
        status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    private EditText input(String label, int type, int maxLength) {
        EditText field = new EditText(activity);
        field.setSingleLine(true);
        field.setInputType(type);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(maxLength)});
        field.setSaveEnabled(false);
        field.setImportantForAutofill(EditText.IMPORTANT_FOR_AUTOFILL_NO);
        field.setId(View.generateViewId());
        field.setHintTextColor(MUTED);
        field.setTextColor(TEXT);
        field.setTextSize(16);
        field.setMinHeight(dp(50));
        field.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff171615);
        shape.setCornerRadius(dp(8));
        shape.setStroke(dp(1), 0xff494342);
        field.setBackground(shape);
        field.setOnFocusChangeListener((view, focused) -> {
            shape.setStroke(dp(focused ? 2 : 1), focused ? ACCENT : 0xff494342);
            field.invalidate();
        });
        TextView caption = text(label, 14, TEXT);
        caption.setLabelFor(field.getId());
        add(caption, 14);
        add(field, 5);
        return field;
    }

    private EditText password(String label) {
        return input(label, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 256);
    }

    private Button link(String label, Runnable action) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(TEXT);
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> {
            if (submit != null && submit.isEnabled()) action.run();
        });
        add(button, 0);
        return button;
    }

    private void open(String label, Runnable submit) {
        this.submit = new Button(activity);
        this.submit.setText(label);
        this.submit.setAllCaps(false);
        this.submit.setTextSize(16);
        this.submit.setTypeface(Typeface.DEFAULT_BOLD);
        this.submit.setTextColor(BACKGROUND);
        this.submit.setMinHeight(dp(52));
        this.submit.setBackgroundTintList(new ColorStateList(
                new int[][] {new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[] {0xff947064, ACCENT}));
        this.submit.setOnClickListener(view -> submit.run());
        add(this.submit, 14);
        display.accept(screen);
        add(status, 5);
    }

    private void backToLogin() {
        onBack = () -> login("");
        link("Voltar para entrar", onBack);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private void add(View view, int marginTop) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        layout.topMargin = dp(marginTop);
        fields.addView(view, layout);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private void hideKeyboard() {
        View focused = activity.getCurrentFocus();
        InputMethodManager keyboard = activity.getSystemService(InputMethodManager.class);
        if (focused != null && keyboard != null) keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
    }

    private interface OnReply {
        void accept(JSONObject reply) throws Exception;
    }

    private interface Work {
        JSONObject run() throws IOException, GeneralSecurityException, org.json.JSONException;
    }

    private void run(Work work, OnReply next) {
        ScrollView active = screen;
        Button submit = this.submit;
        if (!submit.isEnabled()) return;
        submit.setEnabled(false);
        hideKeyboard();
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
                if (screen != active || activity.isDestroyed() || activity.isFinishing()) return;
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
            if (statusCode == 401 && route.equals("/v1/me/security")) {
                throw new ApiError(statusCode, "Confira sua senha ou reabra a Conta Slasher e tente novamente.");
            }
            if (statusCode == 401) throw new ApiError(statusCode, route.equals("/v1/auth/login")
                    ? "Confira o e-mail e a senha. Contas novas precisam confirmar o e-mail."
                    : "Código inválido ou expirado. Confira e tente novamente.");
            if (statusCode == 400) throw new ApiError(statusCode, "Confira o endereço de e-mail e os dados informados.");
            if (statusCode == 404) throw new ApiError(statusCode, "A rota de contas está indisponível no servidor.");
            if (statusCode == 429 || statusCode == 503) throw new ApiError(statusCode, "Servidor ocupado. Aguarde e tente novamente.");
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
        String hostedAddress = HostedAccountOrigin.normalize(value);
        if (hostedAddress != null) return new StagingConnection(hostedAddress, "", null);
        JSONObject json = new JSONObject(value);
        if (json.optInt("version") != 1) throw new IOException("Unknown configuration version");
        String origin = json.getString("origin");
        hostedAddress = HostedAccountOrigin.normalize(origin);
        if (hostedAddress != null) {
            if (!json.optString("ca").isEmpty()) throw new IOException("Hosted origins use Android's trusted certificates");
            return new StagingConnection(hostedAddress, "", null);
        }
        boolean loopback = BuildConfig.DEBUG && origin.equals("https://localhost:8443");
        if (!loopback && !origin.matches("https://[a-z0-9-]+\\.[a-z0-9-]+\\.ts\\.net(?::8443)?")) {
            throw new IOException("Expected a PythonAnywhere, Tailscale, or debug loopback HTTPS origin");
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
