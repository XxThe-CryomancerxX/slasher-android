package com.slasher.app;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.animation.PathInterpolator;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Local-player presentation. Playback, lifecycle and every action stay in PlayerActivity. */
@OptIn(markerClass = UnstableApi.class)
public final class PlayerUi {
    public interface Listener {
        void close(); void togglePlay(); void seek(int positionMs); void skip(int deltaSeconds);
        void previous(); void next(); void repeat(); void shuffle(); void speed(); void queue();
        void fullscreen(); void fit(); void toggleControls(); void share();
        void setVideoQuality(int rendererIndex, int groupIndex, int trackIndex);
        List<PlaybackEngine.VideoQuality> getAvailableVideoQualities();
        void setVideoTrackEnabled(boolean enabled);
        boolean isVideoTrackEnabled();
        void adjustVolume(float delta);
        void adjustBrightness(float delta);
        default void addToCollection() {}
        default void lyrics() {}
        default void more() {}
        default void audioSettings() {}
        default void sleepTimer() {}
        default void subtitles() {}
        default void pictureInPicture() {}
    }
    public final FrameLayout root;
    public final SurfaceView surface;
    private final Activity activity;
    private final Listener listener;
    private final boolean audio, landscape;
    private final int ink, muted, panel, raised, accent, onAccent, outline;
    private final boolean translucent;
    private final Typeface normal, strong;
    private final TextView title, artist, detail, state, elapsed, duration;
    private final SeekBar seek;
    private TextView headerContext;private View timerTouch;private boolean timerNotice;private String lastRoute="Reprodução local";
    private final IconButton play, backTen, forwardTen, previous, next, repeat, shuffle, queue, full, fit;
    private final Button speed;
    private final Artwork artwork,heroArtwork;
    private final ArtworkBackdrop artworkBackdrop;
    private final AspectFrame videoCanvas;
    private final VideoChrome chrome;
    private androidx.media3.ui.SubtitleView subtitles;private boolean pip;private float subtitleScale=1f;private java.util.List<androidx.media3.common.text.Cue> lastCues=java.util.Collections.emptyList();private float captionSp=-1;
    private final View videoTouch;
    private final FrameLayout errorLayer;
    private final TextView errorText;
    private final Button retry, openSource;
    private final GestureDetector gestureDetector;
    private final ScaleGestureDetector scaleGestureDetector;
    private int durationMs;
    private int framePosition=-1;
    private boolean seeking, controlsEnabled, canPrevious, canNext;
    private boolean controlsVisible=true;
    private float lastTouchX, lastTouchY;
    private boolean gestureInProgress;
    private int gestureType; // 0=none, 1=seek, 2=volume, 3=brightness
    private List<PlaybackEngine.VideoQuality> videoQualities = new ArrayList<>();
    private Button qualityButton;

