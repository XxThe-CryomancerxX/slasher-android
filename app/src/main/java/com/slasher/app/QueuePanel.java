// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.app.*;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.core.view.*;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import org.json.*;
/** Bounded, reorderable native queue; every callback retains its account and stable entry IDs. */
public final class QueuePanel {
 public static final class Controller {
  private final QueueStore store;private final String scope;private final Supplier<String> activeScope;
  public Controller(Context context,String scope,Supplier<String> activeScope){store=new QueueStore(context,scope);this.scope=scope;this.activeScope=activeScope;}
  private void check(){if(!scope.equals(activeScope.get()))throw new CancellationException("A conta mudou.");}
  public JSONObject page(int offset,int limit){check();QueueSnapshot state=store.current();JSONObject result=Jsons.of("scope",scope,"snapshot",state.json(),"items",store.window(state.queueId,offset,limit));check();return result;}
  public QueueSnapshot edit(JSONObject command){check();QueueSnapshot out=store.edit(command);check();return out;}
  public QueueSnapshot moveBy(String id,int delta){return edit(Jsons.of("action","moveBy","entryId",id,"delta",delta));}

 }
 private final Activity activity;private final String scope;private final Consumer<QueueSnapshot> listener;private final Controller controller;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();private final Handler main=new Handler(Looper.getMainLooper());
 private final ArrayList<JSONObject> rows=new ArrayList<>();private final Dialog dialog;private final RecyclerView list;private final Adapter adapter;private final TextView summary;
 private final Appearance palette;
 private final Typeface typeface;
 private ItemTouchHelper touch;private QueueSnapshot state;private boolean closed,loading;private int firstOffset,generation;private String dragged="";private boolean moved;
 public QueuePanel(Activity activity,String scope,Consumer<QueueSnapshot> listener){
  this.activity=activity;this.scope=scope;this.listener=listener;controller=new Controller(activity,scope,()->AccountStore.scope(activity));
  palette=Appearance.get(activity);typeface=Appearance.interfaceTypeface(activity);
  dialog=new Dialog(activity,palette.dark?R.style.PlayerThemeDark:R.style.PlayerThemeLight);LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(palette.reducedTransparency?palette.background:PlaybackDesign.alpha(palette.background,244));root.setPadding(dp(20),dp(16),dp(20),dp(16));
  LinearLayout heading=new LinearLayout(activity);heading.setGravity(Gravity.CENTER_VERTICAL);TextView title=text("Fila de reprodução",23,palette.text);
  PlaybackDesign.heading(title);
  title.setMinHeight(dp(56));
  heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));TextView close=control("Fechar",palette.text,()->dialog.dismiss());close.setBackground(PlaybackDesign.ripple(activity,palette.raised,palette.text,22));heading.addView(close);root.addView(heading);
  summary=text("Carregando músicas…",13,palette.muted);
  summary.setPadding(0,0,0,dp(12));
  summary.setMinHeight(dp(34));
  root.addView(summary,new LinearLayout.LayoutParams(-1,-2));
  list=new RecyclerView(activity);list.setLayoutManager(new LinearLayoutManager(activity));adapter=new Adapter(palette.text,palette.muted);list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  RecyclerView.ItemAnimator animator=list.getItemAnimator();
  if(animator!=null){animator.setMoveDuration(175);animator.setRemoveDuration(140);}
  list.setVerticalScrollBarEnabled(false);
  touch=new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP|ItemTouchHelper.DOWN,0){
   @Override public boolean isLongPressDragEnabled(){return false;}
   @Override public boolean onMove(@NonNull RecyclerView recycler,@NonNull RecyclerView.ViewHolder source,@NonNull RecyclerView.ViewHolder target){int from=source.getBindingAdapterPosition(),to=target.getBindingAdapterPosition();if(from<0||to<0)return false;if(dragged.isEmpty())dragged=rows.get(from).optString("entryId");JSONObject item=rows.remove(from);rows.add(to,item);adapter.notifyItemMoved(from,to);moved=true;return true;}
   // Swap when the dragged center crosses a neighboring row's midpoint. The framework's
   // default requires overshooting the entire row edge and treats an exact center drop as a no-op.
   @Override public RecyclerView.ViewHolder chooseDropTarget(@NonNull RecyclerView.ViewHolder selected,@NonNull List<RecyclerView.ViewHolder> candidates,int x,int y){
    int center=y+selected.itemView.getHeight()/2,dy=y-selected.itemView.getTop(),best=Integer.MAX_VALUE;RecyclerView.ViewHolder winner=null;
    for(RecyclerView.ViewHolder target:candidates){int top=target.itemView.getTop(),bottom=target.itemView.getBottom();boolean crossed=dy<0&&top<selected.itemView.getTop()&&center<bottom||dy>0&&top>selected.itemView.getTop()&&center>top;if(crossed){int distance=Math.abs(center-(top+bottom)/2);if(distance<best){best=distance;winner=target;}}}return winner;
   }
   @Override public void onSwiped(@NonNull RecyclerView.ViewHolder holder,int direction){}
   @Override public void clearView(@NonNull RecyclerView recycler,@NonNull RecyclerView.ViewHolder holder){super.clearView(recycler,holder);if(!dragged.isEmpty()&&moved){String id=dragged;int at=0;for(int i=0;i<rows.size();i++)if(id.equals(rows.get(i).optString("entryId"))){at=i;break;}String anchor=at==0?"":rows.get(at-1).optString("entryId");edit(Jsons.of("action","move","entryId",id,"anchorId",anchor));}dragged="";moved=false;}
  });touch.attachToRecyclerView(list);
  list.addOnScrollListener(new RecyclerView.OnScrollListener(){@Override public void onScrolled(@NonNull RecyclerView view,int dx,int dy){LinearLayoutManager layout=(LinearLayoutManager)list.getLayoutManager();if(dy>0&&dragged.isEmpty()&&!loading&&state!=null&&firstOffset+rows.size()<state.total&&layout.findLastVisibleItemPosition()>=rows.size()-8)load(firstOffset+rows.size(),true);}});
  MotionFrame.showContent(dialog,root);dialog.setOnDismissListener(d->{closed=true;generation++;worker.shutdownNow();main.removeCallbacksAndMessages(null);});
  ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{androidx.core.graphics.Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());view.setPadding(dp(20)+bars.left,dp(8)+bars.top,dp(20)+bars.right,dp(8)+bars.bottom);return insets;});
 }
 public void close(){if(!closed){dialog.dismiss();closed=true;generation++;worker.shutdownNow();main.removeCallbacksAndMessages(null);}}
 public void show(){dialog.show();Window window=dialog.getWindow();if(window!=null){window.setLayout(-1,-1);window.setBackgroundDrawableResource(android.R.color.transparent);window.setStatusBarColor(palette.background);window.setNavigationBarColor(palette.background);WindowInsetsControllerCompat bars=WindowCompat.getInsetsController(window,window.getDecorView());bars.setAppearanceLightStatusBars(!palette.dark);bars.setAppearanceLightNavigationBars(!palette.dark);}PlaybackDesign.reveal(summary);load(0,false);}
 private boolean current(int token){return !closed&&token==generation&&scope.equals(AccountStore.scope(activity));}
 private void load(int offset,boolean append){if(closed||loading)return;loading=true;int token=generation;worker.execute(()->{try{JSONObject result=controller.page(offset,50);QueueSnapshot loaded=new QueueSnapshot(result.optJSONObject("snapshot"));JSONArray items=result.optJSONArray("items");main.post(()->{loading=false;if(!current(token)){if(!closed)dialog.dismiss();return;}if(!dragged.isEmpty())return;state=loaded;if(!append){rows.clear();firstOffset=offset;}for(int i=0;i<items.length();i++)rows.add(items.optJSONObject(i));if(rows.size()>200){int remove=rows.size()-200;rows.subList(0,remove).clear();firstOffset+=remove;}adapter.notifyDataSetChanged();summary.setText(state.total==0?"A fila está vazia":state.total==1?"1 música":"Faixa "+(state.globalIndex+1)+" de "+state.total+"  ·  Arraste para reordenar");});}catch(Exception error){main.post(()->{loading=false;if(current(token))summary.setText("Não foi possível carregar a fila.");else if(!closed)dialog.dismiss();});}});}
 private void edit(JSONObject command){int token=generation;worker.execute(()->{try{QueueSnapshot changed=controller.edit(command);main.post(()->{if(!current(token)){if(!closed)dialog.dismiss();return;}listener.accept(changed);load(Math.min(firstOffset,Math.max(0,changed.total-1)),false);});}catch(Exception error){main.post(()->{if(current(token)){Toast.makeText(activity,"Não foi possível atualizar a fila.",Toast.LENGTH_SHORT).show();load(firstOffset,false);}else if(!closed)dialog.dismiss();});}});}
 private void moveBy(String id,int delta){int token=generation;worker.execute(()->{try{QueueSnapshot changed=controller.moveBy(id,delta);main.post(()->{if(!current(token)){if(!closed)dialog.dismiss();return;}listener.accept(changed);load(firstOffset,false);});}catch(Exception error){main.post(()->{if(!closed)dialog.dismiss();});}});}
 private final class Holder extends RecyclerView.ViewHolder {final TextView title,meta,handle,more,duration;Holder(LinearLayout row,TextView title,TextView meta,TextView handle,TextView more,TextView duration){super(row);this.duration=duration;this.title=title;this.meta=meta;this.handle=handle;this.more=more;}}
 private final class Adapter extends RecyclerView.Adapter<Holder> {
  private final int ink,muted;Adapter(int ink,int muted){this.ink=ink;this.muted=muted;setHasStableIds(true);}
  @Override public int getItemCount(){return rows.size();}
  @Override public long getItemId(int at){return Long.parseUnsignedLong(Jsons.digest(rows.get(at).optString("entryId")).substring(0,16),16);}
  @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent,int type){
   LinearLayout row=new LinearLayout(activity);
   row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
   row.setGravity(Gravity.CENTER_VERTICAL);
   row.setMinimumHeight(dp(72));
   TextView handle=control("≡",muted,()->{});
   handle.setTextSize(22);
   row.addView(handle,new LinearLayout.LayoutParams(dp(48),dp(64)));
   LinearLayout body=new LinearLayout(activity);
   body.setOrientation(LinearLayout.VERTICAL);
   body.setPadding(dp(4),dp(10),dp(8),dp(10));
   TextView title=text("",16,ink),meta=text("",13,muted);
   title.setMaxLines(2);
   title.setEllipsize(android.text.TextUtils.TruncateAt.END);
   meta.setMaxLines(1);
   meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
   meta.setPadding(0,dp(3),0,0);
   body.addView(title);
   body.addView(meta);
   row.addView(body,new LinearLayout.LayoutParams(0,-2,1));
   TextView duration=text("",12,muted);
   duration.setFontFeatureSettings("tnum");
   row.addView(duration,new LinearLayout.LayoutParams(-2,-2));
   TextView more=control("•••",ink,()->{});
   more.setPadding(0,0,0,0);
   row.addView(more,new LinearLayout.LayoutParams(dp(48),dp(64)));
   return new Holder(row,title,meta,handle,more,duration);
  }
  @Override public void onBindViewHolder(@NonNull Holder holder,int position){JSONObject row=rows.get(position);String id=row.optString("entryId"),title=row.optString("title","Música");holder.title.setText(title);String artist=row.optString("artist","");boolean playing=state!=null&&id.equals(state.currentEntryId);String meta=playing?(artist.isEmpty()?"Atual":"Atual · "+artist):artist;
   holder.itemView.setBackground(PlaybackDesign.ripple(activity,playing?palette.surface:Color.TRANSPARENT,palette.text,16));
   holder.handle.setTextColor(playing?palette.accent:palette.muted);
   long seconds=row.optLong("durationMs")/1000;
   android.content.res.Configuration config=activity.getResources().getConfiguration();
   boolean showTime=seconds>0&&config.screenWidthDp>=360&&config.fontScale<=1.2f;
   holder.duration.setVisibility(showTime?View.VISIBLE:View.GONE);
   if(showTime)holder.duration.setText(android.text.format.DateUtils.formatElapsedTime(seconds));
   holder.meta.setTextColor(playing?palette.accent:palette.muted);holder.meta.setText(meta);holder.meta.setVisibility(meta.isEmpty()?View.GONE:View.VISIBLE);
   holder.handle.setContentDescription("Reordenar: "+title);holder.more.setContentDescription("Opções da fila: "+title);holder.handle.setOnTouchListener((view,event)->{if(event.getActionMasked()==MotionEvent.ACTION_DOWN){dragged=id;moved=false;touch.startDrag(holder);return true;}return false;});holder.itemView.setOnClickListener(view->edit(Jsons.of("action","select","entryId",id)));holder.more.setOnClickListener(view->PlaybackDesign.show(activity,new AlertDialog.Builder(activity).setTitle(title).setItems(new String[]{"Mover para cima","Mover para baixo","Remover da fila"},(d,which)->{if(which<2)moveBy(id,which==0?-1:1);else edit(Jsons.of("action","remove","entryId",id));}).create(),palette));
   ViewCompat.setAccessibilityDelegate(holder.itemView,new AccessibilityDelegateCompat(){@Override public void onInitializeAccessibilityNodeInfo(@NonNull View host,@NonNull AccessibilityNodeInfoCompat info){super.onInitializeAccessibilityNodeInfo(host,info);info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(0x534c01,"Mover para cima"));info.addAction(new AccessibilityNodeInfoCompat.AccessibilityActionCompat(0x534c02,"Mover para baixo"));}@Override public boolean performAccessibilityAction(@NonNull View host,int action,Bundle args){if(action==0x534c01||action==0x534c02){moveBy(id,action==0x534c01?-1:1);return true;}return super.performAccessibilityAction(host,action,args);}});
  }
 }
 private TextView text(String label,float size,int color){TextView out=new TextView(activity);out.setText(label);out.setTypeface(typeface);out.setTextSize(size);out.setTextColor(color);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
 private TextView control(String label,int color,Runnable action){TextView out=text(label,14,color);out.setGravity(Gravity.CENTER);out.setMinWidth(dp(44));out.setMinHeight(dp(44));out.setPadding(dp(12),0,dp(12),0);android.util.TypedValue value=new android.util.TypedValue();activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,value,true);out.setBackgroundResource(value.resourceId);out.setOnClickListener(v->action.run());PlaybackDesign.press(out);return out;}
 private int dp(float value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
}
