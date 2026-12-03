// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.JSONObject;
/** An intentional occurrence in a queue, independent of its logical recording and playlist member. */
public final class QueueEntry {
 public final String entryId,trackKey,sourceCollectionMemberId,metadataJson;public final long rank;
 public QueueEntry(String entryId,String trackKey,long rank,String sourceCollectionMemberId,JSONObject metadata){
  if(entryId==null||entryId.isEmpty()||entryId.length()>128||trackKey==null||trackKey.isEmpty())throw new IllegalArgumentException("Item de fila inválido.");
  this.entryId=entryId;this.trackKey=trackKey;this.rank=rank;this.sourceCollectionMemberId=sourceCollectionMemberId==null?"":sourceCollectionMemberId;this.metadataJson=Jsons.copy(metadata).toString();
 }
 public JSONObject json(){JSONObject out=Jsons.object(metadataJson);Jsons.put(out,"entryId",entryId);Jsons.put(out,"trackKey",trackKey);Jsons.put(out,"rank",rank);Jsons.put(out,"sourceCollectionMemberId",sourceCollectionMemberId);return out;}
 static QueueEntry from(JSONObject row){return new QueueEntry(row.optString("entryId"),row.optString("trackKey"),row.optLong("rank"),row.optString("sourceCollectionMemberId"),row);}
 QueueEntry ranked(long rank){return new QueueEntry(entryId,trackKey,rank,sourceCollectionMemberId,Jsons.object(metadataJson));}
}
