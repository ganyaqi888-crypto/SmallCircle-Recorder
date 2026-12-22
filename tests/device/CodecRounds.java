import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
public final class CodecRounds {
    static final String MIME = MediaFormat.MIMETYPE_VIDEO_AVC;
    static void round(int w,int h,int frames, File f)throws Exception{
        MediaFormat fmt=MediaFormat.createVideoFormat(MIME,w,h);
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        fmt.setInteger(MediaFormat.KEY_BIT_RATE,Math.max(2000000,Math.min(w*h*4,10000000)));
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE,30);
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
        MediaCodec codec=MediaCodec.createEncoderByType(MIME);
        MediaMuxer out=null;
        long then=SystemClock.elapsedRealtime();
        int track=-1,submitted=0,received=0;
        try {
            codec.configure(fmt,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            out=new MediaMuxer(f.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            byte[] buf=new byte[w*h*3/2];
            Arrays.fill(buf,(byte)128);
            boolean done=false;
            while(!done) {
                if(SystemClock.elapsedRealtime()-then>30000)throw new IOException("timeout");
                int ix=submitted<=frames?codec.dequeueInputBuffer(1500):-1;
                if(ix>=0){
                    int size=0,flag=MediaCodec.BUFFER_FLAG_END_OF_STREAM;
                    if(submitted<frames){
                        Arrays.fill(buf,0,w*h,(byte)(56+submitted%128));
                        int x=(submitted*11)%(w-120),y=(submitted*24)%(h-120);
                        for(int j=-56;j<=56;j++){
                            int delta=(int)Math.sqrt(56*56-j*j),pos=(y+j+60)*w+x+60;
                            Arrays.fill(buf,pos-delta,pos+delta+1,(byte)230);
                        }
                        ByteBuffer input=codec.getInputBuffer(ix);input.clear();input.put(buf);
                        size=buf.length;flag=0;
                    }
                    codec.queueInputBuffer(ix,0,size,submitted*1000000L/30,flag);submitted++;
                }
                int oi=codec.dequeueOutputBuffer(info,1000);
                if(oi==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=out.addTrack(codec.getOutputFormat());out.start();}
                if(oi>=0){
                    if(info.size>0 && (info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        out.writeSampleData(track,codec.getOutputBuffer(oi),info);received++;
                    }
                    done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    codec.releaseOutputBuffer(oi,false);
                }
            }
            out.stop();codec.stop();
        }finally{codec.release();if(out!=null)out.release();}
        MediaExtractor check=new MediaExtractor();int samples=0;long last=-1;
        try(FileInputStream input=new FileInputStream(f)){
            check.setDataSource(input.getFD());check.selectTrack(0);
            while(check.getSampleTime()>=0){
                long t=check.getSampleTime();
                if(t<=last)throw new IOException("non-monotonic timestamp");
                last=t;samples++;check.advance();
            }
        }finally{check.release();}
        System.out.println(w+"x"+h+" frames="+frames+" encoded="+received+" verified="+samples+" lastUs="+last+" elapsedMs="+(SystemClock.elapsedRealtime()-then));
        if(samples!=frames||received!=frames)throw new IOException("frame count mismatch");
    }
    public static void main(String[] args){
        try {
            File tmp=File.createTempFile("smallcircle-bench-",".mp4",new File("/data/local/tmp"));
            try{
                for(int r=0;r<12;r++){
                    if(r%3==0)round(1080,2376,90,tmp);
                    if(r%3==1)round(720,1584,90,tmp);
                    if(r%3==2)round(480,1056,90,tmp);
                }
                round(1080,2376,900,tmp);
                System.out.println("PASS 13 rounds");
            }finally{tmp.delete();}
        }catch(Throwable e){e.printStackTrace(System.out);}
    }
}
