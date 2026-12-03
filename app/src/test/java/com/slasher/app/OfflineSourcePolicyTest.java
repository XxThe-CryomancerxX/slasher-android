package com.slasher.app;
import java.lang.reflect.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class OfflineSourcePolicyTest {
 private JSONObject choose(JSONArray formats)throws Exception{try{return (JSONObject)Class.forName("com.slasher.app.OfflineSourcePolicy").getMethod("choose",JSONObject.class).invoke(null,new JSONObject().put("formats",formats));}catch(ClassNotFoundException absent){throw new AssertionError("Offline MP3 source quality policy is missing",absent);}catch(InvocationTargetException failure){if(failure.getCause() instanceof Exception)throw (Exception)failure.getCause();throw failure;}}
 private JSONObject audio(String id,int source)throws Exception{return new JSONObject().put("id",id).put("mime","audio/mpeg").put("extension","mp3").put("conversion","mp3").put("bitrate",320).put("sourceBitrate",source).put("url","https://example.test/"+id);}
 @Test public void choosesSourceQualityInsteadOfTheOutputBitrateLabel()throws Exception{JSONArray formats=new JSONArray().put(new JSONObject().put("mime","video/mp4").put("bitrate",9000)).put(audio("low",128000)).put(audio("high",192000));assertEquals("high",choose(formats).getString("id"));}
 @Test public void preservesOriginalMp3WhenItIsTheStrongestSource()throws Exception{JSONObject original=new JSONObject().put("id","original").put("mime","audio/mpeg").put("extension","mp3").put("bitrate",320).put("url","https://example.test/original.mp3");JSONObject selected=choose(new JSONArray().put(audio("transcode",128000)).put(original));assertEquals("original",selected.getString("id"));assertFalse(selected.has("conversion"));}
 @Test public void unavailableAudioDoesNotSelectVideoInstead()throws Exception{try{choose(new JSONArray().put(new JSONObject().put("mime","video/mp4")));fail("No audio choice must remain an actionable failure");}catch(java.io.IOException expected){}}
}
