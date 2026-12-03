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
import java.util.Locale;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import org.json.JSONArray;
import org.json.JSONTokener;

/** External pages never receive the native JavaScript bridge. */
public final class BrowserActivity extends ComponentActivity {
    private WebView browser;
    private EditText address;
    private Button save;
    private String detected;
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
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap favicon){address.setText(url);detected=null;save.setText(R.string.browser_use_page);}
            @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
                super.doUpdateVisitedHistory(view, url, reload);
                updateNavigation();
            }
            @Override public void onPageFinished(WebView view,String url){updateNavigation();}
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error){if(request.isForMainFrame())Toast.makeText(BrowserActivity.this,"Não foi possível carregar a página. Confira o endereço e a conexão.",Toast.LENGTH_LONG).show();}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){String url=request.getUrl().toString();String path=request.getUrl().getPath();if(path!=null&&path.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|m4a|mp3|webm|mkv|3gp|ogg|oga|wav|flac|aac|mov)$"))runOnUiThread(()->{detected=url;save.setText(R.string.browser_save_detected);});return null;}
        });
        browser.setDownloadListener((url,ua,disposition,mime,length)->runOnUiThread(()->{detected=url;save.setText(R.string.browser_save_detected);new AlertDialog.Builder(this).setTitle("Salvar este arquivo?").setMessage("Voltar ao Slasher para escolher o download.").setPositiveButton("Usar arquivo",(d,w)->returnUrl(url)).setNegativeButton("Agora não",null).show();}));
        root.addView(browser,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=new LinearLayout(this);actions.setGravity(android.view.Gravity.CENTER_VERTICAL);actions.setPadding(dp(8),dp(6),dp(8),dp(6));
        backButton=button("←");backButton.setEnabled(false);backButton.setContentDescription("Página anterior");backButton.setOnClickListener(v->{if(browser.canGoBack())browser.goBack();});actions.addView(backButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        forwardButton=button("→");forwardButton.setEnabled(false);forwardButton.setContentDescription("Próxima página");forwardButton.setOnClickListener(v->{if(browser.canGoForward())browser.goForward();});actions.addView(forwardButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
        Button reload=button("↻");reload.setContentDescription("Atualizar página");reload.setOnClickListener(v->browser.reload());actions.addView(reload,new LinearLayout.LayoutParams(dp(48),dp(48)));
        save=button("Usar link da página");save.setOnClickListener(v->choosePageMedia());actions.addView(save,new LinearLayout.LayoutParams(0,dp(48),1));root.addView(actions);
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
    private void choosePageMedia(){
        final String page=browser.getUrl(),intercepted=detected;
        save.setEnabled(false);
        String script="JSON.stringify(Array.prototype.slice.call(document.querySelectorAll('video,audio,video source,audio source'),0,64).map(function(el){return el.currentSrc||el.src||'';}).filter(function(url){return /^https?:\\/\\//i.test(url);}).slice(0,12))";
        browser.evaluateJavascript(script,value->{
            if(isFinishing()||isDestroyed())return;
            save.setEnabled(true);
            if(page==null||!page.equals(browser.getUrl()))return;
            LinkedHashSet<String> urls=new LinkedHashSet<>();
            try{Object decoded=new JSONTokener(value).nextValue();if(decoded instanceof String){JSONArray found=new JSONArray((String)decoded);for(int i=0;i<Math.min(found.length(),12);i++)try{urls.add(DownloadRepository.checkedUrl(found.optString(i)));}catch(Exception ignored){}}}catch(Exception ignored){}
            if(intercepted!=null)try{urls.add(DownloadRepository.checkedUrl(intercepted));}catch(Exception ignored){}
            if(urls.isEmpty()){returnUrl(page);return;}
            if(urls.size()==1){returnUrl(urls.iterator().next());return;}
            ArrayList<String> choices=new ArrayList<>(urls);ArrayList<String> labels=new ArrayList<>();
            for(int i=0;i<choices.size();i++){Uri uri=Uri.parse(choices.get(i));String name=uri.getLastPathSegment();if(name==null||name.isEmpty())name="Mídia "+(i+1);if(name.length()>55)name=name.substring(0,52)+"…";labels.add(name+" · "+uri.getHost());}
            choices.add(page);labels.add("Usar o link da página");
            new AlertDialog.Builder(this).setTitle("Mídias encontradas").setItems(labels.toArray(new String[0]),(dialog,index)->returnUrl(choices.get(index))).setNegativeButton("Cancelar",null).show();
        });
    }
    private void returnUrl(String value){try{String url=DownloadRepository.checkedUrl(value);Intent result=new Intent();result.putExtra("url",url);setResult(RESULT_OK,result);finish();}catch(Exception ex){Toast.makeText(this,"Não foi possível usar esse endereço.",Toast.LENGTH_SHORT).show();}}
    @Override protected void onSaveInstanceState(Bundle state){browser.saveState(state);super.onSaveInstanceState(state);}
    @Override protected void onPause(){browser.onPause();super.onPause();}
    @Override protected void onResume(){super.onResume();if(browser!=null)browser.onResume();}
    @Override protected void onDestroy(){if(browser!=null)browser.destroy();super.onDestroy();}
}