    public PlayerUi(Activity activity, boolean audio, Listener listener) {
        this.activity=activity;this.audio=audio;this.listener=listener;
        Configuration configuration=activity.getResources().getConfiguration();
        landscape=configuration.orientation==Configuration.ORIENTATION_LANDSCAPE;
        Appearance controls=Appearance.get(activity,!audio);
        ink=controls.text;muted=controls.muted;panel=controls.surface;raised=controls.raised;
        accent=controls.accent;onAccent=controls.onAccent;outline=controls.outline;
        translucent=!controls.reducedTransparency;
        normal=Appearance.interfaceTypeface(activity);strong=Typeface.create(normal,Typeface.BOLD);
        gestureDetector = new GestureDetector(activity, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (!gestureInProgress) return false;
                float deltaX = e2.getX() - e1.getX();
                float deltaY = e2.getY() - e1.getY();
                if (gestureType == 1) { // Seek
                    float seekDelta = deltaX / activity.getResources().getDisplayMetrics().widthPixels * durationMs;
                    int newPos = Math.max(0, Math.min(durationMs, (int)(enginePosition() - seekDelta)));
                    listener.seek(newPos);
                } else if (gestureType == 2) { // Volume
                    float volDelta = -deltaY / activity.getResources().getDisplayMetrics().heightPixels;
                    listener.adjustVolume(volDelta);
                } else if (gestureType == 3) { // Brightness
                    float brightDelta = -deltaY / activity.getResources().getDisplayMetrics().heightPixels;
                    listener.adjustBrightness(brightDelta);
                }
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                listener.toggleControls();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                // Could show quality menu on long press
            }
        });
        scaleGestureDetector = new ScaleGestureDetector(activity, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                // Pinch to zoom could be used for fit/fill
                return false;
            }
        });
        // A video surface supplies its own frame pacing, including in picture-in-picture.
        root=audio?new MotionFrame(activity.getWindow()):new FrameLayout(activity);
        root.setId(R.id.player_root);root.setBackgroundColor(audio?controls.background:Color.BLACK);
        artworkBackdrop=audio&&translucent
                ?new ArtworkBackdrop(activity,controls.dark):null;
        if(artworkBackdrop!=null)root.addView(artworkBackdrop,new FrameLayout.LayoutParams(-1,-1));
        surface=new SurfaceView(activity);surface.setId(R.id.player_surface);surface.setFocusable(false);surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        title=text(R.id.player_title,"Arquivo sem título",audio?21:18,ink,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Appearance.displayTypeface(activity));
        title.setLetterSpacing(-.025f);
        artist=text(R.id.player_artist,"Artista desconhecido",14,muted,false);artist.setMaxLines(1);artist.setEllipsize(TextUtils.TruncateAt.END);
        detail=text(R.id.player_detail,audio?"Áudio local":"Vídeo local",12,muted,false);detail.setMaxLines(1);detail.setEllipsize(TextUtils.TruncateAt.END);
        state=text(R.id.player_state,"Preparando…",12,muted,false);state.setMaxLines(1);state.setEllipsize(TextUtils.TruncateAt.END);state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        elapsed=text(R.id.player_position,"0:00",12,muted,false);elapsed.setContentDescription("Posição atual 0:00");elapsed.setFontFeatureSettings("tnum");
        duration=text(R.id.player_duration,"—:—",12,muted,false);duration.setGravity(Gravity.END);duration.setContentDescription("Duração desconhecida");duration.setFontFeatureSettings("tnum");
        seek=new SeekBar(activity);seek.setId(R.id.player_seek);seek.setMax(1);seek.setEnabled(false);seek.setMinimumHeight(dp(48));seek.setPadding(dp(8),0,dp(8),0);seek.setContentDescription("Posição da reprodução");
        PlaybackDesign.slider(seek,accent,ink);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onStartTrackingTouch(SeekBar bar){seeking=true;}
            @Override public void onProgressChanged(SeekBar bar,int value,boolean user){if(user){showPosition(value);if(!seeking)listener.seek(value);}}
            @Override public void onStopTrackingTouch(SeekBar bar){seeking=false;listener.seek(bar.getProgress());}
        });
        play=icon(R.id.player_play_pause,"play","Reproduzir",listener::togglePlay,true);
        backTen=icon(R.id.player_skip_back,"back10","Voltar 10 segundos",()->listener.skip(-10),false);
        forwardTen=icon(R.id.player_skip_forward,"forward10","Avançar 10 segundos",()->listener.skip(10),false);
        previous=audio?icon(R.id.player_previous,"previous","Faixa anterior",listener::previous,false):null;
        next=audio?icon(R.id.player_next,"next","Próxima faixa",listener::next,false):null;
        repeat=icon(R.id.player_repeat,"repeat","Repetir "+(audio?"faixa":"vídeo")+": desativado",listener::repeat,false);
        shuffle=audio?icon(R.id.player_shuffle,"shuffle","Ordem aleatória: desativada",listener::shuffle,false):null;
        queue=icon(R.id.player_queue,"queue","Fila de reprodução",listener::queue,false);
        full=audio?null:icon(R.id.player_fullscreen,"fullscreen","Entrar em tela cheia",listener::fullscreen,false);
        fit=audio?null:icon(R.id.player_fit,"fit","Preencher tela",listener::fit,false);
        speed=label(R.id.player_speed,"1x","Velocidade de reprodução: 1x",listener::speed,false);speed.setPadding(dp(8),0,dp(8),0);
        artwork=audio?new Artwork(activity):null;
        heroArtwork=audio?new Artwork(activity):null;if(heroArtwork!=null){heroArtwork.contain=true;heroArtwork.setId(R.id.player_cover);heroArtwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        if(artwork!=null){artwork.setId(R.id.player_artwork);artwork.setContentDescription("Arte padrão do Slasher");artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);}
        // Keep the full seek hit area, with a single readout row under the track.
        FrameLayout timeline = new FrameLayout(activity);
        LinearLayout times = new LinearLayout(activity);
        times.setGravity(Gravity.CENTER_VERTICAL);
        times.setPadding(dp(8),0,dp(8),0);
        times.addView(elapsed,new LinearLayout.LayoutParams(0,-1,1));
        if (!audio) {
            state.setGravity(Gravity.CENTER);
            times.addView(state,new LinearLayout.LayoutParams(0,-1,2));
        }
        times.addView(duration,new LinearLayout.LayoutParams(0,-1,1));
        seek.setPadding(dp(8),0,dp(8),dp(16));
        timeline.addView(seek,new FrameLayout.LayoutParams(-1,dp(48)));
        FrameLayout.LayoutParams timeLp = new FrameLayout.LayoutParams(-1,dp(19),Gravity.BOTTOM);
        timeline.addView(times,timeLp);
        LinearLayout transport=new LinearLayout(activity);transport.setGravity(Gravity.CENTER);transport.setOrientation(LinearLayout.HORIZONTAL);
        if(audio){weighted(transport,shuffle);weighted(transport,previous);}
        else transport.addView(backTen,new LinearLayout.LayoutParams(dp(56),dp(56)));
        int playWidth = !audio ? 66 : !landscape && configuration.screenWidthDp >= 360 ? 76 : 50;
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(dp(playWidth),dp(audio?50:66));
        pp.setMargins(dp(audio?6:16),0,dp(audio?6:16),0);
        transport.addView(play,pp);
        if(audio){weighted(transport,next);weighted(transport,repeat);}
        else transport.addView(forwardTen,new LinearLayout.LayoutParams(dp(56),dp(56)));
        LinearLayout tools=new LinearLayout(activity);tools.setGravity(Gravity.CENTER_VERTICAL);tools.setOrientation(LinearLayout.HORIZONTAL);
        int toolsHeight=48;
        if(!audio){
            qualityButton = label(R.id.player_quality,"Auto","Qualidade do vídeo",()->showQualityMenu(),false);
            qualityButton.setTextSize(12);qualityButton.setPadding(dp(4),0,dp(4),0);
            LinearLayout formatTools=tools, viewingTools=tools;
            if((configuration.screenWidthDp<400 || configuration.fontScale>1.15f && configuration.screenWidthDp<460)&&configuration.screenHeightDp>460){
                tools.setOrientation(LinearLayout.VERTICAL);
                formatTools=new LinearLayout(activity);viewingTools=new LinearLayout(activity);
                tools.addView(formatTools,new LinearLayout.LayoutParams(-1,dp(48)));
                tools.addView(viewingTools,new LinearLayout.LayoutParams(-1,dp(48)));
                toolsHeight=96;
            }
            speed.setPadding(dp(2),0,dp(2),0);
            weighted(formatTools,qualityButton);weighted(formatTools,speed);
            weighted(formatTools,repeat);weighted(formatTools,queue);
            weighted(viewingTools,icon(R.id.player_subtitle_settings,"captions","Legendas e janela flutuante",listener::subtitles,false));
            weighted(viewingTools,icon(R.id.player_pip,"pip","Janela flutuante",listener::pictureInPicture,false));
            weighted(viewingTools,fit);weighted(viewingTools,full);
        }
        IconButton close=icon(R.id.player_close,audio?"down":"close",audio?"Minimizar reprodutor":"Fechar reprodução",listener::close,false);
        IconButton share=icon(R.id.player_share,"share","Compartilhar arquivo",listener::share,false);
        LinearLayout header=new LinearLayout(activity);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(8),0,dp(8),0);
        header.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        if(audio){
            IconButton more=icon(R.id.player_more,"more","Mais opções de reprodução",listener::more,false);
            LinearLayout heading=new LinearLayout(activity);
            heading.setOrientation(LinearLayout.VERTICAL);
            heading.setGravity(Gravity.CENTER);
            heading.setId(R.id.player_sleep_timer);
            heading.setMinimumHeight(dp(48));
            heading.setPadding(dp(8),dp(3),dp(8),dp(3));
            heading.setOnClickListener(v->listener.sleepTimer());
            heading.setClickable(false);
            timerTouch=heading;
            header.setMinimumHeight(dp(52));
            LinearLayout.LayoutParams headingLayout=new LinearLayout.LayoutParams(0,-2,1);
            if(landscape){
                header.setBackground(glassPanel(26,false));
                heading.setBackground(ripple(Color.TRANSPARENT,false));
            }else{
                header.setPadding(0,0,0,0);
                headingLayout.setMargins(dp(10),0,dp(10),0);
                heading.setBackground(ripple(glassPanel(26,false),dp(26),ink));
                close.setBackground(ripple(glassPanel(24,false),dp(24),ink));
                more.setBackground(ripple(glassPanel(24,false),dp(24),ink));
            }
            TextView context=text(R.id.player_route,"Reprodução local",14,ink,true);
            context.setGravity(Gravity.CENTER);
            context.setMaxLines(1);
            context.setEllipsize(TextUtils.TruncateAt.END);
            headerContext=context;
            heading.addView(context,new LinearLayout.LayoutParams(-1,-2));
            state.setTextSize(11);
            state.setTextColor(muted);
            state.setGravity(Gravity.CENTER);
            heading.addView(state,new LinearLayout.LayoutParams(-1,-2));
            header.addView(heading,headingLayout);
            LinearLayout column=new LinearLayout(activity);column.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams headerParams=new LinearLayout.LayoutParams(-1,-2);
            headerParams.setMargins(dp(20),dp(10),dp(20),0);
            // Keep the backdrop full bleed. Only the interactive column needs safe bounds.
            ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
                Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                column.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets;
            });
            column.addView(header,headerParams);
            ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setVerticalScrollBarEnabled(false);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            LinearLayout metadata=new LinearLayout(activity);metadata.setOrientation(LinearLayout.HORIZONTAL);metadata.setGravity(Gravity.CENTER_VERTICAL);metadata.setPadding(dp(4),0,0,0);
            LinearLayout.LayoutParams artLp=new LinearLayout.LayoutParams(dp(52),dp(52));artLp.rightMargin=dp(12);metadata.addView(artwork,artLp);
            if(landscape?configuration.screenWidthDp>=540&&configuration.screenHeightDp>=300:configuration.screenHeightDp>=580)artwork.setVisibility(View.GONE);
            LinearLayout song=new LinearLayout(activity);song.setOrientation(LinearLayout.VERTICAL);song.setGravity(Gravity.CENTER_VERTICAL);song.addView(title,new LinearLayout.LayoutParams(-1,-2));LinearLayout.LayoutParams artistLp=new LinearLayout.LayoutParams(-1,-2);artistLp.topMargin=dp(2);song.addView(artist,artistLp);metadata.addView(song,new LinearLayout.LayoutParams(0,-2,1));if(landscape){title.setTextSize(21);title.setMaxLines(1);}
            IconButton addCollection=icon(R.id.player_add_collection,"addCircle","Adicionar a álbum ou playlist",listener::addToCollection,false);metadata.addView(addCollection,new LinearLayout.LayoutParams(dp(48),dp(48)));
            LinearLayout route=new LinearLayout(activity);route.setOrientation(LinearLayout.HORIZONTAL);route.setGravity(Gravity.CENTER_VERTICAL);
            boolean roomyHeader = landscape && configuration.screenWidthDp >= 540 && configuration.fontScale < 1.5f;
            boolean detailBelowTitle = landscape || configuration.fontScale >= 1.5f || configuration.screenWidthDp <= 320;
            if(detailBelowTitle){
                detail.setMaxLines(2);
                song.addView(detail,new LinearLayout.LayoutParams(-1,-2));
            }else{
                detail.setGravity(Gravity.CENTER_VERTICAL);
                detail.setPadding(dp(8),0,dp(4),0);
                route.addView(detail,new LinearLayout.LayoutParams(0,dp(48),1));
            }
            Button lyrics = label(R.id.player_lyrics, "Letras", "Abrir letras da música", listener::lyrics, false);
            lyrics.setTextSize(12);
            lyrics.setPadding(dp(6), dp(4), dp(6), dp(4));
            lyrics.setMaxLines(2);
            lyrics.setGravity(Gravity.CENTER);
            route.addView(lyrics, new LinearLayout.LayoutParams(-2, -2));
            route.addView(share, new LinearLayout.LayoutParams(dp(48), dp(48)));
            route.addView(queue, new LinearLayout.LayoutParams(dp(48), dp(48)));
            if (roomyHeader) header.addView(route, new LinearLayout.LayoutParams(-2, -2));
            header.addView(more, new LinearLayout.LayoutParams(dp(48), dp(48)));
            AudioContent content=new AudioContent(activity,column,metadata,timeline,transport,roomyHeader?null:route);scroll.addView(content,new ScrollView.LayoutParams(-1,-2));column.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));root.addView(column,new FrameLayout.LayoutParams(-1,-1));root.post(content::requestLayout);
            surface.setVisibility(View.GONE);root.addView(surface,new FrameLayout.LayoutParams(1,1));videoCanvas=null;chrome=null;videoTouch=null;
        } else {
            LinearLayout heading=new LinearLayout(activity);heading.setOrientation(LinearLayout.VERTICAL);heading.setPadding(dp(8),0,dp(8),0);heading.addView(title,new LinearLayout.LayoutParams(-1,-2));heading.addView(detail,new LinearLayout.LayoutParams(-1,-2));header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));header.addView(share,new LinearLayout.LayoutParams(dp(48),dp(48)));header.setBackground(glassPanel(16,true));
            videoCanvas=new AspectFrame(activity);videoCanvas.addView(surface);subtitles=new androidx.media3.ui.SubtitleView(activity);subtitles.setId(R.id.player_subtitles);subtitles.setApplyEmbeddedFontSizes(false);subtitles.setStyle(new androidx.media3.ui.CaptionStyleCompat(Color.WHITE,0x99000000,Color.TRANSPARENT,androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,Color.BLACK,normal));subtitles.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);videoCanvas.addView(subtitles);root.addView(videoCanvas,new FrameLayout.LayoutParams(-1,-1));
            videoTouch=new View(activity);videoTouch.setContentDescription("Controles de vídeo: toque para mostrar/ocultar, arraste horizontalmente para buscar, verticalmente na direita para volume, na esquerda para brilho");videoTouch.setFocusable(true);
            videoTouch.setOnTouchListener((v, event) -> {
                gestureDetector.onTouchEvent(event);
                scaleGestureDetector.onTouchEvent(event);
                return true;
            });
            root.addView(videoTouch,new FrameLayout.LayoutParams(-1,-1));
            LinearLayout lower = new LinearLayout(activity);
            lower.setOrientation(LinearLayout.VERTICAL);
            lower.setPadding(dp(8),0,dp(8),dp(4));
            lower.setBackground(glassPanel(18,true));
            lower.addView(timeline,new LinearLayout.LayoutParams(-1,dp(48)));
            lower.addView(tools,new LinearLayout.LayoutParams(-1,dp(toolsHeight)));
            chrome=new VideoChrome(activity,header,transport,lower);chrome.setId(R.id.player_controls);
            ViewCompat.setOnApplyWindowInsetsListener(chrome,(view,insets)->{
                Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                view.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets;
            });
            root.addView(chrome,new FrameLayout.LayoutParams(-1,-1));
        }
        errorLayer=new FrameLayout(activity);errorLayer.setId(R.id.player_error);errorLayer.setBackgroundColor(controls.reducedTransparency?controls.background:PlaybackDesign.alpha(controls.background,230));errorLayer.setVisibility(View.GONE);errorLayer.setClickable(true);errorLayer.setFocusable(true);
        LinearLayout errorCard=new LinearLayout(activity);errorCard.setOrientation(LinearLayout.VERTICAL);errorCard.setPadding(dp(24),dp(24),dp(24),dp(24));errorCard.setBackground(round(panel,dp(24)));
        TextView errorTitle=text(View.NO_ID,"Não foi possível reproduzir",18,ink,true);errorTitle.setMaxLines(2);errorCard.addView(errorTitle,new LinearLayout.LayoutParams(-1,-2));
        errorText=text(View.NO_ID,"",14,muted,false);LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2);ep.topMargin=dp(10);errorCard.addView(errorText,ep);
        LinearLayout errorActions=new LinearLayout(activity);errorActions.setGravity(Gravity.END);Button leave=label(View.NO_ID,"Fechar","Fechar reprodução",listener::close,false);retry=label(R.id.player_retry,"Tentar de novo","Tentar reproduzir novamente",()->{},true);LinearLayout.LayoutParams ea=new LinearLayout.LayoutParams(-2,dp(48));ea.setMargins(0,dp(20),dp(10),0);errorActions.addView(leave,ea);LinearLayout.LayoutParams er=new LinearLayout.LayoutParams(-2,dp(48));er.topMargin=dp(20);errorActions.addView(retry,er);errorCard.addView(errorActions,new LinearLayout.LayoutParams(-1,-2));
        openSource=label(View.NO_ID,"Abrir na origem","Abrir página da mídia na origem",()->{},false);
        openSource.setVisibility(View.GONE);
        errorCard.addView(openSource,new LinearLayout.LayoutParams(-1,dp(48)));
        FrameLayout.LayoutParams ec=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);ec.setMargins(dp(20),dp(16),dp(20),dp(16));ScrollView errorScroll=new ScrollView(activity);errorScroll.setFillViewport(false);errorScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);errorScroll.addView(errorCard,new ScrollView.LayoutParams(-1,-2));errorLayer.addView(errorScroll,ec);root.addView(errorLayer,new FrameLayout.LayoutParams(-1,-1));
        activity.setContentView(root);setPlayback("Preparando…",false,false);setNavigation(false,false);
    }

    public void setTitle(String name,String performer,String information){
        String original=clean(name,"Arquivo sem título",500);
        String by=clean(performer,"Artista desconhecido",200);
        if(audio && (!original.equals(title.getContentDescription()) || !by.contentEquals(artist.getText()))){
            String compact=LyricsLookup.displayTitle(original,by);
            if(title.isLaidOut()&&!compact.contentEquals(title.getText())){
                PlaybackDesign.reveal(title);
                PlaybackDesign.reveal(artist);
            }
            setTextIfChanged(title,compact);
            title.setContentDescription(original);
        }else if(!audio)setTextIfChanged(title,original);
        setTextIfChanged(artist,by);
        setTextIfChanged(detail,clean(information,audio?"Áudio local":"Vídeo local",200));
    }
    public void setArtwork(Bitmap bitmap){
        if(artworkBackdrop!=null)artworkBackdrop.setArtwork(bitmap);
        if(chrome!=null&&chrome.frost!=null)chrome.frost.setPoster(bitmap);
        if(artwork!=null){
            if(artwork.bitmap!=bitmap){artwork.bitmap=bitmap;artwork.invalidate();}
            artwork.setContentDescription(bitmap==null?"Arte padrão do Slasher":"Capa do álbum");
        }
        if(heroArtwork!=null&&heroArtwork.bitmap!=bitmap){
            heroArtwork.bitmap=bitmap;heroArtwork.requestLayout();heroArtwork.animate().cancel();
            if(bitmap!=null&&heroArtwork.isLaidOut()&&ValueAnimator.areAnimatorsEnabled()){
                heroArtwork.setAlpha(.72f);
                heroArtwork.setScaleX(.975f);heroArtwork.setScaleY(.975f);
                MotionFrame.animation(root);
                heroArtwork.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280)
                        .setInterpolator(new PathInterpolator(.2f,.8f,.2f,1f)).start();
            }else {heroArtwork.setAlpha(1f);heroArtwork.setScaleX(1f);heroArtwork.setScaleY(1f);}
            heroArtwork.invalidate();
        }
    }
    public void setOutputRoute(String label){lastRoute=clean(label,"Reprodução local",100);if(headerContext!=null&&!timerNotice)setTextIfChanged(headerContext,lastRoute);}
    public void setSleepTimer(org.json.JSONObject timer){
        if(headerContext==null)return;boolean active=timer!=null&&timer.optBoolean("active"),expired=timer!=null&&timer.optBoolean("expired");timerNotice=active||expired;
        String label=active?("endOfSong".equals(timer.optString("kind"))?"Ao final da música":"Temporizador · "+clock((int)Math.min(Integer.MAX_VALUE,timer.optLong("remainingMs")+999))):expired?"Temporizador encerrado":lastRoute;
        setTextIfChanged(headerContext,label);timerTouch.setClickable(timerNotice);timerTouch.setFocusable(timerNotice);timerTouch.setContentDescription(timerNotice?label+". Toque para alterar ou cancelar.":null);
    }
    public void setDuration(int value){if(durationMs==Math.max(0,value))return;durationMs=Math.max(0,value);seek.setMax(Math.max(1,durationMs));duration.setText(durationMs>0?clock(durationMs):"—:—");duration.setContentDescription(durationMs>0?"Duração "+clock(durationMs):"Duração desconhecida");seek.setEnabled(controlsEnabled&&durationMs>0);}
    public void setProgress(int positionMs,int bufferPercent){int position=Math.max(0,durationMs>0?Math.min(durationMs,positionMs):positionMs);
        if(chrome!=null&&position!=framePosition){
            framePosition=position;
            if(!"pause".equals(play.symbol))chrome.requestFrame();
        }
        if(!seeking){seek.setProgress(position);showPosition(position);}seek.setSecondaryProgress((int)(durationMs*(Math.max(0,Math.min(100,bufferPercent))/100d)));}
    public void setPlayback(String description,boolean playing,boolean enabled){
        if(chrome!=null)chrome.setMoving(playing);
        String symbol = playing ? "pause" : "play";
        if (!symbol.equals(play.symbol)) {
            play.symbol = symbol;
            play.invalidate();
            if (play.isShown() && play.isLaidOut() && ValueAnimator.areAnimatorsEnabled()) {
                MotionFrame.animation(root);
                play.animate().cancel();
                play.setScaleX(.92f); play.setScaleY(.92f);
                play.animate().scaleX(1f).scaleY(1f).setDuration(200)
                        .setInterpolator(new PathInterpolator(.2f,.8f,.2f,1f)).start();
            }
        }
        controlsEnabled=enabled;setTextIfChanged(state,clean(description,playing?"Reproduzindo":"Pausado",150));play.setContentDescription(playing?"Pausar":"Reproduzir");play.setEnabled(enabled);backTen.setEnabled(enabled);forwardTen.setEnabled(enabled);speed.setEnabled(enabled);speed.setAlpha(enabled?1f:.38f);seek.setEnabled(enabled&&durationMs>0);if(previous!=null)previous.setEnabled(enabled&&canPrevious);if(next!=null)next.setEnabled(enabled&&canNext);
    }
    public void setNavigation(boolean before,boolean after){canPrevious=before;canNext=after;if(previous!=null)previous.setEnabled(controlsEnabled&&before);if(next!=null)next.setEnabled(controlsEnabled&&after);}
    public void setRepeat(boolean enabled){setRepeatMode(enabled?"one":"off");}
    public void setRepeatMode(String mode){
        repeat.repeatOne="one".equals(mode);
        repeat.setSelected(repeat.repeatOne||"all".equals(mode));
        repeat.setContentDescription(audio
                ? repeat.repeatOne?"Repetição: faixa atual":"all".equals(mode)?"Repetição: fila":"Repetição: desligada"
                : "Repetir vídeo: "+(repeat.isSelected()?"ativado":"desativado"));
        repeat.invalidate();
    }
    public void setShuffle(boolean enabled){if(shuffle!=null){shuffle.setSelected(enabled);shuffle.setContentDescription("Ordem aleatória: "+(enabled?"ativada":"desativada"));shuffle.invalidate();}}
    public void setSpeed(float value){String formatted=String.format(Locale.US,"%.2f",value).replaceAll("0+$","").replaceAll("\\.$","")+"x";speed.setText(formatted);speed.setContentDescription("Velocidade de reprodução: "+formatted);}
    public void setQueueCount(int count){queue.setContentDescription(count>0?"Fila de reprodução, "+count+(count==1?" arquivo":" arquivos"):"Fila de reprodução");}
    public void setFullscreen(boolean enabled){if(full!=null){full.symbol=enabled?"fullscreenExit":"fullscreen";full.setContentDescription(enabled?"Sair da tela cheia":"Entrar em tela cheia");full.invalidate();}}
    public void setFit(boolean fill){if(videoCanvas!=null){videoCanvas.fill=fill;videoCanvas.requestLayout();fit.setSelected(fill);fit.setContentDescription(fill?"Ajustar vídeo à tela":"Preencher tela");fit.invalidate();}}
    public void setControlsVisible(boolean visible){
        if(pip)visible=false;
        controlsVisible=audio||visible;
        if(chrome!=null)chrome.reveal(visible);
        if(videoTouch!=null)videoTouch.setContentDescription(visible?"Ocultar controles de vídeo":"Mostrar controles de vídeo");
    }
    public void setSubtitles(java.util.List<androidx.media3.common.text.Cue> cues,float scale){if(subtitles==null)return;subtitleScale=scale;captionSize();if(!lastCues.equals(cues)){lastCues=new java.util.ArrayList<>(cues);subtitles.setCues(cues);}StringBuilder text=new StringBuilder();for(androidx.media3.common.text.Cue cue:cues)if(cue.text!=null){if(text.length()>0)text.append("\n");text.append(cue.text);}if(!TextUtils.equals(subtitles.getContentDescription(),text))subtitles.setContentDescription(text.toString());}
    public void setPictureInPicture(boolean value){pip=value;if(videoTouch!=null)videoTouch.setVisibility(value?View.GONE:View.VISIBLE);setControlsVisible(!value);captionSize();}
    private void captionSize(){float sp=(pip?12:18)*subtitleScale;if(subtitles!=null&&captionSp!=sp){captionSp=sp;subtitles.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,sp);}}
    public boolean controlsVisible(){return controlsVisible;}
    public boolean isSeeking(){return seeking;}
    boolean showsVideoFrost(){return !audio&&translucent;}
    void requestVideoFrost(){if(chrome!=null)chrome.requestFrame();}
    public void setVideoSize(int width,int height){if(videoCanvas!=null&&width>0&&height>0&&(videoCanvas.videoWidth!=width||videoCanvas.videoHeight!=height)){videoCanvas.videoWidth=width;videoCanvas.videoHeight=height;videoCanvas.requestLayout();}}
    public void setError(String message,Runnable action){setError(message,action,null);}
    public void setError(String message,Runnable action,Runnable source){
        openSource.setVisibility(source==null?View.GONE:View.VISIBLE);
        openSource.setOnClickListener(v->{if(source!=null)source.run();});
        errorText.setText(clean(message,"O arquivo está indisponível ou usa um formato incompatível com este aparelho.",600));retry.setVisibility(action==null?View.GONE:View.VISIBLE);retry.setOnClickListener(v->{if(action!=null)action.run();});for(int i=0;i<root.getChildCount();i++)if(root.getChildAt(i)!=errorLayer)root.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);errorLayer.setVisibility(View.VISIBLE);setControlsVisible(true);errorLayer.requestFocus();errorText.announceForAccessibility(errorText.getText());}
    public void clearError(){errorLayer.setVisibility(View.GONE);for(int i=0;i<root.getChildCount();i++)if(root.getChildAt(i)!=errorLayer&&root.getChildAt(i)!=surface)root.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);}
    public void release(){if(chrome!=null)chrome.release();if(heroArtwork!=null)heroArtwork.animate().cancel();if(artworkBackdrop!=null)artworkBackdrop.release();if(artwork!=null){artwork.bitmap=null;artwork.invalidate();}if(heroArtwork!=null){heroArtwork.bitmap=null;heroArtwork.invalidate();}}

    // Gesture and quality methods
    private int enginePosition() {
        // This will be overridden by PlayerActivity to return actual position
        return durationMs > 0 ? seek.getProgress() : 0;
    }

    public void updateVideoQualities(List<PlaybackEngine.VideoQuality> qualities) {
        this.videoQualities = qualities != null ? qualities : new ArrayList<>();
        if (qualityButton != null) {
            qualityButton.setEnabled(!this.videoQualities.isEmpty());
            qualityButton.setAlpha(qualityButton.isEnabled()?1f:.38f);
            if (!this.videoQualities.isEmpty()) {
                // Find current quality or default to "Auto"
                qualityButton.setText("Auto");
            }
        }
    }

    private void showQualityMenu() {
        if (videoQualities.isEmpty()) return;
        PopupMenu menu = new PopupMenu(activity, qualityButton);
        menu.getMenu().add("Auto").setOnMenuItemClickListener(item -> {
            listener.setVideoTrackEnabled(true);
            qualityButton.setText("Auto");
            return true;
        });
        for (PlaybackEngine.VideoQuality q : videoQualities) {
            String label = q.label;
            menu.getMenu().add(label).setOnMenuItemClickListener(item -> {
                listener.setVideoQuality(q.rendererIndex, q.groupIndex, q.trackIndex);
                qualityButton.setText(label);
                return true;
            });
        }
        // Add audio-only option
        menu.getMenu().add("Somente áudio").setOnMenuItemClickListener(item -> {
            listener.setVideoTrackEnabled(false);
            qualityButton.setText("Somente áudio");
            return true;
        });
        menu.show();
    }

    public void setGestureInProgress(boolean inProgress, int type) {
        gestureInProgress = inProgress;
        gestureType = type;
        if (inProgress) {
            lastTouchX = 0;
            lastTouchY = 0;
        }
    }

    public void onVideoTouch(MotionEvent event) {
        gestureDetector.onTouchEvent(event);
        scaleGestureDetector.onTouchEvent(event);
    }

    private static void setTextIfChanged(TextView view,String value){if(!TextUtils.equals(view.getText(),value))view.setText(value);}
    private void showPosition(int value){String time=clock(value);if(TextUtils.equals(elapsed.getText(),time))return;elapsed.setText(time);elapsed.setContentDescription("Posição atual "+time);if(Build.VERSION.SDK_INT>=30)seek.setStateDescription(time+(durationMs>0?" de "+clock(durationMs):""));}
    private static String clean(String value,String fallback,int maximum){if(value==null)return fallback;String cleaned=value.replaceAll("[\\p{Cntrl}]", " ").trim();return cleaned.isEmpty()?fallback:cleaned.substring(0,Math.min(maximum,cleaned.length()));}
    private static String clock(int milliseconds){long seconds=Math.max(0,milliseconds)/1000;long hours=seconds/3600,minutes=seconds%3600/60;return hours>0?String.format(Locale.US,"%d:%02d:%02d",hours,minutes,seconds%60):String.format(Locale.US,"%d:%02d",minutes,seconds%60);}
    private int dp(float value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
    private TextView text(int id,String value,int size,int color,boolean bold){TextView view=new TextView(activity);if(id!=View.NO_ID)view.setId(id);view.setText(value);view.setTextColor(color);view.setTextSize(size);view.setTypeface(bold?strong:normal);view.setIncludeFontPadding(false);view.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);return view;}
    private GradientDrawable round(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);return d;}
    private GradientDrawable glassPanel(int radius, boolean video) {
        int fill=translucent?PlaybackDesign.alpha(panel,video?172:184):panel;
        return round(fill,dp(radius));
    }
    private RippleDrawable ripple(int color,boolean circle) {
        int radius=dp(circle?100:12);
        return ripple(round(color,radius),radius,color==accent?onAccent:ink);
    }
    private RippleDrawable ripple(GradientDrawable fill,int radius,int foreground) {
        return new RippleDrawable(ColorStateList.valueOf((foreground&0x00ffffff)|0x25000000),
                fill,round(Color.WHITE,radius));
    }
    private IconButton icon(int id,String symbol,String description,Runnable callback,boolean prominent) {
        IconButton button=new IconButton(activity,symbol,prominent);
        button.setId(id);button.setContentDescription(description);button.setFocusable(true);
        button.setOnClickListener(v->callback.run());
        if (!audio && ("back10".equals(symbol) || "forward10".equals(symbol))) {
            button.setBackground(ripple(glassPanel(100,true),dp(100),ink));
        } else {
            button.setBackground(prominent?ripple(round(ink,dp(100)),dp(100),panel):ripple(Color.TRANSPARENT,true));
        }
        if(!prominent)PlaybackDesign.press(button);
        return button;
    }
    private Button label(int id,String value,String description,Runnable callback,boolean primary){
        Button button=new Button(activity,null,0);
        button.setAllCaps(false);
        if(id!=View.NO_ID)button.setId(id);
        button.setText(value);
        button.setTextColor(primary?onAccent:ink);
        button.setTextSize(13);
        button.setTypeface(normal);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setMinWidth(dp(48));
        button.setPadding(dp(16),0,dp(16),0);
        button.setMaxLines(1);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setOnClickListener(v->callback.run());
        int fill=primary?accent:translucent?PlaybackDesign.alpha(ink,26):raised;
        button.setBackground(PlaybackDesign.ripple(activity,fill,primary?onAccent:ink,24));
        PlaybackDesign.press(button);
        return button;
    }
    private void weighted(LinearLayout row,View button){row.addView(button,new LinearLayout.LayoutParams(0,dp(48),1));}

    private final class IconButton extends View {
        String symbol;boolean repeatOne;final boolean prominent;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);final Path path=new Path();final RectF arcBounds=new RectF(3.5f,3.5f,20.5f,20.5f);
        IconButton(Context context,String symbol,boolean prominent){super(context);this.symbol=symbol;this.prominent=prominent;setMinimumWidth(dp(48));setMinimumHeight(dp(48));}
        @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
        @Override public void setContentDescription(CharSequence description){super.setContentDescription(description);setTooltipText(description);}
        @Override public void setEnabled(boolean enabled){super.setEnabled(enabled);setAlpha(enabled?1f:.34f);}
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(info);if("repeat".equals(symbol)||"shuffle".equals(symbol)){info.setCheckable(true);info.setChecked(isSelected());}}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);int saved=canvas.save();float size=dp(prominent?30:22);canvas.translate((getWidth()-size)/2f,(getHeight()-size)/2f);canvas.scale(size/24f,size/24f);paint.setColor(prominent?panel:isSelected()?accent:ink);paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setStyle(Paint.Style.STROKE);path.reset();
            switch(symbol){
                case "more":paint.setStyle(Paint.Style.FILL);canvas.drawCircle(5,12,1.7f,paint);canvas.drawCircle(12,12,1.7f,paint);canvas.drawCircle(19,12,1.7f,paint);break;
                case "addCircle":canvas.drawCircle(12,12,8.5f,paint);lines(canvas,12,8,12,16,8,12,16,12);break;
                case "play":paint.setStyle(Paint.Style.FILL);path.moveTo(8,4.5f);path.lineTo(20,12);path.lineTo(8,19.5f);path.close();canvas.drawPath(path,paint);break;
                case "pause":paint.setStyle(Paint.Style.FILL);canvas.drawRoundRect(6,5,10,19,1,1,paint);canvas.drawRoundRect(14,5,18,19,1,1,paint);break;
                case "close":lines(canvas,6,6,18,18,18,6,6,18);break;
                case "down":path.moveTo(5,8);path.lineTo(12,15);path.lineTo(19,8);canvas.drawPath(path,paint);break;
                case "previous":paint.setStyle(Paint.Style.FILL);path.moveTo(18,5);path.lineTo(7,12);path.lineTo(18,19);path.close();canvas.drawPath(path,paint);paint.setStyle(Paint.Style.STROKE);lines(canvas,5,5,5,19);break;
                case "next":paint.setStyle(Paint.Style.FILL);path.moveTo(6,5);path.lineTo(17,12);path.lineTo(6,19);path.close();canvas.drawPath(path,paint);paint.setStyle(Paint.Style.STROKE);lines(canvas,19,5,19,19);break;
                case "back10":case "forward10":{
                    boolean back="back10".equals(symbol);if(back){canvas.save();canvas.scale(-1,1,12,12);}canvas.drawArc(arcBounds,-55,285,false,paint);path.moveTo(17,2.5f);path.lineTo(17.5f,7.5f);path.lineTo(22,5);canvas.drawPath(path,paint);if(back)canvas.restore();paint.setStyle(Paint.Style.FILL);paint.setTypeface(normal);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(7.5f);canvas.drawText("10",12,15,paint);break;}
                case "repeat":path.moveTo(4,9);path.lineTo(4,7);path.lineTo(19,7);path.lineTo(16,4);path.moveTo(19,7);path.lineTo(16,10);path.moveTo(20,15);path.lineTo(20,17);path.lineTo(5,17);path.lineTo(8,20);path.moveTo(5,17);path.lineTo(8,14);canvas.drawPath(path,paint);paint.setTextAlign(Paint.Align.CENTER);paint.setStyle(Paint.Style.FILL);paint.setTextSize(7);if(repeatOne&&audio)canvas.drawText("1",12,14.5f,paint);break;
                case "shuffle":path.moveTo(3,6);path.lineTo(7,6);path.lineTo(17,18);path.lineTo(21,18);path.moveTo(18,15);path.lineTo(21,18);path.lineTo(18,21);path.moveTo(3,18);path.lineTo(7,18);path.lineTo(11,13);path.moveTo(14,10);path.lineTo(17,6);path.lineTo(21,6);path.moveTo(18,3);path.lineTo(21,6);path.lineTo(18,9);canvas.drawPath(path,paint);break;
                case "queue":lines(canvas,3,6,20,6,3,12,13,12,3,18,10,18);paint.setStyle(Paint.Style.FILL);path.moveTo(16,11);path.lineTo(22,15);path.lineTo(16,19);path.close();canvas.drawPath(path,paint);break;
                case "share":lines(canvas,7,11,17,5,7,13,17,19);canvas.drawCircle(5,12,2.5f,paint);canvas.drawCircle(19,4,2.5f,paint);canvas.drawCircle(19,20,2.5f,paint);break;
                case "addCollection":path.moveTo(3,6);path.lineTo(9,6);path.lineTo(11,8);path.lineTo(21,8);path.lineTo(21,20);path.lineTo(3,20);path.close();canvas.drawPath(path,paint);lines(canvas,12,11,12,17,9,14,15,14);break;
                case "captions":canvas.drawRoundRect(2,5,22,19,2,2,paint);paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(9);paint.setTypeface(strong);canvas.drawText("CC",12,15.5f,paint);break;
                case "pip":canvas.drawRoundRect(2,4,22,20,2,2,paint);paint.setStyle(Paint.Style.FILL);canvas.drawRect(12,12,20,18,paint);break;
                case "fit":lines(canvas,4,9,4,4,4,4,9,4,15,4,20,4,20,4,20,9,20,15,20,20,20,20,15,20,9,20,4,20,4,20,4,15);canvas.drawRect(8,8,16,16,paint);break;
                case "fullscreen":lines(canvas,3,9,3,3,3,3,9,3,15,3,21,3,21,3,21,9,21,15,21,21,21,21,15,21,9,21,3,21,3,21,3,15);break;
                case "fullscreenExit":lines(canvas,3,9,9,9,9,9,9,3,15,3,15,9,15,9,21,9,21,15,15,15,15,15,15,21,9,21,9,15,9,15,3,15);break;
            }
            canvas.restoreToCount(saved);if(isFocused()){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(ink);canvas.drawRoundRect(dp(3),dp(3),getWidth()-dp(3),getHeight()-dp(3),dp(24),dp(24),paint);}
        }
        private void lines(Canvas canvas,float... points){for(int i=0;i+3<points.length;i+=4)canvas.drawLine(points[i],points[i+1],points[i+2],points[i+3],paint);}
    }
    private final class Artwork extends View {
        Bitmap bitmap;boolean contain;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);final Path clip=new Path();final Path slash=new Path();final RectF bounds=new RectF();
        Artwork(Context context){super(context);}
        @Override public CharSequence getAccessibilityClassName(){return android.widget.ImageView.class.getName();}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);bounds.set(0,0,getWidth(),getHeight());clip.reset();float radius=dp(contain?16:10);clip.addRoundRect(bounds,radius,radius,Path.Direction.CW);canvas.save();canvas.clipPath(clip);paint.setStyle(Paint.Style.FILL);paint.setColor(panel);canvas.drawRect(bounds,paint);
            if(bitmap!=null&&!bitmap.isRecycled()) {float sx=getWidth()/(float)bitmap.getWidth(),sy=getHeight()/(float)bitmap.getHeight();float scale=contain?Math.min(sx,sy):Math.max(sx,sy);float w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale;bounds.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);canvas.drawBitmap(bitmap,null,bounds,paint);}
            else drawRecord(canvas);
            canvas.restore();
        }

        private void drawRecord(Canvas canvas) {
            float centerX=getWidth()/2f,centerY=getHeight()/2f;
            float radius=Math.min(centerX,centerY)*.82f;
            paint.setColor(raised);
            canvas.drawCircle(centerX,centerY,radius,paint);
            if (contain) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1));
                paint.setColor((outline&0x00ffffff)|0x80000000);
                for (int groove=0;groove<5;groove++) {
                    canvas.drawCircle(centerX,centerY,radius*(.92f-groove*.10f),paint);
                }
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(panel);
            canvas.drawCircle(centerX,centerY,radius*.38f,paint);
            paint.setColor(accent);
            slash.reset();
            // Match the two slashes in the Web library wordmark.
            slash.moveTo(12,2);slash.lineTo(18,2);slash.lineTo(7,30);slash.lineTo(1,30);slash.close();
            slash.moveTo(23,2);slash.lineTo(27,2);slash.lineTo(16,30);slash.lineTo(12,30);slash.close();
            float scale=radius*.45f/32f;
            int saved=canvas.save();
            canvas.translate(centerX-14f*scale,centerY-16f*scale);
            canvas.scale(scale,scale);
            canvas.drawPath(slash,paint);
            canvas.restoreToCount(saved);
        }
    }
    private final class AspectFrame extends FrameLayout {
        int videoWidth,videoHeight;boolean fill;
        AspectFrame(Context context){super(context);setClipChildren(true);setBackgroundColor(Color.BLACK);}
        @Override protected void onMeasure(int widthSpec,int heightSpec){int width=MeasureSpec.getSize(widthSpec),height=MeasureSpec.getSize(heightSpec);setMeasuredDimension(width,height);int childWidth=width,childHeight=height;if(videoWidth>0&&videoHeight>0){double scale=fill?Math.max(width/(double)videoWidth,height/(double)videoHeight):Math.min(width/(double)videoWidth,height/(double)videoHeight);childWidth=Math.max(1,(int)Math.round(videoWidth*scale));childHeight=Math.max(1,(int)Math.round(videoHeight*scale));}surface.measure(MeasureSpec.makeMeasureSpec(childWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(childHeight,MeasureSpec.EXACTLY));if(subtitles!=null)subtitles.measure(MeasureSpec.makeMeasureSpec(Math.min(width,childWidth),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.min(height,childHeight),MeasureSpec.EXACTLY));}
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){int x=(getWidth()-surface.getMeasuredWidth())/2,y=(getHeight()-surface.getMeasuredHeight())/2;surface.layout(x,y,x+surface.getMeasuredWidth(),y+surface.getMeasuredHeight());if(subtitles!=null){int cx=(getWidth()-subtitles.getMeasuredWidth())/2,cy=(getHeight()-subtitles.getMeasuredHeight())/2;subtitles.layout(cx,cy,cx+subtitles.getMeasuredWidth(),cy+subtitles.getMeasuredHeight());}}
    }
    /** Keep the artwork and controls together even on tall screens. */
    private final class AudioContent extends ViewGroup {
        final LinearLayout column;
        final View metadata,timeline,transport,route;
        final View playbackPlate;
        int metaHeight,contentWidth,stackHeight,coverSize,coverHeight;
        boolean sideBySide;
        AudioContent(Context context,LinearLayout column,View metadata,View timeline,View transport,View route){super(context);this.column=column;this.metadata=metadata;this.timeline=timeline;this.transport=transport;this.route=route;addView(heroArtwork);
            playbackPlate=new View(context);
            playbackPlate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            playbackPlate.setBackground(glassPanel(20,false));
            addView(playbackPlate);addView(metadata);addView(timeline);addView(transport);if(route!=null)addView(route);}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=MeasureSpec.getSize(widthSpec);
            int available=Math.max(dp(160),MeasureSpec.getMode(heightSpec)==MeasureSpec.EXACTLY
                    ?MeasureSpec.getSize(heightSpec):root.getHeight()-column.getPaddingTop()-column.getPaddingBottom()-column.getChildAt(0).getMeasuredHeight()-dp(10));
            int innerWidth=width-2*dp(landscape?24:20);
            sideBySide=landscape&&width>=dp(540)&&available>=dp(176);
            coverSize=sideBySide?Math.min(dp(230),Math.min(available-dp(16),innerWidth-dp(310))):0;
            contentWidth=Math.max(1,Math.min(dp(520),innerWidth-(sideBySide?coverSize+dp(28):0)));
            int exactWidth=MeasureSpec.makeMeasureSpec(Math.max(1,contentWidth-dp(16)),MeasureSpec.EXACTLY);
            metadata.measure(exactWidth,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            metaHeight=Math.max(dp(48),metadata.getMeasuredHeight());
            timeline.measure(exactWidth,MeasureSpec.makeMeasureSpec(dp(48),MeasureSpec.EXACTLY));
            transport.measure(exactWidth,MeasureSpec.makeMeasureSpec(dp(52),MeasureSpec.EXACTLY));
            if(route!=null)route.measure(exactWidth,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            stackHeight = metaHeight + timeline.getMeasuredHeight() + transport.getMeasuredHeight()
                    + (route == null ? 0 : route.getMeasuredHeight()) + dp(4);
            playbackPlate.measure(MeasureSpec.makeMeasureSpec(contentWidth,MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(stackHeight+dp(8),MeasureSpec.EXACTLY));
            int totalHeight=Math.max(available,stackHeight+dp(landscape?16:34));
            if(!landscape && artwork.getVisibility()==GONE)
                coverSize=Math.min(Math.min(dp(320),Math.round(contentWidth*.88f)),Math.max(0,totalHeight-stackHeight-dp(58)));
            if(coverSize<dp(112))coverSize=0;
            int coverWidth=coverHeight=coverSize;
            Bitmap image=heroArtwork.bitmap;
            if(image!=null && !image.isRecycled()){
                float ratio=image.getWidth()/(float)image.getHeight();
                if(ratio>1)coverHeight=Math.round(coverSize/ratio);
                else coverWidth=Math.round(coverSize*ratio);
            }
            heroArtwork.measure(MeasureSpec.makeMeasureSpec(coverWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(coverHeight,MeasureSpec.EXACTLY));setMeasuredDimension(width,totalHeight);
        }
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
            int x=(getWidth()-contentWidth)/2;
            int gap=coverHeight>0?dp(28):0;
            int coverY=Math.max(dp(8),(getHeight()-stackHeight-coverHeight-gap)/2);
            int y=landscape?Math.max(dp(8),(getHeight()-stackHeight)/2):coverY+coverHeight+gap;
            int coverX=(getWidth()-coverSize)/2;
            if(sideBySide){
                coverX=(getWidth()-coverSize-dp(28)-contentWidth)/2;
                coverY=(getHeight()-coverHeight)/2;
                x=coverX+coverSize+dp(28);
            }
            coverX+=(coverSize-heroArtwork.getMeasuredWidth())/2;
            heroArtwork.layout(coverX,coverY,coverX+heroArtwork.getMeasuredWidth(),coverY+coverHeight);
            playbackPlate.layout(x,y-dp(8),x+contentWidth,y+stackHeight);
            x+=dp(8);
            int rightEdge=x+contentWidth-dp(16);
            metadata.layout(x,y,rightEdge,y+metaHeight);
            y += metaHeight;
            timeline.layout(x,y,rightEdge,y + timeline.getMeasuredHeight());
            y += timeline.getMeasuredHeight();
            transport.layout(x,y,rightEdge,y + transport.getMeasuredHeight());
            y += transport.getMeasuredHeight();
            if(route!=null)route.layout(x,y,rightEdge,y+route.getMeasuredHeight());
        }
    }
    private final class VideoChrome extends ViewGroup {
        final View header,transport,lower;
        int railInset,railWidth;
        private final VideoFrost frost;
        VideoChrome(Context context,View header,View transport,View lower){
            super(context);
            this.header=header;this.transport=transport;this.lower=lower;
            frost=translucent?new VideoFrost(surface,this):null;
            setWillNotDraw(frost==null);
            addView(header);addView(transport);addView(lower);
        }
        private boolean shown = true;
        private final PathInterpolator ease = new PathInterpolator(.2f,.8f,.2f,1f);
        void reveal(boolean visible){
            if(shown == visible && !pip) return;
            shown = visible;
            animate().cancel();
            if(frost != null) frost.refresh(visible);
            transport.animate().cancel();
            if(pip || !isLaidOut() || !ValueAnimator.areAnimatorsEnabled()){
                transport.setScaleX(1f);
                transport.setScaleY(1f);
                setVisibility(visible ? VISIBLE : GONE);
                setAlpha(visible ? 1f : 0f);
                return;
            }
            if(visible) setVisibility(VISIBLE);
            float scale=visible?1f:.95f;
            transport.animate().scaleX(scale).scaleY(scale).setInterpolator(ease)
                    .setDuration(visible?225:145).start();
            animate().alpha(visible ? 1f : 0f).setDuration(visible ? 205 : 145)
                    .setInterpolator(ease).withEndAction(() -> {
                        if(!shown) setVisibility(GONE);
                    }).start();
        }
        void requestFrame(){if(frost!=null)frost.requestFrame();}
        void setMoving(boolean moving){if(frost!=null)frost.setMoving(moving);}
        void release(){
            animate().cancel();
            transport.animate().cancel();
            transport.setScaleX(1f);
            transport.setScaleY(1f);
            setAlpha(shown ? 1f : 0f);
            setVisibility(shown ? VISIBLE : GONE);
            if(frost!=null)frost.refresh(false);
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            if(frost!=null)frost.refresh(shown && getVisibility()==View.VISIBLE);
        }
        @Override protected void onWindowVisibilityChanged(int visibility){
            super.onWindowVisibilityChanged(visibility);
            if(frost!=null)frost.refresh(shown && visibility==View.VISIBLE&&getVisibility()==View.VISIBLE);
        }
        @Override protected void onDetachedFromWindow(){
            release();
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            if(frost!=null){
                frost.draw(canvas,header,dp(16));
                frost.draw(canvas,lower,dp(18));
            }
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=MeasureSpec.getSize(widthSpec),height=MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(width,height);
            int room=Math.max(1,width-getPaddingLeft()-getPaddingRight());
            railWidth=Math.max(1,Math.min(dp(720),room-dp(24)));
            railInset=getPaddingLeft()+(room-railWidth)/2;
            int railSpec=MeasureSpec.makeMeasureSpec(railWidth,MeasureSpec.EXACTLY);
            header.measure(railSpec,MeasureSpec.makeMeasureSpec(dp(56),MeasureSpec.EXACTLY));
            lower.measure(railSpec,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            transport.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(dp(72),MeasureSpec.EXACTLY));
        }
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
            int headerBottom=getPaddingTop()+dp(8)+header.getMeasuredHeight();
            header.layout(railInset,getPaddingTop()+dp(8),railInset+railWidth,headerBottom);
            int lowerBottom=getHeight()-getPaddingBottom()-dp(8),lowerTop=lowerBottom-lower.getMeasuredHeight();
            lower.layout(railInset,lowerTop,railInset+railWidth,lowerBottom);
            int desired=(getHeight()-transport.getMeasuredHeight())/2;
            int y=Math.max(headerBottom,Math.min(desired,lowerTop-transport.getMeasuredHeight()));
            transport.layout(0,y,getWidth(),y+transport.getMeasuredHeight());
        }
    }
}
