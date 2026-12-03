import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.Image;
import com.slasher.app.Mp4Muxer;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.CancellationException;

/** Generated test audio/video only. Run with app_process on the disposable QA emulator. */
public final class AndroidMp4Smoke {
    static final int WIDTH=1920, HEIGHT=1080, FPS=60, FRAMES=60, RATE=44100;
    static int checks;
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);checks++;}

    public static void main(String[] args)throws Exception{
        File dir=new File(args[0]);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Fixture directory");
        File video=new File(dir,"video.mp4"),audio=new File(dir,"audio.m4a"),output=new File(dir,"merged.mp4");
        if(args.length>1&&args[1].equals("--inspect-only")){inspect(video,audio,new File(args[2]));return;}
        encode(video,true);encode(audio,false);
        if(args.length>1&&args[1].equals("--generate-only")){System.out.println("Generated 1080p60 AVC and AAC fixtures");return;}
        output.delete();int[] previous={-1};
        Mp4Muxer.mux(video,audio,output,p->{check(p>=previous[0]&&p>=0&&p<=100,"Monotonic merge progress");previous[0]=p;});
        check(previous[0]==100,"Final progress");
        inspect(video,audio,output);
        File canceled=new File(dir,"canceled.mp4");canceled.delete();
        Thread.currentThread().interrupt();boolean interrupted=false;
        try{Mp4Muxer.mux(video,audio,canceled,p->{});}catch(Exception expected){interrupted=true;}finally{Thread.interrupted();}
        check(interrupted&&!canceled.exists(),"Pre-interrupted merge cannot publish output");
        boolean stopped=false;
        try{Mp4Muxer.mux(video,audio,canceled,p->{if(p>0)throw new CancellationException();});}catch(Exception expected){stopped=true;}
        check(stopped&&!canceled.exists(),"Cancellation removes incomplete output");
        check(video.isFile()&&audio.isFile(),"Sources preserved");
        System.out.println("PASS "+checks+" MP4 mux checks; 1920x1080, 60fps, AVC+AAC; compressed samples and timestamps preserved exactly");
    }

    static void encode(File file,boolean video)throws Exception{
        file.delete();String mime=video?"video/avc":"audio/mp4a-latm";
        MediaFormat format=video?MediaFormat.createVideoFormat(mime,WIDTH,HEIGHT):MediaFormat.createAudioFormat(mime,RATE,2);
        format.setInteger(MediaFormat.KEY_BIT_RATE,video?6_000_000:192_000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,video?WIDTH*HEIGHT*3/2:16384);
        if(video){format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);format.setInteger(MediaFormat.KEY_FRAME_RATE,FPS);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);}
        else format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        MediaCodec codec=MediaCodec.createEncoderByType(mime);
        MediaMuxer muxer=new MediaMuxer(file.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        boolean started=false;int track=-1,frames=0;long samples=0;boolean inputEnd=false,done=false;long last=System.nanoTime();
        try{
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            while(!done){
                boolean advanced=false;
                if(!inputEnd){int index=codec.dequeueInputBuffer(10000);if(index>=0){
                    long pts=video?frames*1_000_000L/FPS:samples*1_000_000L/RATE;
                    if(video?frames>=FRAMES:samples>=RATE){codec.queueInputBuffer(index,0,0,pts,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}
                    else if(video){
                        Image image=codec.getInputImage(index);if(image==null)throw new IOException("Encoder has no YUV input image");
                        Image.Plane[] planes=image.getPlanes();
                        for(int plane=0;plane<planes.length;plane++){
                            int width=plane==0?WIDTH:WIDTH/2,height=plane==0?HEIGHT:HEIGHT/2;
                            ByteBuffer buffer=planes[plane].getBuffer();int row=planes[plane].getRowStride(),pixel=planes[plane].getPixelStride();
                            byte value=(byte)(plane==0?32+(frames*3)%180:plane==1?96:160);
                            for(int y=0;y<height;y++)for(int x=0;x<width;x++)buffer.put(y*row+x*pixel,value);
                        }
                        codec.queueInputBuffer(index,0,WIDTH*HEIGHT*3/2,pts,0);frames++;
                    }else{
                        ByteBuffer buffer=codec.getInputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);buffer.clear();
                        int count=(int)Math.min(Math.min(1024,buffer.remaining()/4),RATE-samples);
                        for(int n=0;n<count;n++){short value=(short)(9000*Math.sin(2*Math.PI*440*(samples+n)/RATE));buffer.putShort(value);buffer.putShort(value);}
                        codec.queueInputBuffer(index,0,count*4,pts,0);samples+=count;
                    }
                    advanced=true;
                }}
                int index=codec.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=muxer.addTrack(codec.getOutputFormat());muxer.start();started=true;advanced=true;}
                else if(index>=0){
                    if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){if(!started)throw new IOException("Encoder output format missing");ByteBuffer buffer=codec.getOutputBuffer(index);buffer.position(info.offset);buffer.limit(info.offset+info.size);muxer.writeSampleData(track,buffer,info);}
                    done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(index,false);advanced=true;
                }
                if(advanced)last=System.nanoTime();else if(System.nanoTime()-last>30_000_000_000L)throw new IOException("Fixture encoder stalled");
            }
        }finally{try{codec.stop();}catch(Exception ignored){}codec.release();if(started)muxer.stop();muxer.release();}
    }

    static final class Track{
        MediaFormat format;byte[] digest;int samples;long first=-1,last;
    }
    static Track read(File file,String prefix)throws Exception{
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(file.getPath());int index=-1;
            for(int i=0;i<extractor.getTrackCount();i++)if(extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith(prefix)){index=i;break;}
            if(index<0)throw new IOException("Missing "+prefix+" track in "+file);
            Track track=new Track();track.format=extractor.getTrackFormat(index);extractor.selectTrack(index);
            MessageDigest digest=MessageDigest.getInstance("SHA-256");ByteBuffer buffer=ByteBuffer.allocate(8*1024*1024);
            while(true){buffer.clear();int size=extractor.readSampleData(buffer,0);if(size<0)break;byte[] bytes=new byte[size];buffer.position(0);buffer.get(bytes);digest.update(bytes);long pts=extractor.getSampleTime();digest.update(ByteBuffer.allocate(8).putLong(pts).array());if(track.first<0)track.first=pts;track.last=pts;track.samples++;extractor.advance();}
            track.digest=digest.digest();return track;
        }finally{extractor.release();}
    }
    public static void inspect(File video,File audio,File output)throws Exception{
        Track sourceVideo=read(video,"video/"),sourceAudio=read(audio,"audio/"),v=read(output,"video/"),a=read(output,"audio/");
        check(v.format.getInteger(MediaFormat.KEY_WIDTH)==WIDTH&&v.format.getInteger(MediaFormat.KEY_HEIGHT)==HEIGHT,"1080p preserved");
        check(v.samples==FRAMES&&sourceVideo.samples==FRAMES,"All 60 frames preserved");
        double fps=(v.samples-1)*1_000_000.0/(v.last-v.first);check(Math.abs(fps-FPS)<.1,"Actual sample timing is 60fps");
        check(Arrays.equals(sourceVideo.digest,v.digest),"Video compressed samples and timestamps identical");
        check(Arrays.equals(sourceAudio.digest,a.digest)&&a.samples>0,"AAC compressed samples and timestamps identical");
        System.out.println("MP4: width="+WIDTH+" height="+HEIGHT+" fps="+fps+" videoSamples="+v.samples+" audioSamples="+a.samples+" bytes="+output.length());
    }
}
