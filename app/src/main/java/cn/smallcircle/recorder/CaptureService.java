package cn.smallcircle.recorder;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Size;
import android.view.Display;
import android.view.Surface;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** One explicit consent, one projection, one virtual display, one local MP4. */
public final class CaptureService extends Service {
    static final String STOP = "cn.smallcircle.recorder.STOP";
    static final String TOGGLE = "cn.smallcircle.recorder.TOGGLE";
    static volatile boolean active, paused, recording;
    static volatile int cameraMode, soundMode;
    static volatile int beauty;
    static volatile int[] windowSizes = {22, 22};
    static volatile float[] lensZoom = {1f,1f};
    // The activity and camera overlays run on the same main looper. Do not queue
    // a service restart for every SeekBar change or keep a stopped service alive.
    private static java.lang.ref.WeakReference<CameraGroup> currentGroup =
            new java.lang.ref.WeakReference<>(null);
    static void updateZoom(float[] values) {
        CameraGroup current = currentGroup.get();
        if (current == null || !recording) return;
        lensZoom = values.clone();
        current.setZoomRatios(lensZoom);
    }
    static void updateWindows(int size) {
        CameraGroup current = currentGroup.get();
        if (current != null && recording) current.setSizePreset(size);
    }
    static void updateBeauty(int amount) {
        CameraGroup current = currentGroup.get();
        if (current == null || !recording || (cameraMode & 1) == 0) return;
        beauty = Math.max(0, Math.min(100, amount));
        current.setBeauty(beauty);
    }
    static volatile String lastMessage = "";
    static volatile Uri lastUri;
    private static long accrued, runningFrom = -1;

    static synchronized long elapsedMs() {
        return accrued + (runningFrom < 0 ? 0 : Math.max(0, SystemClock.elapsedRealtime() - runningFrom));
    }

    private static synchronized void timer(long at, boolean run, boolean reset) {
        if (reset) accrued = 0;
        else if (runningFrom >= 0) accrued += Math.max(0, at - runningFrom);
        runningFrom = run ? at : -1;
    }

    private static final String TAG = "CaptureService";
    static final String CHANNEL = "recording";
    private static final int NOTIFICATION = 10;
    private static final int FPS = 30;

