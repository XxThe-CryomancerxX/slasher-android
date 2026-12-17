// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.view.animation.PathInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** A view of the current music session. It never owns, restarts or pauses playback. */
public final class LyricsPanel {
    public interface Listener {
        Uri uri(); String title(); String artist(); String album();
        int duration(); int position(); boolean playing();
        void seek(int milliseconds); void toggle(); void previous(); void next();
    }
    private final Activity activity;
    private final Listener listener;
    private final String accountScope;
    private float textScale=1;private boolean expanded;private int presentationVersion;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Appearance palette;
    private final int ground,ink,muted,surface,accent,onAccent;
    private final boolean dark;
    private final Typeface normal,display;
    private final int touchSlop;
    private Dialog dialog;
    private AlertDialog confirmation;
    private LinearLayout root;
    private TextView title,status,follow,play,offsetValue,minus,plus,reset;
    private ListView list;
    private TextView plain,notice;
    private View offsetRow;
    private LyricsDocument document;
    private Lines adapter;
    private String uri="";
    private LyricsDocument renderedDocument;
    private int generation,viewGeneration,active=-1;
    private long lastRead;
    private boolean closed,paused,reading,following=true,editing,offsetBusy;
    private boolean touching,dragging,ownedMotion,snapNext=true;
    private float touchX,touchY;
    private long sampleTime,samplePosition=-1,snapUntil;
    private ValueAnimator scrollAnimator;
    private ListView postedList;
    private Runnable alignTask;
    private String autoRequested="";

