package com.slasher.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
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
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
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
    private Button backButton,forwardButton;
    private final OnBackPressedCallback browserBack = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            browser.goBack();
        }
    };
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private Button button(String label){Button b=new Button(this);b.setText(label);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff222222));b.setAllCaps(false);b.setMinWidth(dp(44));b.setMinimumWidth(dp(44));return b;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff080808);
        LinearLayout bar=new LinearLayout(this);bar.setPadding(dp(8),dp(4),dp(8),dp(4));bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button close=button("×");close.setContentDescription("Fechar navegador");close.setOnClickListener(v->finish());bar.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        address=new EditText(this);address.setSingleLine(true);address.setTextSize(14);address.setTextColor(Color.WHITE);address.setHintTextColor(0xffb4b4b4);address.setHint("Endereço do site");address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);address.setImeOptions(EditorInfo.IME_ACTION_GO);bar.addView(address,new LinearLayout.LayoutParams(0,dp(48),1));
        Button go=button("Ir");go.setOnClickListener(v->navigate(address.getText().toString()));bar.addView(go,new LinearLayout.LayoutParams(dp(56),dp(48)));root.addView(bar);
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xffe55d38));root.addView(progress,new LinearLayout.LayoutParams(-1,dp(2)));
        browser=new WebView(this);WebSettings s=browser.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setSupportMultipleWindows(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setMediaPlaybackRequiresUserGesture(true);CookieManager.getInstance().setAcceptThirdPartyCookies(browser,false);WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        browser.setWebChromeClient(new WebChromeClient(){@Override public void onProgressChanged(WebView view,int percent){progress.setProgress(percent);progress.setVisibility(percent==100?View.GONE:View.VISIBLE);}});
        browser.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                String scheme=request.getUrl().getScheme();
                if("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)){
                    return request.isForMainFrame()&&openSubscription(request.getUrl().toString());
                }
                Toast.makeText(BrowserActivity.this,"Este navegador abre links HTTP e HTTPS.",Toast.LENGTH_SHORT).show();return true;
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon){address.setText(url);detected=new BrowserMedia();save.setText(R.string.browser_use_page);}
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
                        if (inventory == detected && !isDestroyed()) save.setText(R.string.browser_save_detected);
                    });
                }
                return null;
            }
        });
        browser.setDownloadListener((url, ua, disposition, mime, length) -> {
            BrowserMedia.Item item = BrowserMedia.classify(url, mime, 2);
            if (item != null) {
                detected.add(item);
                save.setText(R.string.browser_save_detected);
                mediaActions(item);
            } else {
                new AlertDialog.Builder(this).setTitle("Salvar este arquivo?")
                        .setPositiveButton("Usar arquivo", (d,w) -> returnUrl(url))
                        .setNegativeButton("Agora não", null).show();
            }
        });
        root.addView(browser,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=new LinearLayout(this);actions.setGravity(android.view.Gravity.CENTER_VERTICAL);actions.setPadding(dp(8),dp(6),dp(8),dp(6));
        backButton=button("←");backButton.setEnabled(false);backButton.setContentDescription("Página anterior");backButton.setOnClickListener(v->{if(browser.canGoBack())browser.goBack();});actions.addView(backButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        forwardButton=button("→");forwardButton.setEnabled(false);forwardButton.setContentDescription("Próxima página");forwardButton.setOnClickListener(v->{if(browser.canGoForward())browser.goForward();});actions.addView(forwardButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        Button reload=button("↻");reload.setContentDescription("Atualizar página");reload.setOnClickListener(v->browser.reload());actions.addView(reload,new LinearLayout.LayoutParams(dp(48),dp(48)));
        save=button(getString(R.string.browser_use_page));save.setOnClickListener(v->choosePageMedia());actions.addView(save,new LinearLayout.LayoutParams(0,dp(48),1));root.addView(actions);
        TextView notice=new TextView(this);notice.setText(R.string.browser_separate_notice);notice.setTextSize(12);notice.setTextColor(0xffb4b4b4);notice.setPadding(dp(16),0,dp(16),dp(8));root.addView(notice);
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
            new AlertDialog.Builder(this).setTitle("Mídias encontradas")
                    .setItems(labels.toArray(new String[0]), (dialog, index) -> {
                        if (index == choices.size()) returnUrl(page);
                        else mediaActions(choices.get(index));
                    }).setNegativeButton("Cancelar", null).show();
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
        new AlertDialog.Builder(this).setTitle(label(item))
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
                }).setNegativeButton("Cancelar", null).show();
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
