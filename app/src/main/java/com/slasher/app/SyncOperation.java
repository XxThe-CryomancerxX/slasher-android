// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.JSONObject;
import com.slasher.app.data.SyncOpRow;
public final class SyncOperation implements Comparable<SyncOperation> {
 public final String epoch,writerId,entityType,entityId,kind;public final long sequence,logicalCounter;public final JSONObject payload;
 public SyncOperation(String epoch,String writerId,long sequence,long logicalCounter,String entityType,String entityId,String kind,JSONObject payload){this.epoch=epoch;this.writerId=writerId;this.sequence=sequence;this.logicalCounter=logicalCounter;this.entityType=entityType;this.entityId=entityId;this.kind=kind;this.payload=Jsons.copy(payload);}
 public String id(){return writerId+":"+sequence;}
 public JSONObject json(){return Jsons.of("epoch",epoch,"writerId",writerId,"sequence",sequence,"logicalCounter",logicalCounter,"entityType",entityType,"entityId",entityId,"kind",kind,"payload",Jsons.copy(payload));}
 public static SyncOperation from(JSONObject j){return new SyncOperation(j.optString("epoch"),j.optString("writerId"),j.optLong("sequence"),j.optLong("logicalCounter"),j.optString("entityType"),j.optString("entityId"),j.optString("kind"),j.optJSONObject("payload"));}
 static SyncOperation from(SyncOpRow r){return new SyncOperation(r.epoch,r.writerId,r.sequence,r.logicalCounter,r.entityType,r.entityId,r.kind,Jsons.object(r.payload));}
 SyncOpRow row(String status){SyncOpRow r=new SyncOpRow();r.id=id();r.epoch=epoch;r.writerId=writerId;r.sequence=sequence;r.logicalCounter=logicalCounter;r.entityType=entityType;r.entityId=entityId;r.kind=kind;r.payload=payload.toString();r.status=status;return r;}
 @Override public int compareTo(SyncOperation b){int c=Long.compare(logicalCounter,b.logicalCounter);if(c==0)c=writerId.compareTo(b.writerId);if(c==0)c=Long.compare(sequence,b.sequence);return c;}
}
