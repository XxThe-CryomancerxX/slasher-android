import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaExtractor;
import android.media.Image;
import com.slasher.app.Mp4Muxer;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Generated moving colour bars and sine audio; contains no third-party media. */
public final class AndroidPlayerFixtures {
    private static final int WIDTH=320,HEIGHT=180,FPS=24,RATE=44100;
    private static int seconds=60;
    public static void main(String[] args)throws Exception{
        File directory=new File(args[0]);directory.mkdirs();
        if(args.length>1)seconds=Integer.parseInt(args[1]);
        if(seconds<20||seconds>180)throw new IllegalArgumentException("Duration must be20–180seconds");
        File video=new File(directory,"video-only.mp4"),audio=new File(directory,"audio.m4a"),output=new File(directory,"player-video.mp4");
        encode(video,true);encode(audio,false);output.delete();Mp4Muxer.mux(video,audio,output,p->{});
        MediaExtractor extractor=new MediaExtractor();
        try{extractor.setDataSource(output.getPath());if(extractor.getTrackCount()!=2)throw new AssertionError("Two tracks required");
            for(int i=0;i<extractor.getTrackCount();i++){MediaFormat format=extractor.getTrackFormat(i);long duration=format.getLong(MediaFormat.KEY_DURATION);if(duration<(seconds-1)*1_000_000L)throw new AssertionError("Fixture too short");System.out.println(format);}
        }finally{extractor.release();}
        System.out.println("PASS generated "+seconds+"s MP4 AVC+AAC "+WIDTH+"x"+HEIGHT+" "+FPS+"fps "+output.length()+"bytes");
    }
    private static void encode(File file,boolean video)throws Exception{
        file.delete();String mime=video?"video/avc":"audio/mp4a-latm";
        MediaFormat format=video?MediaFormat.createVideoFormat(mime,WIDTH,HEIGHT):MediaFormat.createAudioFormat(mime,RATE,2);
        format.setInteger(MediaFormat.KEY_BIT_RATE,video?600_000:128_000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,video?WIDTH*HEIGHT*3/2:16384);
        if(video){format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);format.setInteger(MediaFormat.KEY_FRAME_RATE,FPS);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);}
        else format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        MediaCodec codec=MediaCodec.createEncoderByType(mime);MediaMuxer muxer=new MediaMuxer(file.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        boolean started=false,inputEnd=false,done=false;int track=-1,frames=0;long samples=0,last=System.nanoTime();
        try{codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(!done){boolean advanced=false;
                if(!inputEnd){int index=codec.dequeueInputBuffer(10000);if(index>=0){long pts=video?frames*1_000_000L/FPS:samples*1_000_000L/RATE;
                    if(video?frames>=seconds*FPS:samples>=(long)RATE*seconds){codec.queueInputBuffer(index,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}
                    else if(video){Image image=codec.getInputImage(index);if(image==null)throw new IOException("YUV input unavailable");Image.Plane[] planes=image.getPlanes();
                        for(int plane=0;plane<planes.length;plane++){int width=plane==0?WIDTH:WIDTH/2,height=plane==0?HEIGHT:HEIGHT/2;ByteBuffer buffer=planes[plane].getBuffer();int stride=planes[plane].getRowStride(),pixel=planes[plane].getPixelStride();
                            for(int y=0;y<height;y++)for(int x=0;x<width;x++){int value=plane==0?40+((x+frames*3)/40%4)*40:plane==1?90+(frames/FPS%3)*20:165;buffer.put(y*stride+x*pixel,(byte)value);}}
                        codec.queueInputBuffer(index,0,WIDTH*HEIGHT*3/2,pts,0);frames++;
                    }else{ByteBuffer buffer=codec.getInputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);buffer.clear();int count=(int)Math.min(Math.min(1024,buffer.remaining()/4),(long)RATE*seconds-samples);
                        for(int n=0;n<count;n++){short value=(short)(5000*Math.sin(2*Math.PI*440*(samples+n)/RATE));buffer.putShort(value);buffer.putShort(value);}codec.queueInputBuffer(index,0,count*4,pts,0);samples+=count;}
                    advanced=true;}}
                int index=codec.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=muxer.addTrack(codec.getOutputFormat());muxer.start();started=true;advanced=true;}
                else if(index>=0){if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){if(!started)throw new IOException("Encoder format missing");ByteBuffer buffer=codec.getOutputBuffer(index);buffer.position(info.offset);buffer.limit(info.offset+info.size);muxer.writeSampleData(track,buffer,info);}done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(index,false);advanced=true;}
                if(advanced)last=System.nanoTime();else if(System.nanoTime()-last>30_000_000_000L)throw new IOException("Fixture encoder stalled");
            }
        }finally{try{codec.stop();}catch(Exception ignored){}codec.release();if(started)muxer.stop();muxer.release();}
    }
}
