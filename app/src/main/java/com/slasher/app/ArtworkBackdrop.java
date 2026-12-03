// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Sharp real artwork, bounded off the UI thread. Never blurs or enlarges source pixels. */
final class ArtworkBackdrop extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
    private final RectF target=new RectF();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> pending;
    private Bitmap source,prepared;
    private Shader shade,topShade;
    private volatile boolean released;
    private volatile int generation;
    ArtworkBackdrop(Context context){super(context);setFocusable(false);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void setArtwork(Bitmap bitmap){
        if(released||source==bitmap)return;source=bitmap;int token=++generation;if(pending!=null)pending.cancel(true);
        if(bitmap==null){prepared=null;invalidate();return;}
        pending=worker.submit(()->{
            Bitmap result;
            try{result=prepare(bitmap);}catch(RuntimeException unavailable){result=null;}
            if(released||token!=generation||Thread.currentThread().isInterrupted())return;
            final Bitmap ready=result;post(()->{if(released||token!=generation)return;prepared=ready;invalidate();});
        });
    }
    private static Bitmap prepare(Bitmap bitmap){
        if(bitmap.isRecycled())return null;
        int longest=Math.max(bitmap.getWidth(),bitmap.getHeight());if(longest<=1024)return bitmap;
        float scale=1024f/longest;return Bitmap.createScaledBitmap(bitmap,Math.max(1,Math.round(bitmap.getWidth()*scale)),Math.max(1,Math.round(bitmap.getHeight()*scale)),true);
    }
    @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){
        shade=new LinearGradient(0,0,0,Math.max(1,height),new int[]{0x12000000,0x26000000,0xd9000000,0xff090909},new float[]{0f,.42f,.73f,1f},Shader.TileMode.CLAMP);
        topShade=new LinearGradient(0,0,0,Math.max(1,height*.5f),new int[]{0xbb000000,0x55000000,Color.TRANSPARENT},new float[]{0f,.36f,1f},Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);canvas.drawColor(0xff171a1c);Bitmap image=prepared;
        if(image!=null&&!image.isRecycled()){float scale=Math.max(getWidth()/(float)image.getWidth(),getHeight()/(float)image.getHeight());float w=image.getWidth()*scale,h=image.getHeight()*scale;target.set((getWidth()-w)/2f,(getHeight()-h)/2f,(getWidth()+w)/2f,(getHeight()+h)/2f);paint.setShader(null);canvas.drawBitmap(image,null,target,paint);}
        paint.setShader(shade);canvas.drawRect(0,0,getWidth(),getHeight(),paint);paint.setShader(topShade);canvas.drawRect(0,0,getWidth(),getHeight(),paint);paint.setShader(null);
    }
    void release(){released=true;generation++;if(pending!=null)pending.cancel(true);worker.shutdownNow();source=null;prepared=null;invalidate();}
}
