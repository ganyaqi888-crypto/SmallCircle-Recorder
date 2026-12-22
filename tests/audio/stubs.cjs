// Deterministic API doubles for local tests of the original RecorderAudio.java.
// The doubles don't implement Android's actual capture devices, codecs, or MP4.
module.exports = {
 'android.annotation.SuppressLint':'@interface SuppressLint {String value();}',
 'android.content.Context':'class Context {public java.io.File getCacheDir(){return new java.io.File(".");}}',
 'android.os.ParcelFileDescriptor':'class ParcelFileDescriptor {public java.io.FileDescriptor getFileDescriptor(){return null;}}',
 'android.os.Process':'class Process {public static final int THREAD_PRIORITY_AUDIO=1;public static int myUid(){return 44;} public static void setThreadPriority(int value){}}',
 'android.util.Log':'class Log {public static int w(String tag,String msg,Throwable e){return 0;} public static int w(String tag,String msg){return 0;}}',
 'android.media.projection.MediaProjection':'class MediaProjection {}',
 'android.media.AudioAttributes':'class AudioAttributes {public static final int USAGE_MEDIA=1,USAGE_GAME=2,USAGE_UNKNOWN=3;}',
 'android.media.AudioFormat':`class AudioFormat {
 public static final int CHANNEL_IN_MONO=1, ENCODING_PCM_16BIT=2;
 public static class Builder {
 public Builder setSampleRate(int r){assert r==48000;return this;}
 public Builder setChannelMask(int m){return this;}
 public Builder setEncoding(int m){return this;}
 public AudioFormat build(){return new AudioFormat();}
 }}`,
 'android.media.AudioPlaybackCaptureConfiguration':`class AudioPlaybackCaptureConfiguration {
 public static class Builder {
 int matched,exclude;
 public Builder(android.media.projection.MediaProjection p){}
 public Builder addMatchingUsage(int x){matched+=x;return this;}
 public Builder excludeUid(int u){exclude=u;return this;}
 public AudioPlaybackCaptureConfiguration build(){assert matched==6&&exclude==44;return new AudioPlaybackCaptureConfiguration();}
 }}`,
 'android.media.AudioRecord':`class AudioRecord {
 public static final int STATE_INITIALIZED=1,RECORDSTATE_RECORDING=2,READ_NON_BLOCKING=3;
 public static volatile int opened,started;
 public static String mode="";
 boolean mic,active;
 public static class Builder {
 boolean mic;
 public Builder setAudioFormat(AudioFormat f){return this;}
 public Builder setBufferSizeInBytes(int s){return this;}
 public Builder setAudioSource(int value){mic=true;return this;}
 public Builder setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration c){return this;}
 public AudioRecord build(){
   if(mic&&mode.equals("initFail"))throw new SecurityException();
   AudioRecord r=new AudioRecord();r.mic=mic;opened++;return r;
 }
 }
 public static int getMinBufferSize(int rate,int channels,int enc){return 400;}
 public int getState(){return 1;}
 public int getRecordingState(){return active?2:0;}
 public void startRecording(){
  if(mode.equals("micFail")&&mic)throw new IllegalStateException();
  assert !active;started++;active=true;
 }
 public void stop(){assert active;active=false;started--;}
 public void release(){assert !active;opened--;}
 public int read(short[] buf,int offset,int len,int method){
   assert active&&method==READ_NON_BLOCKING;
   if(mode.equals("died")&&!mic)return -6;
   if(mode.equals("silent"))return 0;
   int n=mic?len:len/2;
   java.util.Arrays.fill(buf,offset,offset+n,(short)1200);
   return n;
 }
 }`,
 'android.media.MediaRecorder':'class MediaRecorder { public static class AudioSource {public static final int MIC=1;} }',
 'android.media.MediaCodecInfo':'class MediaCodecInfo { public static class CodecProfileLevel {public static final int AACObjectLC=2;} }',
 'android.media.MediaFormat':`class MediaFormat {
 public static final String KEY_MIME="mime", KEY_DURATION="duration", MIMETYPE_AUDIO_AAC="audio/mp4a-latm", KEY_ROTATION="rotation", KEY_BIT_RATE="br",KEY_AAC_PROFILE="profile",KEY_MAX_INPUT_SIZE="size";
 boolean video;
 public static MediaFormat createAudioFormat(String fmt,int rate,int channels){return new MediaFormat();}
 public void setInteger(String key,int value){}
 public String getString(String key){return video?"video/avc":"audio/mp4a-latm";}
 public int getInteger(String key,int def){return def;}
 public long getLong(String key,long def){return video?100000L:200000L;}
 }`,
 'android.media.MediaCodec':`class MediaCodec {
 public static final int CONFIGURE_FLAG_ENCODE=1,BUFFER_FLAG_END_OF_STREAM=4,BUFFER_FLAG_CODEC_CONFIG=2,BUFFER_FLAG_KEY_FRAME=1,INFO_TRY_AGAIN_LATER=-1,INFO_OUTPUT_FORMAT_CHANGED=-2;
 public static class BufferInfo{
 public int flags,size;public long presentationTimeUs;
 public void set(int off,int n,long pts,int flags){this.flags=flags;size=n;presentationTimeUs=pts;}
 }
 public static long samples;
 private BufferInfo pending;
 boolean changed;
 public static MediaCodec createEncoderByType(String type){samples=0;return new MediaCodec();}
 public void configure(MediaFormat f,Object a,Object b,int mode){}
 public void start(){}public void stop(){}public void release(){}
 public int dequeueInputBuffer(long timeout){if(AudioRecord.mode.equals("stall")){java.util.concurrent.locks.LockSupport.parkNanos(1000000);return -1;}return 0;}
 public ByteBuffer getInputBuffer(int i){return ByteBuffer.allocate(640);}
 public void queueInputBuffer(int i,int off,int n,long pts,int flags){
   pending=new BufferInfo();pending.set(0,n,pts,flags);samples+=n/2;
 }
 public int dequeueOutputBuffer(BufferInfo info,long delay){
   if(!changed){changed=true;return -2;}
   if(pending==null)return -1;
   info.set(0,pending.size,pending.presentationTimeUs,pending.flags);pending=null;return 0;
 }
 public MediaFormat getOutputFormat(){return new MediaFormat();}
 public ByteBuffer getOutputBuffer(int i){return ByteBuffer.allocate(640);}
 public void releaseOutputBuffer(int i,boolean render){}
 }`,
 'android.media.MediaMuxer':`class MediaMuxer {
 public static class OutputFormat {public static final int MUXER_OUTPUT_MPEG_4=1;}
 public static int videos,audios;
 private boolean mux;
 public MediaMuxer(String path,int fmt){}
 public MediaMuxer(java.io.FileDescriptor fd,int fmt){mux=true;videos=audios=0;}
 public void setOrientationHint(int rot){}
 public int addTrack(MediaFormat f){return f.video?0:1;}
 public void start(){} public void stop(){} public void release(){}
 public void writeSampleData(int track,ByteBuffer buf,MediaCodec.BufferInfo info){
   if(!mux)return;
   if(track==1){assert info.presentationTimeUs<100000;audios++;}else videos++;
 }
 }`,
 'android.media.MediaExtractor':`class MediaExtractor {
 MediaFormat f=new MediaFormat();int idx;
 public void setDataSource(String file){f.video=file.endsWith(".mp4");}
 public int getTrackCount(){return 1;}
 public MediaFormat getTrackFormat(int k){return f;}
 public void selectTrack(int i){}
 public int getSampleTrackIndex(){return idx<(f.video?3:10)?0:-1;}
 public long getSampleTime(){return idx*(f.video?33333:20000L)+3300;}
 public long getSampleSize(){return idx==0?400000:12;}
 public int readSampleData(ByteBuffer b,int offset){assert b.capacity()>=getSampleSize();return (int)getSampleSize();}
 public static final int SAMPLE_FLAG_SYNC=1;
 public int getSampleFlags(){return 1;}
 public boolean advance(){idx++;return getSampleTrackIndex()>=0;}
 public void release(){}
 }`,
}
