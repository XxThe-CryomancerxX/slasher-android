import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import com.slasher.app.Mp3Converter;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Generates its own AAC/M4A fixture on Android, then exercises MediaCodec->LAME end to end. */
public final class AndroidMp3Smoke {
    private static void makeAac(File file) throws Exception {
        final int rate=44100,channels=2,totalFrames=rate*2;
        MediaFormat format=MediaFormat.createAudioFormat("audio/mp4a-latm",rate,channels);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE,128000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,16384);
        MediaCodec codec=MediaCodec.createEncoderByType("audio/mp4a-latm");
        MediaMuxer muxer=new MediaMuxer(file.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        boolean started=false,muxing=false,inputEnded=false,outputEnded=false;
        int track=-1,frames=0;
        try{
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();started=true;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            long deadline=System.nanoTime()+30_000_000_000L;
            while(!outputEnded){
                if(System.nanoTime()>deadline)throw new AssertionError("AAC encoder timeout");
                if(!inputEnded){
                    int index=codec.dequeueInputBuffer(10000);
                    if(index>=0){
                        ByteBuffer pcm=codec.getInputBuffer(index).order(ByteOrder.LITTLE_ENDIAN);pcm.clear();
                        if(frames==totalFrames){codec.queueInputBuffer(index,0,0,(long)frames*1_000_000/rate,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true;}
                        else{
                            int count=Math.min(totalFrames-frames,pcm.remaining()/(channels*2));
                            long at=(long)frames*1_000_000/rate;
                            for(int i=0;i<count;i++)for(int ch=0;ch<channels;ch++)pcm.putShort((short)(12000*Math.sin(2*Math.PI*(ch==0?440:660)*(frames+i)/rate)));
                            codec.queueInputBuffer(index,0,count*channels*2,at,0);frames+=count;
                        }
                    }
                }
                int index=codec.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=muxer.addTrack(codec.getOutputFormat());muxer.start();muxing=true;}
                else if(index>=0){
                    try{
                        if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                            if(!muxing)throw new AssertionError("AAC sample before format");
                            ByteBuffer sample=codec.getOutputBuffer(index);sample.position(info.offset);sample.limit(info.offset+info.size);muxer.writeSampleData(track,sample,info);
                        }
                        outputEnded=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    }finally{codec.releaseOutputBuffer(index,false);}
                }
            }
        }finally{
            if(started)codec.stop();codec.release();if(muxing)muxer.stop();muxer.release();
        }
    }
    public static void main(String[] args)throws Exception{
        File folder=new File(args[0]);folder.mkdirs();
        File input=new File(folder,"aac-roundtrip.m4a"),output=new File(folder,"aac-roundtrip.mp3");
        input.delete();output.delete();makeAac(input);
        if(input.length()<1000)throw new AssertionError("AAC fixture empty");
        Mp3Converter.convert(null,input,output,p->System.out.println("Conversion "+p+"%"));
        MediaExtractor extractor=new MediaExtractor();
        try{
            extractor.setDataSource(output.getAbsolutePath());
            if(extractor.getTrackCount()!=1)throw new AssertionError("Expected one MP3 track");
            MediaFormat decoded=extractor.getTrackFormat(0);
            if(!"audio/mpeg".equals(decoded.getString(MediaFormat.KEY_MIME)))throw new AssertionError(decoded.toString());
            if(decoded.getInteger(MediaFormat.KEY_SAMPLE_RATE)!=44100||decoded.getInteger(MediaFormat.KEY_CHANNEL_COUNT)!=2)throw new AssertionError(decoded.toString());
            if(decoded.getInteger(MediaFormat.KEY_BIT_RATE)!=320000)throw new AssertionError("Expected genuine 320 kbps MP3: "+decoded);
            System.out.println("PASS Android AAC/M4A -> decoded PCM -> real MP3: "+decoded+"; "+output.length()+" bytes");
        }finally{extractor.release();}
    }
}
