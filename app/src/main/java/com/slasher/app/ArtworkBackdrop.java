// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;

import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Low resolution album color and texture, blurred off the UI thread. */
final class ArtworkBackdrop extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
    private final RectF target=new RectF();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> pending;
    private Bitmap source,prepared;
    private Shader shade;
    private final boolean dark;
    private volatile boolean released;
    private volatile int generation;
    ArtworkBackdrop(Context context,boolean dark){super(context);this.dark=dark;setFocusable(false);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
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
        // Three small box passes approximate a Gaussian and also work before Android 12.
        final int size=160;
        Bitmap thumbnail=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(thumbnail);
        canvas.drawColor(0xff202020);
        float scale=Math.max(size/(float)bitmap.getWidth(),size/(float)bitmap.getHeight());
        float width=bitmap.getWidth()*scale,height=bitmap.getHeight()*scale;
        canvas.drawBitmap(bitmap,null,new RectF((size-width)/2,(size-height)/2,
                (size+width)/2,(size+height)/2),new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] pixels=new int[size*size];
        int[] scratch=new int[pixels.length];
        thumbnail.getPixels(pixels,0,size,0,0,size,size);
        for(int pass=0;pass<3;pass++){
            blur(pixels,scratch,size,3,false);
            blur(scratch,pixels,size,3,true);
        }
        // Lift shadow detail on very dark covers without clipping the highlights.
        for(int i=0;i<pixels.length;i++){
            int c=pixels[i];
            pixels[i]=0xff000000 | (lift((c>>>16)&255)<<16) | (lift((c>>>8)&255)<<8) | lift(c&255);
        }
        thumbnail.setPixels(pixels,0,size,0,0,size,size);
        return thumbnail;
    }

    private static int lift(int channel){
        return channel + channel*(255-channel)/320;
    }

    static void blur(int[] input,int[] output,int size,int radius,boolean vertical){
        int samples=2*radius+1;
        int stride=vertical?size:1;
        for(int row=0;row<size;row++){
            int base=vertical?row:row*size;
            int red=0,green=0,blue=0;
            for(int offset=-radius;offset<=radius;offset++){
                int color=input[base+Math.max(0,offset)*stride];
                red+=(color>>>16)&255;green+=(color>>>8)&255;blue+=color&255;
            }
            for(int i=0;i<size;i++){
                output[base+i*stride]=0xff000000|(red/samples<<16)|(green/samples<<8)|blue/samples;
                int leaving=input[base+Math.max(0,i-radius)*stride];
                int entering=input[base+Math.min(size-1,i+radius+1)*stride];
                red+=((entering>>>16)&255)-((leaving>>>16)&255);
                green+=((entering>>>8)&255)-((leaving>>>8)&255);
                blue+=(entering&255)-(leaving&255);
            }
        }
    }

    @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){
        int[] tint=dark?new int[]{0x72080808,0x26080808,0x55080808,0x91080808}
                :new int[]{0x99f6f6f6,0x50f6f6f6,0x80f6f6f6,0xb0f6f6f6};
        shade=new LinearGradient(0,0,0,Math.max(1,height),tint,
                new float[]{0f,.34f,.76f,1f},Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);Bitmap image=prepared;
        if(image==null||image.isRecycled())return;
        float scale=Math.max(getWidth()/(float)image.getWidth(),getHeight()/(float)image.getHeight());float w=image.getWidth()*scale,h=image.getHeight()*scale;target.set((getWidth()-w)/2f,(getHeight()-h)/2f,(getWidth()+w)/2f,(getHeight()+h)/2f);paint.setShader(null);canvas.drawBitmap(image,null,target,paint);
        paint.setShader(shade);canvas.drawRect(0,0,getWidth(),getHeight(),paint);paint.setShader(null);
    }
    void release(){released=true;generation++;if(pending!=null)pending.cancel(true);worker.shutdownNow();source=null;prepared=null;invalidate();}
}
