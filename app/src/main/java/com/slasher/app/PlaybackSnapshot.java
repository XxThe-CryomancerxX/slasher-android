// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.graphics.Bitmap;
import org.json.*;
/** Immutable display snapshot of the scoped controller; queue entries remain bounded. */
public final class PlaybackSnapshot {
 public final PlaybackEngine engine;public final JSONArray queue;public final int[] order;public final int cursor;
 public final boolean repeat,shuffle,stopped,originForbidden;public final String title,artist,album,error,playbackUri;public final Bitmap artwork;
 public PlaybackSnapshot(PlaybackClient client,JSONObject state){engine=client.engine();queue=state.optJSONArray("queue")==null?new JSONArray():Jsons.array(state.optJSONArray("queue").toString());order=new int[queue.length()];int selected=0;for(int i=0;i<order.length;i++){order[i]=i;if(state.optString("currentEntryId").equals(queue.optJSONObject(i).optString("entryId")))selected=i;}cursor=selected;repeat=!"off".equals(state.optString("repeatMode","off"));shuffle=state.optBoolean("shuffle");stopped=state.optBoolean("stopped");originForbidden=state.optBoolean("originForbidden");title=state.optString("title","Música");artist=state.optString("artist");album=state.optString("album");error=state.optString("error").isEmpty()?null:state.optString("error");playbackUri=state.optString("playbackUri",state.optString("uri"));artwork=client.artwork();}
}
