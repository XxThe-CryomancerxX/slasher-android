package com.slasher.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import android.util.Base64;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateFactory;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.json.JSONObject;

final class SlasherAccountScreen {
    private enum Step { LOGIN, REGISTER, RECOVERY, MIGRATE, REPLACE_CODE }
    private static final long RESEND_DELAY_MS = 60_000;
    private static final Executor REQUESTS = Executors.newSingleThreadExecutor();

    private final Activity activity;
    private final Consumer<View> display;
    private final Consumer<String> libraryChanged;
    private final Runnable openLegacyLibrary;
    private final SharedPreferences settings;
    private final StagingSessionStore sessions;
    private final Typeface interfaceTypeface;
    private final Typeface displayTypeface;
    private Appearance palette;
    private ScrollView screen;
    private LinearLayout fields;
    private TextView status;
    private TextView libraryStatus;
    private Button submit;
    private Runnable onBack;
    private boolean required;
    private boolean returnToLibraryAfterLogin;
    private String email = "";
    private String username = "";
    private volatile String accessToken;
    private final AtomicBoolean syncQueued = new AtomicBoolean();
    private final Set<String> checkedDownloads = new HashSet<>();
    private volatile String lastSync = "";
    private StagingConnection config;

    SlasherAccountScreen(Activity activity, Consumer<View> display, Consumer<String> libraryChanged,
            Runnable openLegacyLibrary) {
        this.activity = activity;
        this.display = display;
        this.libraryChanged = libraryChanged;
        this.openLegacyLibrary = openLegacyLibrary;
        interfaceTypeface = Appearance.interfaceTypeface(activity);
        displayTypeface = Appearance.displayTypeface(activity);
        settings = activity.getSharedPreferences("slasher_staging_account", Activity.MODE_PRIVATE);
        sessions = new StagingSessionStore(settings);
        try {
            String saved = BuildConfig.SLASHER_ACCOUNT_ORIGIN;
            if (saved.isEmpty()) {
                String bundled = BuildConfig.SLASHER_ACCOUNT_CONNECTION;
                saved = !bundled.isEmpty()
                        ? new String(Base64.decode(bundled, Base64.DEFAULT), StandardCharsets.UTF_8)
                        : settings.getString("connection", "");
            }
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
        libraryStatus = null;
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
                JSONObject session = resumeSession(target, accessToken);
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
        username = "";
        lastSync = "";
        sessions.clear();
        if (!AccountStore.signOutSlasher(activity)) throw new IOException("Could not clear local account");
    }

    private void login(String message) {
        usernameForm(Step.LOGIN, message.isEmpty() ? "Entre para acessar sua biblioteca." : message);
    }

    private void usernameForm(Step step, String description) {
        form(step == Step.LOGIN ? "Entrar na Conta Slasher"
                : step == Step.REGISTER ? "Criar Conta Slasher"
                : step == Step.RECOVERY ? "Recuperar conta"
                : step == Step.MIGRATE ? "Escolha seu nome de usuário" : "Novo código de recuperação",
                description);
        EditText name = step == Step.REPLACE_CODE ? null : input("Nome de usuário",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 32);
        if (name != null) name.setText(username);
        EditText code = step == Step.RECOVERY ? input("Código de recuperação",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 100) : null;
        EditText password = password(step == Step.RECOVERY ? "Nova senha (mínimo de 12 caracteres)"
                : step == Step.REGISTER ? "Senha (mínimo de 12 caracteres)" : "Senha");
        String action = step == Step.LOGIN ? "Entrar" : step == Step.REGISTER ? "Criar conta"
                : step == Step.RECOVERY ? "Redefinir senha" : step == Step.MIGRATE ? "Migrar conta" : "Gerar código";
        open(action, () -> {
            StagingConnection target = config;
            if (target == null) {
                status.setText("Configure a conexão do servidor antes de continuar.");
                return;
            }
            rememberUsername(name);
            if (name != null && !username.matches("[a-z0-9][a-z0-9_.-]{2,31}")) {
                name.setError("Use de 3 a 32 caracteres. Comece com letra ou número. Use letras sem acento, números, ponto, hífen ou sublinhado.");
                return;
            }
            String secret = password.getText().toString();
            if (secret.codePointCount(0, secret.length()) < 12) {
                password.setError("Use uma senha de pelo menos 12 caracteres.");
                return;
            }
            JSONObject data = Jsons.of("password", secret);
            if (name != null) Jsons.put(data, "username", username);
            if (code != null) {
                String recovery = code.getText().toString().trim();
                if (!recovery.matches("[A-Za-z0-9_-]{43}")) {
                    code.setError("Confira o código de recuperação salvo.");
                    return;
                }
                Jsons.put(data, "recoveryCode", recovery);
            }
            password.setText("");
            String route = step == Step.LOGIN ? "login" : step == Step.REGISTER ? "register"
                    : step == Step.RECOVERY ? "recover" : step == Step.MIGRATE ? "link" : "recovery-code";
            String bearer = step == Step.MIGRATE || step == Step.REPLACE_CODE ? accessToken : null;
            run(() -> {
                JSONObject reply = request(target, "/v1/auth/username/" + route, data, bearer);
                return step == Step.REPLACE_CODE ? reply : saveSession(target, reply);
            }, reply -> {
                if (step == Step.REPLACE_CODE) showRecoveryCode(reply.getString("recoveryCode"), this::restoreSession);
                else finishUsernameAuth(reply);
            });
        });
        if (step == Step.LOGIN) {
            link("Criar conta", () -> {
                rememberUsername(name);
                usernameForm(Step.REGISTER, "Use de 3 a 32 caracteres no nome de usuário. Você receberá um código para guardar e recuperar a conta.");
            });
            link("Esqueci minha senha", () -> {
                rememberUsername(name);
                usernameForm(Step.RECOVERY, "Use o código salvo ao criar ou recuperar sua conta.");
            });
            link("Migrar conta cadastrada por e-mail", this::legacyLogin);
            if (required && AccountStore.state(activity).optBoolean("legacyLibrary")) {
                link("Exportar biblioteca da versão anterior", () -> {
                    close();
                    openLegacyLibrary.run();
                });
            } else if (!required) link("Voltar à biblioteca", this::close);
            if (BuildConfig.SLASHER_ACCOUNT_ORIGIN.isEmpty() && BuildConfig.SLASHER_ACCOUNT_CONNECTION.isEmpty()) {
                link("Configurar servidor", this::configureServer);
            }
        } else if (step == Step.MIGRATE) {
            link("Usar biblioteca da conta anterior neste aparelho", this::close);
        } else if (step == Step.REPLACE_CODE) {
            onBack = this::restoreSession;
            link("Voltar à conta", onBack);
        } else backToLogin();
    }

    private void rememberUsername(EditText field) {
        if (field != null) username = field.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
    }

    private void finishUsernameAuth(JSONObject session) throws org.json.JSONException {
        accessToken = session.getString("accessToken");
        lastSync = "";
        syncLibrary(false);
        String code = session.optString("recoveryCode");
        if (code.isEmpty()) signedIn(session);
        else showRecoveryCode(code, () -> {
            try { signedIn(session); }
            catch (org.json.JSONException invalid) { restoreSession(); }
        });
    }

    private void showRecoveryCode(String code, Runnable done) {
        form("Guarde seu código de recuperação",
                "Salve este código em um local seguro. Use-o junto do nome de usuário se esquecer a senha. Cada código só funciona uma vez.");
        TextView secret = text(code, 16, palette.text);
        secret.setTypeface(Typeface.MONOSPACE);
        secret.setTextIsSelectable(true);
        secret.setPadding(dp(16),dp(16),dp(16),dp(16));
        secret.setBackground(rounded(palette.surface,16));
        secret.setLineSpacing(dp(4),1f);
        add(secret, 12);
        Runnable dismiss = () -> {
            secret.setText("");
            done.run();
        };
        open("Já guardei o código", dismiss);
        onBack = () -> status.setText("Guarde o código antes de continuar.");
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
                if (!"ok".equals(health.optString("status")) || health.optInt("accountApi") < 3
                        || (HostedAccountOrigin.normalize(next.origin) != null
                        && !"slasher".equals(health.optString("mode")))) {
                    throw new ApiError(409, "Atualize o servidor Slasher para usar contas por nome de usuário.");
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

    private void legacyLogin() {
        form("Migrar conta cadastrada por e-mail",
                "Entre com sua conta anterior para escolher um nome de usuário e manter a biblioteca deste perfil.");
        EditText address = input("E-mail", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 254);
        address.setText(email);
        EditText password = password("Senha");
        open("Entrar na conta anterior", () -> {
            email = address.getText().toString().trim();
            StagingConnection target = config;
            if (target == null) {
                status.setText("Configure a conexão do servidor antes de continuar.");
                return;
            }
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                address.setError("Digite um e-mail válido.");
                return;
            }
            String secret = password.getText().toString();
            if (secret.isEmpty()) {
                password.setError("Digite sua senha.");
                return;
            }
            password.setText("");
            run(() -> {
                JSONObject reply = post(target, "/v1/auth/login",
                        Jsons.of("email", email, "password", secret, "sessionResponse", true));
                return reply.has("profile") ? saveSession(target, reply) : reply;
            }, reply -> {
                if (reply.has("profile")) signedIn(reply);
                else verifyLegacy(reply.getString("challengeId"));
            });
        });
        backToLogin();
    }

    private void verifyLegacy(String challenge) {
        if (!challenge.matches("[a-zA-Z0-9_-]{43}")) throw new IllegalArgumentException("Invalid challenge ID");
        String route = "/v1/auth/challenges/" + challenge;
        form("Confirme o código", "Digite o código de seis dígitos enviado por e-mail. Ele vale por cinco minutos.");
        EditText code = input("Código", InputType.TYPE_CLASS_NUMBER, 6);
        StagingConnection target = config;
        Button resend = link("Reenviar código", () -> {});
        resend.setOnClickListener(view -> run(() -> post(target, route + "/resend", Jsons.of()), reply -> {
            waitToResend(resend);
            code.setText("");
            status.setText("Se a conta estiver apta, um novo código será enviado.");
        }));
        open("Confirmar", () -> {
            String digits = code.getText().toString();
            if (!digits.matches("[0-9]{6}")) {
                code.setError("Digite o código de seis dígitos.");
                return;
            }
            run(() -> saveSession(target, post(target, route + "/verify", Jsons.of("code", digits))), this::signedIn);
        });
        onBack = this::legacyLogin;
        link("Voltar à conta anterior", onBack);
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
        JSONObject local = Jsons.of("profile", profile, "accessToken", access);
        if (reply.has("recoveryCode")) Jsons.put(local, "recoveryCode", reply.getString("recoveryCode"));
        return local;
    }

    private void signedIn(JSONObject session) throws org.json.JSONException {
        JSONObject profile = session.getJSONObject("profile");
        accessToken = session.getString("accessToken");
        if (!profile.has("username")) {
            usernameForm(Step.MIGRATE,
                    "A biblioteca deste perfil permanece vinculada à conta. Após migrar, use seu nome de usuário e a senha atual.");
            return;
        }
        if (returnToLibraryAfterLogin) {
            close();
            return;
        }
        form("Conta Slasher conectada", profile.getString("username"));
        StagingConnection target = config;
        open("Sincronizar biblioteca", () -> syncLibrary(true));
        libraryStatus = status;
        status.setText(lastSync);
        showRestoreStatus(AccountStore.scope(activity), status);
        link("Gerar novo código de recuperação", () -> usernameForm(Step.REPLACE_CODE,
                "Confirme a senha para substituir seu código de recuperação atual."));
        link("Sair", () -> run(() -> {
            String token = sessions.read(target.binding);
            if (token != null) post(target, "/v1/auth/logout", Jsons.of("refreshToken", token));
            clearSession();
            return Jsons.of();
        }, reply -> {
            required = BuildConfig.REQUIRE_SLASHER_ACCOUNT;
            returnToLibraryAfterLogin = true;
            login("Você saiu da Conta Slasher.");
        }));
        link("Voltar à biblioteca", this::close);
    }

    private void showRestoreStatus(String scope, TextView label) {
        REQUESTS.execute(() -> {
            try {
                String detail = new HostedLibrary(activity, scope).restoreStatus();
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && libraryStatus == label && scope.equals(AccountStore.scope(activity))) {
                        label.setText(lastSync.isEmpty() ? detail : lastSync + "\n" + detail);
                    }
                });
            } catch (RuntimeException unavailable) {
                // The account stays usable while the local library is unavailable.
            }
        });
    }

    void syncLibrary(boolean manual) {
        StagingConnection target = config;
        if (target == null || !AccountStore.hasUsername(activity)) return;
        String scope = AccountStore.scope(activity);
        if (!syncQueued.compareAndSet(false, true)) {
            if (manual) status.setText("Sincronização em andamento…");
            return;
        }
        ScrollView selectedScreen = manual ? screen : null;
        if (manual) status.setText("Sincronizando biblioteca…");
        REQUESTS.execute(() -> {
            boolean[] changed = {false};
            String result;
            try {
                if (!scope.equals(AccountStore.scope(activity))) return;
                if (!LegacyMigration.ensureImported(activity, scope).complete) throw new IOException("Library import is pending");
                if (accessToken == null) accessToken = resumeSession(target, null).optString("accessToken", null);
                if (!scope.equals(AccountStore.scope(activity)) || accessToken == null) return;
                if (!checkedDownloads.contains(scope)) {
                    new DownloadRepository(activity).recoverCompletedReferences(scope);
                    checkedDownloads.add(scope);
                }
                HostedLibrary library = new HostedLibrary(activity, scope);
                boolean complete = library.synchronize(data -> {
                    try {
                        return request(target, "/v1/library/sync", data, accessToken);
                    } catch (ApiError expired) {
                        if (expired.code != 401) throw expired;
                        accessToken = resumeSession(target, null).optString("accessToken", null);
                        if (accessToken == null || !scope.equals(AccountStore.scope(activity))) throw expired;
                        return request(target, "/v1/library/sync", data, accessToken);
                    }
                }, () -> changed[0] = true);
                if (!complete) result = "A sincronização continua. Mantenha o Slasher aberto.";
                else if (library.hasRejected()) result = "Biblioteca sincronizada. Alguns registros antigos continuam disponíveis apenas neste aparelho.";
                else result = "Biblioteca sincronizada.";
            } catch (IOException | org.json.JSONException | GeneralSecurityException | RuntimeException failure) {
                result = failure instanceof ApiError && ((ApiError) failure).code == 507
                        ? "A biblioteca atingiu o limite de armazenamento do servidor."
                        : "Não foi possível sincronizar. A biblioteca continua disponível neste aparelho.";
            } finally {
                syncQueued.set(false);
                if (changed[0]) activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && scope.equals(AccountStore.scope(activity))) libraryChanged.accept(scope);
                });
            }
            if (!scope.equals(AccountStore.scope(activity))) return;
            lastSync = result;
            String message = result;
            activity.runOnUiThread(() -> {
                if (!activity.isDestroyed() && screen != null && (screen == selectedScreen || libraryStatus == status)
                        && status != null && scope.equals(AccountStore.scope(activity))) {
                    status.setText(message);
                    if (libraryStatus == status) showRestoreStatus(scope, status);
                }
            });
        });
    }

    void requestSocial(String scope, JSONObject data, Consumer<JSONObject> finished) {
        StagingConnection target = config;
        REQUESTS.execute(() -> {
            JSONObject result;
            try {
                if (target == null || !isSocialSession(scope)) return;
                if (accessToken == null) accessToken = resumeSession(target, null).optString("accessToken", null);
                if (accessToken == null || !isSocialSession(scope)) return;
                try {
                    result = request(target, "/v1/social", data, accessToken);
                } catch (ApiError expired) {
                    if (expired.code != 401) throw expired;
                    accessToken = resumeSession(target, null).optString("accessToken", null);
                    if (accessToken == null || !isSocialSession(scope)) return;
                    result = request(target, "/v1/social", data, accessToken);
                }
            } catch (IOException | org.json.JSONException | GeneralSecurityException failed) {
                result = Jsons.of("ok", false, "error", failed instanceof ApiError
                        ? failed.getMessage() : "Confira a conexão e tente novamente.");
            }
            if (isSocialSession(scope) && !activity.isDestroyed()) finished.accept(result);
        });
    }

    private boolean isSocialSession(String scope) {
        return !activity.isDestroyed() && scope.equals(AccountStore.scope(activity))
                && AccountStore.hasUsername(activity);
    }

    private void form(String title, String description) {
        hideKeyboard();
        onBack = null;
        submit = null;
        libraryStatus = null;
        palette = Appearance.get(activity);
        screen = new ScrollView(activity);
        screen.setBackgroundColor(palette.background);
        screen.setFillViewport(true);
        screen.setVerticalScrollBarEnabled(false);
        screen.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        FrameLayout inset = new FrameLayout(activity);
        int margin = dp(activity.getResources().getConfiguration().screenWidthDp < 360 ? 18 : 26);
        inset.setPadding(margin, dp(24), margin, dp(26));
        screen.addView(inset);
        fields = new LinearLayout(activity) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), dp(432));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        fields.setOrientation(LinearLayout.VERTICAL);
        inset.addView(fields, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        fields.setFocusableInTouchMode(true);
        fields.requestFocus();

        LinearLayout brand = new LinearLayout(activity);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.ic_slasher);
        logo.setBackground(rounded(palette.surface, 11));
        logo.setClipToOutline(true);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView wordmark = text("Slasher", 22, palette.text);
        wordmark.setTypeface(displayTypeface);
        wordmark.setLetterSpacing(-.03f);
        wordmark.setPaddingRelative(dp(10), 0, 0, 0);
        brand.addView(wordmark);
        add(brand, 0);

        TextView heading = text(title, 32, palette.text);
        heading.setTypeface(displayTypeface);
        heading.setLetterSpacing(-.025f);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            heading.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED);
        }
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        add(heading, 28);
        TextView caption = text(description, 15, palette.muted);
        caption.setLineSpacing(dp(3),1f);
        add(caption, 6);
        status = new TextView(activity);
        status.setTypeface(interfaceTypeface);
        status.setTextColor(palette.accent);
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
        field.setTypeface(interfaceTypeface);
        field.setHintTextColor(palette.muted);
        field.setTextColor(palette.text);
        field.setTextSize(16);
        field.setMinHeight(dp(52));
        field.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable shape = rounded(palette.surface, 16);
        int edge = palette.reducedTransparency ? palette.outline : PlaybackDesign.alpha(palette.outline, 168);
        shape.setStroke(dp(1), edge);
        field.setBackground(shape);
        field.setOnFocusChangeListener((view, focused) -> {
            shape.setStroke(dp(focused ? 2 : 1), focused ? palette.accent : edge);
            field.invalidate();
        });
        TextView caption = text(label, 14, palette.text);
        caption.setLabelFor(field.getId());
        add(caption, 18);
        add(field, 6);
        return field;
    }

    private EditText password(String label) {
        return input(label, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 256);
    }

    private Button link(String label, Runnable action) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setAllCaps(false);
        button.setTypeface(interfaceTypeface);
        button.setTextColor(palette.text);
        button.setTextSize(14);
        button.setMinHeight(dp(48));
        button.setBackground(PlaybackDesign.ripple(activity, Color.TRANSPARENT, palette.text, 22));
        PlaybackDesign.press(button);
        button.setOnClickListener(view -> {
            if (submit != null && submit.isEnabled()) action.run();
        });
        add(button, 0);
        return button;
    }

    private void open(String label, Runnable submit) {
        this.submit = new Button(activity, null, 0);
        this.submit.setText(label);
        this.submit.setGravity(Gravity.CENTER);
        this.submit.setAllCaps(false);
        this.submit.setTextSize(16);
        this.submit.setTypeface(displayTypeface);
        int[][] states = {new int[]{-android.R.attr.state_enabled}, new int[]{}};
        this.submit.setTextColor(new ColorStateList(states, new int[]{palette.muted, palette.background}));
        this.submit.setMinHeight(dp(52));
        this.submit.setPaddingRelative(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable fill = rounded(palette.text, 26);
        fill.setColor(new ColorStateList(states, new int[]{palette.raised, palette.text}));
        int feedback = PlaybackDesign.alpha(palette.background, 38);
        this.submit.setBackground(new RippleDrawable(ColorStateList.valueOf(feedback), fill,
                rounded(Color.WHITE, 26)));
        PlaybackDesign.press(this.submit);
        this.submit.setOnClickListener(view -> submit.run());
        add(this.submit, 20);
        add(status, 5);
        display.accept(screen);
        PlaybackDesign.reveal(fields);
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
        view.setTypeface(interfaceTypeface);
        return view;
    }

    private GradientDrawable rounded(int color, int radius) {
        return PlaybackDesign.shape(activity,color,radius);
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
            boolean socialRoute = route.equals("/v1/social");
            if (socialRoute && statusCode >= 400) {
                String action = data.optString("action");
                String message;
                switch (statusCode) {
                    case 400: message = "Confira os dados e tente novamente."; break;
                    case 401: message = "Sua sessão expirou. Entre novamente."; break;
                    case 404:
                        if ("overview".equals(action) || "profile".equals(action)) {
                            message = "A área de amigos ainda não está disponível neste servidor.";
                        } else if ("taste".equals(action)) {
                            message = "O amigo precisa ativar o compartilhamento das músicas mais ouvidas.";
                        } else message = "Esse usuário ou convite não está disponível.";
                        break;
                    case 409: message = "Este pedido já existe ou mudou. Atualize a lista."; break;
                    case 429: message = "Limite de ações ou amizades atingido. Aguarde e tente novamente."; break;
                    default: message = "A área de amigos está temporariamente indisponível.";
                }
                throw new ApiError(statusCode, message);
            }
            boolean usernameRoute = route.startsWith("/v1/auth/username/");
            if (statusCode == 401 && usernameRoute) {
                throw new ApiError(statusCode, route.endsWith("/recover")
                        ? "Confira o nome de usuário e o código de recuperação."
                        : "Confira o nome de usuário e a senha.");
            }
            if (statusCode == 409 && usernameRoute) throw new ApiError(statusCode, "Esse nome já está em uso. Escolha outro.");
            if (statusCode == 400 && usernameRoute) throw new ApiError(statusCode, "Confira o nome de usuário, a senha e o código informado.");
            if (statusCode == 401 && route.equals("/v1/me/security")) {
                throw new ApiError(statusCode, "Confira sua senha ou reabra a Conta Slasher e tente novamente.");
            }
            if (statusCode == 401) throw new ApiError(statusCode, route.equals("/v1/auth/login")
                    ? "Confira o e-mail e a senha. Contas novas precisam confirmar o e-mail."
                    : "Código inválido ou expirado. Confira e tente novamente.");
            if (statusCode == 400) throw new ApiError(statusCode, "Confira o endereço de e-mail e os dados informados.");
            if (statusCode == 404) throw new ApiError(statusCode, "A rota de contas está indisponível no servidor.");
            if (statusCode == 429 || statusCode == 503) throw new ApiError(statusCode, "Servidor ocupado. Aguarde e tente novamente.");
            if (statusCode == 507) throw new ApiError(statusCode, "Limite de armazenamento atingido.");
            if (statusCode < 200 || statusCode >= 300) throw new IOException("Slasher staging server error");
            try (InputStream input = connection.getInputStream()) {
                int limit = route.equals("/v1/library/sync") ? HostedLibrary.MAX_RESPONSE
                        : socialRoute ? 1024 * 1024 : 4096;
                byte[] bytes = new byte[4096];
                ByteArrayOutputStream response = new ByteArrayOutputStream();
                int count;
                while ((count = input.read(bytes)) != -1) {
                    if (response.size() + count > limit) throw new IOException("Unexpected response size");
                    response.write(bytes, 0, count);
                }
                return new JSONObject(new String(response.toByteArray(), StandardCharsets.UTF_8));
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
