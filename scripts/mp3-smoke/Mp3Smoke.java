import com.slasher.app.Mp3Converter;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Generated PCM fixtures, using the same public converter API as the Android pipeline. */
public final class Mp3Smoke {
    private static void wave(File file, int sampleRate, int channels, int sampleFormat) throws Exception {
        int frames = sampleRate * 2;
        boolean floating = sampleFormat == 1;
        int bytes = floating ? 4 : sampleFormat == 0 ? 2 : sampleFormat / 8;
        ByteBuffer buffer = ByteBuffer.allocate(44 + frames * channels * bytes).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(new byte[]{'R','I','F','F'}).putInt(buffer.capacity()-8).put(new byte[]{'W','A','V','E'});
        buffer.put(new byte[]{'f','m','t',' '}).putInt(16).putShort((short)(floating?3:1)).putShort((short)channels);
        buffer.putInt(sampleRate).putInt(sampleRate*channels*bytes).putShort((short)(channels*bytes)).putShort((short)(bytes*8));
        buffer.put(new byte[]{'d','a','t','a'}).putInt(frames*channels*bytes);
        for(int i=0;i<frames;i++)for(int ch=0;ch<channels;ch++){
            double value=.4*Math.sin(2*Math.PI*(ch==0?440:660)*i/sampleRate);
            if(floating)buffer.putFloat((float)value);
            else if(bytes==2)buffer.putShort((short)(value*32767));
            else if(bytes==3){int sample=(int)(value*8388607);buffer.put((byte)sample).put((byte)(sample>>8)).put((byte)(sample>>16));}
            else buffer.putInt((int)(value*Integer.MAX_VALUE));
        }
        Files.write(file.toPath(),buffer.array());
    }
    public static void main(String[] args)throws Exception{
        File folder=new File(args[0]);folder.mkdirs();
        for(int[] test:new int[][]{{16000,1,0},{44100,2,0},{48000,2,0},{48000,1,1},{44100,2,24},{48000,1,32}}){
            String id="pcm-"+test[0]+"-"+test[1]+"-"+test[2];
            File input=new File(folder,id+".wav"),output=new File(folder,id+".mp3");output.delete();
            wave(input,test[0],test[1],test[2]);List<Integer> progress=new ArrayList<>();
            Mp3Converter.convert(null,input,output,p->{if(!progress.isEmpty()&&p<progress.get(progress.size()-1))throw new AssertionError("Nonmonotonic progress");progress.add(p);});
            if(progress.get(0)!=0||progress.get(progress.size()-1)!=100)throw new AssertionError("Progress endpoints");
            if(!output.isFile()||output.length()<1000)throw new AssertionError("MP3 output missing");
            System.out.println("PASS "+id+" "+output.length()+" bytes");
        }
        File input=new File(folder,"pcm-44100-2-0.wav");
        File canceled=new File(folder,"canceled.mp3");canceled.delete();
        Thread.currentThread().interrupt();
        try{Mp3Converter.convert(null,input,canceled,null);throw new AssertionError("Cancellation ignored");}
        catch(java.io.InterruptedIOException expected){}finally{Thread.interrupted();}
        if(canceled.exists())throw new AssertionError("Canceled output was retained");
        System.out.println("PASS cancellation removes incomplete output");
        File midCancel=new File(folder,"cancel-in-progress.mp3");midCancel.delete();
        try{Mp3Converter.convert(null,input,midCancel,p->{if(p>=10)Thread.currentThread().interrupt();});throw new AssertionError("In-progress cancellation ignored");}
        catch(java.io.InterruptedIOException expected){}finally{Thread.interrupted();}
        if(midCancel.exists()||!input.isFile())throw new AssertionError("Mid-conversion cleanup failed");
        System.out.println("PASS in-progress cancellation removes output and retains input");
        byte[] damaged=Files.readAllBytes(input.toPath());
        ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN).putInt(40,damaged.length-45);
        File partial=new File(folder,"partial-frame.wav"),partialOutput=new File(folder,"partial-frame.mp3");partialOutput.delete();Files.write(partial.toPath(),damaged);
        try{Mp3Converter.convert(null,partial,partialOutput,null);throw new AssertionError("Incomplete PCM frame accepted");}catch(java.io.IOException expected){}
        if(partialOutput.exists()||!partial.isFile())throw new AssertionError("Partial-frame cleanup failed");
        System.out.println("PASS malformed PCM frame rejects and removes incomplete MP3");
        byte[] before=Files.readAllBytes(input.toPath());
        try{Mp3Converter.convert(null,input,input,null);throw new AssertionError("Same-file conversion allowed");}catch(java.io.IOException expected){}
        if(!java.util.Arrays.equals(before,Files.readAllBytes(input.toPath())))throw new AssertionError("Input changed");
        System.out.println("PASS input/output separation preserves input");
        File existing=new File(folder,"existing.mp3");Files.write(existing.toPath(),new byte[]{1,2,3});
        try{Mp3Converter.convert(null,input,existing,null);throw new AssertionError("Existing output overwritten");}catch(java.io.IOException expected){}
        if(!java.util.Arrays.equals(new byte[]{1,2,3},Files.readAllBytes(existing.toPath())))throw new AssertionError("Existing output changed");
        System.out.println("PASS existing nonempty output preserved");
    }
}
