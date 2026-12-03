package com.slasher.app;
import java.io.IOException;
import org.json.*;
/** Reuse the resolver's real MP3 choices. Output bitrate never stands in for source quality. */
public final class OfflineSourcePolicy {
 private OfflineSourcePolicy(){}
 public static JSONObject choose(JSONObject resolved)throws IOException{JSONArray formats=resolved.optJSONArray("formats");JSONObject best=null;long score=-1;if(formats!=null)for(int i=0;i<formats.length();i++){JSONObject candidate=formats.optJSONObject(i);if(candidate==null||!"audio/mpeg".equals(candidate.optString("mime"))||!"mp3".equals(candidate.optString("extension")))continue;long quality=candidate.optLong("sourceBitrate");if(quality<=0&&!"mp3".equals(candidate.optString("conversion")))quality=Math.max(0,candidate.optLong("bitrate"))*1000;if(best==null||quality>score||(quality==score&&candidate.optString("conversion").isEmpty())){best=candidate;score=quality;}}if(best==null)throw new IOException("Esta música não oferece uma origem MP3 compatível. As outras músicas continuarão na fila.");return Jsons.copy(best);}
}