    // State, notifications, and the camera window live on the main looper.
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("MP4");
    private final long session = SystemClock.elapsedRealtimeNanos();
    private Handler worker;
    private boolean owner, destroyed, registered, togglePending;
    private volatile boolean ending;
    private CameraGroup group;
    private MediaProjection projection;
    private final DisplayMetrics metrics = new DisplayMetrics();
    private final Runnable timeout = () -> finish("录屏启动超时，请检查摄像头和录屏授权");
    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() { finish(null, true); }
    };
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) finish(null);
        }
    };

    // All media I/O and encoder state changes run serially on the MP4 thread.
    private MediaRecorder recorder;
    private Surface surface;
    private VirtualDisplay virtualDisplay;
    private Uri pending;
    private ParcelFileDescriptor output;
    private boolean started;
    private RecorderAudio audio;
    private File rawVideo;
    private boolean audioStarted;
    private volatile String audioWarning = "";

    // Reserve one additional copy for the final MP4 plus room for AAC and filesystem metadata.
    private static final long RESERVE = 48L * 1024 * 1024;
    private final Runnable checkStorage = new Runnable() {
        @Override public void run() {
            if (ending || rawVideo == null) return;
            try {
                long bytes = rawVideo.length();
                if (new android.os.StatFs(rawVideo.getParentFile().getAbsolutePath()).getAvailableBytes()
                        < bytes + bytes / 8 + RESERVE) {
                    main.post(() -> finish("剩余空间不足"));
                    return;
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "Cannot monitor available storage", e);
            }
            worker.postDelayed(this, 3000);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent command, int flags, int startId) {
        String action = command == null ? null : command.getAction();
        if (owner) {
            if (ending && !active) stopSelf(startId);
            if (command == null || command.getLongExtra("session", session) != session) return START_NOT_STICKY;
            if (STOP.equals(action)) finish(null);
            else if (TOGGLE.equals(action) && command.getBooleanExtra("wasPaused", paused) == paused) toggle();
            return START_NOT_STICKY;
        }
        if (active || command == null || STOP.equals(action) || TOGGLE.equals(action)
                || !command.hasExtra("data")) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        timer(0, false, true);
        active = owner = true;
        paused = recording = false;
        lastUri = null;
        lastMessage = "正在准备录屏";
        cameraMode = command.getIntExtra("mode", 0);
        soundMode = command.getIntExtra("sound", 0);
        if (cameraMode < 0 || cameraMode > 3) cameraMode = 0;
        if (soundMode < 0 || soundMode > 3) soundMode = 0;
        beauty = (cameraMode & 1) == 0 ? 0
                : Math.max(0, Math.min(100, command.getIntExtra("beauty", 0)));
        int[] sizes = command.getIntArrayExtra("sizes");
        sizes = sizes != null && sizes.length == 2 ? sizes.clone() : new int[]{22, 22};
        for (int i = 0; i < 2; i++) sizes[i] = Math.max(12, Math.min(50, sizes[i]));
        windowSizes = sizes;
        try {
            enterForeground();
            Intent grant = Build.VERSION.SDK_INT >= 33
                    ? command.getParcelableExtra("data", Intent.class) : command.getParcelableExtra("data");
            if (grant == null) throw new SecurityException("Missing screen capture grant");
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(Activity.RESULT_OK, grant);
            if (projection == null) throw new SecurityException("Invalid screen capture grant");
            projection.registerCallback(callback, main);
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOff, filter, RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenOff, filter);
            registered = true;
            main.postDelayed(timeout, 15000);
            if (cameraMode != 0) {
                float[] positions = command.getFloatArrayExtra("positions");
                float[] zoom = command.getFloatArrayExtra("zoom");
                if (positions == null || positions.length != 4) positions = new float[]{-1f,-1f,-1f,-1f};
                if (zoom == null || zoom.length != 2) zoom = new float[]{1f,1f};
                group = new CameraGroup(this, cameraMode, sizes, positions, this::begin,
                        () -> finish(recording ? "摄像头已中断" : cameraMode == 3
                                ? "无法同时开启前后摄像头，请检查权限或尝试单摄"
                                : "无法开启摄像头，请检查相机和悬浮窗权限"),
                        () -> setPaused(true), () -> setPaused(false),
                        () -> finish(null), () -> paused);
                lensZoom=zoom.clone();
                currentGroup=new java.lang.ref.WeakReference<>(group);
                group.setZoomRatios(lensZoom);
                group.setBeauty(beauty);
                group.show();
            } else {
                begin();
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to start projection", e);
            finish("无法开始录屏，请检查权限并重新授权整个屏幕");
        }
        return START_NOT_STICKY;
    }

    private void enterForeground() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "录屏控制", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (Build.VERSION.SDK_INT >= 30) {
            if (cameraMode != 0) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            if (soundMode == 1 || soundMode == 3) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        }
        startForeground(NOTIFICATION, buildNotification(), types);
    }

    private Notification.Action action(String text, String action) {
        Intent cmd = new Intent(this, CaptureService.class).setAction(action)
                .putExtra("session", session).putExtra("wasPaused", paused);
        int key = 31 * Long.hashCode(session) + (paused ? 1 : 0);
        PendingIntent click = PendingIntent.getService(this, key, cmd, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, text, click).build();
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        String summary = new String[]{"屏幕", "屏幕和前置摄像头", "屏幕和后置摄像头", "屏幕和前后双摄"}[cameraMode];
        summary += " · " + (audioWarning.isEmpty()
                ? new String[]{"无声","麦克风","内部声音","内部声音和麦克风"}[soundMode] : audioWarning);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle(lastMessage).setContentText(summary)
                .setContentIntent(PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE))
                .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE);
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        if (recording) {
            long duration = elapsedMs();
            if (paused) {
                long seconds = duration / 1000;
                builder.setContentTitle(lastMessage + String.format(Locale.ROOT, " · %02d:%02d:%02d",
                        seconds / 3600, seconds / 60 % 60, seconds % 60));
            } else {
                builder.setWhen(System.currentTimeMillis() - duration).setShowWhen(true).setUsesChronometer(true);
            }
        }
        if (!ending) {
            if (recording) builder.addAction(action(paused ? "继续" : "暂停", TOGGLE));
            builder.addAction(action(recording ? "停止并保存" : "取消", STOP));
        }
        return builder.build();
    }

    private void update(String text) {
        lastMessage = text;
        if (destroyed) return;
        try {
            getSystemService(NotificationManager.class).notify(NOTIFICATION, buildNotification());
        } catch (RuntimeException e) {
            Log.w(TAG, "Notification update failed", e);
        }
    }

    private void begin() {
        if (ending || worker != null) return;
        try {
            Display screen = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            screen.getRealMetrics(metrics);
            thread.start();
            worker = new Handler(thread.getLooper());
            worker.post(this::encode);
        } catch (RuntimeException e) {
            Log.w(TAG, "Display setup failed", e);
            finish("无法读取屏幕尺寸");
        }
    }

    private Size captureSize() {
        int w = metrics.widthPixels, h = metrics.heightPixels;
        int min = Math.min(w, h);
        if (min <= 0) throw new IllegalStateException("Empty display");
        // Phone displays often exceed the encoder's maximum height at native resolution.
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!info.isEncoder() || !info.isHardwareAccelerated()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!MediaFormat.MIMETYPE_VIDEO_AVC.equalsIgnoreCase(type)) continue;
                    MediaCodecInfo.VideoCapabilities caps = info.getCapabilitiesForType(type).getVideoCapabilities();
                    int aw = Math.max(2, caps.getWidthAlignment());
                    int ah = Math.max(2, caps.getHeightAlignment());
                    for (int s = Math.min(1080, min); s >= 360; s -= 8) {
                        int width = (w * s / min / aw) * aw;
                        int height = (h * s / min / ah) * ah;
                        if (caps.areSizeAndRateSupported(width, height, FPS)) return new Size(width, height);
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "No usable AVC capability report", e);
        }
        return reducedSize(720);
    }

    private Size reducedSize(int target) {
        int w = metrics.widthPixels, h = metrics.heightPixels;
        float scale = Math.min(1f, Math.min((float) target / Math.min(w, h), 1920f / Math.max(w, h)));
        return new Size((int) (w * scale) / 16 * 16, (int) (h * scale) / 16 * 16);
    }

    private ParcelFileDescriptor openVideo() throws IOException {
        ParcelFileDescriptor file = rawVideo == null ? getContentResolver().openFileDescriptor(pending, "rwt")
                : ParcelFileDescriptor.open(rawVideo,
                        ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE);
        if (file == null) throw new IOException("Cannot open video output");
        return file;
    }

    private void encode() {
        if (ending) return;
        String error = "无法创建视频，请检查手机存储空间";
        try {
            ContentValues values = new ContentValues();
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
            values.put(MediaStore.Video.Media.DISPLAY_NAME, "小圆录屏_" + stamp + ".mp4");
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/小圆录屏");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            pending = getContentResolver().insert(
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            if (pending == null) throw new IOException("Could not reserve media entry");
            if (soundMode >= 2) {
                File base = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
                File dir = new File(base != null ? base : getNoBackupFilesDir(), "待恢复录屏");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create work directory");
                if (new android.os.StatFs(dir.getAbsolutePath()).getAvailableBytes() < RESERVE)
                    throw new IOException("Insufficient workspace");
                rawVideo = File.createTempFile("小圆录屏_" + stamp + "_", ".mp4", dir);
            }
            output = openVideo();
            if (ending) return;
            if (rawVideo != null) {
                error = soundMode == 3 ? "无法准备内部声音和麦克风，请检查录音权限或尝试单一音源"
                        : "无法准备内部声音，请检查录音权限或换用麦克风";
                audio = new RecorderAudio(this, projection, soundMode == 3);
                audio.prepare();
            }
            if (ending) return;
            error = soundMode == 1 ? "无法启动录制，请检查麦克风是否被占用或尝试关闭麦克风" : "无法启动视频编码，请重新尝试";
            Size size = captureSize();
            try {
                startEncoder(size);
            } catch (RuntimeException | IOException e) {
                if (ending || e instanceof DisplayFailure || e instanceof SecurityException) throw e;
                // Only retry before start() succeeds. Never consume a projection grant twice.
                Log.w(TAG, "Retrying AVC at a lower resolution", e);
                if (virtualDisplay != null) virtualDisplay.setSurface(null);
                releaseEncoder();
                if (ending) return;
                output = openVideo();
                startEncoder(reducedSize(Math.min(size.getWidth(), size.getHeight()) > 720 ? 720 : 480));
            }
            if (!started) return;
            long at = SystemClock.elapsedRealtime();
            if (audio != null && !ending) {
                try {
                    audio.start();
                    audioStarted = true;
                    String warning = audio.startWarning();
                    if (warning != null && !warning.isEmpty()) warnAudio(warning);
                } catch (Exception e) {
                    Log.w(TAG, "Audio capture did not start", e);
                    audioStarted = false;
                    warnAudio("声音启动失败，正在无声录屏");
                    safe(audio::close);
                    audio = null;
                }
                worker.postDelayed(checkStorage, 3000);
            }
            main.post(() -> {
                if (ending) return;
                main.removeCallbacks(timeout);
                timer(at, true, true);
                recording = true;
                update("正在录屏");
            });
        } catch (Exception e) {
            Log.w(TAG, "Encoder startup failed", e);
            final String message = e instanceof DisplayFailure || (e instanceof SecurityException && audio == null)
                    ? "授权不可用，请检查权限并重新选择整个屏幕" : error;
            main.post(() -> finish(message));
        }
    }

    private static final class DisplayFailure extends IOException {
        private static final long serialVersionUID = 1L;
        DisplayFailure(Throwable cause) { super("No virtual display", cause); }
    }

    private void startEncoder(Size size) throws IOException {
        if (ending) return;
        int w = size.getWidth(), h = size.getHeight();
        recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
        if (soundMode == 1) recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setOutputFile(output.getFileDescriptor());
        recorder.setVideoSize(w, h);
        recorder.setVideoFrameRate(FPS);
        recorder.setVideoEncodingBitRate(Math.max(2_000_000, Math.min(10_000_000, w * h * 4)));
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        if (soundMode == 1) {
            recorder.setAudioChannels(1);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        }
        recorder.setOnErrorListener((r, what, extra) -> {
            if (r == recorder) main.post(() -> finish("录制意外中断"));
        });
        recorder.setOnInfoListener((r, what, extra) -> {
            if (r != recorder) return;
            if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
                    || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                main.post(() -> finish("已达到系统录制上限"));
            }
        });
        recorder.prepare();
        if (ending) return;
        surface = recorder.getSurface();
        if (virtualDisplay == null) {
            try {
                virtualDisplay = projection.createVirtualDisplay("小圆录屏", w, h, metrics.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, worker);
            } catch (RuntimeException e) {
                throw new DisplayFailure(e);
            }
            if (virtualDisplay == null) throw new DisplayFailure(null);
        } else {
            virtualDisplay.resize(w, h, metrics.densityDpi);
            virtualDisplay.setSurface(surface);
        }
        if (ending) return;
        recorder.start();
        started = true;
    }

    private void releaseEncoder() {
        if (surface != null) safe(surface::release);
        if (recorder != null) safe(recorder::release);
        if (output != null) {
            try { output.close(); }
            catch (IOException | RuntimeException e) { Log.w(TAG, "Closing output failed", e); }
        }
        surface = null;
        recorder = null;
        output = null;
    }

    private void warnAudio(String warning) {
        audioWarning = warning;
        main.post(() -> {
            if (ending) return;
            safe(() -> Toast.makeText(getApplicationContext(), warning, Toast.LENGTH_LONG).show());
            if (recording) update(lastMessage);
        });
    }

    private void toggle() { setPaused(!paused); }

    private void setPaused(boolean pause) {
        if (ending || !recording || togglePending || paused == pause) return;
        togglePending = true;
        worker.post(() -> {
            if (ending) return;
            try {
                if (pause) {
                    if (audioStarted) audio.pause();
                    recorder.pause();
                } else {
                    recorder.resume();
                    if (audioStarted && !ending) audio.resume();
                }
                long at = SystemClock.elapsedRealtime();
                main.post(() -> {
                    if (ending) return;
                    timer(at, !pause, false);
                    togglePending = false;
                    paused = pause;
                    if(group!=null)group.indicatePaused(pause);
                    update(pause ? "录屏已暂停" : "正在录屏");
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "Pause/resume failed", e);
                main.post(() -> finish("切换暂停状态失败"));
            }
        });
    }

    private void finish(String reason) {
        finish(reason, false);
    }

    private void finish(String reason, boolean projectionStopped) {
        if (ending || !owner) return;
        ending = true;
        currentGroup.clear();
        boolean shouldDrain = !projectionStopped && recording && soundMode >= 2;
        timer(SystemClock.elapsedRealtime(), false, false);
        recording = paused = false;
        main.removeCallbacks(timeout);
        if (registered) safe(() -> unregisterReceiver(screenOff));
        if (projection != null) {
            safe(() -> projection.unregisterCallback(callback));
            // Let playback capture drain before revoking its grant. Bound this wait even
            // if the audio driver hangs. A system-initiated stop has already revoked it.
            if (shouldDrain) main.postDelayed(stopProjection, 2500);
            else if (!projectionStopped) safe(projection::stop);
        }
        if (worker == null) {
            if (group != null) safe(group::close);
            complete(reason == null ? "已取消录屏" : reason, null);
        } else {
            worker.removeCallbacks(checkStorage);
            worker.post(() -> save(reason, shouldDrain));
            if (group != null) safe(group::close);
            update("正在保存视频");
        }
    }

    private boolean projectionReleased;
    private final Runnable stopProjection = () -> {
        if (projectionReleased || projection == null) return;
        projectionReleased = true;
        safe(projection::stop);
    };

    private void save(String reason, boolean shouldDrain) {
        boolean finalized = false;
        if (audioStarted) safe(audio::pause);
        if (started) {
            try {
                recorder.stop();
                finalized = true;
            } catch (RuntimeException e) {
                Log.w(TAG, "Encoder stopped unexpectedly, checking remaining data", e);
            }
        }
        if (virtualDisplay != null) safe(virtualDisplay::release);
        if (audioStarted) safe(audio::finish);
        if (shouldDrain) main.post(stopProjection);
        long bytes = -1;
        if (output != null) {
            try { bytes = output.getStatSize(); }
            catch (RuntimeException e) { Log.w(TAG, "Cannot read media size", e); }
        }
        releaseEncoder();
        if (rawVideo != null) bytes = rawVideo.length();
        String message = reason == null ? "已取消录屏" : reason;
        boolean published = false;
        Check check = Check.EMPTY;
        boolean exportFailed = false;
        if (started && pending != null && rawVideo != null && bytes != 0) {
            try {
                exportTracks();
            } catch (Exception e) {
                Log.w(TAG, "Cannot export original video", e);
                exportFailed = true;
                message = "导出失败，原片保留在应用专属目录「待恢复录屏」";
            }
        }
        if (audio != null) safe(audio::close);
        if (started && pending != null && !exportFailed) {
            try {
                check = verifyVideo();
            } catch (Exception e) {
                Log.w(TAG, "Cannot verify MP4", e);
            }
            // Even when the recorder reports a stop error, preserve any nonempty
            // recording. An unreadable index or an unavailable size is not proof of loss.
            if (check == Check.EMPTY && bytes != 0) check = Check.UNKNOWN;
            if (check == Check.EMPTY) message = "视频未保存，录制时间可能过短或存储空间不足";
        }
        if (check != Check.EMPTY) {
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.IS_PENDING, 0);
                if (getContentResolver().update(pending, values, null, null) <= 0) {
                    throw new IOException("Could not publish video");
                }
                published = true;
                message = reason == null ? "已保存到相册「小圆录屏」" : reason + "，已保存录制片段";
                if (check == Check.UNKNOWN || !finalized) message = "录制文件已保留，可能不完整，请回放检查";
                if (!audioWarning.isEmpty()) message += "，" + audioWarning;
                else if (soundMode != 0 && check == Check.SILENT) message += "，未检测到音轨";
            } catch (Exception e) {
                Log.w(TAG, "MediaStore publication failed", e);
                message = rawVideo == null ? "未能将录屏加入相册，请检查存储空间"
                        : "未能加入相册，原片保留在应用专属目录「待恢复录屏」";
            }
        } else if (pending != null) {
            safe(() -> getContentResolver().delete(pending, null, null));
        }
        // A private master is expendable only after a successful export or before
        // recording begins. A failed export must never discard the sole good copy.
        if (rawVideo != null && ((published && check != Check.UNKNOWN) || !started || bytes == 0)) {
            safe(() -> {
                if (!rawVideo.delete() && rawVideo.exists()) Log.w(TAG, "Cannot remove private working copy");
            });
        }
        final String result = message;
        final Uri uri = published ? pending : null;
        thread.quitSafely();
        main.post(() -> complete(result, uri));
    }

    private void exportTracks() throws IOException {
        if (audioStarted) {
            boolean muxed = false;
            try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(pending, "rwt")) {
                if (fd != null) muxed = audio.mux(rawVideo, fd);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Audio mux failed, retaining original video", e);
                muxed = false;
            }
            String warning = audio.warning();
            if (warning != null && !warning.isEmpty()) audioWarning = warning;
            if (muxed) return;
        }
        // A failed mux may have written a partial MP4. Truncate that target only.
        ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(pending, "rwt");
        if (fd == null) throw new IOException("Cannot open destination");
        try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
            if (Files.copy(rawVideo.toPath(), out) != rawVideo.length()) throw new IOException("Incomplete copy");
            out.flush();
            fd.getFileDescriptor().sync();
        }
        audioWarning = "音轨不可用，已保留无声视频";
    }

    private enum Check { EMPTY, SILENT, WITH_AUDIO, UNKNOWN }

    /** Check for real video samples even when stop() did not throw. */
    private Check verifyVideo() throws IOException {
        MediaExtractor reader = new MediaExtractor();
        try {
            reader.setDataSource(this, pending, null);
            boolean video = false, audio = false;
            for (int i = 0; i < reader.getTrackCount(); i++) {
                String type = reader.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (type == null) continue;
                if (type.startsWith("audio/")) audio = true;
                if (type.startsWith("video/")) {
                    reader.selectTrack(i);
                    video |= reader.getSampleSize() > 0;
                    reader.unselectTrack(i);
                }
            }
            if (!video) return Check.EMPTY;
            return audio ? Check.WITH_AUDIO : Check.SILENT;
        } finally {
            reader.release();
        }
    }

    private void complete(String message, Uri uri) {
        if (!destroyed) {
            safe(() -> stopForeground(STOP_FOREGROUND_REMOVE));
            stopSelf();
        }
        lastMessage = message;
        lastUri = uri;
        active = false;
        safe(() -> Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show());
    }

    private static void safe(Runnable release) {
        try { release.run(); } catch (RuntimeException e) { Log.w(TAG, "Cleanup failed", e); }
    }

    @Override public void onDestroy() {
        destroyed = true;
        finish(null);
        super.onDestroy();
    }
}
