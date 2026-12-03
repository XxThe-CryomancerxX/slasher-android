// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import java.util.*;
import org.json.JSONObject;
/** Pure edits. Input entries/metadata are never mutated; repeated recordings remain separate entries. */
public final class QueueReducer {
 private QueueReducer(){}
 public static List<QueueEntry> apply(List<QueueEntry> input,JSONObject command){
  ArrayList<QueueEntry> result=new ArrayList<>(input);String action=command.optString("action"),id=command.optString("entryId"),anchor=command.optString("anchorId");
  switch(action){
   case "add":case "playNext":{JSONObject row=Jsons.copy(command.optJSONObject("entry"));String entryId=row.optString("entryId",UUID.randomUUID().toString());for(QueueEntry e:result)if(e.entryId.equals(entryId))throw new IllegalArgumentException("Este item já está na fila.");QueueEntry entry=new QueueEntry(entryId,row.optString("trackKey"),0,row.optString("sourceCollectionMemberId"),row);int at=result.size();if("playNext".equals(action)){at=index(result,command.optString("currentEntryId"))+1;if(at==0&&!result.isEmpty())throw new IllegalArgumentException("A música atual mudou.");}result.add(at,entry);break;}
   case "remove":{int at=index(result,id);if(at<0)throw new IllegalArgumentException("Este item não está mais na fila.");result.remove(at);break;}
   case "move":{int from=index(result,id);if(from<0)throw new IllegalArgumentException("Este item não está mais na fila.");if(id.equals(anchor))return result;QueueEntry selected=result.remove(from);int at=anchor.isEmpty()?0:index(result,anchor)+1;if(!anchor.isEmpty()&&at==0)throw new IllegalArgumentException("A posição de destino mudou.");result.add(at,selected);break;}
   default:throw new IllegalArgumentException("Ação de fila inválida.");
  }
  ArrayList<QueueEntry> ranked=new ArrayList<>();for(int i=0;i<result.size();i++)ranked.add(result.get(i).ranked(i*1024L));return ranked;
 }
 static int index(List<QueueEntry> entries,String id){for(int i=0;i<entries.size();i++)if(entries.get(i).entryId.equals(id))return i;return -1;}
}
