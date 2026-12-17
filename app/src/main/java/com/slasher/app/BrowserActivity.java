package com.slasher.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceError;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import org.json.JSONArray;

/** External pages never receive the native JavaScript bridge. */
public final class BrowserActivity extends ComponentActivity {
    private WebView browser;
    private EditText address;
    private Button save;
    private volatile BrowserMedia detected = new BrowserMedia();
    private ImageButton backButton,forwardButton;
    private Appearance palette;
    private final OnBackPressedCallback browserBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            browser.goBack();
        }
    };
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private ImageButton tool(int graphic, String name, Runnable action) {
        ImageButton icon = new ImageButton(this, null, 0);
        icon.setImageResource(graphic);
        icon.setImageTintList(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{PlaybackDesign.alpha(palette.text, 78),palette.text}));
        icon.setContentDescription(name);
        icon.setTooltipText(name);
        icon.setBackground(PlaybackDesign.ripple(this, Color.TRANSPARENT, palette.text, 24));
        icon.setOnClickListener(v -> action.run());
        PlaybackDesign.press(icon);
        return icon;
    }

    private Button button(String label) {
        Button button = new Button(this, null, 0);
        button.setAllCaps(false);
        button.setTypeface(Appearance.interfaceTypeface(this));
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        button.setText(label);
        button.setMinHeight(dp(48));
        button.setPadding(dp(8),dp(4),dp(8),dp(4));
        PlaybackDesign.press(button);
        return button;
    }

    private void mediaAvailable(boolean available) {
        int label = available ? R.string.browser_save_detected : R.string.browser_use_page;
        if (getString(label).contentEquals(save.getText())) return;
        int fill = available ? palette.accent : palette.text;
        int ink = available ? palette.onAccent : palette.background;
        save.setText(label);
        save.setTextColor(ink);
        save.setBackground(PlaybackDesign.ripple(this, fill, ink, 24));
        if (available && save.isLaidOut()) PlaybackDesign.reveal(save);
    }

    @Override public void onCreate(Bundle state) {
        palette = Appearance.get(this);
        setTheme(palette.dark ? R.style.PlayerThemeDark : R.style.PlayerThemeLight);
        super.onCreate(state);
        getWindow().setStatusBarColor(palette.background);
        getWindow().setNavigationBarColor(palette.background);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!palette.dark);
        bars.setAppearanceLightNavigationBars(!palette.dark);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(palette.background);
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(dp(6),dp(8),dp(14),dp(6));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton close = tool(R.drawable.ic_browser_close,"Fechar navegador",this::finish);
        bar.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout search = new LinearLayout(this);
        search.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable shape = PlaybackDesign.shape(this, palette.surface, 24);
        search.setBackground(shape);
        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(15);
        address.setTextColor(palette.text);
        address.setHintTextColor(palette.muted);
        address.setHint("Endereço do site");
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setTypeface(Appearance.interfaceTypeface(this));
        address.setBackground(null);
        address.setMinHeight(dp(48));
        address.setSelectAllOnFocus(true);
        address.setPadding(dp(16),dp(6),dp(4),dp(6));
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setOnFocusChangeListener((v,focused) -> shape.setStroke(focused?dp(1):0,palette.accent));
        search.addView(address,new LinearLayout.LayoutParams(0,-2,1));
        Button go = button("Ir");
        go.setTextColor(palette.accent);
        go.setBackground(PlaybackDesign.ripple(this,Color.TRANSPARENT,palette.text,24));
        go.setOnClickListener(v -> navigate(address.getText().toString()));
        search.addView(go,new LinearLayout.LayoutParams(dp(48),-2));
        bar.addView(search,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(bar);
        ProgressBar progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(palette.accent));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));
        browser=new WebView(this);WebSettings s=browser.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setSupportMultipleWindows(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setMediaPlaybackRequiresUserGesture(true);CookieManager.getInstance().setAcceptThirdPartyCookies(browser,false);WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        browser.setWebChromeClient(new WebChromeClient(){@Override public void onProgressChanged(WebView view,int percent){progress.setProgress(percent,percent>progress.getProgress());progress.setVisibility(percent==100?View.INVISIBLE:View.VISIBLE);}});
        browser.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                String scheme=request.getUrl().getScheme();
                if("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)){
                    return request.isForMainFrame()&&openSubscription(request.getUrl().toString());
                }
                Toast.makeText(BrowserActivity.this,"Este navegador abre links HTTP e HTTPS.",Toast.LENGTH_SHORT).show();return true;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon){address.setText(url);detected=new BrowserMedia();mediaAvailable(false);}
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                super.doUpdateVisitedHistory(view, url, reload);
                updateNavigation();
            }
            @Override public void onPageFinished(WebView view,String url){updateNavigation();}
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error){if(request.isForMainFrame())Toast.makeText(BrowserActivity.this,"Não foi possível carregar a página. Confira o endereço e a conexão.",Toast.LENGTH_LONG).show();}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (!"GET".equals(request.getMethod())) return null;
                BrowserMedia inventory = detected;
                Map<String, String> headers = request.getRequestHeaders();
                String hint = headers.get("Sec-Fetch-Dest");
                if (!"video".equals(hint) && !"audio".equals(hint)) hint = headers.get("Accept");
                if (inventory.add(BrowserMedia.classify(request.getUrl().toString(), hint, 0))) {
                    runOnUiThread(() -> {
                        if (inventory == detected && !isDestroyed()) mediaAvailable(true);
                    });
                }
                return null;
            }
        });
        browser.setDownloadListener((url, ua, disposition, mime, length) -> {
            BrowserMedia.Item item = BrowserMedia.classify(url, mime, 2);
            if (item != null) {
                detected.add(item);
                mediaAvailable(true);
                mediaActions(item);
            } else {
                PlaybackDesign.show(this,new AlertDialog.Builder(this).setTitle("Salvar este arquivo?")
                        .setPositiveButton("Usar arquivo", (d,w) -> returnUrl(url))
                        .setNegativeButton("Agora não", null).create(),palette);
            }
        });
        root.addView(browser,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(dp(6),dp(8),dp(14),dp(8));
        backButton = tool(R.drawable.ic_browser_arrow, "Página anterior", () -> {
            if (browser.canGoBack()) browser.goBack();
        });
        forwardButton = tool(R.drawable.ic_browser_arrow, "Próxima página", () -> {
            if (browser.canGoForward()) browser.goForward();
        });
        forwardButton.setRotation(180);
        ImageButton reload = tool(R.drawable.ic_browser_refresh, "Atualizar página", browser::reload);
        for (View tool : new View[]{backButton,forwardButton,reload}) {
            actions.addView(tool,new LinearLayout.LayoutParams(dp(48),dp(48)));
        }
        save = button("");
        save.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mediaAvailable(false);
        save.setOnClickListener(v -> choosePageMedia());
        LinearLayout.LayoutParams saveLayout = new LinearLayout.LayoutParams(0,-2,1);
        saveLayout.setMarginStart(dp(8));
        actions.addView(save, saveLayout);
        root.addView(actions);
        TextView notice = new TextView(this);
        notice.setText(R.string.browser_separate_notice);
        notice.setTypeface(Appearance.interfaceTypeface(this));
        notice.setGravity(Gravity.CENTER);
        notice.setTextSize(12);
        notice.setTextColor(palette.muted);
        notice.setPadding(dp(16),0,dp(16),dp(10));
        root.addView(notice);
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets) -> {
            boolean typing = insets.isVisible(WindowInsetsCompat.Type.ime());
            actions.setVisibility(typing ? View.GONE : View.VISIBLE);
            notice.setVisibility(typing ? View.GONE : View.VISIBLE);
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            }
            return insets;
        });
        setContentView(root);address.setOnEditorActionListener((view,action,event)->{if(action==EditorInfo.IME_ACTION_GO||(event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER)){navigate(address.getText().toString());return true;}return false;});
        getOnBackPressedDispatcher().addCallback(this, browserBack);
        String url=getIntent().getStringExtra("url");
        if(state==null || browser.restoreState(state)==null) navigate(url);
        updateNavigation();
    }
    private void updateNavigation() {
        boolean canGoBack = browser.canGoBack();
        browserBack.setEnabled(canGoBack);
        backButton.setEnabled(canGoBack);
        forwardButton.setEnabled(browser.canGoForward());
    }
    private void navigate(String value){try{String input=value==null?"":value.trim();if(input.isEmpty())throw new IllegalArgumentException();if(!input.matches("(?i)^[a-z][a-z0-9+.-]*:.*")){input=input.matches("[^\\s/]+\\.[^\\s]+.*")?"https://"+input:"https://www.google.com/search?q="+Uri.encode(input);}String url=DownloadRepository.checkedUrl(input);if(!openSubscription(url))browser.loadUrl(url);address.clearFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);}catch(Exception ex){Toast.makeText(this,"Digite uma busca ou um endereço HTTP ou HTTPS válido.",Toast.LENGTH_SHORT).show();}}
    private boolean openSubscription(String url){
        if(StreamingLinks.provider(url)==null)return false;
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));}
        catch(android.content.ActivityNotFoundException unavailable){
            Toast.makeText(this,"Não foi possível abrir o serviço neste aparelho.",Toast.LENGTH_SHORT).show();
        }
        return true;
    }
    /** An explicit user action inspects public DOM media; external pages receive no native bridge. */
    private static final String MEDIA_SCRIPT = """
        (() => {
          const found = [];
          const nodes = document.querySelectorAll('video,audio,video source,audio source,meta[property^="og:video"],a[download],a[href*=".mp4"],a[href*=".webm"],a[href*=".m3u8"],a[href*=".mpd"]');
          for (let i = 0; i < Math.min(nodes.length, 128) && found.length < 64; i++) {
            const el = nodes[i], parent = el.matches('source') ? el.parentElement : el;
            const media = parent.matches('video,audio');
            if (el.matches('meta') && !['og:video','og:video:url','og:video:secure_url'].includes(el.getAttribute('property'))) continue;
            const hint = el.type || (media ? parent.localName : el.matches('meta') ? 'video' : '');
            for (const src of [el.currentSrc, el.src || el.content || el.href]) {
              if (!src || src.length > 4096) continue;
              try {
                const url = new URL(src, document.baseURI);
                if (['http:', 'https:'].includes(url.protocol))
                  found.push([url.href, hint.slice(0, 80), media ? (parent.paused ? 2 : 3) : 1]);
              } catch (_) {}
            }
          }
          return found;
        })()
        """;

    private void choosePageMedia() {
        String page = browser.getUrl();
        BrowserMedia inventory = detected;
        save.setEnabled(false);
        browser.evaluateJavascript(MEDIA_SCRIPT, value -> {
            if (isFinishing() || isDestroyed()) return;
            save.setEnabled(true);
            if (inventory != detected || page == null || !page.equals(browser.getUrl())) return;
            BrowserMedia combined = new BrowserMedia();
            for (BrowserMedia.Item item : inventory.choices()) combined.add(item);
            try {
                JSONArray found = new JSONArray(value);
                for (int i = 0; i < Math.min(64, found.length()); i++) {
                    JSONArray row = found.optJSONArray(i);
                    if (row != null) combined.add(BrowserMedia.classify(row.optString(0), row.optString(1),
                            Math.max(1, Math.min(3, row.optInt(2)))));
                }
            } catch (Exception ignored) { /* The network inventory still works without JavaScript. */ }
            List<BrowserMedia.Item> choices = combined.choices();
            if (choices.isEmpty()) { returnUrl(page); return; }
            if (choices.size() == 1) { mediaActions(choices.get(0)); return; }
            ArrayList<String> labels = new ArrayList<>();
            for (BrowserMedia.Item item : choices) labels.add(label(item));
            labels.add("Usar o link da página");
            PlaybackDesign.show(this,new AlertDialog.Builder(this).setTitle("Mídias encontradas")
                    .setItems(labels.toArray(new String[0]), (dialog, index) -> {
                        if (index == choices.size()) returnUrl(page);
                        else mediaActions(choices.get(index));
                    }).setNegativeButton("Cancelar", null).create(),palette);
        });
    }

    private String label(BrowserMedia.Item item) {
        Uri uri = Uri.parse(item.url);
        String name = uri.getLastPathSegment();
        if (name == null) name = "";
        if (name.length() > 52) name = name.substring(0, 49) + "…";
        String kind = item.kind == BrowserMedia.Kind.AUDIO ? "Áudio" :
                item.kind == BrowserMedia.Kind.STREAM ? "Streaming" : "Vídeo";
        return kind + " · " + uri.getHost() + "\n" + name;
    }

    private void mediaActions(BrowserMedia.Item item) {
        ArrayList<String> actions = new ArrayList<>();
        if (item.kind != BrowserMedia.Kind.AUDIO) actions.add("Assistir no Slasher");
        if (item.kind != BrowserMedia.Kind.STREAM) actions.add("Baixar");
        actions.add("Usar o link da página");
        PlaybackDesign.show(this,new AlertDialog.Builder(this).setTitle(label(item))
                .setItems(actions.toArray(new String[0]), (dialog, index) -> {
                    if (index == actions.size() - 1) returnUrl(browser.getUrl());
                    else if (index == 0 && item.kind != BrowserMedia.Kind.AUDIO) {
                        if (openSubscription(item.url)) return;
                        browser.evaluateJavascript("document.querySelectorAll('video,audio').forEach(el=>el.pause())", null);
                        String title = browser.getTitle();
                        startActivity(new Intent(this, PlayerActivity.class).setData(Uri.parse(item.url))
                                .putExtra("accountScope", AccountStore.scope(this))
                                .putExtra("mime", "video/mp4")
                                .putExtra("title", title == null ? "" : title.substring(0, Math.min(300, title.length()))));
                    } else returnUrl(item.url, true);
                }).setNegativeButton("Cancelar", null).create(),palette);
    }
    private void returnUrl(String value) {
        returnUrl(value, false);
    }

    private void returnUrl(String value, boolean chooseFormat) {
        try {
            String url = DownloadRepository.checkedUrl(value);
            setResult(RESULT_OK, new Intent().putExtra("url", url).putExtra("chooseFormat", chooseFormat));
            finish();
        } catch (IllegalArgumentException invalid) {
            Toast.makeText(this, "Não foi possível usar esse endereço.", Toast.LENGTH_SHORT).show();
        }
    }
    @Override protected void onSaveInstanceState(Bundle state){browser.saveState(state);super.onSaveInstanceState(state);}
    @Override protected void onPause(){browser.onPause();super.onPause();}
    @Override protected void onResume(){super.onResume();if(browser!=null)browser.onResume();}
    @Override protected void onDestroy(){if(browser!=null)browser.destroy();super.onDestroy();}
}
