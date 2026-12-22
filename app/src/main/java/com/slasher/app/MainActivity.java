package com.slasher.app;

import android.Manifest;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MainActivity extends ComponentActivity {
    private static final int IMPORT_FILE=10,BROWSER=11,MEDIA_PERMISSION=12,NOTIFICATION_PERMISSION=13,OUTPUT_FOLDER=14,ARCHIVE_EXPORT=15,ARCHIVE_IMPORT=16,ARCHIVE_VERIFY=453,PLAYLIST_COVER=17,RECAP_EXPORT=18;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final java.util.concurrent.atomic.AtomicLong genreRequests = new java.util.concurrent.atomic.AtomicLong();
    private volatile JSONObject genreMixPreview;
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private final AtomicBoolean refreshing=new AtomicBoolean(false);
    private final ExecutorService resolverWorker=Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> resolvingTask;
    private final ExecutorService searchWorker=Executors.newFixedThreadPool(2);
    private final java.util.concurrent.atomic.AtomicLong searchSequence=new java.util.concurrent.atomic.AtomicLong();
    private java.util.concurrent.Future<?> searchTask;
    private final SearchThumbnails thumbnails=new SearchThumbnails();
    private final ExecutorService artworkWorker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean recoveryScanning=new AtomicBoolean(false);
    private final AtomicBoolean artworkIndexing=new AtomicBoolean(false);
    private WebView web;
    private FrameLayout webContainer;
    private DownloadRepository repo;
    private SlasherAccountScreen accountScreen;
    private View accountView;
    private String accountScope;
    private final SharedPreferences.OnSharedPreferenceChangeListener accountObserver = (preferences, key) -> {
        if ("slasherProfile".equals(key)) handler.post(() -> {
            if (isDestroyed()) return;
            if (!AccountStore.scope(this).equals(accountScope)) {
                accountChanged("");
                if (BuildConfig.REQUIRE_SLASHER_ACCOUNT && !AccountStore.state(this).optBoolean("authenticated")
                        && accountView == null) accountScreen.requireSignIn();
            } else event("account", Jsons.put(AccountStore.state(this), "scopeChanged", false));
        });
    };
    private PlaybackClient hubPlayback;
    private volatile String hubPlaybackState="{}";
    private String hubPlaybackFingerprint="";
    private boolean pendingCapsule;
    private volatile String pendingUrl;
    private final java.util.concurrent.atomic.AtomicLong resolveSequence=new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong recapSequence=new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong recapAudioSequence=new java.util.concurrent.atomic.AtomicLong();
    private RecapAudio recapAudio;
    private File pendingRecapImage;
    private String pendingRecapScope;
    private boolean active;
    private boolean pageReady;
    private boolean pendingLegacyBackup;
    private String archivePickerScope;
    private boolean archiveIncludeMedia;
    private String coverPickerScope, coverPickerId;
    private static final int PROFILE_AVATAR = 19;
    private String avatarPickerScope;
    private final Runnable ticker=new Runnable(){@Override public void run(){if(!active)return;if(PlaybackService.isRunning())hubPlayback();if(refreshing.compareAndSet(false,true))worker.execute(()->{try{repo.refreshAndSchedule();event("state",null);}finally{refreshing.set(false);}});handler.postDelayed(this,2000);}};
    private final Runnable libraryTicker = new Runnable() {
        @Override public void run() {
            if (!ProcessLifecycleOwner.get().getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;
            accountScreen.syncLibrary(false);
            handler.postDelayed(this, 30_000);
        }
    };
    private final DefaultLifecycleObserver libraryLifecycle = new DefaultLifecycleObserver() {
        @Override public void onStart(LifecycleOwner owner) {
            handler.removeCallbacks(libraryTicker);
            handler.post(libraryTicker);
        }

        @Override public void onStop(LifecycleOwner owner) {
            handler.removeCallbacks(libraryTicker);
            accountScreen.syncLibrary(false);
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if (!BuildConfig.SLASHER_ACCOUNT_ORIGIN.isEmpty()) AccountStore.rememberLegacyGuestLibrary(this);
        repo=new DownloadRepository(this);
        worker.execute(()->repo.recoverLyricsDownloads());
        LyricsRepository.schedule(this);
        CapsuleJobService.schedule(this);
        AppUpdateWorker.schedule(this);
        recapAudio=new RecapAudio(this,handler,worker,status->event("recapAudio",Jsons.of("status",status)));
        accountScope=AccountStore.scope(this);
        AccountStore.prefs(this).registerOnSharedPreferenceChangeListener(accountObserver);
        accountScreen = new SlasherAccountScreen(this, this::displayAccount, this::librarySynchronized,
                this::openLegacyBackup);
        String previousLibrary = AccountStore.legacyScope(this);
        if (!"guest".equals(previousLibrary)) DriveSyncWorker.cancelAll(this, previousLibrary);
        web=new WebView(this);WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        web.setId(R.id.slasher_web_view);
        if(state!=null){
            archivePickerScope=state.getString("archivePickerScope");
            archiveIncludeMedia=state.getBoolean("archiveIncludeMedia");
            coverPickerScope=state.getString("coverPickerScope");
            coverPickerId=state.getString("coverPickerId");
            avatarPickerScope=state.getString("avatarPickerScope");
        }
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true){
            private boolean checkingPage;

            @Override public void handleOnBackPressed(){
                if(accountScreen.handleBack())return;
                if(checkingPage)return;
                checkingPage=true;
                web.evaluateJavascript("Boolean(window.onSlasherBack ? window.onSlasherBack() : (window.slasherBack && window.slasherBack()))",result->{
                    checkingPage=false;
                    if("true".equals(result)||isFinishing()||isDestroyed())return;
                    setEnabled(false);
                    try{getOnBackPressedDispatcher().onBackPressed();}finally{setEnabled(true);}
                });
            }
        });
        web.setBackgroundColor(0xff080808);WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setBlockNetworkLoads(true);settings.setMediaPlaybackRequiresUserGesture(true);
        web.addJavascriptInterface(new Bridge(),"SlasherNative");
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                Uri uri=request.getUrl();
                WebResourceResponse cover=PlaylistArtwork.intercept(MainActivity.this,uri);
                if(cover!=null)return cover;
                WebResourceResponse artwork=ArtworkStore.intercept(MainActivity.this,uri);
                return artwork==null?thumbnails.intercept(uri):artwork;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){if(request.getUrl().toString().startsWith("file:///android_asset/"))return false;openBrowserInternal(request.getUrl().toString());return true;}
            @Override public void onPageFinished(WebView view,String url){if(url.split("#",2)[0].equals("file:///android_asset/index.html")){pageReady=true;event("state",null);openPendingCapsule();if(pendingLegacyBackup)openLegacyBackup();if(pendingUrl!=null){JSONObject e=new JSONObject();DownloadRepository.put(e,"url",pendingUrl);event("url",e);}}}
        });
        attachWebView();
        final String startupScope=accountScope;worker.execute(()->{LegacyMigration.MigrationResult result=LegacyMigration.ensureImported(this,startupScope);if(!result.complete)error("Sua biblioteca anterior foi preservada. Tente abrir Músicas novamente.");else OfflinePlaylistWorker.schedulePinned(this,startupScope);event("music",null);});readIntent(getIntent());web.loadUrl("file:///android_asset/index.html");
        if (BuildConfig.REQUIRE_SLASHER_ACCOUNT && (!accountScreen.hasConnection()
                || !AccountStore.state(this).optBoolean("authenticated"))) {
            accountScreen.requireSignIn();
        } else {
            accountScreen.restoreOnLaunch();
        }
        ProcessLifecycleOwner.get().getLifecycle().addObserver(libraryLifecycle);
    }
    private void attachWebView() {
        webContainer = new MotionFrame(getWindow());
        webContainer.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 35) {
            int systemArea = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout();
            ViewCompat.setOnApplyWindowInsetsListener(webContainer, (view, insets) -> {
                Insets area = insets.getInsets(systemArea);
                if (accountView != null) {
                    view.setPadding(area.left, area.top, area.right,
                            Math.max(area.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom));
                    return WindowInsetsCompat.CONSUMED;
                }
                view.setPadding(area.left, area.top, area.right, area.bottom);
                return new WindowInsetsCompat.Builder(insets).setInsets(systemArea, Insets.NONE).build();
            });
        }
        setContentView(webContainer);
    }
    private void displayAccount(View view) {
        if (accountView != null) webContainer.removeView(accountView);
        accountView = view;
        web.setVisibility(view == null ? View.VISIBLE : View.GONE);
        if (view != null) {
            webContainer.addView(view, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        applySystemTheme();
        ViewCompat.requestApplyInsets(webContainer);
    }
    private void openLegacyBackup() {
        pendingLegacyBackup = !pageReady;
        if (pageReady) web.evaluateJavascript("location.hash='#ajustes'", null);
    }

    private void accountChanged(String message){
        stopRecapAudio();
        String previous=accountScope,scope=AccountStore.scope(this);
        boolean changed=!scope.equals(previous);
        accountScope=scope;
        if(changed){
            genreRequests.incrementAndGet();
            genreMixPreview=null;
            PlaybackService.stopExisting(this);
            closeHubPlayback();
            searchSequence.incrementAndGet();
            if(searchTask!=null)searchTask.cancel(true);
            thumbnails.clearAccount();
            worker.execute(()->{
                LegacyMigration.ensureImported(this,scope);
                repo.recoverCompletedReferences(scope);
                OfflinePlaylistWorker.schedulePinned(this,scope);
                event("music",null);
            });
        }
        JSONObject account=AccountStore.state(this);
        Jsons.put(account,"scopeChanged",changed);
        if(!message.isEmpty())Jsons.put(account,"error",message);
        event("account",account);
        event("music",null);
        event("state",null);
        checkCapsule();
    }

    private void scheduleRecoveryScan(String scope){
        if("guest".equals(scope)||!recoveryScanning.compareAndSet(false,true))return;
        artworkWorker.execute(()->{
            try{
                if(scope.equals(AccountStore.scope(this))
                        &&new RecoveryMedia(this,scope).relink(repo.librarySnapshot())){
                    event("state",null);
                    event("music",null);
                }
            }finally{recoveryScanning.set(false);}
        });
    }

    private void librarySynchronized(String scope) {
        event("music", null);
        event("capsule", null);
        event("state", null);
        scheduleRecoveryScan(scope);
        worker.execute(() -> {
            if (scope.equals(AccountStore.scope(this))) OfflinePlaylistWorker.schedulePinned(this, scope);
        });
    }

    private void applySystemTheme(){
        Appearance palette=Appearance.get(this);
        int color=palette.background;
        getWindow().setStatusBarColor(color);getWindow().setNavigationBarColor(color);
        androidx.core.view.WindowInsetsControllerCompat bars=
                androidx.core.view.WindowCompat.getInsetsController(getWindow(),getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!palette.dark);
        bars.setAppearanceLightNavigationBars(!palette.dark);
        webContainer.setBackgroundColor(color);
        web.setBackgroundColor(color);
    }
    @Override protected void onResume(){super.onResume();applySystemTheme();active=true;handler.removeCallbacks(ticker);handler.post(ticker);checkCapsule();AppUpdater.get(this).check(getApplicationContext(),false);}
    @Override protected void onPause(){active=false;stopRecapAudio();handler.removeCallbacks(ticker);super.onPause();}
    private void stopRecapAudio(){
        recapAudioSequence.incrementAndGet();
        if(recapAudio!=null)recapAudio.stop();
        event("recapAudio",Jsons.of("status","idle"));
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putString("archivePickerScope",archivePickerScope);
        state.putBoolean("archiveIncludeMedia",archiveIncludeMedia);
        state.putString("coverPickerScope",coverPickerScope);
        state.putString("coverPickerId",coverPickerId);
        state.putString("avatarPickerScope",avatarPickerScope);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy(){active=false;ProcessLifecycleOwner.get().getLifecycle().removeObserver(libraryLifecycle);AccountStore.prefs(this).unregisterOnSharedPreferenceChangeListener(accountObserver);closeHubPlayback();handler.removeCallbacksAndMessages(null);worker.shutdownNow();resolverWorker.shutdownNow();searchWorker.shutdownNow();artworkWorker.shutdownNow();if(web!=null){web.removeJavascriptInterface("SlasherNative");web.destroy();}super.onDestroy();}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);readIntent(intent);openPendingCapsule();if(pendingUrl!=null){JSONObject e=new JSONObject();DownloadRepository.put(e,"url",pendingUrl);event("url",e);}}
    private PlaybackClient hubPlayback(){
        String scope=AccountStore.scope(this);if(hubPlayback!=null&&!scope.equals(hubPlayback.scope))closeHubPlayback();
        if(hubPlayback==null){
            final PlaybackClient client=new PlaybackClient(this,scope);
            hubPlayback=client;
            client.connect(state->{
                if(hubPlayback!=client||!scope.equals(AccountStore.scope(this)))return;
                hubPlaybackState=state.toString();
                String fingerprint=Jsons.of("entry",state.optString("currentEntryId"),
                        "playing",state.optBoolean("playing"),"status",state.optString("status"),
                        "error",state.optString("error"),"total",state.optInt("queueTotal"),
                        "title",state.optString("title")).toString();
                if(!fingerprint.equals(hubPlaybackFingerprint)){
                    hubPlaybackFingerprint=fingerprint;
                    event("playback",null);
                }
            });
        }
        return hubPlayback;
    }
    private void closeHubPlayback(){if(hubPlayback!=null)hubPlayback.close();hubPlayback=null;hubPlaybackState="{}";hubPlaybackFingerprint="";}
    @Override protected void onStop(){closeHubPlayback();super.onStop();}
    private void checkCapsule(){try{worker.execute(()->{try{CapsuleJobService.check(this);}catch(RuntimeException unavailable){}});}catch(java.util.concurrent.RejectedExecutionException closed){}}
    private void openPendingCapsule(){if(pageReady&&pendingCapsule&&web!=null){pendingCapsule=false;web.evaluateJavascript("location.hash='#musica?tab=capsule'",null);}}
    private void readIntent(Intent intent){
        if(intent==null)return;if(intent.getBooleanExtra("openCapsule",false)){pendingCapsule=true;intent.removeExtra("openCapsule");}String raw=null;
        if(Intent.ACTION_SEND.equals(intent.getAction())&&"text/plain".equals(intent.getType()))raw=intent.getStringExtra(Intent.EXTRA_TEXT);
        else if(Intent.ACTION_VIEW.equals(intent.getAction())&&intent.getData()!=null)raw=intent.getData().toString();
        if(raw==null)return;Matcher m=Pattern.compile("https?://[^\\s<>]+",Pattern.CASE_INSENSITIVE).matcher(raw);if(m.find()){String found=m.group().replaceAll("[)\\],.;]+$","");try{pendingUrl=DownloadRepository.checkedUrl(found);}catch(IllegalArgumentException ignored){}}
    }
    private void event(String type,JSONObject detail){
        JSONObject e=detail==null?new JSONObject():detail;DownloadRepository.put(e,"type",type);
        String json=e.toString();handler.post(()->{if(web!=null&&pageReady&&!isFinishing()&&!isDestroyed())web.evaluateJavascript("if(window.onNativeEvent){window.onNativeEvent(JSON.parse("+JSONObject.quote(json)+"));}",null);});
    }
    private void error(String message){JSONObject e=new JSONObject();DownloadRepository.put(e,"message",message);event("error",e);}
    private void openBrowserInternal(String url){try{String checked=DownloadRepository.checkedUrl(url);Intent i=new Intent(this,BrowserActivity.class);i.putExtra("url",checked);startActivityForResult(i,BROWSER);}catch(Exception ex){error("Não foi possível abrir esse link.");}}
    private void chooseOutputFolder(){try{Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);startActivityForResult(intent,OUTPUT_FOLDER);}catch(Exception unavailable){error("Nenhum seletor de pastas disponível neste aparelho.");}}
    private void openArchivePicker(String scope,int request,boolean includeMedia){
        boolean export=request==ARCHIVE_EXPORT;
        if(!AccountStore.scope(this).equals(scope)||archivePickerScope!=null)return;
        archivePickerScope=scope;
        archiveIncludeMedia=includeMedia;
        Intent picker=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip");
        if(export)picker.putExtra(Intent.EXTRA_TITLE,"Slasher-backup-"+java.time.LocalDate.now()+".zip");
        archiveEvent(scope,"picker",null,null);
        try{
            startActivityForResult(picker,request);
        }catch(RuntimeException unavailable){
            archivePickerScope=null;
            archiveFailed(scope,"Não foi possível abrir o seletor de backup.");
        }
    }
    private void archiveEvent(String scope,String phase,String key,JSONObject value){
        JSONObject state=Jsons.of("scope",scope,"phase",phase);
        if(key!=null)Jsons.put(state,key,value);
        event("archive",state);
    }
    private void archiveFailed(String scope,String message){
        archiveEvent(scope,"done","result",Jsons.of("ok",false,"error",message));
    }
    private BackupArchive.Progress archiveProgress(String scope,String phase){
        return new BackupArchive.Progress(){
            private long lastUpdate;

            @Override public void onProgress(long bytes,long items)throws java.io.IOException{
                long now=SystemClock.elapsedRealtime();
                if(now-lastUpdate<200)return;
                if(!AccountStore.scope(MainActivity.this).equals(scope))throw new java.io.IOException("A conta mudou.");
                lastUpdate=now;
                event("archive",Jsons.of("scope",scope,"phase",phase,"bytes",bytes,"items",items));
            }
        };
    }
    private void handleArchivePickerResult(int request,int result,Intent data){
        String scope=archivePickerScope;
        boolean includeMedia=archiveIncludeMedia;
        archivePickerScope=null;
        archiveIncludeMedia=false;
        if(!AccountStore.scope(this).equals(scope))return;
        boolean export=request==ARCHIVE_EXPORT;
        if(result!=RESULT_OK||data==null||data.getData()==null){
            archiveFailed(scope,export?"Exportação cancelada.":"Importação cancelada.");
            return;
        }
        Uri uri=data.getData();
        String phase=export?"exporting":"inspecting";
        archiveEvent(scope,phase,null,null);
        worker.execute(()->{
            if(!AccountStore.scope(this).equals(scope))return;
            if(export){
                BackupArchive.Result backup=new BackupArchive(this).export(scope,uri,includeMedia,archiveProgress(scope,phase));
                archiveEvent(scope,"done","result",backup.json());
                return;
            }
            RestoreCoordinator.Preview preview=new RestoreCoordinator(this).inspect(uri,archiveProgress(scope,phase));
            if(!AccountStore.scope(this).equals(scope))return;
            if(!preview.ok){
                archiveFailed(scope,preview.error);
                return;
            }
            if(request==ARCHIVE_VERIFY){
                archiveEvent(scope,"done","result",Jsons.of("ok",true,"verified",true,"counts",preview.counts));
                return;
            }
            RestoreCoordinator.Preview ready=RestoreCoordinator.storePreview(scope,uri,preview);
            archiveEvent(scope,"preview","preview",ready.json());
        });
    }
    private void notificationPermission(){if(Build.VERSION.SDK_INT>=33&&repo.settings().optBoolean("notifications")&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATION_PERMISSION);}
    private void ensureMediaPermission(){
        String[] permissions=Build.VERSION.SDK_INT>=34?new String[]{Manifest.permission.READ_MEDIA_VIDEO,Manifest.permission.READ_MEDIA_AUDIO,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}:Build.VERSION.SDK_INT>=33?new String[]{Manifest.permission.READ_MEDIA_VIDEO,Manifest.permission.READ_MEDIA_AUDIO}:new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        boolean granted=true;for(String p:permissions)granted&=checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;
        if(granted){event("state",null);scheduleRecoveryScan(AccountStore.scope(this));}else requestPermissions(permissions,MEDIA_PERMISSION);
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);event("state",null);if(request==NOTIFICATION_PERMISSION){checkCapsule();event("capsule",null);}if(request==MEDIA_PERMISSION){scheduleRecoveryScan(AccountStore.scope(this));boolean some=false;for(int r:results)some|=r==PackageManager.PERMISSION_GRANTED;if(!some)error("A biblioteca continua disponível para downloads e arquivos escolhidos por você. Permita acesso à mídia nas configurações do Android para ver outros arquivos.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request == PROFILE_AVATAR) {
            String scope = avatarPickerScope;
            avatarPickerScope = null;
            if (scope == null || !scope.equals(AccountStore.scope(this))) return;
            if (result != RESULT_OK || data == null || data.getData() == null) {
                socialEvent(scope, "photo", "avatar", Jsons.of("cancelled", true));
                return;
            }
            Uri photo = data.getData();
            artworkWorker.execute(() -> {
                try {
                    String avatar = ProfileAvatar.encode(getContentResolver(), photo);
                    accountScreen.requestSocial(scope, Jsons.of("action", "profile", "avatar", avatar),
                            reply -> socialEvent(scope, "photo", "avatar", reply));
                } catch (Exception invalid) {
                    socialEvent(scope, "photo", "avatar", Jsons.of("ok", false,
                            "error", "Não foi possível abrir a imagem. Escolha outra foto."));
                }
            });
            return;
        }
        if(request==RECAP_EXPORT){
            File image=pendingRecapImage;
            String scope=pendingRecapScope;
            pendingRecapImage=null;pendingRecapScope=null;
            if(result==RESULT_OK&&image!=null&&data!=null&&data.getData()!=null&&AccountStore.scope(this).equals(scope)){
                Uri target=data.getData();
                worker.execute(()->{
                    try(java.io.OutputStream output=getContentResolver().openOutputStream(target)){
                        if(output==null)throw new java.io.IOException();
                        java.nio.file.Files.copy(image.toPath(),output);
                        error("Imagem salva.");
                    }catch(java.io.IOException|SecurityException unavailable){error("Não foi possível salvar a imagem.");}
                });
            }
            return;
        }
        if(request==OUTPUT_FOLDER){if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();try{int flags=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);if(flags!=(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION))throw new SecurityException();getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);worker.execute(()->{try{new OutputStorage(this).saveTree(uri);repo.retryExports();event("state",null);}catch(Exception failure){error("Não foi possível salvar nessa pasta. Escolha uma pasta com acesso de leitura e gravação.");}});}catch(Exception denied){error("Não foi possível manter acesso à pasta. Selecione-a novamente.");}return;}
        if(request==ARCHIVE_EXPORT||request==ARCHIVE_IMPORT||request==ARCHIVE_VERIFY){
            handleArchivePickerResult(request,result,data);
            return;
        }
        if(request==PLAYLIST_COVER){
            String scope=coverPickerScope,id=coverPickerId;
            coverPickerScope=null;coverPickerId=null;
            if(result==RESULT_OK&&scope!=null&&id!=null&&data!=null&&data.getData()!=null
                    &&scope.equals(AccountStore.scope(this))){
                Uri image=data.getData();
                artworkWorker.execute(()->{
                    try{
                        PlaylistArtwork.save(this,scope,id,image);
                        if(scope.equals(AccountStore.scope(this)))notifyPlaylistCover(scope,id,"Capa atualizada.");
                    }catch(Exception failure){
                        if(scope.equals(AccountStore.scope(this)))error("Não foi possível abrir a imagem. Escolha uma foto de até 20 MB.");
                    }
                });
            }
            return;
        }
        if(result!=RESULT_OK||data==null)return;
        if(request==IMPORT_FILE&&data.getData()!=null){
            Uri uri=data.getData();
            String scope=AccountStore.scope(this);
            try{
                if((data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)throw new SecurityException("Missing read grant");
                getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                repo.addImport(uri);
                event("state",null);
                if(AccountStore.hasUsername(this)) artworkWorker.execute(()->{
                    try{
                        new RecoveryMedia(this,scope).rememberImport(uri);
                        if(!isDestroyed()&&scope.equals(AccountStore.scope(this))){
                            event("music",null);
                            event("state",null);
                            handler.post(() -> {
                                if (!isDestroyed() && scope.equals(AccountStore.scope(this))) accountScreen.syncLibrary(false);
                            });
                        }
                    }catch(RuntimeException unavailable){
                        if(scope.equals(AccountStore.scope(this)))error("O arquivo foi adicionado. Não foi possível preparar a referência para sincronizar.");
                    }
                });
                else scheduleRecoveryScan(scope);
            }catch(Exception ex){error("Não foi possível manter acesso a esse arquivo. Escolha outro arquivo.");}
        }
        if (request == BROWSER && data.getStringExtra("url") != null) {
            pendingUrl = data.getStringExtra("url");
            event("url", Jsons.of("url", pendingUrl, "chooseFormat", data.getBooleanExtra("chooseFormat", false)));
        }
    }
    private void socialEvent(String scope, String id, String action, JSONObject payload) {
        if (!scope.equals(AccountStore.scope(this))) return;
        event("social", Jsons.of("scope", scope, "id", id, "action", action, "payload", payload));
    }

    private void socialAction(String scope, String id, String raw) {
        JSONObject payload = Jsons.object(raw);
        String action = payload.optString("action");
        boolean mix = "mix".equals(action) || "saveMix".equals(action);
        if (!mix && !action.matches("overview|profile|invite|accept|decline|cancel|remove|block|unblock|taste")) return;
        if (!scope.equals(AccountStore.scope(this)) || !AccountStore.hasUsername(this)) return;
        String username = payload.optString("username");
        JSONObject request = mix ? Jsons.of("action", "taste", "username", username) : payload;
        accountScreen.requestSocial(scope, request, reply -> {
            if ("overview".equals(action) && reply.optJSONObject("profile") != null) {
                AccountStore.cacheAvatar(this, scope, reply.optJSONObject("profile"));
            }
            if (!mix || reply.has("error")) {
                socialEvent(scope, id, action, reply);
                return;
            }
            try {
                JSONArray tracks = SocialMix.preview(this, scope, reply.optJSONArray("tracks"));
                if ("saveMix".equals(action)) {
                    JSONObject saved = SocialMix.save(this, scope, reply.optString("username", username), tracks);
                    socialEvent(scope, id, action, saved);
                    if (saved.optBoolean("ok") && scope.equals(AccountStore.scope(this))) {
                        event("music", null);
                        accountScreen.syncLibrary(false);
                    }
                } else socialEvent(scope, id, action, Jsons.of("username", username, "tracks", tracks));
            } catch (RuntimeException failure) {
                socialEvent(scope, id, action, Jsons.of("ok", false, "error", "Não foi possível montar o mix em dupla."));
            }
        });
    }

    private void indexMusic(JSONArray tracks){
        if(tracks==null||!artworkIndexing.compareAndSet(false,true))return;
        try{artworkWorker.execute(()->{int updated=0;try{
            for(int i=0;i<tracks.length()&&updated<16&&!Thread.currentThread().isInterrupted();i++){
                JSONObject row=tracks.optJSONObject(i);if(row==null)continue;Uri uri=Uri.parse(row.optString("uri"));
                if(!"content".equals(uri.getScheme())||!ArtworkStore.needsIndex(this,uri))continue;
                ArtworkStore.index(this,uri);updated++;
            }
        }finally{artworkIndexing.set(false);if(updated>0&&!isDestroyed())event("music",null);}});}catch(java.util.concurrent.RejectedExecutionException closed){artworkIndexing.set(false);}
    }
    private String musicMutation(JSONObject answer){if(answer.optBoolean("ok"))event("music",null);return answer.toString();}
    private void notifyPlaylistCover(String scope,String id,String message){
        event("playlistCover",Jsons.of("scope",scope,"id",id,"coverPath",PlaylistArtwork.url(this,scope,id),"message",message));
    }
    private void launchPlayer(JSONObject context,String uri){launchPlayer(context,uri,AccountStore.scope(this));}
    private void launchPlayer(JSONObject context,String uri,String scope){
        if(!context.optString("mime").startsWith("video/")&&context.optString("queueId").isEmpty())try{
            JSONArray tracks=context.optJSONArray("queue");if(tracks==null||tracks.length()==0)tracks=new JSONArray().put(context);
            // Find the selected track that matches the URI being played
            JSONObject selectedTrack=null;
            for(int i=0;i<tracks.length();i++){
                JSONObject track=tracks.optJSONObject(i);
                if(track!=null && uri.equals(track.optString("uri"))){
                    selectedTrack=track;
                    break;
                }
            }
            // Fallback to first track if not found
            if(selectedTrack==null && tracks.length()>0){
                selectedTrack=tracks.optJSONObject(0);
            }
            // Use the selected track for canonical key, or the context if only one track
            JSONObject canonicalSource=selectedTrack!=null?selectedTrack:context;
            QueueSnapshot saved=new QueueStore(this,scope).replace(tracks,TrackKeys.canonical(canonicalSource),false,context.optJSONArray("radioCandidates"));Jsons.put(context,"queueId",saved.queueId);Jsons.put(context,"currentEntryId",saved.currentEntryId);Jsons.put(context,"globalIndex",saved.globalIndex);Jsons.put(context,"queueTotal",saved.total);
        }catch(Exception invalid){error("Não foi possível salvar a fila de reprodução.");return;}
        handler.post(()->{if(!scope.equals(AccountStore.scope(this)))return;try{Intent intent=new Intent(this,PlayerActivity.class).setData(Uri.parse(uri));intent.putExtra("accountScope",scope);intent.putExtra("title",context.optString("title"));intent.putExtra("mime",context.optString("mime"));intent.putExtra("queueId",context.optString("queueId"));intent.putExtra("currentEntryId",context.optString("currentEntryId"));intent.putExtra("queueTotal",context.optInt("queueTotal"));if(context.has("positionMs"))intent.putExtra("position",(int)Math.min(Integer.MAX_VALUE,context.optLong("positionMs")));intent.putExtra("recoveredPositionMs",context.optInt("recoveredPositionMs"));intent.putExtra("autoplay",context.optBoolean("autoplay",true));JSONArray queue=context.optJSONArray("queue");if(queue!=null)intent.putExtra("queue",queue.toString());if("content".equals(Uri.parse(uri).getScheme()))intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(intent);}catch(Exception unavailable){error("Não foi possível abrir o player.");}});}
    private JSONObject onlineRegistration(String raw,String scope){try{if(raw==null||raw.length()>16384)throw new IllegalArgumentException();JSONObject input=new JSONObject(raw);String uri=OnlineTrack.canonicalUri(input.optString("uri",input.optString("url")));String cover=thumbnails.sourceForVideo(uri);if(!cover.isEmpty())DownloadRepository.put(input,"artworkUrl",cover);return new MusicRepository(this,scope).registerOnlineTrack(input);}catch(Exception invalid){JSONObject answer=new JSONObject();DownloadRepository.put(answer,"ok",false);DownloadRepository.put(answer,"error","Não foi possível reconhecer esta música do YouTube.");return answer;}}
    private JSONObject onlineContext(JSONObject track){return onlineContext(track,null);}
    private JSONObject onlineContext(JSONObject track,JSONArray candidates){
        JSONObject chosen=OnlineTrack.clean(track),context=OnlineTrack.clean(track);String selected=chosen.optString("uri");
        JSONArray queue=new JSONArray();java.util.HashSet<String> seen=new java.util.HashSet<>();
        int chars=chosen.toString().length(),others=0;boolean found=false;
        if(candidates!=null)for(int i=0;i<Math.min(50,candidates.length());i++){
            JSONObject input=candidates.optJSONObject(i);if(input==null)continue;
            try{
                JSONObject item=OnlineTrack.clean(input);String uri=item.optString("uri");if(seen.contains(uri))continue;
                if(selected.equals(uri)){queue.put(chosen);seen.add(uri);found=true;continue;}
                String cover=thumbnails.sourceForVideo(uri);if(!cover.isEmpty())DownloadRepository.put(item,"artworkUrl",cover);
                int length=item.toString().length();if(others>=49||chars+length>90*1024)continue;
                queue.put(item);seen.add(uri);others++;chars+=length;
            }catch(IllegalArgumentException invalid){/* Untrusted bridge data cannot supply arbitrary media URLs. */}
        }
        if(!found){JSONArray withSelected=new JSONArray().put(chosen);for(int i=0;i<queue.length();i++)withSelected.put(queue.opt(i));queue=withSelected;}
        DownloadRepository.put(context,"queue",queue);return context;
    }
    private JSONObject continueListening(String scope){
        QueueSnapshot saved=new QueueStore(this,scope).current();
        LibraryStore library=new LibraryStore(this,scope);
        JSONObject local=saved.total==0?null:library.track(saved.currentTrackKey);
        if(local!=null&&!local.optBoolean("missing"))return continueItem(scope,saved.json(),local);
        if(!"guest".equals(scope)){
            JSONObject audio=new RecoveryMedia(this,scope).audio();
            String key=audio.optString("trackKey");
            JSONObject restored=key.isEmpty()?null:library.track(key);
            if(restored!=null)return continueItem(scope,Jsons.of("recovered",true,
                    "positionMs",audio.optLong("positionMs"),"total",1),restored);
        }
        return local==null?null:continueItem(scope,saved.json(),local);
    }

    private JSONObject continueItem(String scope,JSONObject result,JSONObject metadata){
        for(String field:new String[]{"uri","title","artist","mime","artworkPath","artworkUrl","thumbnailPath","missing","durationMs","trackKey"}){
            if(metadata.has(field))Jsons.put(result,field,metadata.opt(field));
        }
        Jsons.put(result,"scope",scope);
        ArtworkStore.enrich(this,result);
        return result;
    }
    private void openRecapExport(String scope,File image,boolean save){
        if(!active||isDestroyed()||!scope.equals(AccountStore.scope(this)))return;
        try{
            if(save){
                if(pendingRecapImage!=null)return;
                Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("image/png").putExtra(Intent.EXTRA_TITLE,"Slasher-retrospectiva.png");
                startActivityForResult(picker,RECAP_EXPORT);
                pendingRecapImage=image;pendingRecapScope=scope;
            }else{
                Uri uri=androidx.core.content.FileProvider.getUriForFile(this,getPackageName()+".updates",image);
                Intent send=new Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(android.content.ClipData.newRawUri("Retrospectiva Slasher",uri));
                startActivity(Intent.createChooser(send,"Compartilhar retrospectiva"));
            }
        }catch(RuntimeException unavailable){error("Nenhum aplicativo disponível para esta ação.");}
    }
    private JSONArray coverTracks(JSONArray items){
        JSONArray covers=new JSONArray();
        if(items!=null)for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            JSONObject first=item==null?null:item.optJSONObject("firstTrack");
            if(first!=null)covers.put(first);
        }
        return covers;
    }
    public final class Bridge {
        @JavascriptInterface public String getAppUpdateState(){
            return AppUpdater.get(MainActivity.this).state().toString();
        }
        @JavascriptInterface public String setAppUpdateFeed(String url){
            return AppUpdater.get(MainActivity.this).configure(url).toString();
        }
        @JavascriptInterface public void checkAppUpdate(){
            AppUpdater.get(MainActivity.this).check(getApplicationContext(),true);
        }
        @JavascriptInterface public void manageUpdateNotifications(){
            handler.post(()->{
                if(!active||isFinishing()||isDestroyed())return;
                if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
                        && !getPreferences(MODE_PRIVATE).getBoolean("askedUpdateNotifications",false)){
                    getPreferences(MODE_PRIVATE).edit().putBoolean("askedUpdateNotifications",true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATION_PERMISSION);
                    return;
                }
                UpdateNotifications.manager(MainActivity.this);
                Intent intent=new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName())
                        .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,UpdateNotifications.CHANNEL);
                try{startActivity(intent);}catch(RuntimeException unavailable){error("Abra os ajustes de notificações do Android.");}
            });
        }
        @JavascriptInterface public void downloadAppUpdate(){AppUpdater.get(MainActivity.this).download();}
        @JavascriptInterface public void installAppUpdate(){
            handler.post(()->{
                if(!active||isFinishing()||isDestroyed())return;
                if(!getPackageManager().canRequestPackageInstalls()){
                    try{
                        startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.fromParts("package",getPackageName(),null)));
                    }catch(Exception unavailable){error("O Android não permite que o Slasher solicite a instalação.");}
                    return;
                }
                AppUpdater.get(MainActivity.this).verifyForInstall(file->handler.post(()->{
                    if(!active||isFinishing()||isDestroyed())return;
                    try{
                        Uri uri=androidx.core.content.FileProvider.getUriForFile(MainActivity.this,getPackageName()+".updates",file);
                        Intent install=new Intent(Intent.ACTION_VIEW);
                        install.setDataAndType(uri,"application/vnd.android.package-archive");
                        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(install);
                    }catch(Exception unavailable){error("Não foi possível abrir o instalador do Android.");}
                }));
            });
        }
        @JavascriptInterface public String getPlaybackState(){
            String scope=AccountStore.scope(MainActivity.this);
            JSONObject state=PlaybackService.nowPlaying();
            if(!state.optBoolean("active")||!scope.equals(state.optString("scope")))return "{}";
            JSONObject playback=new JSONObject();
            for(String key:new String[]{"scope","active","uri","mime","title","artist","status","playing",
                    "error","artworkPath","thumbnailPath","positionMs","duration","durationMs",
                    "queueTotal","globalIndex","repeatMode"}){
                if(state.has(key))Jsons.put(playback,key,state.opt(key));
            }
            return playback.toString();
        }
        @JavascriptInterface public String getState(){try{String scope=AccountStore.scope(MainActivity.this);JSONObject state=repo.state(pendingUrl);Jsons.put(state,"accountScope",scope);Jsons.put(state,"systemDark",Appearance.systemDark(MainActivity.this));Jsons.put(state,"lyricsReader",new LyricsSettings(MainActivity.this).state(scope));return state.toString();}catch(Exception ex){JSONObject e=new JSONObject();DownloadRepository.put(e,"error","Não foi possível carregar os arquivos.");return e.toString();}}
        @JavascriptInterface public String setLyricsPreferences(String raw){
            final String scope=AccountStore.scope(MainActivity.this);
            try{if(raw==null||raw.length()>2048)throw new IllegalArgumentException();JSONObject args=new JSONObject(raw);if(!scope.equals(args.optString("scope")))return Jsons.of("ok",false,"error","A conta mudou. Confira as preferências novamente.").toString();LyricsSettings settings=new LyricsSettings(MainActivity.this);float scale=(float)args.optDouble("textScale",settings.textScale(scope));boolean expanded=args.optBoolean("expanded",settings.expanded(scope));if(!Float.isFinite(scale)||scale<.8f||scale>2)throw new IllegalArgumentException();
                com.slasher.app.data.AccountDatabase.open(MainActivity.this,scope).runInTransaction(()->{settings.setTextScale(scope,scale);settings.setExpanded(scope,expanded);});
                if(!scope.equals(AccountStore.scope(MainActivity.this)))return Jsons.of("ok",false,"error","A conta mudou. Confira as preferências novamente.").toString();return Jsons.put(settings.state(scope),"ok",true).toString();
            }catch(Exception invalid){return Jsons.of("ok",false,"error","Não foi possível salvar as preferências de leitura.").toString();}
        }
        @JavascriptInterface public String getMusicState(){
            try{String scope=AccountStore.scope(MainActivity.this);JSONObject state=new MusicRepository(MainActivity.this,scope).state();DownloadRepository.put(state,"accountScope",scope);JSONArray tracks=state.optJSONArray("tracks");if(scope.equals(AccountStore.scope(MainActivity.this))){thumbnails.registerSaved(state.optJSONArray("onlineTracks"));thumbnails.registerSaved(coverTracks(state.optJSONArray("playlists")));}
                for(String field:new String[]{"tracks","onlineTracks","suggestions"}){JSONArray rows=state.optJSONArray(field);if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null)ArtworkStore.enrich(MainActivity.this,row);}}
                JSONObject now=Jsons.object(hubPlaybackState);if(!now.optBoolean("connected"))now=PlaybackService.nowPlaying();if(!scope.equals(now.optString("scope")))now=new JSONObject();ArtworkStore.enrich(MainActivity.this,now);DownloadRepository.put(state,"nowPlaying",now);DownloadRepository.put(state,"continueListening",continueListening(scope));indexMusic(tracks);return state.toString();
            }catch(Exception failure){JSONObject answer=new JSONObject();DownloadRepository.put(answer,"error","Não foi possível carregar suas músicas.");return answer.toString();}
        }
        @JavascriptInterface public void requestMusicPage(String raw,String requestId){
            final String scope=AccountStore.scope(MainActivity.this);
            if(requestId==null||!requestId.matches("[A-Za-z0-9_-]{1,100}")||raw==null||raw.length()>8192)return;
            final JSONObject request=DownloadRepository.object(raw);
            worker.execute(()->{JSONObject result;try{
                if(!LegacyMigration.ensureImported(MainActivity.this,scope).complete)throw new IllegalStateException("Sua biblioteca está sendo recuperada.");
                String kind=request.optString("kind","tracks");
                result="duplicates".equals(kind)?new LibraryActions(MainActivity.this,scope).groupDuplicates(request.optInt("offset"),request.optInt("limit",50)):new MusicRepository(MainActivity.this,scope).page(kind,request.optString("query"),request.optString("sort","title"),request.optInt("offset"),request.optInt("limit",50));
                JSONArray items=result.optJSONArray("items");if(items!=null)for(int i=0;i<items.length();i++){JSONObject item=items.optJSONObject(i);if(item!=null)ArtworkStore.enrich(MainActivity.this,item);}
                JSONObject collection=result.optJSONObject("collection");
                JSONArray covers=coverTracks(items);
                if(collection!=null&&collection.optJSONObject("firstTrack")!=null)covers.put(collection.optJSONObject("firstTrack"));
                if(scope.equals(AccountStore.scope(MainActivity.this)))thumbnails.registerSaved(covers);
            }catch(Exception failure){result=Jsons.of("error","Não foi possível carregar esta parte da biblioteca.");}
            Jsons.put(result,"requestId",requestId);Jsons.put(result,"scope",scope);event("musicPage",result);
            });
        }
        @JavascriptInterface public String libraryAction(String raw){
            String scope=AccountStore.scope(MainActivity.this);JSONObject action=DownloadRepository.object(raw);LibraryActions actions=new LibraryActions(MainActivity.this,scope);JSONObject result;
            try{switch(action.optString("action")){case "favorite":result=actions.favorite(action.optString("trackKey"),action.optBoolean("enabled"));break;case "consolidate":result=actions.consolidateDuplicate(action.optString("sha256"),action.optString("trackKey"));break;default:result=Jsons.of("ok",false,"error","Ação inválida.");}}
            catch(Exception failure){result=Jsons.of("ok",false,"error","Não foi possível atualizar a biblioteca.");}return musicMutation(result);
        }
        @JavascriptInterface public String getAccountState(){return AccountStore.state(MainActivity.this).toString();}
        @JavascriptInterface public void openSlasherAccount(){handler.post(accountScreen::show);}
        @JavascriptInterface public void requestSocial(String scope, String id, String request) {
            if (scope == null || id == null || request == null || request.length() > 1024
                    || !id.matches("[A-Za-z0-9_-]{1,48}")) return;
            handler.post(() -> socialAction(scope, id, request));
        }
        @JavascriptInterface public void copyProfileHandle(String scope) {
            handler.post(() -> {
                JSONObject account = AccountStore.state(MainActivity.this);
                JSONObject profile = account.optJSONObject("user");
                if (!account.optString("scope").equals(scope) || profile == null) return;
                String username = profile.optString("username");
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard != null && !username.isEmpty()) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Usuário Slasher", "@" + username));
                }
            });
        }
        @JavascriptInterface public void chooseProfileAvatar(String scope) {
            handler.post(() -> {
                if (scope == null || avatarPickerScope != null || !scope.equals(AccountStore.scope(MainActivity.this))
                        || !AccountStore.hasUsername(MainActivity.this)) return;
                avatarPickerScope = scope;
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivityForResult(picker, PROFILE_AVATAR);
                } catch (RuntimeException unavailable) {
                    avatarPickerScope = null;
                    socialEvent(scope, "photo", "avatar", Jsons.of("ok", false,
                            "error", "O Android não conseguiu abrir o seletor de imagens."));
                }
            });
        }
        @JavascriptInterface public void requestListeningRecap(String scope,String requestId,String period){
            if(!AccountStore.scope(MainActivity.this).equals(scope)||requestId==null
                    ||!requestId.matches("[A-Za-z0-9_-]{1,100}")||period==null||period.length()>7)return;
            long request=recapSequence.incrementAndGet();
            worker.execute(()->{
                if(request!=recapSequence.get()||!scope.equals(AccountStore.scope(MainActivity.this)))return;
                JSONObject reply=Jsons.of("scope",scope,"requestId",requestId,"period",period);
                try{
                    if(!LegacyMigration.ensureImported(MainActivity.this,scope).complete)
                        throw new IllegalStateException("Biblioteca em recuperação");
                    JSONObject recap=new ListeningStore(MainActivity.this,scope).recap(period);
                    JSONArray songs=recap.optJSONArray("topTracks");
                    if(songs!=null&&songs.length()>0){
                        LibraryStore library=new LibraryStore(MainActivity.this,scope);
                        JSONArray thumbnailsToRegister=new JSONArray();
                        for(int i=0;i<songs.length();i++){
                            JSONObject song=songs.optJSONObject(i);
                            JSONObject media=library.track(song.optString("trackKey"));
                            if(media==null)continue;
                            ArtworkStore.enrich(MainActivity.this,media);
                            for(String key:new String[]{"uri","artworkPath","thumbnailPath"}){
                                if(!media.optString(key).isEmpty())Jsons.put(song,key,media.optString(key));
                            }
                            thumbnailsToRegister.put(media);
                        }
                        if(scope.equals(AccountStore.scope(MainActivity.this)))thumbnails.registerSaved(thumbnailsToRegister);
                    }
                    Jsons.put(reply,"data",recap);
                }catch(Exception failure){
                    Jsons.put(reply,"error","Não foi possível abrir a retrospectiva. Tente novamente.");
                }
                if(request==recapSequence.get()&&scope.equals(AccountStore.scope(MainActivity.this)))event("listeningRecap",reply);
            });
        }
        @JavascriptInterface public void startRecapAudio(String scope,String key){
            if(!AccountStore.scope(MainActivity.this).equals(scope)||key==null||!key.matches("(?:youtube:[A-Za-z0-9_-]{11}|(?:file|legacy):[a-f0-9]{64})"))return;
            long token=recapAudioSequence.incrementAndGet();
            worker.execute(()->{
                JSONObject track=null;
                try{track=new LibraryStore(MainActivity.this,scope).track(key);}catch(RuntimeException unavailable){}
                JSONObject ready=track;
                handler.post(()->{
                    if(!active||isDestroyed()||token!=recapAudioSequence.get()||!scope.equals(AccountStore.scope(MainActivity.this)))return;
                    if(ready==null)event("recapAudio",Jsons.of("status","unavailable"));
                    else recapAudio.start(scope,ready);
                });
            });
        }
        @JavascriptInterface public void muteRecapAudio(boolean muted){handler.post(()->recapAudio.mute(muted));}
        @JavascriptInterface public void endRecapAudio(){handler.post(MainActivity.this::stopRecapAudio);}
        @JavascriptInterface public void exportRecapImage(String scope,String png,boolean save){
            if(!AccountStore.scope(MainActivity.this).equals(scope)||png==null||png.length()>2_800_000)return;
            artworkWorker.execute(()->{
                try {
                    byte[] bytes=android.util.Base64.decode(png,android.util.Base64.DEFAULT);
                    android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
                    bounds.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                    if(bounds.outWidth!=1080||bounds.outHeight!=1920||!"image/png".equals(bounds.outMimeType))throw new java.io.IOException();
                    File folder=new File(getCacheDir(),"recap-exports");
                    if(!folder.isDirectory()&&!folder.mkdirs())throw new java.io.IOException();
                    File[] expired=folder.listFiles(file->file.lastModified()<System.currentTimeMillis()-86_400_000L);
                    if(expired!=null)for(File file:expired)file.delete();
                    File image=File.createTempFile("Slasher-", ".png",folder);
                    java.nio.file.Files.write(image.toPath(),bytes);
                    handler.post(()->openRecapExport(scope,image,save));
                }catch(Exception unavailable){error("Não foi possível preparar a imagem.");}
            });
        }
        @JavascriptInterface public void shareListeningRecap(String scope,String text){
            if(!AccountStore.scope(MainActivity.this).equals(scope)||text==null||text.trim().isEmpty()||text.length()>2400)return;
            handler.post(()->{
                if(isFinishing()||isDestroyed()||!scope.equals(AccountStore.scope(MainActivity.this)))return;
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text);
                try{startActivity(Intent.createChooser(send,"Compartilhar retrospectiva"));}
                catch(android.content.ActivityNotFoundException unavailable){error("Nenhum aplicativo para compartilhar.");}
            });
        }
        @JavascriptInterface public String getTimeCapsuleState(){try{String scope=AccountStore.scope(MainActivity.this);JSONObject result=new ListeningHistory(MainActivity.this,scope).state();DownloadRepository.put(result,"scope",scope);DownloadRepository.put(result,"notificationsEnabled",CapsuleJobService.notificationsEnabled(MainActivity.this));JSONArray online=new MusicRepository(MainActivity.this,scope).state().optJSONArray("onlineTracks");thumbnails.registerSaved(online);JSONArray months=result.optJSONArray("months");if(months!=null)for(int i=0;i<months.length();i++){JSONObject month=months.optJSONObject(i);JSONArray songs=month==null?null:month.optJSONArray("topSongs");if(songs!=null)for(int j=0;j<songs.length();j++){JSONObject row=songs.optJSONObject(j);if(row!=null)ArtworkStore.enrich(MainActivity.this,row);}}return result.toString();}catch(Exception unavailable){JSONObject error=new JSONObject();DownloadRepository.put(error,"error","Não foi possível atualizar sua cápsula. Tente novamente.");return error.toString();}}
        @JavascriptInterface public void enableCapsuleNotifications(){handler.post(()->{
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATION_PERMISSION);
            else if(!CapsuleJobService.notificationsEnabled(MainActivity.this))try{Intent settings=new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());android.app.NotificationManager manager=getSystemService(android.app.NotificationManager.class);if(manager!=null&&manager.getNotificationChannel(CapsuleJobService.channelId())!=null)settings.setAction(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,CapsuleJobService.channelId());startActivity(settings);}catch(RuntimeException unavailable){error("Abra os ajustes do Android para ativar os avisos do Slasher.");}
            CapsuleJobService.schedule(MainActivity.this);checkCapsule();event("capsule",null);
        });}
        @JavascriptInterface public String registerOnlineTrack(String raw){return musicMutation(onlineRegistration(raw,AccountStore.scope(MainActivity.this)));}
        @JavascriptInterface public String playOnlineTrack(String raw){
            String scope=AccountStore.scope(MainActivity.this);
            try{
                if(raw==null||raw.length()>128*1024)throw new IllegalArgumentException();
                JSONObject input=new JSONObject(raw);JSONArray candidates=input.optJSONArray("queue");input.remove("queue");
                JSONArray radio=input.optJSONArray("radioCandidates");
                input.remove("radioCandidates");
                String selected=OnlineTrack.canonicalUri(input.optString("uri",input.optString("url")));
                MusicStart.prime(MainActivity.this,scope,selected,worker);
                JSONObject answer=onlineRegistration(input.toString(),scope);
                if(answer.optBoolean("ok")){JSONObject track=answer.optJSONObject("track");if(track!=null){
                    JSONObject context=onlineContext(track,candidates);
                    if(radio!=null && candidates==null){
                        // Only the selected song goes into the queue. The rest are unranked evidence.
                        Jsons.put(context,"radioCandidates",onlineContext(track,radio).optJSONArray("queue"));
                    }
                    launchPlayer(context,track.optString("uri"),scope);
                }event("music",null);}
                return answer.toString();
            }catch(Exception invalid){JSONObject answer=new JSONObject();DownloadRepository.put(answer,"ok",false);DownloadRepository.put(answer,"error","Não foi possível abrir esta fila de músicas.");return answer.toString();}
        }
        @JavascriptInterface public void playMusic(String uri){if(OnlineTrack.isOnlineUri(uri)){String scope=AccountStore.scope(MainActivity.this);JSONObject track=new MusicRepository(MainActivity.this,scope).onlineTrack(uri);if(track==null){error("Adicione esta música novamente pela busca.");return;}MusicStart.prime(MainActivity.this,scope,uri,worker);launchPlayer(onlineContext(track),uri,scope);}else open(uri);}
        @JavascriptInterface public String getOfflinePlaylist(String scope,String collection){try{JSONObject result=new OfflinePlaylistController(MainActivity.this).snapshot(scope,collection);Jsons.put(result,"ok",true);return result.toString();}catch(Exception unavailable){return Jsons.of("ok",false,"error","A conta mudou ou a playlist não está disponível.").toString();}}
        @JavascriptInterface public String getOfflineMemberStates(String scope,String collection,String rawKeys){try{if(rawKeys==null||rawKeys.length()>32768)throw new IllegalArgumentException();JSONArray keys=new JSONArray(rawKeys);if(keys.length()>200)throw new IllegalArgumentException();OfflinePlaylistController controller=new OfflinePlaylistController(MainActivity.this);JSONArray items=new JSONArray();for(int i=0;i<keys.length();i++){String key=TrackKeys.canonical(Jsons.of("trackKey",keys.getString(i)));JSONObject item=controller.memberState(scope,collection,key);Jsons.put(item,"trackKey",key);items.put(item);}if(!scope.equals(AccountStore.scope(MainActivity.this)))throw new IllegalArgumentException();return Jsons.of("ok",true,"scope",scope,"collectionId",collection,"items",items).toString();}catch(Exception unavailable){return Jsons.of("ok",false).toString();}}
        @JavascriptInterface public void setOfflinePlaylist(String scope,String collection,boolean pinned){if(!scope.equals(AccountStore.scope(MainActivity.this)))return;worker.execute(()->{if(!scope.equals(AccountStore.scope(MainActivity.this)))return;JSONObject result=new OfflinePlaylistController(MainActivity.this).setPinned(scope,collection,pinned);if(!scope.equals(AccountStore.scope(MainActivity.this)))return;Jsons.put(result,"scope",scope);Jsons.put(result,"collectionId",collection);event("offline",result);if(!result.optBoolean("ok"))error(result.optString("error","Não foi possível atualizar os downloads da playlist."));event("state",null);});}
        @JavascriptInterface public String createCollection(String type,String name){return musicMutation(new MusicRepository(MainActivity.this).createCollection(type,name));}
        @JavascriptInterface public String renameCollection(String id,String name){return musicMutation(new MusicRepository(MainActivity.this).renameCollection(id,name));}
        @JavascriptInterface public String customizePlaylist(String scope,String id,String name,String description){
            if(!AccountStore.scope(MainActivity.this).equals(scope))return Jsons.of("ok",false,"error","A conta mudou.").toString();
            return musicMutation(new MusicRepository(MainActivity.this,scope).customizePlaylist(id,name,description));
        }
        @JavascriptInterface public void choosePlaylistCover(String scope,String id){
            worker.execute(()->{
                try{
                    PlaylistArtwork.requirePlaylist(MainActivity.this,scope,id);
                    handler.post(()->{
                        if(coverPickerScope!=null||!scope.equals(AccountStore.scope(MainActivity.this)))return;
                        try{
                            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*");
                            intent.addCategory(Intent.CATEGORY_OPENABLE);
                            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            coverPickerScope=scope;coverPickerId=id;
                            startActivityForResult(intent,PLAYLIST_COVER);
                        }catch(Exception failure){
                            coverPickerScope=null;coverPickerId=null;
                            error("Nenhum seletor de imagens disponível.");
                        }
                    });
                }catch(IllegalArgumentException failure){error(failure.getMessage());}
            });
        }
        @JavascriptInterface public void removePlaylistCover(String scope,String id){
            artworkWorker.execute(()->{
                try{
                    PlaylistArtwork.requirePlaylist(MainActivity.this,scope,id);
                    PlaylistArtwork.remove(MainActivity.this,scope,id);
                    if(scope.equals(AccountStore.scope(MainActivity.this)))notifyPlaylistCover(scope,id,"Capa removida.");
                }catch(IllegalArgumentException failure){error(failure.getMessage());}
            });
        }
        @JavascriptInterface public String deleteCollection(String id){return musicMutation(new MusicRepository(MainActivity.this).deleteCollection(id));}
        @JavascriptInterface public String addToCollection(String id,String uri){return musicMutation(new MusicRepository(MainActivity.this).addToCollection(id,uri));}
        @JavascriptInterface public String removeFromCollection(String id,String uri){return musicMutation(new MusicRepository(MainActivity.this).removeFromCollection(id,uri));}
        @JavascriptInterface public String moveCollectionTrack(String id,String uri,int delta){return musicMutation(new MusicRepository(MainActivity.this).moveCollectionTrack(id,uri,delta));}
        @JavascriptInterface public void playCollection(String id,String startUri){try{String scope=AccountStore.scope(MainActivity.this);JSONObject context=new MusicRepository(MainActivity.this,scope).playbackContext(id,startUri);launchPlayer(context,context.optString("uri"),scope);}catch(Exception unavailable){error(unavailable.getMessage()==null?"Não foi possível abrir essa coleção.":unavailable.getMessage());}}
        @JavascriptInterface public void resumeMusic(){resumeQueue(false);}
        @JavascriptInterface public void resumeQueue(boolean autoplay){
            final String scope=AccountStore.scope(MainActivity.this);
            if(PlaybackService.isRunning()){handler.post(()->{if(!scope.equals(AccountStore.scope(MainActivity.this)))return;if(autoplay)hubPlayback().command("play",new JSONObject());startActivity(PlaybackService.openIntent(MainActivity.this));});return;}
            worker.execute(()->{try{JSONObject saved=continueListening(scope);if(saved==null||saved.optString("uri").isEmpty())throw new IllegalStateException();QueueStore queues=new QueueStore(MainActivity.this,scope);if(saved.optString("queueId").isEmpty())Jsons.put(saved,"queue",new JSONArray().put(Jsons.copy(saved)));else Jsons.put(saved,"queue",queues.window(saved.optString("queueId"),Math.max(0,saved.optInt("globalIndex")-20),50));Jsons.put(saved,"queueTotal",saved.optInt("total"));Jsons.put(saved,"autoplay",autoplay);launchPlayer(saved,saved.optString("uri"),scope);}catch(Exception unavailable){error("Esta música não está disponível. Escolha outra faixa na biblioteca.");}});
        }
        @JavascriptInterface public String musicCommand(String raw){
            JSONObject answer=new JSONObject();final String action=raw==null?"":raw,scope=AccountStore.scope(MainActivity.this);
            if(!java.util.Arrays.asList("play","pause","toggle","next","previous","stop").contains(action))return Jsons.of("ok",false).toString();
            java.util.concurrent.FutureTask<Boolean> command=new java.util.concurrent.FutureTask<>(()->{if(!scope.equals(AccountStore.scope(MainActivity.this))||!PlaybackService.isRunning())return false;hubPlayback().command(action,new JSONObject());return true;});handler.post(command);
            try{DownloadRepository.put(answer,"ok",command.get(2,java.util.concurrent.TimeUnit.SECONDS));}catch(Exception failure){command.cancel(false);DownloadRepository.put(answer,"ok",false);DownloadRepository.put(answer,"error","Não foi possível controlar a reprodução.");}return answer.toString();
        }
        @JavascriptInterface public String enqueue(String url,String title){JSONObject result=repo.enqueue(url,title);if(result.optBoolean("ok")){handler.post(()->notificationPermission());event("state",null);}return result.toString();}
        @JavascriptInterface public String enqueueFormat(String format,String title){JSONObject result=repo.enqueueFormat(format,title);if(result.optBoolean("ok")){handler.post(()->notificationPermission());event("state",null);}return result.toString();}
        @JavascriptInterface public String getDownloadPage(String scope,String kind,int offset,int limit){if(!scope.equals(AccountStore.scope(MainActivity.this)))return Jsons.of("ok",false,"error","A conta mudou.").toString();try{JSONObject page=new DownloadJobs(MainActivity.this).page(kind,offset,limit);if(!scope.equals(AccountStore.scope(MainActivity.this)))return Jsons.of("ok",false,"error","A conta mudou.").toString();Jsons.put(page,"scope",scope);Jsons.put(page,"ok",true);return page.toString();}catch(Exception invalid){return Jsons.of("ok",false,"error","Não foi possível carregar os downloads.").toString();}}
        @JavascriptInterface public String downloadCommand(String scope,String id,String action){if(!scope.equals(AccountStore.scope(MainActivity.this)))return Jsons.of("ok",false,"error","A conta mudou.").toString();JSONObject result=new DownloadJobs(MainActivity.this).command(id,action);if(result.optBoolean("ok"))event("state",null);return result.toString();}
        @JavascriptInterface public void cancelDownload(String id){try{repo.cancel(id);event("state",null);}catch(Exception ex){error("Não foi possível cancelar esse download.");}}
        @JavascriptInterface public void retryDownload(String id){try{repo.retry(id);event("state",null);}catch(Exception ex){error("Não foi possível reiniciar esse download.");}}
        @JavascriptInterface public void deleteDownload(String id,boolean deleteFile){try{repo.delete(id,deleteFile);event("state",null);}catch(Exception ex){error(ex.getMessage()==null?"Não foi possível remover esse download.":ex.getMessage());}}
        @JavascriptInterface public void saveSettings(String json){repo.saveSettings(json);handler.post(()->applySystemTheme());event("state",null);}
        @JavascriptInterface public void requestMediaAccess(){handler.post(()->ensureMediaPermission());}
        @JavascriptInterface public void clearPendingUrl(){pendingUrl=null;}
        @JavascriptInterface public void cancelSearch(){searchSequence.incrementAndGet();if(searchTask!=null)searchTask.cancel(true);}
        @JavascriptInterface public void searchYoutube(String rawQuery,String requestId){
            final long generation=searchSequence.incrementAndGet();if(searchTask!=null)searchTask.cancel(true);
            final String query=rawQuery==null?"":rawQuery.trim(),id=requestId==null?"":requestId;
            if(id.length()>80||!id.matches("[A-Za-z0-9_-]+"))return;
            searchTask=searchWorker.submit(()->{
                JSONObject result;
                try{
                    result=MediaSearch.searchYoutube(query);
                    if(generation!=searchSequence.get())return;
                    thumbnails.register(result,generation);DownloadRepository.put(result,"normalizedQuery",result.optString("query"));
                }catch(Exception failure){
                    if(Thread.currentThread().isInterrupted()||generation!=searchSequence.get())return;
                    result=new JSONObject();DownloadRepository.put(result,"items",new JSONArray());
                    DownloadRepository.put(result,"error",MediaResolver.explainFailure(failure).getMessage());
                    DownloadRepository.put(result,"errorCode",MediaResolver.explainFailure(failure).getCode());
                }
                DownloadRepository.put(result,"query",query);DownloadRepository.put(result,"requestId",id);
                if(generation==searchSequence.get())event("searchResults",result);
            });
        }
        @JavascriptInterface public String copyLink(String rawUrl){
            JSONObject result=new JSONObject();
            try{
                final String url=MediaSearch.checkedVideoUrl(rawUrl);
                java.util.concurrent.FutureTask<Boolean> copy=new java.util.concurrent.FutureTask<>(()->{
                    ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                    if(clipboard==null)throw new IllegalStateException();clipboard.setPrimaryClip(ClipData.newPlainText("Link do YouTube",url));return true;
                });
                handler.post(copy);
                try{DownloadRepository.put(result,"ok",copy.get(2,java.util.concurrent.TimeUnit.SECONDS));}
                catch(Exception failure){copy.cancel(false);throw failure;}
            }catch(Exception failure){DownloadRepository.put(result,"ok",false);DownloadRepository.put(result,"error","Não foi possível copiar o link. Tente novamente.");}
            return result.toString();
        }
        @JavascriptInterface public String paste(){
            final java.util.concurrent.FutureTask<String> task=new java.util.concurrent.FutureTask<>(()->{ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);ClipData data=clipboard.getPrimaryClip();return data!=null&&data.getItemCount()>0?data.getItemAt(0).coerceToText(MainActivity.this).toString():"";});
            handler.post(task);try{return task.get(2,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception ex){return "";}
        }
        @JavascriptInterface public void chooseOutputFolder(){handler.post(()->MainActivity.this.chooseOutputFolder());}
        @JavascriptInterface public String useDefaultOutputFolder(){try{new OutputStorage(MainActivity.this).useDefault();repo.retryExports();event("state",null);return Jsons.of("ok",true).toString();}catch(Exception failure){return Jsons.of("ok",false,"error","Escolha uma pasta para salvar neste Android.").toString();}}
        @JavascriptInterface public void retryExport(String id){try{new DownloadJobs(MainActivity.this).requireOwn(id);repo.retryExport(id);event("state",null);}catch(Exception denied){error("Não foi possível salvar esse arquivo. Escolha uma pasta e tente novamente.");}}
        @JavascriptInterface public void importFile(){handler.post(()->{try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","audio/*"});i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,IMPORT_FILE);}catch(Exception ex){error("Nenhum seletor de arquivos disponível.");}});}
        @JavascriptInterface public void chooseArchiveExport(String scope,boolean includeMedia){
            handler.post(()->openArchivePicker(scope,ARCHIVE_EXPORT,includeMedia));
        }
        @JavascriptInterface public void chooseArchiveImport(String scope){
            handler.post(()->openArchivePicker(scope,ARCHIVE_IMPORT,false));
        }
        @JavascriptInterface public void chooseArchiveVerify(String scope){
            handler.post(()->openArchivePicker(scope,ARCHIVE_VERIFY,false));
        }
        @JavascriptInterface public String confirmArchiveImport(String scope,String token,boolean otherOwner){
            if(!AccountStore.scope(MainActivity.this).equals(scope))return Jsons.of("ok",false,"error","A conta mudou.").toString();
            Uri archive=RestoreCoordinator.takePreviewArchive(scope,token);
            if(archive==null)return Jsons.of("ok",false,"error","Token de prévia expirado ou inválido.").toString();
            archiveEvent(scope,"restoring",null,null);
            worker.execute(()->{
                if(!AccountStore.scope(MainActivity.this).equals(scope))return;
                RestoreCoordinator.Result result=new RestoreCoordinator(MainActivity.this).restore(
                        archive,scope,new RestoreCoordinator.Policy(true,otherOwner),archiveProgress(scope,"restoring"));
                archiveEvent(scope,"done","result",result.json());
                if(result.ok&&AccountStore.scope(MainActivity.this).equals(scope))event("music",null);
            });
            return Jsons.of("ok",true).toString();
        }
        @JavascriptInterface public String getArchiveState(String scope){
            if(!AccountStore.scope(MainActivity.this).equals(scope))return Jsons.of("ok",false,"error","A conta mudou.").toString();
            RestoreCoordinator.Preview preview=RestoreCoordinator.getPreview(scope);
            return preview==null?Jsons.of("ok",true,"scope",scope,"phase","idle").toString()
                    :Jsons.of("ok",true,"scope",scope,"phase","preview","preview",preview.json()).toString();
        }
        @JavascriptInterface public void openBrowser(String url){handler.post(()->openBrowserInternal(url));}
        @JavascriptInterface public void openStreamingService(String rawUrl){
            handler.post(()->{
                try{
                    String url=DownloadRepository.checkedUrl(rawUrl);
                    if(StreamingLinks.provider(url)==null)throw new IllegalArgumentException();
                    startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
                }catch(Exception unavailable){error("Não foi possível abrir o serviço neste aparelho.");}
            });
        }
        @JavascriptInterface public void playVideo(String rawUrl, String title) {
            String scope = AccountStore.scope(MainActivity.this);
            try {
                String url = MediaResolver.normalizeSourceUrl(rawUrl);
                if (url.length() > 4096) throw new IllegalArgumentException();
                launchPlayer(Jsons.of("mime", "video/mp4", "title", title == null ? "" :
                        title.substring(0, Math.min(300, title.length()))), url, scope);
            } catch (Exception invalid) {
                error("Use um link válido de vídeo.");
            }
        }
        @JavascriptInterface public void open(String rawUri){
            if(OnlineTrack.isOnlineUri(rawUri)){playMusic(rawUri);return;}
            final JSONObject context;
            String scope=AccountStore.scope(MainActivity.this);
            try{
                context=repo.playbackContext(rawUri);
                if(!"guest".equals(scope)&&context.optString("mime").startsWith("video/")){
                    int position=new RecoveryMedia(MainActivity.this,scope).videoPosition(Uri.parse(rawUri));
                    if(position>0)Jsons.put(context,"recoveredPositionMs",position);
                }
            }catch(Exception missing){error("Este arquivo não está mais disponível. Atualize a biblioteca.");return;}
            launchPlayer(context,rawUri,scope);
        }
        @JavascriptInterface public void exportCopy(String rawUri){String scope=AccountStore.scope(MainActivity.this);worker.execute(()->{if(!scope.equals(AccountStore.scope(MainActivity.this)))return;JSONObject answer=repo.exportCopy(rawUri);if(!scope.equals(AccountStore.scope(MainActivity.this)))return;if(answer.optBoolean("ok")){event("state",null);event("music",null);handler.post(()->android.widget.Toast.makeText(MainActivity.this,"Cópia salva na pasta escolhida.",android.widget.Toast.LENGTH_SHORT).show());}else error(answer.optString("error","Não foi possível salvar a cópia. O original foi preservado."));});}
        @JavascriptInterface public void share(String rawUri){
            if(!repo.authorizedUri(rawUri)){error("Este arquivo não está mais disponível para compartilhar.");return;}
            handler.post(()->{try{Uri uri=Uri.parse(rawUri);String type=getContentResolver().getType(uri);Intent i=new Intent(Intent.ACTION_SEND);i.setType(type==null?"application/octet-stream":type);i.putExtra(Intent.EXTRA_STREAM,uri);i.setClipData(ClipData.newRawUri("Slasher",uri));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(i,"Compartilhar arquivo"));}catch(Exception ex){error("Não há aplicativo disponível para compartilhar esse arquivo.");}});
        }
        @JavascriptInterface public void resolve(String rawUrl){
            final long generation=resolveSequence.incrementAndGet();
            if(resolvingTask!=null)resolvingTask.cancel(true);
            final String url;try{url=DownloadRepository.checkedUrl(rawUrl);}catch(Exception ex){JSONObject e=new JSONObject();DownloadRepository.put(e,"sourceUrl",rawUrl);DownloadRepository.put(e,"error",ex.getMessage());event("resolved",e);return;}
            resolvingTask=resolverWorker.submit(()->{
                JSONObject answer;
                try{answer=MediaResolver.resolve(url);repo.rememberFormats(answer);}
                catch(Exception failure){
                    MediaResolver.ResolutionException reason=MediaResolver.explainFailure(failure);
                    answer=Jsons.of("sourceUrl",url,"formats",new JSONArray(),"error",reason.getMessage(),"errorCode",reason.getCode());
                    if(reason.openUrl!=null){
                        Jsons.put(answer,"openUrl",reason.openUrl);
                        Jsons.put(answer,"serviceName",reason.serviceName);
                    }
                    if(BuildConfig.DEBUG)android.util.Log.w("SlasherResolver","Resolution failed",failure);
                }
                if(generation==resolveSequence.get())event("resolved",answer);
            });
        }
        @JavascriptInterface public boolean setDailyMixMode(String scope,String mode,boolean clearSkips){
            if(!scope.equals(AccountStore.scope(MainActivity.this)))return false;
            try {
                DiscoveryRepository discovery = new DiscoveryRepository(MainActivity.this, scope);
                if (clearSkips) discovery.resetSkips(); else discovery.setMixMode(mode);
                return true;
            } catch(RuntimeException unavailable) { return false; }
        }
        @JavascriptInterface public void requestMusicMix(String scope,String requestId,String date){
            if(!scope.equals(AccountStore.scope(MainActivity.this))||!requestId.matches("[a-zA-Z0-9_-]{1,100}"))return;
            worker.execute(()->{
                JSONObject result;
                try{
                    result=new DiscoveryRepository(MainActivity.this,scope).dailyMix(date);
                    JSONArray items=result.optJSONArray("items");
                    for(int i=0;i<items.length();i++)ArtworkStore.enrich(MainActivity.this,items.optJSONObject(i));
                }catch(Exception failure){
                    result=Jsons.of("error","Não foi possível preparar o mix. Tente novamente.");
                }
                if(scope.equals(AccountStore.scope(MainActivity.this))){
                    thumbnails.registerSaved(result.optJSONArray("items"));
                    Jsons.put(result,"scope",scope);
                    Jsons.put(result,"requestId",requestId);
                    event("musicMix",result);
                }
            });
        }
        @JavascriptInterface public void playMusicMix(String scope,String date,String seedKey,String startKey){
            if(!scope.equals(AccountStore.scope(MainActivity.this))||seedKey.length()>100||startKey.length()>100)return;
            worker.execute(()->{
                if(!scope.equals(AccountStore.scope(MainActivity.this)))return;
                try{
                    JSONArray queue=new DiscoveryRepository(MainActivity.this,scope).queue(date,seedKey,startKey);
                    if(!scope.equals(AccountStore.scope(MainActivity.this)))return;
                    JSONObject first=queue.optJSONObject(0);
                    if(first==null){error("Adicione uma música à biblioteca para montar o mix.");return;}
                    if(!seedKey.isEmpty()&&queue.length()==1){
                        error("Só esta faixa está disponível. Adicione mais músicas do artista ou álbum para continuar.");
                    }
                    launchMusicMixQueue(queue, first, scope);
                }catch(Exception failure){
                    if(scope.equals(AccountStore.scope(MainActivity.this)))error("Não foi possível tocar este mix.");
                }
            });
        }
        @JavascriptInterface public void requestGenreMixes(String scope, String requestId, String date) {
            if (!AccountStore.scope(MainActivity.this).equals(scope) || !requestId.matches("[a-zA-Z0-9_-]{1,100}")) return;
            long generation = genreRequests.incrementAndGet();
            worker.execute(() -> {
                JSONObject answer;
                try {
                    answer = new DiscoveryRepository(MainActivity.this, scope).genreMixes(date);
                    JSONArray groups = answer.optJSONArray("groups");
                    for (int a = 0; a < groups.length(); a++) {
                        JSONArray mixes = groups.optJSONObject(a).optJSONArray("mixes");
                        for (int b = 0; b < mixes.length(); b++) {
                            JSONArray tracks = mixes.optJSONObject(b).optJSONArray("items");
                            for (int c = 0; c < tracks.length(); c++) ArtworkStore.enrich(MainActivity.this, tracks.optJSONObject(c));
                        }
                    }
                } catch (Exception unavailable) {
                    answer = Jsons.of("error", "Não foi possível carregar os mixes por estilo.");
                }
                JSONObject result = answer;
                handler.post(() -> {
                    if (genreRequests.get() != generation || !AccountStore.scope(MainActivity.this).equals(scope)) return;
                    Jsons.put(result, "scope", scope);
                    Jsons.put(result, "requestId", requestId);
                    event("genreMixes", result);
                    genreMixPreview = result;
                });
            });
        }

        @JavascriptInterface public void playGenreMix(String scope, String previewId, String mixId, String startKey) {
            if (!AccountStore.scope(MainActivity.this).equals(scope) || startKey.length() > 100) return;
            JSONObject mix = genrePreviewMix(scope, previewId, mixId);
            worker.execute(() -> {
                if (!AccountStore.scope(MainActivity.this).equals(scope)) return;
                try {
                    JSONArray queue = new DiscoveryRepository(MainActivity.this, scope).genreQueue(mix, startKey);
                    if (!AccountStore.scope(MainActivity.this).equals(scope)) return;
                    JSONObject first = queue.optJSONObject(0);
                    launchMusicMixQueue(queue, first, scope);
                } catch (Exception failure) {
                    if (AccountStore.scope(MainActivity.this).equals(scope)) {
                        error(failure instanceof IllegalArgumentException ? failure.getMessage() : "Não foi possível tocar este mix.");
                    }
                }
            });
        }

        private void launchMusicMixQueue(JSONArray queue, JSONObject first, String scope) {
            JSONObject playback = Jsons.copy(first);
            QueueSnapshot saved = new QueueStore(MainActivity.this, scope)
                    .replace(queue, first.optString("trackKey"), true);
            Jsons.put(playback, "queueId", saved.queueId);
            Jsons.put(playback, "currentEntryId", saved.currentEntryId);
            Jsons.put(playback, "queueTotal", saved.total);
            Jsons.put(playback, "queue", queue);
            launchPlayer(playback, first.optString("uri"), scope);
        }

        @JavascriptInterface public void saveGenreMix(String scope, String previewId, String mixId) {
            if (!AccountStore.scope(MainActivity.this).equals(scope)) return;
            JSONObject mix = genrePreviewMix(scope, previewId, mixId);
            worker.execute(() -> {
                if (!AccountStore.scope(MainActivity.this).equals(scope)) return;
                JSONObject answer;
                try {
                    answer = new DiscoveryRepository(MainActivity.this, scope).saveGenreMix(mix);
                } catch (Exception failure) {
                    answer = Jsons.of("ok", false, "error", failure instanceof IllegalArgumentException
                            ? failure.getMessage() : "Não foi possível salvar a playlist.");
                }
                if (!AccountStore.scope(MainActivity.this).equals(scope)) return;
                Jsons.put(answer, "scope", scope);
                Jsons.put(answer, "previewId", previewId);
                Jsons.put(answer, "mixId", mixId);
                if (answer.optBoolean("ok")) event("music", null);
                event("genreMixSaved", answer);
            });
        }

        private JSONObject genrePreviewMix(String scope, String previewId, String mixId) {
            JSONObject snapshot = genreMixPreview;
            if (snapshot == null || !scope.equals(snapshot.optString("scope"))
                    || !snapshot.optString("requestId").equals(previewId)) return null;
            JSONArray groups = snapshot.optJSONArray("groups");
            if (groups != null) for (int i = 0; i < groups.length(); i++) {
                JSONArray mixes = groups.optJSONObject(i).optJSONArray("mixes");
                for (int j = 0; j < mixes.length(); j++) {
                    JSONObject mix = mixes.optJSONObject(j);
                    if (mix.optString("id").equals(mixId)) return mix;
                }
            }
            return null;
        }

        @JavascriptInterface public String getSimilarTracks(String trackKey){
            String scope=AccountStore.scope(MainActivity.this);
            try{DiscoveryRepository repo=new DiscoveryRepository(MainActivity.this,scope);return repo.similar(trackKey).toString();}catch(Exception e){return Jsons.of("items",new JSONArray(),"count",0,"error","Não foi possível buscar músicas similares.").toString();}
        }
        @JavascriptInterface public String getDailyMix(String localDate){
            String scope=AccountStore.scope(MainActivity.this);
            try{DiscoveryRepository repo=new DiscoveryRepository(MainActivity.this,scope);return repo.dailyMix(localDate).toString();}catch(Exception e){return Jsons.of("items",new JSONArray(),"count",0,"error","Não foi possível gerar o mix diário.").toString();}
        }
        @JavascriptInterface public String hideTrack(String trackKey,boolean hide){
            String scope=AccountStore.scope(MainActivity.this);
            try{DiscoveryRepository repo=new DiscoveryRepository(MainActivity.this,scope);return repo.hideTrack(trackKey,hide).toString();}catch(Exception e){return Jsons.of("ok",false,"error","Não foi possível atualizar a exclusão.").toString();}
        }
        @JavascriptInterface public String hideArtist(String artistId,boolean hide){
            String scope=AccountStore.scope(MainActivity.this);
            try{DiscoveryRepository repo=new DiscoveryRepository(MainActivity.this,scope);return repo.hideArtist(artistId,hide).toString();}catch(Exception e){return Jsons.of("ok",false,"error","Não foi possível atualizar a exclusão.").toString();}
        }
        @JavascriptInterface public String getExclusions(){
            String scope=AccountStore.scope(MainActivity.this);
            try{DiscoveryRepository repo=new DiscoveryRepository(MainActivity.this,scope);return repo.exclusions().toString();}catch(Exception e){return Jsons.of("tracks",new JSONArray(),"artists",new JSONArray(),"error","Não foi possível carregar exclusões.").toString();}
        }
        @JavascriptInterface public String getCapsule(String yearMonth){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("error","Faça login para ver cápsulas.").toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);return repo.getCapsule(yearMonth).toString();}catch(Exception e){return Jsons.of("error","Não foi possível carregar a cápsula.").toString();}
        }
        @JavascriptInterface public String getAvailableMonths(){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("months",new JSONArray()).toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);return repo.getAvailableMonths().toString();}catch(Exception e){return Jsons.of("months",new JSONArray(),"error","Não foi possível obter meses.").toString();}
        }
        @JavascriptInterface public String getCurrentCapsule(){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("error","Faça login para ver a cápsula atual.").toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);return repo.getCurrentCapsule().toString();}catch(Exception e){return Jsons.of("error","Não foi possível carregar a cápsula atual.").toString();}
        }
        @JavascriptInterface public String generateMonthlyPlaylist(String yearMonth,int limit){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("ok",false,"error","Faça login para criar playlists.").toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);return repo.generateMonthlyPlaylist(yearMonth,limit).toString();}catch(Exception e){return Jsons.of("ok",false,"error","Não foi possível criar a playlist.").toString();}
        }
        @JavascriptInterface public String generateRecap(String yearMonth){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("ok",false,"error","Faça login para gerar recap.").toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);return repo.generateRecap(yearMonth).toString();}catch(Exception e){return Jsons.of("ok",false,"error","Não foi possível gerar o recap.").toString();}
        }
        @JavascriptInterface public String saveCapsuleCard(String yearMonth){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("ok",false,"error","Faça login para salvar o card.").toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);JSONObject capsule=repo.getCapsule(yearMonth);CapsuleCardRenderer renderer=new CapsuleCardRenderer(MainActivity.this);File file=renderer.saveCapsuleCard(capsule,"capsule_"+yearMonth);if(file!=null){return Jsons.of("ok",true,"path",file.getAbsolutePath()).toString();}else{return Jsons.of("ok",false,"error","Não foi possível salvar o card.").toString();}}catch(Exception e){return Jsons.of("ok",false,"error","Não foi possível salvar o card: "+e.getMessage()).toString();}
        }
        @JavascriptInterface public String generatePdfReport(String yearMonth){
            String scope=AccountStore.scope(MainActivity.this);
            if(scope.equals("guest"))return Jsons.of("ok",false,"error","Faça login para gerar PDF.").toString();
            try{CapsuleRepository repo=new CapsuleRepository(MainActivity.this,scope);JSONObject capsule=repo.getCapsule(yearMonth);CapsuleCardRenderer renderer=new CapsuleCardRenderer(MainActivity.this);File file=renderer.generatePdfReport(capsule,"capsule_"+yearMonth);if(file!=null){return Jsons.of("ok",true,"path",file.getAbsolutePath()).toString();}else{return Jsons.of("ok",false,"error","Não foi possível gerar o PDF.").toString();}}catch(Exception e){return Jsons.of("ok",false,"error","Não foi possível gerar o PDF: "+e.getMessage()).toString();}
        }
    }
}
