// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;
import android.content.Context;
import org.json.JSONObject;
/** Personal portable reader preferences. Read/write on a worker or the native bridge thread. */
public final class LyricsSettings {
 private final Context context;
 public LyricsSettings(Context context){this.context=context.getApplicationContext();}
 public float textScale(String scope){double value=Jsons.object(new OperationStore(context,scope).setting("setting:lyricsTextScale","{}")).optDouble("value",1);return Double.isFinite(value)?(float)Math.max(.8,Math.min(2,value)):1;}
 public boolean expanded(String scope){return Jsons.object(new OperationStore(context,scope).setting("setting:lyricsExpanded","{}")).optBoolean("value",false);}
 public void setTextScale(String scope,float scale){if(!Float.isFinite(scale)||scale<.8f||scale>2)throw new IllegalArgumentException("Escolha um tamanho entre 80% e 200%.");write(scope,"lyricsTextScale",scale);}
 public void setExpanded(String scope,boolean expanded){write(scope,"lyricsExpanded",expanded);}
 public JSONObject state(String scope){return Jsons.of("scope",scope,"textScale",textScale(scope),"expanded",expanded(scope));}
 private void write(String scope,String key,Object value){JSONObject answer=new LibraryStore(context,scope).mutate("setting",Jsons.of("key",key,"value",value));if(!answer.optBoolean("ok"))throw new IllegalStateException(answer.optString("error","Não foi possível salvar as preferências de leitura."));}
}
