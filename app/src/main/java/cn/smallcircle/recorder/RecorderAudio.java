package cn.smallcircle.recorder;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.TimeUnit;

/** One recording. The service owns video, projection and the final file descriptor. */
final class RecorderAudio {
    private static final String TAG = "RecorderAudio";
    private static final int RATE = 48000, BLOCK = 1024;
    private static final String AAC = MediaFormat.MIMETYPE_AUDIO_AAC;
    private static final int MP4 = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4;
    private final Context context;
    private final MediaProjection projection;
    private final boolean includeMic;
    private final Input playback = new Input(), microphone = new Input();
    private final PcmMixer mixer = new PcmMixer();
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private MediaCodec encoder;
    private MediaMuxer writer;
    private File temp;
    private int track = -1;
    private long packets, firstPts, lastPts = -1;
    private Thread thread;
    private volatile boolean usable, failed;
    private boolean finished;

    // Sessions are serial on the service. Only clock changes cross to the audio thread.
    private final Object clock = new Object();
    private boolean paused, stopping;
    private long activeNs, originNs, generation;

    RecorderAudio(Context context, MediaProjection projection, boolean includeMic) {
        this.context = context;
        this.projection = projection;
        this.includeMic = includeMic;
    }

    void prepare() throws IOException {
        try {
            playback.open(false);
            if (includeMic) microphone.open(true);
            if (playback.record == null || (includeMic && microphone.record == null))
                throw new IOException("Requested audio source unavailable");
            temp = File.createTempFile("circle-audio-", ".m4a", context.getCacheDir());
            writer = new MediaMuxer(temp.getAbsolutePath(), MP4);
            MediaFormat format = MediaFormat.createAudioFormat(AAC, RATE, 1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 96000);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096);
            encoder = MediaCodec.createEncoderByType(AAC);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
        } catch (RuntimeException | IOException e) {
            failed = true;
            close();
            throw new IOException("Cannot prepare playback audio", e);
        }
    }

    void start() throws IOException {
        if (finished || thread != null || encoder == null) throw new IOException("Audio not prepared");
        originNs = System.nanoTime();
        playback.begin();
        microphone.begin();
        if (noInputs()) {
            failed = true;
            throw new IOException("Cannot start audio capture");
        }
        Thread worker = new Thread(this::capture, "CircleAAC");
        try {
            worker.start();
            thread = worker;
        } catch (RuntimeException e) {
            failed = true;
            throw new IOException("Cannot start audio worker", e);
        }
    }

    void pause() {
        synchronized (clock) {
            if (!paused && !stopping && thread != null) {
                activeNs += System.nanoTime() - originNs;
                paused = true;
                clock.notifyAll();
            }
        }
    }

    void resume() {
        synchronized (clock) {
            if (paused && !stopping) {
                originNs = System.nanoTime();
                paused = false;
                generation++;
                clock.notifyAll();
            }
        }
    }

    void finish() {
        if (finished) return;
        finished = true;
        if (thread == null) {
            release();
            return;
        }
        synchronized (clock) {
            if (!paused) activeNs += System.nanoTime() - originNs;
            stopping = true;
            clock.notifyAll();
        }
        try {
            thread.join(3500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) {
            // Never stop/release a codec from a second thread inside a vendor call.
            failed = true;
            thread.interrupt();
        }
    }

    void close() {
        finish();
        if (temp != null && temp.exists() && !temp.delete()) Log.w(TAG, "Temporary audio cleanup failed");
    }

    String startWarning() {
        if (playback.lost) return "内部声音启动失败，正在仅录麦克风";
        if (microphone.lost) return "麦克风启动失败，正在仅录内部声音";
        return "";
    }

    String warning() {
        if (failed && !usable) return "声音录制异常，请检查视频声音";
        boolean p = mixer.heardPlayback, m = mixer.heardMic;
        if (!p && (!includeMic || !m)) return includeMic
                ? "未检测到内部声音或麦克风声音" : "未检测到内部声音，部分应用禁止内录";
        if (!p) return "未检测到内部声音，部分应用禁止内录";
        if (includeMic && !m) return "未检测到麦克风声音";
        if (failed || playback.lost || microphone.lost) return "部分声音录制中断，请回放检查";
        return "";
    }

    private boolean noInputs() { return playback.record == null && microphone.record == null; }

    private final class Input {
        AudioRecord record;
        boolean running;
        volatile boolean lost;
        final short[] pcm = new short[BLOCK];

        @SuppressLint("MissingPermission") // The activity requests RECORD_AUDIO before consent.
        void open(boolean mic) {
            try {
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                AudioFormat format = new AudioFormat.Builder().setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build();
                AudioRecord.Builder builder = new AudioRecord.Builder().setAudioFormat(format)
                        .setBufferSizeInBytes(Math.max(32768, min * 4));
                if (mic) builder.setAudioSource(MediaRecorder.AudioSource.MIC);
                else builder.setAudioPlaybackCaptureConfig(
                        new AudioPlaybackCaptureConfiguration.Builder(projection)
                                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                                .excludeUid(Process.myUid()).build());
                record = builder.build();
                if (record.getState() != AudioRecord.STATE_INITIALIZED) disable();
            } catch (RuntimeException e) {
                Log.w(TAG, "Audio input unavailable", e);
                disable();
            }
        }

        void begin() {
            if (record == null || running) return;
            try {
                record.startRecording();
                running = record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING;
                if (!running) disable();
            } catch (RuntimeException e) { disable(); }
        }

        void halt() {
            if (!running) return;
            running = false;
            try { record.stop(); }
            catch (RuntimeException e) { disable(); }
        }

        int read(int count) {
            if (!running) return 0;
            try {
                int n = record.read(pcm, 0, count, AudioRecord.READ_NON_BLOCKING);
                if (n >= 0) return n;
            } catch (RuntimeException e) { Log.w(TAG, "Audio input stopped", e); }
            disable();
            return 0;
        }

        void disable() { lost = true; dispose(); }

        void dispose() {
            if (record == null) return;
            if (running) safe(record::stop);
            running = false;
            safe(record::release);
            record = null;
        }
    }

    // Give both hardware FIFOs the same 60 ms of headroom. PTS follows active video
    // time, never a microphone read count. An empty input contributes zeroes only.
    private void capture() {
        long sent = 0, seen = 0;
        short[] block = new short[BLOCK];
        try {
            try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO); }
            catch (RuntimeException ignored) { }
            while (!Thread.interrupted()) {
                boolean frozen, done;
                long target, segment, start;
                synchronized (clock) {
                    frozen = paused || stopping;
                    done = stopping;
                    segment = generation;
                    start = frames(activeNs);
                    target = frozen ? start :
                            frames(activeNs + System.nanoTime() - originNs) - RATE * 60 / 1000;
                    if (segment == seen && !frozen && target - sent < BLOCK) {
                        clock.wait(6);
                        continue;
                    }
                }
                if (seen != segment) {
                    // Also handles pause+resume closer together than one read.
                    playback.halt();
                    microphone.halt();
                    seen = segment;
                    sent = Math.max(sent, start);
                    if (!frozen) {
                        playback.begin();
                        microphone.begin();
                    }
                    continue;
                }
                if (frozen && sent >= target) {
                    playback.halt();
                    microphone.halt();
                    if (done) break;
                    synchronized (clock) {
                        if (paused && !stopping) clock.wait();
                    }
                    continue;
                }
                if (noInputs()) { failed = true; break; }
                // A slow codec must not leave an unbounded backlog after stop.
                if (target - sent > RATE / 2) {
                    sent = target - RATE / 4;
                    failed = true;
                }
                int n = (int) Math.min(BLOCK, target - sent);
                if (n <= 0) continue;
                int p = playback.read(n), m = microphone.read(n);
                mixer.mix(playback.pcm, p, microphone.pcm, m, block, n);
                submit(block, n, sent);
                sent += n;
            }
            playback.halt();
            microphone.halt();
            submit(block, 0, sent);
        } catch (IOException | InterruptedException | RuntimeException e) {
            failed = true;
            Log.w(TAG, "Audio capture interrupted", e);
        } finally {
            release();
        }
    }

    private static long frames(long ns) { return ns / 1000 * RATE / 1000000; }

    private void submit(short[] pcm, int count, long frame) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1100);
        boolean eos = count == 0;
        int offset = 0;
        do {
            checkDeadline(deadline);
            int index = encoder.dequeueInputBuffer(5000);
            if (index >= 0) {
                ByteBuffer input = encoder.getInputBuffer(index);
                if (input == null || input.capacity() < 2) throw new IOException("Missing AAC input");
                input.clear();
                int n = Math.min(count - offset, input.remaining() / 2);
                input.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, offset, n);
                encoder.queueInputBuffer(index, 0, n * 2, (frame + offset) * 1000000L / RATE,
                        eos ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                offset += n;
            }
            drain(eos && index >= 0, deadline);
            if (index >= 0 && offset == count) return;
        } while (true);
    }

    private static void checkDeadline(long deadline) throws IOException {
        if (Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0)
            throw new IOException("Audio codec timeout");
    }

    private void drain(boolean flush, long deadline) throws IOException {
        while (true) {
            checkDeadline(deadline);
            int index = encoder.dequeueOutputBuffer(info, flush ? 5000 : 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!flush) return;
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = writer.addTrack(encoder.getOutputFormat());
                writer.start();
            } else if (index >= 0) {
                boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                try {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ByteBuffer data = encoder.getOutputBuffer(index);
                        if (data == null || track < 0) throw new IOException("Missing AAC output");
                        if (packets == 0) firstPts = info.presentationTimeUs;
                        info.presentationTimeUs = Math.max(lastPts + 1, info.presentationTimeUs - firstPts);
                        lastPts = info.presentationTimeUs;
                        info.flags = 0;
                        writer.writeSampleData(track, data, info);
                        packets++;
                    }
                } finally { encoder.releaseOutputBuffer(index, false); }
                if (end) return;
            }
        }
    }

    private void release() {
        playback.dispose();
        microphone.dispose();
        if (encoder != null) {
            safe(encoder::stop);
            safe(encoder::release);
        }
        if (writer != null) {
            if (track >= 0) {
                try {
                    writer.stop();
                    usable = packets > 0;
                } catch (RuntimeException e) { failed = true; }
            }
            safe(writer::release);
        }
    }

    private static void safe(Runnable action) {
        try { action.run(); } catch (RuntimeException e) { Log.w(TAG, "Audio cleanup failed", e); }
    }

    boolean mux(File videoFile, ParcelFileDescriptor output) throws IOException {
        finish();
        if (!usable || thread == null || thread.isAlive() || temp == null || !temp.isFile()) return false;
        MediaExtractor v = new MediaExtractor(), a = new MediaExtractor();
        MediaMuxer target = null;
        try {
            MediaFormat vf = select(v, videoFile, "video/");
            MediaFormat af = select(a, temp, "audio/");
            if (vf == null || af == null) return false;
            long v0 = v.getSampleTime(), a0 = a.getSampleTime();
            long duration = vf.getLong(MediaFormat.KEY_DURATION, 0);
            target = new MediaMuxer(output.getFileDescriptor(), MP4);
            int rotation = vf.getInteger(MediaFormat.KEY_ROTATION, 0);
            if (rotation != 0) target.setOrientationHint(rotation);
            int vi = target.addTrack(vf), ai = target.addTrack(af);
            target.start();
            MediaCodec.BufferInfo sample = new MediaCodec.BufferInfo();
            ByteBuffer buf = ByteBuffer.allocateDirect(256 * 1024);
            long lastVideo = 0;
            boolean wroteAudio = false;
            while (true) {
                boolean hasVideo = v.getSampleTrackIndex() >= 0;
                long vt = hasVideo ? Math.max(0, v.getSampleTime() - v0) : Long.MAX_VALUE;
                long at = Math.max(0, a.getSampleTime() - a0);
                boolean hasAudio = a.getSampleTrackIndex() >= 0 &&
                        (duration > 0 ? at < duration : hasVideo || at < lastVideo + 33333);
                if (!hasVideo && !hasAudio) break;
                boolean audio = hasAudio && at < vt;
                MediaExtractor reader = audio ? a : v;
                long size = reader.getSampleSize();
                if (size <= 0 || size > 32 * 1024 * 1024) throw new IOException("Unexpected MP4 sample");
                if (size > buf.capacity()) buf = ByteBuffer.allocateDirect(Integer.highestOneBit((int) size - 1) * 2);
                buf.clear();
                int bytes = reader.readSampleData(buf, 0);
                if (bytes != size) throw new IOException("Truncated MP4 sample");
                int flags = (reader.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                sample.set(0, bytes, audio ? at : vt, flags);
                target.writeSampleData(audio ? ai : vi, buf, sample);
                if (audio) wroteAudio = true;
                else lastVideo = Math.max(lastVideo, vt);
                reader.advance();
            }
            target.stop();
            return wroteAudio;
        } catch (RuntimeException e) {
            throw new IOException("Audio/video mux failed", e);
        } finally {
            if (target != null) safe(target::release);
            safe(v::release);
            safe(a::release);
        }
    }

    private static MediaFormat select(MediaExtractor source, File file, String prefix) throws IOException {
        source.setDataSource(file.getAbsolutePath());
        for (int i = 0; i < source.getTrackCount(); i++) {
            MediaFormat format = source.getTrackFormat(i);
            String type = format.getString(MediaFormat.KEY_MIME);
            if (type != null && type.startsWith(prefix)) {
                source.selectTrack(i);
                return source.getSampleSize() > 0 ? format : null;
            }
        }
        return null;
    }
}