    public LyricsPanel(Activity activity,boolean dark,Listener listener){
        this.activity=activity;this.listener=listener;accountScope=AccountStore.scope(activity);
        this.dark=dark;
        touchSlop=ViewConfiguration.get(activity).getScaledTouchSlop();
        palette=Appearance.get(activity,dark);
        ground=palette.background;ink=palette.text;muted=palette.muted;
        surface=palette.raised;accent=palette.accent;onAccent=palette.onAccent;
        normal=Appearance.interfaceTypeface(activity);display=Appearance.displayTypeface(activity);
    }
    public boolean isShowing(){return !closed&&dialog!=null&&dialog.isShowing();}
    public void show(){
        if(closed)return;if(!accountScope.equals(AccountStore.scope(activity))){close();return;}if(isShowing())return;
        dialog=new Dialog(activity);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        root=new LinearLayout(activity);root.setId(R.id.lyrics_root);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16),dp(6),dp(16),dp(8));
        root.setBackgroundColor(palette.reducedTransparency?ground:PlaybackDesign.alpha(ground,241));
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(dp(16)+safe.left,dp(6)+safe.top,dp(16)+safe.right,dp(8)+safe.bottom);
            return insets;
        });
        MotionFrame.showContent(dialog,root);dialog.setOnDismissListener(d->{viewGeneration++;main.removeCallbacks(pulse);cancelFollowMotion();if(confirmation!=null)confirmation.dismiss();});
        select(snapshot());buildReader();dialog.show();Window window=dialog.getWindow();
        if(window!=null){window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setLayout(-1,-1);window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);window.setStatusBarColor(ground);window.setNavigationBarColor(ground);if(!dark)window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}
        PlaybackDesign.reveal(root);
        main.post(pulse);
    }
    public void onHostPause(){paused=true;main.removeCallbacks(pulse);cancelFollowMotion();samplePosition=-1;snapNext=true;}
    public void onHostResume(){paused=false;snapNext=true;if(isShowing()){main.removeCallbacks(pulse);main.post(pulse);}}
    public void close(){closed=true;generation++;cancelFollowMotion();main.removeCallbacksAndMessages(null);worker.shutdownNow();if(confirmation!=null)confirmation.dismiss();if(dialog!=null)dialog.dismiss();}
    private final Runnable pulse=new Runnable(){@Override public void run(){
        if(!isShowing()||paused)return;if(!accountScope.equals(AccountStore.scope(activity))){close();return;}
        Request request=snapshot();select(request);
        if(!editing){setTextIfChanged(title,request.title.isEmpty()?"Letras":request.title);setTextIfChanged(play,listener.playing()?"Pausar":"Ouvir");setDescriptionIfChanged(play,listener.playing()?"Pausar música":"Reproduzir música");highlight(LyricsFollowMotion.Reason.PLAYBACK);}
        if(!reading&&System.currentTimeMillis()-lastRead>=1000)read(request,true);
        main.postDelayed(this,250);
    }};
    private Request snapshot(){return new Request(accountScope,listener.uri(),listener.title(),listener.artist(),listener.album(),listener.duration());}
    /** Resolve the current URI before every action, not only on the playback pulse. */
    private void select(Request request){String current=request.uri==null?"":request.uri.toString();if(uri.equals(current))return;cancelFollowMotion();uri=current;generation++;document=null;renderedDocument=null;active=-1;following=true;lastRead=0;samplePosition=-1;sampleTime=0;snapNext=true;touching=dragging=false;if(!editing&&root!=null)buildReader();}
    private static final class Request{
        final Uri uri;final String scope,title,artist,album;final int duration;
        Request(String scope,Uri uri,String title,String artist,String album,int duration){this.scope=scope;this.uri=uri;this.title=title==null?"":title;this.artist=artist==null?"":artist;this.album=album==null?"":album;this.duration=duration;}
    }
    private void read(Request request,boolean allowAutomatic){
        if(closed||request.uri==null||reading)return;reading=true;lastRead=System.currentTimeMillis();int token=generation;final int preferencesVersion=presentationVersion;
        boolean mayRequest=allowAutomatic&&!request.uri.toString().equals(autoRequested);
        if(mayRequest)autoRequested=request.uri.toString();
        worker.execute(()->{
            try{
                LyricsSettings settings=new LyricsSettings(activity);final float scale=settings.textScale(request.scope);final boolean readingExpanded=settings.expanded(request.scope);
                LyricsDocument loaded=LyricsRepository.get(activity,request.scope,request.uri);
                if(mayRequest&&!loaded.manual&&loaded.text.isEmpty()
                        &&java.util.Arrays.asList("empty","not_found","error").contains(loaded.status)
                        &&new DownloadRepository(activity).settings().optBoolean("automaticLyrics",true)){
                    ArtworkStore.Metadata metadata=ArtworkStore.read(activity,request.uri);
                    LyricsRepository.request(activity,request.uri,metadata.title.isEmpty()?request.title:metadata.title,metadata.artist.isEmpty()?request.artist:metadata.artist,metadata.album.isEmpty()?request.album:metadata.album,metadata.durationMs>0?metadata.durationMs:request.duration,false);
                    loaded=LyricsRepository.get(activity,request.scope,request.uri);
                }
                final LyricsDocument result=loaded;main.post(()->{reading=false;if(closed||!accountScope.equals(AccountStore.scope(activity))||token!=generation||!request.uri.toString().equals(uri))return;document=result;if(!editing){boolean changed=preferencesVersion==presentationVersion&&(textScale!=scale||expanded!=readingExpanded);if(changed){textScale=scale;expanded=readingExpanded;rebuildReaderPreservingAnchor();}else render();}});
            }catch(Exception unavailable){main.post(()->{reading=false;if(!closed&&token==generation&&!editing){status.setText("Não foi possível ler a letra salva.");notice.setText("Tente de novo ou adicione a letra manualmente.");notice.setVisibility(View.VISIBLE);}});}
        });
    }
    private void rebuildReaderPreservingAnchor(){
        int first=list==null?0:list.getFirstVisiblePosition();View child=list==null?null:list.getChildAt(0);int top=child==null?0:child.getTop();boolean keep=!following;buildReader();final ListView target=list;
        if(keep)target.post(()->{if(target==list&&!closed&&!following)target.setSelectionFromTop(first,top);});
    }
    private void textOptions(){
        if(closed||!isShowing()||!accountScope.equals(AccountStore.scope(activity)))return;LinearLayout fields=new LinearLayout(activity);fields.setOrientation(LinearLayout.VERTICAL);fields.setPadding(dp(20),dp(12),dp(20),dp(12));
        TextView value=text(Math.round(textScale*100)+"%",18,ink);fields.addView(value);SeekBar size=new SeekBar(activity);PlaybackDesign.slider(size,accent,ink);size.setMax(120);size.setProgress(Math.round(textScale*100)-80);size.setMinimumHeight(dp(48));size.setContentDescription("Tamanho das letras, de 80% a 200%");fields.addView(size);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar view,int progress,boolean user){value.setText((progress+80)+"%");}public void onStartTrackingTouch(SeekBar view){}public void onStopTrackingTouch(SeekBar view){}});
        Switch reading=new Switch(activity);reading.setText("Leitura expandida");reading.setTextColor(ink);reading.setTextSize(16);reading.setMinimumHeight(dp(48));reading.setChecked(expanded);fields.addView(reading);TextView explanation=text("O tamanho também respeita a fonte do Android. A leitura expandida oferece mais espaço para a letra.",14,muted);fields.addView(explanation);
        ScrollView scroll=new ScrollView(activity);scroll.addView(fields);AlertDialog options=new AlertDialog.Builder(activity,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("Texto das letras").setView(scroll).setPositiveButton("Aplicar",(d,w)->{
            if(!accountScope.equals(AccountStore.scope(activity)))return;final float scale=(size.getProgress()+80)/100f;final boolean full=reading.isChecked();presentationVersion++;textScale=scale;expanded=full;rebuildReaderPreservingAnchor();
            worker.execute(()->{try{LyricsSettings settings=new LyricsSettings(activity);settings.setTextScale(accountScope,scale);settings.setExpanded(accountScope,full);main.post(()->{if(!closed)lastRead=0;});}catch(Exception failed){main.post(()->{if(!closed){toast("Não foi possível salvar o texto das letras.");lastRead=0;}});}});
        }).setNegativeButton("Cancelar",null).create();confirmation=options;options.setOnDismissListener(d->{if(confirmation==options)confirmation=null;});PlaybackDesign.show(activity,options,palette);
    }
    private void buildReader(){
        cancelFollowMotion();viewGeneration++;editing=false;root.removeAllViews();
        LinearLayout header=row();LinearLayout heading=new LinearLayout(activity);heading.setOrientation(LinearLayout.VERTICAL);
        TextView label=text("Letras",23,ink);PlaybackDesign.heading(label);heading.addView(label,new LinearLayout.LayoutParams(-1,-2));
        title=text(listener.title(),13,muted);title.setId(R.id.lyrics_title);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);heading.addView(title,new LinearLayout.LayoutParams(-1,-2));
        header.addView(heading,new LinearLayout.LayoutParams(0,-2,1));TextView close=button(R.id.lyrics_close,"×",()->dialog.dismiss());close.setTextSize(24);close.setBackground(PlaybackDesign.ripple(activity,surface,ink,24));close.setContentDescription("Fechar letras");header.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));header.setMinimumHeight(dp(52));root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        status=text("Lendo letra…",12,muted);status.setId(R.id.lyrics_status);status.setMaxLines(2);status.setPadding(0,dp(3),0,dp(3));status.setVisibility(expanded?View.GONE:View.VISIBLE);root.addView(status,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=row();if(!expanded){weight(actions,button(R.id.lyrics_search,"Buscar",this::search));weight(actions,button(R.id.lyrics_edit,"Editar",this::edit));}follow=button(R.id.lyrics_follow,"Seguir",()->{following=true;snapNext=false;updateFollowing();highlight(LyricsFollowMotion.Reason.FOLLOW);});weight(actions,follow);TextView textOptions=button(R.id.lyrics_text_size,"Texto",this::textOptions);textOptions.setContentDescription("Tamanho do texto e leitura expandida");weight(actions,textOptions);root.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        FrameLayout body=new FrameLayout(activity);root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        list=new ListView(activity);list.setId(R.id.lyrics_lines);list.setDivider(null);list.setDividerHeight(0);list.setSelector(new ColorDrawable(Color.TRANSPARENT));list.setPadding(0,dp(12),0,dp(20));list.setClipToPadding(false);list.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);list.setVerticalScrollBarEnabled(false);adapter=new Lines();list.setAdapter(adapter);
        list.setOnTouchListener((v,event)->{
            if(v!=list||closed||editing)return false;
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){touching=true;dragging=false;touchX=event.getX();touchY=event.getY();cancelFollowMotion();}
            else if(action==MotionEvent.ACTION_MOVE&&touching&&!dragging&&(Math.abs(event.getX()-touchX)>touchSlop||Math.abs(event.getY()-touchY)>touchSlop)){dragging=true;stopFollowing();}
            else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){touching=false;ListView touched=(ListView)v;if(!dragging&&following)main.post(()->{if(!closed&&!editing&&touched==list&&following&&!touching)highlight(LyricsFollowMotion.Reason.FOLLOW);});dragging=false;}
            return false;
        });
        list.setOnGenericMotionListener((v,event)->{if(v==list&&!closed&&!editing&&event.getActionMasked()==MotionEvent.ACTION_SCROLL)stopFollowing();return false;});
        list.setOnKeyListener((v,key,event)->{if(v==list&&!closed&&!editing&&event.getAction()==KeyEvent.ACTION_DOWN&&(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_PAGE_UP||key==KeyEvent.KEYCODE_PAGE_DOWN||key==KeyEvent.KEYCODE_MOVE_HOME||key==KeyEvent.KEYCODE_MOVE_END))stopFollowing();return false;});
        list.setOnScrollListener(new AbsListView.OnScrollListener(){@Override public void onScrollStateChanged(AbsListView view,int state){if(view==list&&!closed&&!editing&&(state==SCROLL_STATE_TOUCH_SCROLL||state==SCROLL_STATE_FLING&&!ownedMotion))stopFollowing();}@Override public void onScroll(AbsListView view,int first,int count,int total){}});
        list.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{if(v!=list||closed||editing)return;if(right-left!=oldRight-oldLeft||bottom-top!=oldBottom-oldTop){cancelFollowMotion();snapNext=true;if(following&&document!=null&&document.isSynced())highlight(LyricsFollowMotion.Reason.SNAP);}});
        list.setOnItemClickListener((parent,view,index,id)->{if(parent!=list||closed||editing||!isShowing())return;select(snapshot());if(parent!=list||document==null||!document.isSynced()||index<0||index>=document.lines.size())return;long at=document.lines.get(index).timeMs+document.offsetMs;cancelFollowMotion();snapUntil=SystemClock.uptimeMillis()+750;listener.seek((int)Math.max(0,Math.min(listener.duration(),at)));following=true;updateFollowing();highlight(LyricsFollowMotion.Reason.SNAP);});body.addView(list,new FrameLayout.LayoutParams(-1,-1));
        ScrollView plainScroll=new ScrollView(activity);plainScroll.setFillViewport(false);plain=text("",20,ink);plain.setTextSize(20*textScale);plain.setId(R.id.lyrics_plain);plain.setTextIsSelectable(true);plain.setLineSpacing(dp(7),1f);plain.setPadding(dp(8),dp(16),dp(8),dp(24));plainScroll.addView(plain,new ScrollView.LayoutParams(-1,-2));body.addView(plainScroll,new FrameLayout.LayoutParams(-1,-1));plainScroll.setTag("plain");
        notice=text("Lendo letra…",16,muted);notice.setGravity(Gravity.CENTER);notice.setPadding(dp(20),dp(20),dp(20),dp(20));body.addView(notice,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout adjustment=row();minus=button(R.id.lyrics_offset_minus,"−0,5 s",()->offset(-500,false));minus.setContentDescription("Adiantar letras em meio segundo");plus=button(R.id.lyrics_offset_plus,"+0,5 s",()->offset(500,false));plus.setContentDescription("Atrasar letras em meio segundo");reset=button(R.id.lyrics_offset_reset,"Zerar",()->offset(0,true));offsetValue=text("0,0 s",12,muted);offsetValue.setId(R.id.lyrics_offset_value);offsetValue.setGravity(Gravity.CENTER);weight(adjustment,minus);weight(adjustment,offsetValue);weight(adjustment,plus);weight(adjustment,reset);offsetRow=adjustment;root.addView(adjustment,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout transport=row();weight(transport,button(R.id.lyrics_previous,"Anterior",listener::previous));play=button(R.id.lyrics_play_pause,listener.playing()?"Pausar":"Ouvir",listener::toggle);play.setTextColor(ground);play.setBackground(PlaybackDesign.ripple(activity,ink,ground,24));weight(transport,play);weight(transport,button(R.id.lyrics_next,"Próxima",listener::next));transport.setVisibility(expanded?View.GONE:View.VISIBLE);root.addView(transport,new LinearLayout.LayoutParams(-1,-2));
        renderedDocument=null;active=-1;samplePosition=-1;snapNext=true;render();
    }
    private void render(){
        if(editing||title==null)return;
        LyricsDocument d=document;boolean timed=d!=null&&d.isSynced();
        offsetRow.setVisibility(timed&&!expanded?View.VISIBLE:View.GONE);follow.setVisibility(timed?View.VISIBLE:View.INVISIBLE);updateFollowing();
        if(d==null){status.setText("Lendo letra…");list.setVisibility(View.GONE);((View)plain.getParent()).setVisibility(View.GONE);notice.setVisibility(View.VISIBLE);notice.setText("Lendo letra…");return;}
        LyricsDocument previous=renderedDocument;boolean changed=previous==null||previous.isSynced()!=timed||!(timed?d.text.equals(previous.text):d.plainLyrics.equals(previous.plainLyrics));boolean offsetChanged=previous==null||previous.offsetMs!=d.offsetMs;
        boolean retained=timed||!d.plainLyrics.isEmpty();String summary=status(d);if(retained&&!d.error.isEmpty())summary+="\n"+d.error;setTextIfChanged(status,summary);setDescriptionIfChanged(status,summary);if(!retained)setTextIfChanged(notice,message(d));if(offsetChanged){offsetValue.setText(String.format(Locale.US,"%+.1f s",d.offsetMs/1000f).replace('.',','));offsetValue.setContentDescription("Ajuste da letra: "+offsetValue.getText()+". Positivo atrasa a letra.");}renderedDocument=d;
        if(!changed){if(offsetChanged)refreshVisibleDescriptions();highlight(offsetChanged?LyricsFollowMotion.Reason.SNAP:LyricsFollowMotion.Reason.PLAYBACK);return;}
        cancelFollowMotion();
        list.setVisibility(timed?View.VISIBLE:View.GONE);boolean hasPlain=!timed&&!d.plainLyrics.isEmpty();((View)plain.getParent()).setVisibility(hasPlain?View.VISIBLE:View.GONE);notice.setVisibility(timed||hasPlain?View.GONE:View.VISIBLE);
        if(timed){active=-1;snapNext=true;adapter.notifyDataSetChanged();highlight(LyricsFollowMotion.Reason.SNAP);}
        else if(hasPlain)plain.setText(d.plainLyrics);
        else notice.setText(message(d));
    }
    private String status(LyricsDocument d){
        if("queued".equals(d.status)||"loading".equals(d.status))return "Buscando letra…";
        if(d.isSynced())return "Sincronizada · "+(d.source.isEmpty()?"Letra salva":d.source);
        if("plain".equals(d.status))return "Sem sincronização · "+(d.source.isEmpty()?"Letra salva":d.source);
        if("instrumental".equals(d.status))return "Instrumental · "+(d.source.isEmpty()?"LRCLIB":d.source);
        if("not_found".equals(d.status))return "Letra não encontrada para esta gravação";
        if("error".equals(d.status))return "Não foi possível buscar a letra";
        return "Adicione ou busque a letra desta música";
    }
    private String message(LyricsDocument d){
        if("queued".equals(d.status)||"loading".equals(d.status))return "A letra aparecerá aqui quando a busca terminar. Você pode continuar ouvindo.";
        if("instrumental".equals(d.status))return "Esta gravação foi identificada como instrumental.";
        if("not_found".equals(d.status))return "Confira título e artista em Buscar, ou adicione uma letra em Editar.";
        if("error".equals(d.status))return d.error.isEmpty()?"Verifique sua conexão e toque em Buscar para tentar novamente.":d.error;
        return "Toque em Buscar para encontrar a letra ou em Editar para adicionar texto ou LRC com tempos.";
    }
    private static void setTextIfChanged(TextView view,CharSequence value){if(!TextUtils.equals(view.getText(),value))view.setText(value);}
    private static void setDescriptionIfChanged(View view,CharSequence value){if(!TextUtils.equals(view.getContentDescription(),value))view.setContentDescription(value);}
    private void updateFollowing(){if(follow==null)return;setTextIfChanged(follow,"Seguir");if(follow.isSelected()!=following){follow.setSelected(following);follow.setBackground(PlaybackDesign.ripple(activity,following?surface:Color.TRANSPARENT,ink,24));}follow.setTextColor(following?ink:muted);setDescriptionIfChanged(follow,following?"Acompanhando a linha atual":"Acompanhar a linha atual");}
    private void stopFollowing(){cancelFollowMotion();if(following){following=false;updateFollowing();}}
    private void cancelFollowMotion(){
        if(postedList!=null&&alignTask!=null)postedList.removeCallbacks(alignTask);postedList=null;alignTask=null;
        ValueAnimator running=scrollAnimator;scrollAnimator=null;ownedMotion=false;if(running!=null)running.cancel();
    }
    private boolean motionAllowed(){AccessibilityManager access=(AccessibilityManager)activity.getSystemService(Activity.ACCESSIBILITY_SERVICE);return ValueAnimator.areAnimatorsEnabled()&&(access==null||!access.isTouchExplorationEnabled());}
    private TextView visibleLine(int index){
        if(list==null||index<0)return null;int child=index-list.getFirstVisiblePosition();if(child<0||child>=list.getChildCount())return null;
        View view=list.getChildAt(child);return view instanceof TextView&&view.getTag() instanceof LineTag&&((LineTag)view.getTag()).position==index?(TextView)view:null;
    }
    private void refreshVisibleDescriptions(){if(list==null||adapter==null)return;int first=list.getFirstVisiblePosition();for(int i=0;i<list.getChildCount();i++){View view=list.getChildAt(i);if(view instanceof TextView&&view.getTag() instanceof LineTag)adapter.describe((TextView)view,first+i);}}
    private void highlight(LyricsFollowMotion.Reason reason){
        if(editing||document==null||!document.isSynced()||adapter==null||list==null)return;
        long now=SystemClock.uptimeMillis(),previousPosition=samplePosition,elapsed=sampleTime==0?0:now-sampleTime;
        int position=listener.position(),previous=active,next=document.activeIndex(position);sampleTime=now;samplePosition=position;
        boolean changed=previous!=next;
        if(changed){cancelFollowMotion();active=next;TextView old=visibleLine(previous),current=visibleLine(next);if(old!=null)adapter.style(old,previous);if(current!=null)adapter.style(current,next);}
        if((changed||reason!=LyricsFollowMotion.Reason.PLAYBACK||snapNext)&&following&&!touching&&active>=0){
            LyricsFollowMotion.Reason requested=snapNext||now<snapUntil?LyricsFollowMotion.Reason.SNAP:reason;
            alignCurrent(requested,previous,previousPosition,position,elapsed);
        }
    }
    private void alignCurrent(LyricsFollowMotion.Reason reason,int previous,long previousPosition,long position,long elapsed){
        cancelFollowMotion();final ListView target=list;final int line=active,reader=viewGeneration,track=generation;
        // An explicit return to follow also takes ownership from a still-running user fling.
        target.smoothScrollBy(0,0);
        Runnable alignment=new Runnable(){@Override public void run(){
            if(alignTask!=this||closed||paused||editing||!isShowing()||!following||touching||list!=target||viewGeneration!=reader||generation!=track||active!=line)return;
            if(target.getHeight()<=0)return;
            if(target.isLayoutRequested()){target.postOnAnimation(this);return;}
            postedList=null;alignTask=null;snapNext=false;
            TextView row=visibleLine(line),old=visibleLine(previous);int rowHeight=row!=null?row.getHeight():old!=null?old.getHeight():dp(48);
            int anchor=LyricsFollowMotion.anchor(target.getHeight(),target.getPaddingTop(),target.getPaddingBottom(),rowHeight);
            // Layout changes can leave both rows unrealized. Keep that case nullable;
            // a mixed int/null conditional would unbox null before the snap fallback.
            Integer distance=null;
            if(row!=null)distance=row.getTop()-anchor;
            else if(line==previous+1&&old!=null)distance=old.getBottom()-anchor;
            boolean smooth=distance!=null&&LyricsFollowMotion.shouldAnimate(reason,listener.playing(),motionAllowed(),previous,line,previousPosition,position,elapsed,distance,target.getHeight());
            if(!smooth){target.setSelectionFromTop(line,anchor);return;}
            final int[] pixels={0};ValueAnimator animation=ValueAnimator.ofInt(0,distance);animation.setDuration(LyricsFollowMotion.DURATION_MS);animation.setInterpolator(new PathInterpolator(.22f,.64f,.24f,1f));
            animation.addUpdateListener(value->{if(scrollAnimator!=value)return;if(closed||paused||editing||touching||!following||list!=target||viewGeneration!=reader||generation!=track||active!=line){cancelFollowMotion();return;}int next=(Integer)value.getAnimatedValue(),delta=next-pixels[0];pixels[0]=next;if(delta!=0)target.scrollListBy(delta);});
            animation.addListener(new AnimatorListenerAdapter(){@Override public void onAnimationEnd(Animator value){if(scrollAnimator==value){scrollAnimator=null;ownedMotion=false;}}});
            MotionFrame.animation(root);
            scrollAnimator=animation;ownedMotion=true;animation.start();
        }};
        postedList=target;alignTask=alignment;target.post(alignment);
    }
    private final class LineTag {
        int position=-1,state=-1;
        final android.graphics.drawable.Drawable selected=background(palette.reducedTransparency?surface:PlaybackDesign.alpha(ink,14)),idle=new ColorDrawable(Color.TRANSPARENT);
    }
    private final class Lines extends BaseAdapter{
        @Override public int getCount(){return document==null?0:document.lines.size();}
        @Override public Object getItem(int position){return document.lines.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public View getView(int position,View recycled,ViewGroup parent){
            TextView line;if(recycled instanceof TextView&&recycled.getTag() instanceof LineTag)line=(TextView)recycled;
            else{line=text("",22,muted);line.setTypeface(display);line.setLetterSpacing(-.012f);line.setId(R.id.lyrics_line);line.setMinHeight(dp(48));line.setPadding(dp(12),dp(12),dp(12),dp(12));line.setLineSpacing(dp(5),1f);line.setFocusable(false);line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);line.setTag(new LineTag());}
            bind(line,position);return line;
        }
        void bind(TextView view,int position){if(document==null||position<0||position>=document.lines.size())return;LineTag tag=(LineTag)view.getTag();
            if(tag.position!=position){
                view.animate().cancel();
                view.setAlpha(1f);
                tag.position=position;
                tag.state=-1;
            }
            view.setTextSize(22*textScale);String words=document.lines.get(position).text;setTextIfChanged(view,words.isEmpty()?"…":words);style(view,position);}
        void style(TextView view,int position){
            if(document==null||position<0||position>=document.lines.size())return;
            LineTag tag=(LineTag)view.getTag();
            boolean current=position==active;
            int state=current?1:0;
            if(tag.state!=state){
                boolean animate=current&&tag.state==0&&view.isLaidOut()&&motionAllowed();
                tag.state=state;
                view.animate().cancel();
                view.setTextColor(current?accent:muted);
                view.setBackground(current?tag.selected:tag.idle);
                view.setSelected(current);
                view.setAlpha(animate?.72f:1f);
                if(animate)view.animate().alpha(1f).setDuration(180).setInterpolator(PlaybackDesign.EASE).start();
            }
            describe(view,position);
        }
        void describe(TextView view,int position){if(document==null||position<0||position>=document.lines.size())return;LyricsDocument.Line line=document.lines.get(position);setDescriptionIfChanged(view,(position==active?"Verso atual. ":"")+"Reproduzir a partir de "+clock(Math.max(0,line.timeMs+document.offsetMs))+". "+(line.text.isEmpty()?"Intervalo sem letra":line.text));}
    }
    private void offset(int delta,boolean zero){
        if(closed||!accountScope.equals(AccountStore.scope(activity))){close();return;}
        select(snapshot());if(document==null||!document.isSynced()||offsetBusy||uri.isEmpty())return;int wanted=zero?0:Math.max(-30000,Math.min(30000,document.offsetMs+delta));Uri target=Uri.parse(uri);String scope=accountScope;offsetBusy=true;minus.setEnabled(false);plus.setEnabled(false);reset.setEnabled(false);
        worker.execute(()->{JSONObject result=LyricsRepository.setOffset(activity,scope,target,wanted);LyricsDocument updated=result.optBoolean("ok")?LyricsRepository.get(activity,scope,target):null;main.post(()->{offsetBusy=false;if(closed)return;minus.setEnabled(true);plus.setEnabled(true);reset.setEnabled(true);if(updated!=null&&target.toString().equals(uri)){document=updated;if(!editing)render();}if(!result.optBoolean("ok"))toast(result.optString("error","Não foi possível salvar o ajuste."));lastRead=0;});});
    }
    private void edit(){
        if(closed||!accountScope.equals(AccountStore.scope(activity))){close();return;}
        final Request target=snapshot();select(target);if(target.uri==null)return;cancelFollowMotion();touching=dragging=false;final String original=document==null?"":document.text;
        final int form=++viewGeneration;editing=true;root.removeAllViews();formHeader(original.isEmpty()?"Adicionar letra":"Editar letra",target.title);
        TextView help=text("Cole texto normal ou LRC com tempos, por exemplo: [00:12.50] Sua linha. Texto sem tempos não acompanha a reprodução.",12,muted);help.setPadding(0,dp(8),0,dp(12));root.addView(help,new LinearLayout.LayoutParams(-1,-2));
        EditText input=new EditText(activity);input.setId(R.id.lyrics_editor);input.setTextColor(ink);input.setHintTextColor(muted);input.setTypeface(normal);input.setTextSize(16);input.setGravity(Gravity.TOP);input.setPadding(dp(12),dp(12),dp(12),dp(12));input.setBackground(background(surface));input.setHint("Adicione a letra da música");input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(131072)});input.setText(original);root.addView(input,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=row();weight(actions,button(R.id.lyrics_editor_cancel,"Cancelar",this::reader));
        if(!original.isEmpty())weight(actions,button(R.id.lyrics_remove,"Remover",()->{
            confirmation=new AlertDialog.Builder(activity).setTitle("Remover letra salva?").setMessage("A música será preservada. Você poderá buscar ou adicionar outra letra.").setNegativeButton("Cancelar",null).setPositiveButton("Remover",(d,w)->{
                worker.execute(()->{JSONObject result=LyricsRepository.clear(activity,target.scope,target.uri);main.post(()->{if(closed||form!=viewGeneration)return;if(result.optBoolean("ok")){reader();lastRead=0;}else input.setError(result.optString("error","Não foi possível remover a letra."));});});
            }).create();
            PlaybackDesign.show(activity,confirmation,palette);
        }));
        TextView save=button(R.id.lyrics_save,"Salvar",()->{});save.setTextColor(ground);save.setBackground(PlaybackDesign.ripple(activity,ink,ground,24));save.setOnClickListener(v->{String value=input.getText().toString();if(value.trim().isEmpty()){input.setError("Adicione a letra ou use Remover para apagar a letra salva.");return;}save.setEnabled(false);worker.execute(()->{JSONObject result=LyricsRepository.saveManual(activity,target.scope,target.uri,value);main.post(()->{if(closed||form!=viewGeneration)return;if(result.optBoolean("ok")){hideKeyboard(input);reader();lastRead=0;toast("Letra salva para “"+target.title+"”.");}else{save.setEnabled(true);input.setError(result.optString("error","Não foi possível salvar a letra."));}});});});weight(actions,save);root.addView(actions,new LinearLayout.LayoutParams(-1,dp(52)));
    }
    private void search(){
        if(closed||!accountScope.equals(AccountStore.scope(activity))){close();return;}
        final Request target=snapshot();select(target);if(target.uri==null)return;cancelFollowMotion();touching=dragging=false;final int form=++viewGeneration;editing=true;root.removeAllViews();formHeader("Buscar letra",target.title);
        ScrollView scroll=new ScrollView(activity);LinearLayout fields=new LinearLayout(activity);fields.setOrientation(LinearLayout.VERTICAL);fields.setPadding(0,dp(12),0,dp(12));scroll.addView(fields,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LyricsLookup.Track metadata=LyricsLookup.track(target.title,target.artist,target.album,target.duration);
        String instructions=metadata.hasDuration()
                ?"Inclua o artista para buscar letras sincronizadas. Você também pode buscar só pelo título."
                :"Confira o título e o artista para encontrar a letra.";
        TextView help=text(instructions,14,muted);fields.addView(help,new LinearLayout.LayoutParams(-1,-2));
        EditText song=field(fields,R.id.lyrics_search_title,"Título da música",metadata.title);
        EditText creator=field(fields,R.id.lyrics_search_artist,metadata.hasDuration()?"Artista (opcional)":"Artista",metadata.artist);
        TextView duration=text(target.duration>0?"Gravação de "+clock(target.duration):"Duração da gravação ainda indisponível",12,muted);duration.setPadding(0,dp(16),0,0);fields.addView(duration,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout actions=row();weight(actions,button(R.id.lyrics_editor_cancel,"Cancelar",this::reader));TextView submit=button(R.id.lyrics_search_submit,"Buscar",()->{});submit.setBackground(background(accent));submit.setTextColor(onAccent);weight(actions,submit);root.addView(actions,new LinearLayout.LayoutParams(-1,dp(52)));
        submit.setOnClickListener(v->{
            String name=song.getText().toString().trim(),artist=creator.getText().toString().trim();
            if(name.isEmpty()){song.setError("Informe o título.");return;}
            if(artist.isEmpty()&&!metadata.hasDuration()){creator.setError("Informe o artista.");return;}
            submit.setEnabled(false);
            worker.execute(()->{
                if(!target.scope.equals(AccountStore.scope(activity))){main.post(this::close);return;}
                JSONObject result=LyricsRepository.request(activity,target.uri,name,artist,target.album,target.duration,true);
                main.post(()->{
                    if(closed||form!=viewGeneration)return;
                    if(result.optBoolean("ok")){hideKeyboard(song);reader();lastRead=0;}
                    else{submit.setEnabled(true);song.setError(result.optString("error","Não foi possível iniciar a busca."));}
                });
            });
        });
    }
    private void formHeader(String name,String song){LinearLayout header=row();LinearLayout copy=new LinearLayout(activity);copy.setOrientation(LinearLayout.VERTICAL);TextView title=text(name,21,ink);PlaybackDesign.heading(title);copy.addView(title,new LinearLayout.LayoutParams(-1,-2));TextView sub=text(song,12,muted);sub.setMaxLines(1);sub.setEllipsize(TextUtils.TruncateAt.END);copy.addView(sub,new LinearLayout.LayoutParams(-1,-2));header.addView(copy,new LinearLayout.LayoutParams(-1,-2));root.addView(header,new LinearLayout.LayoutParams(-1,dp(52)));}
    private EditText field(LinearLayout parent,int id,String label,String value){TextView name=text(label,13,muted);name.setLabelFor(id);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(18);parent.addView(name,lp);EditText input=new EditText(activity);input.setId(id);input.setTextSize(16);input.setTextColor(ink);input.setHintTextColor(muted);input.setTypeface(normal);input.setSingleLine(true);input.setText(value);input.setSelectAllOnFocus(true);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});input.setBackground(background(surface));input.setPadding(dp(12),dp(8),dp(12),dp(8));LinearLayout.LayoutParams field=new LinearLayout.LayoutParams(-1,dp(48));field.topMargin=dp(8);parent.addView(input,field);return input;}
    private void reader(){hideKeyboard(root);buildReader();lastRead=0;}
    private void hideKeyboard(View view){android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE);if(keyboard!=null)keyboard.hideSoftInputFromWindow(view.getWindowToken(),0);}
    private LinearLayout row(){LinearLayout view=new LinearLayout(activity);view.setGravity(Gravity.CENTER_VERTICAL);return view;}
    private TextView text(String value,int size,int color){TextView view=new TextView(activity);view.setText(value);view.setTextColor(color);view.setTypeface(normal);view.setTextSize(size);view.setIncludeFontPadding(false);view.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);return view;}
    private TextView button(int id,String label,Runnable click){android.widget.Button view=new android.widget.Button(activity,null,0);view.setAllCaps(false);view.setText(label);view.setTextColor(ink);view.setTypeface(normal);view.setTextSize(13);view.setIncludeFontPadding(false);view.setId(id);view.setGravity(Gravity.CENTER);view.setMinHeight(dp(48));view.setMinWidth(dp(48));view.setPadding(dp(4),0,dp(4),0);view.setMaxLines(2);view.setEllipsize(TextUtils.TruncateAt.END);view.setFocusable(true);view.setClickable(true);view.setBackground(PlaybackDesign.ripple(activity,Color.TRANSPARENT,ink,24));PlaybackDesign.press(view);view.setOnClickListener(v->click.run());return view;}
    private GradientDrawable background(int color){GradientDrawable value=new GradientDrawable();value.setColor(color);value.setCornerRadius(dp(12));return value;}
    private void weight(LinearLayout row,View view){row.addView(view,new LinearLayout.LayoutParams(0,-2,1));}
    private int dp(float value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
    private static String clock(long milliseconds){long seconds=Math.max(0,milliseconds)/1000;return String.format(Locale.US,"%d:%02d",seconds/60,seconds%60);}
    private void toast(String text){Toast.makeText(activity,text,Toast.LENGTH_LONG).show();}
}
