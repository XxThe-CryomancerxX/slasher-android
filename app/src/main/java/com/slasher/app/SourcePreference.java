// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import android.net.Uri;
import org.json.JSONObject;
/** Device variants are revalidated on a worker; handoff keeps the logical recording and play intent. */
public final class SourcePreference {
 private final MediaFileStore files;private final PlaybackEngine engine;
 public SourcePreference(Context context,PlaybackEngine engine){files=new MediaFileStore(context);this.engine=engine;}
 public JSONObject handoff(String trackKey){JSONObject local=files.preferred(trackKey);if(local==null)return null;engine.handoffLocal(trackKey,Uri.parse(local.optString("uri")));return local;}
}
