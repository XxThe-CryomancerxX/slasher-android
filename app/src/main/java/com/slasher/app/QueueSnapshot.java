// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import org.json.JSONObject;
/** Saved state is always paused; autoplay is a transient service/controller intent. */
public final class QueueSnapshot {
 public final String queueId,currentEntryId,currentTrackKey,repeatMode;public final long revision,positionMs;public final int globalIndex,total;public final float speed;public final boolean shuffle,wantsPlayback=false;
 QueueSnapshot(JSONObject row){queueId=row.optString("queueId");currentEntryId=row.optString("currentEntryId");currentTrackKey=row.optString("currentTrackKey");repeatMode=row.optString("repeatMode","off");revision=row.optLong("revision");positionMs=Math.max(0,row.optLong("positionMs"));globalIndex=Math.max(0,row.optInt("globalIndex"));total=Math.max(0,row.optInt("total"));speed=(float)row.optDouble("speed",1d);shuffle=row.optBoolean("shuffle");}
 public JSONObject json(){return Jsons.of("queueId",queueId,"currentEntryId",currentEntryId,"currentTrackKey",currentTrackKey,"repeatMode",repeatMode,"revision",revision,"positionMs",positionMs,"globalIndex",globalIndex,"total",total,"speed",speed,"shuffle",shuffle,"wantsPlayback",false);}
}
