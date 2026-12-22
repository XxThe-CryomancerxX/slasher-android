// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import com.slasher.app.data.*;
import java.time.*;
import java.util.*;
import org.json.*;
/** Idempotent checkpoints and cumulative writer/month buckets; real audible wall time only. */
public final class ListeningStore {
 private final OperationStore operations;private final AccountDao dao;
 public ListeningStore(Context context,String scope){operations=new OperationStore(context,scope);dao=operations.dao;}
 public void append(String listenId,String trackKey,long wallStartMs,long audibleMs,boolean qualified){
  if(listenId==null||listenId.isEmpty()||wallStartMs<0||audibleMs<0||audibleMs>7L*24*3600000)throw new IllegalArgumentException("Intervalo de reprodução inválido.");
  TrackKeys.canonical(Jsons.of("trackKey",trackKey));if(audibleMs==0)return;
  long end=Math.addExact(wallStartMs,audibleMs);
  operations.db.runInTransaction(()->{
   String marker="listenCheckpoint:"+Jsons.digest(listenId);if(!operations.setting(marker,"").isEmpty())return;
   String zoneName=operations.setting("reportingTimezone","");if(zoneName.isEmpty()){zoneName=ZoneId.systemDefault().getId();operations.setSetting("reportingTimezone",zoneName);}ZoneId zone=ZoneId.of(zoneName);
   String writer=operations.writerId();long cursor=wallStartMs;boolean first=true;
   while(cursor<end){YearMonth month=YearMonth.from(Instant.ofEpochMilli(cursor).atZone(zone));long until=Math.min(end,month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli());String id=writer+":"+month;ListenBucketRow old=dao.listenBucket(id);JSONObject p=old==null?new JSONObject():Jsons.object(old.payload);long delta=until-cursor;
    Jsons.put(p,"writerId",writer);Jsons.put(p,"month",month.toString());Jsons.put(p,"revision",old==null?1:old.revision+1);Jsons.put(p,"listenedMs",Jsons.add(p.optLong("listenedMs"),delta));Jsons.put(p,"plays",Jsons.add(p.optLong("plays"),first&&qualified?1:0));
    JSONObject songs=p.optJSONObject("songsByKey");if(songs==null)songs=new JSONObject();JSONObject song=songs.optJSONObject(trackKey);if(song==null)song=Jsons.of("trackKey",trackKey);Jsons.put(song,"listenedMs",Jsons.add(song.optLong("listenedMs"),delta));Jsons.put(song,"plays",Jsons.add(song.optLong("plays"),first&&qualified?1:0));Jsons.put(songs,trackKey,song);Jsons.put(p,"songsByKey",songs);
    operations.commit("listen",id,"replace",p);cursor=until;first=false;
   }operations.setSetting(marker,"1");
  });
 }
 Map<String,Double> tasteWeights(){
  ZoneId zone=ZoneId.of(operations.setting("reportingTimezone",ZoneId.systemDefault().getId()));
  YearMonth current=YearMonth.now(zone);
  // Sum across devices before applying diminishing returns once per track/month.
  Map<String,long[][]> months=new HashMap<>();
  for(ListenBucketRow row:dao.recentListenBuckets(current.minusMonths(2).toString())){
   JSONObject songs=Jsons.object(row.payload).optJSONObject("songsByKey");
   if(songs==null)continue;
   long age=java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.parse(row.month),current);
   if(age<0||age>2)continue;
   for(Iterator<String> keys=songs.keys();keys.hasNext();){
    String key=keys.next();
    JSONObject song=songs.optJSONObject(key);
    if(song==null)continue;
    long[] totals=months.computeIfAbsent(key,k->new long[3][2])[(int)age];
    totals[0]=Jsons.add(totals[0],Math.max(0,song.optLong("plays")));
    totals[1]=Jsons.add(totals[1],Math.max(0,song.optLong("listenedMs")));
   }
  }
  Map<String,Double> weights=new HashMap<>();
  months.forEach((key,history)->{
   double weight=tasteWeight(history);
   if(weight>0)weights.put(key,weight);
  });
  return weights;
 }

 static double tasteWeight(long[][] history){
  double score=0;
  int activeMonths=0;
  for(int age=0;age<history.length;age++){
   long plays=history[age][0];
   if(plays<=0)continue;
   activeMonths++;
   double minutes=Math.min(5d*plays,history[age][1]/60000d);
   score+=(1.5*Math.log1p(plays)+.75*Math.log1p(minutes))/(age+1d);
  }
  return score+.75*Math.max(0,activeMonths-1);
 }

 Set<String> previouslyHeard(Set<String> candidates) {
  Set<String> heard = new HashSet<>();
  for (ListenBucketRow row : dao.listenBuckets()) {
   JSONObject songs = Jsons.object(row.payload).optJSONObject("songsByKey");
   if (songs == null) continue;
   for (Iterator<String> keys = songs.keys(); keys.hasNext();) {
    String key = keys.next();
    JSONObject song = songs.optJSONObject(key);
    if (candidates.contains(key) && song != null && song.optLong("listenedMs") > 0) heard.add(key);
   }
   if (heard.size() == candidates.size()) break;
  }
  return heard;
 }

 Map<String,Double> onlineListeningTotals() {
  Map<String,Double> totals = new HashMap<>();
  for (ListenBucketRow row : dao.listenBuckets()) {
   JSONObject songs = Jsons.object(row.payload).optJSONObject("songsByKey");
   if (songs == null) continue;
   for (Iterator<String> keys = songs.keys(); keys.hasNext();) {
    String key = keys.next();
    JSONObject song = songs.optJSONObject(key);
    if (song == null || !key.startsWith("youtube:")) continue;
    long listened = song.optLong("listenedMs");
    if (listened > 0) totals.merge(key, (double) listened, Double::sum);
   }
  }
  return totals;
 }

 JSONObject recap(String period){
  YearMonth current=YearMonth.now(ZoneId.of(operations.setting("reportingTimezone",ZoneId.systemDefault().getId())));
  if(period.isEmpty()){
   Set<String> months=new LinkedHashSet<>(),years=new LinkedHashSet<>();
   months.add(current.toString());years.add(Integer.toString(current.getYear()));
   for(String key:dao.listeningMonths(current.toString())){
    if(!key.matches("[0-9]{4}-(?:0[1-9]|1[0-2])")||key.compareTo("1970-01")<0)continue;
    months.add(key);years.add(key.substring(0,4));
   }
   return Jsons.of("months",new JSONArray(months),"years",new JSONArray(years));
  }
  YearMonth start=ListeningRecap.firstMonth(period,current),end=ListeningRecap.lastMonth(period,start);
  if(end.isAfter(current))end=current;
  JSONArray buckets=mergeMonths(dao.listenBucketsBetween(start.toString(),end.toString()));
  return ListeningRecap.summarize(period,current,buckets,this::recapMetadata);
 }

 private Map<String,JSONObject> recapMetadata(Set<String> ids){
  List<String> keys=new ArrayList<>(ids);
  Map<String,JSONObject> result=new HashMap<>();
  for(int start=0;start<keys.size();start+=400){
   for(TrackRow track:dao.tracksById(keys.subList(start,Math.min(start+400,keys.size()))))
    result.put(track.id,Jsons.of("title",track.title,"artist",track.artist));
  }
  return result;
 }

 public JSONArray months(){return mergeMonths(dao.listenBuckets());}
 private JSONArray mergeMonths(List<ListenBucketRow> buckets){
  TreeMap<String,JSONObject> months=new TreeMap<>(Collections.reverseOrder());
  for(ListenBucketRow row:buckets){
   JSONObject bucket=Jsons.object(row.payload),month=months.get(row.month);if(month==null){month=Jsons.of("key",row.month,"listenedMs",0L,"plays",0L,"songsByKey",new JSONObject());months.put(row.month,month);}
   Jsons.put(month,"listenedMs",Jsons.add(month.optLong("listenedMs"),bucket.optLong("listenedMs")));Jsons.put(month,"plays",Jsons.add(month.optLong("plays"),bucket.optLong("plays")));
   JSONObject songs=month.optJSONObject("songsByKey"),more=bucket.optJSONObject("songsByKey");if(more!=null)for(Iterator<String> keys=more.keys();keys.hasNext();){String key=keys.next();JSONObject part=more.optJSONObject(key);if(part==null)continue;JSONObject song=songs.optJSONObject(key);if(song==null){song=Jsons.copy(part);Jsons.put(songs,key,song);}else{Jsons.put(song,"listenedMs",Jsons.add(song.optLong("listenedMs"),part.optLong("listenedMs")));Jsons.put(song,"plays",Jsons.add(song.optLong("plays"),part.optLong("plays")));}}
  }
  JSONArray out=new JSONArray();for(JSONObject month:months.values()){Jsons.put(month,"minutes",month.optLong("listenedMs")/60000d);Jsons.put(month,"timezone",operations.setting("reportingTimezone",ZoneId.systemDefault().getId()));out.put(month);}return out;
 }
}
