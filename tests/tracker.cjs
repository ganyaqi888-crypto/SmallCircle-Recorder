// node tests/tracker.cjs — JDK 17+, no device or installed ML Kit needed.
// Exercise the production tracker's scheduling, callbacks and resource ownership.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
const source = path.resolve(__dirname, '../app/src/main/java/cn/smallcircle/recorder');
const root = fs.realpathSync(require('node:os').tmpdir());
const tmp = fs.mkdtempSync(path.join(root, 'circle-tracker-'));
const options = { cwd: tmp, stdio: 'inherit', windowsHide: true, timeout: 30000 };
const files = ['FaceTracker.java', 'FaceGeometry.java', 'SelfieSample.java'].map(file => path.join(source, file));
const face = 'com.google.mlkit.vision.face';

function stub(pkg, body, imports = '') {
    const file = body.match(/^class (\w+)/)[1] + '.java';
    fs.writeFileSync(path.join(tmp, file), 'package ' + pkg + ';\n' + imports + '\npublic ' + body + '\n');
    files.push(file);
}

try {
    stub('android.os', 'class Looper { public static Looper getMainLooper(){return null;} }');
    stub('android.os', 'class SystemClock { public static long uptimeMillis(){return Handler.now;} }');
    stub('android.os', `class Handler {
        static long now;
        static final java.util.Map<Runnable,Long> queue = new java.util.LinkedHashMap<>();
        public Handler(Looper loop) {}
        public void post(Runnable task) { postDelayed(task, 0); }
        public void postDelayed(Runnable task, long ms) {
            assert !queue.containsKey(task);
            queue.put(task, now + ms);
        }
        public void removeCallbacks(Runnable task) { queue.remove(task); }
        public static void step(long ms) {
            now += ms;
            for (Runnable r : java.util.List.copyOf(queue.keySet()))
                if (queue.getOrDefault(r, Long.MAX_VALUE) <= now) { queue.remove(r); r.run(); }
        }
    }`);
    stub('android.util', 'class Log { public static void w(String tag,String msg,Throwable e){} }');
    stub('android.graphics', 'class PointF { public float x,y; public PointF(float x,float y){this.x=x;this.y=y;} }');
    stub('android.graphics', `class Bitmap {
        public enum Config { ARGB_8888 }
        public static int live, size;
        public boolean recycled;
        public static Bitmap createBitmap(int w,int h,Config config) {
            assert w == h && live < 2;
            size = w; live++; return new Bitmap();
        }
        public int getWidth(){return size;}
        public void eraseColor(int c){assert c==0;}
        public void recycle(){ assert !recycled; recycled=true; live--; }
    }`);
    stub('android.view', `class TextureView {
        public boolean available = true, fail;
        public int reads;
        public int width=270;
        public int getWidth(){return width;}
        public int getHeight(){return width;}
        public double zoom=1, angle;
        public void getTransform(android.graphics.Matrix m){
            m.at.setToTranslation(width/2.,width/2.);
            m.at.rotate(angle); m.at.scale(zoom,zoom*4/3);
            m.at.translate(-width/2.,-width/2.);
        }
        public boolean isAvailable(){return available;}
        public android.graphics.Bitmap getBitmap(android.graphics.Bitmap b){
            assert !b.recycled; reads++; return fail ? null : b;
        }
    }`);
    stub('com.google.mlkit.vision.common', `class InputImage {
        public static InputImage fromBitmap(android.graphics.Bitmap b,int rotation){
            assert !b.recycled && rotation == 0; return new InputImage();
        }
    }`);
    stub(face, `class FaceDetectorOptions {
        public static final int PERFORMANCE_MODE_FAST=1, LANDMARK_MODE_ALL=2;
        public static class Builder {
            public Builder setPerformanceMode(int v){return this;}
            public Builder setLandmarkMode(int v){return this;}
            public Builder setMinFaceSize(float v){return this;}
            public FaceDetectorOptions build(){return new FaceDetectorOptions();}
        }
    }`);
    stub(face, `class FaceLandmark {
        public static final int LEFT_EYE=0, RIGHT_EYE=1, MOUTH_LEFT=2, MOUTH_RIGHT=3;
        private final int index;
        FaceLandmark(int index){this.index=index;}
        public android.graphics.PointF getPosition(){
            float size=android.graphics.Bitmap.size;
            return new android.graphics.PointF(new float[]{.6f,.4f,.45f,.55f}[index]*size,
                    (index < 2 ? .4f : .6f)*size);
        }
    }`);
    stub(face, `class Face {
        public int missing=-1;
        public float yaw,pitch;
        public float getHeadEulerAngleY(){return yaw;}
        public float getHeadEulerAngleX(){return pitch;}
        public FaceLandmark getLandmark(int type){return type==missing ? null : new FaceLandmark(type);}
    }`);
    stub(face, `class FaceDetection {
        public static FaceDetector getClient(FaceDetectorOptions options){return new FaceDetector();}
    }`);
    stub(face, `class FaceDetector {
        public static int live, requests;
        public static boolean crash;
        static Runnable pending;
        private static java.util.List<Face> result;
        FaceDetector(){ assert live == 0; live++; }
        public FaceDetector process(com.google.mlkit.vision.common.InputImage frame){
            assert pending == null; requests++;
            if (crash) throw new IllegalStateException();
            return this;
        }
        public void addOnCompleteListener(java.util.function.Consumer<FaceDetector> callback){
            pending=() -> callback.accept(this);
        }
        public static void finish(Face... faces){
            var callback=pending; pending=null;
            assert callback!=null && live==1 && android.graphics.Bitmap.live==2;
            result=faces==null ? null : java.util.List.of(faces);
            callback.run();
        }
        public boolean isSuccessful(){return result!=null;}
        public java.util.List<Face> getResult(){assert isSuccessful();return result;}
        public void close(){assert pending==null && live==1;live--;}
    }`);
    stub('android.graphics', `class Matrix {
        public final java.awt.geom.AffineTransform at=new java.awt.geom.AffineTransform();
        public void preScale(float x,float y){at.scale(x,y);}
        public void postScale(float x,float y){
            at.preConcatenate(java.awt.geom.AffineTransform.getScaleInstance(x,y));
        }
    }`);
    stub('android.graphics', 'class Paint {public static final int FILTER_BITMAP_FLAG=1; public Paint(int f){}}');
    stub('android.graphics', `class Canvas {
        public static java.awt.geom.AffineTransform last;
        public Canvas(Bitmap b){}
        public void setBitmap(Bitmap b){}
        public void drawBitmap(Bitmap b, Matrix m, Paint p){last=m.at;}
    }`);
    stub('cn.smallcircle.recorder', `class TrackerTest {
        static final android.view.TextureView view=new android.view.TextureView();
        static final java.util.List<FaceGeometry> events=new java.util.ArrayList<>();
        static final FaceTracker tracker=new FaceTracker(view, events::add);
        static FaceGeometry last(){return events.get(events.size()-1);}
        static void burst(int ms) {
            android.os.Handler.step(ms);
            for(int i=0;i<100;i++) tracker.frame();
            android.os.Handler.step(0);
        }
        static void released(){assert android.graphics.Bitmap.live==0 && FaceDetector.live==0;}
        public static void main(String[] args){
            SelfieSample crop=new SelfieSample();
            var buffer=android.graphics.Bitmap.createBitmap(384,384,android.graphics.Bitmap.Config.ARGB_8888);
            var fake=new android.view.TextureView();
            for(int w:new int[]{127,270,333,640}) for(int turn=0;turn<4;turn++)
                    for(int k=10;k<=30;k++){
                fake.width=w; fake.angle=turn*Math.PI/2; fake.zoom=k/10.;
                assert crop.read(fake,buffer)==buffer;
                double[] xy={206,180};
                android.graphics.Canvas.last.transform(xy,0,xy,0,1);
                double a=fake.angle;
                double expectedX=192+fake.zoom*(14*Math.cos(a)+16*Math.sin(a));
                double expectedY=192+fake.zoom*(14*Math.sin(a)-16*Math.cos(a));
                assert Math.abs(xy[0]-expectedX)<.001 && Math.abs(xy[1]-expectedY)<.001;
            }
            crop.release(); buffer.recycle();
            System.out.println("PASS: 336 combinations of preview size, rotation and zoom");
            Face good=new Face(), hidden=new Face(), turned=new Face(), tilted=new Face();
            hidden.missing=FaceLandmark.LEFT_EYE; turned.yaw=40; tilted.pitch=-40;
            burst(0); released();
            tracker.setEnabled(true);
            tracker.frame(); tracker.reset(); android.os.Handler.step(0); released();
            view.available=false; burst(1); released(); view.available=true;
            burst(0); burst(100);
            assert view.reads==1 && FaceDetector.requests==1;
            FaceDetector.finish(good);
            assert events.size()==1 && last().valid();
            assert Math.abs(last().lx-.4f)<.001f && Math.abs(last().mx-.5f)<.001f;
            burst(0); burst(179); assert last().valid();
            burst(1); assert !last().valid(); // expiry measured from sampling
            burst(100); FaceDetector.finish(good);
            assert !last().valid() && FaceDetector.requests==2; // too old
            for(Face[] invalid : new Face[][]{{},{good,good},{hidden},{turned},{tilted}}){
                burst(100); FaceDetector.finish(good); assert last().valid();
                burst(100); FaceDetector.finish(invalid); assert !last().valid();
            }
            burst(100); tracker.reset(); FaceDetector.finish(good); assert !last().valid();
            burst(100); tracker.setEnabled(false); tracker.setEnabled(true);
            FaceDetector.finish(good); assert !last().valid();
            burst(100); FaceDetector.finish(good); assert last().valid();
            int count=FaceDetector.requests;
            burst(91); assert FaceDetector.requests==count;
            view.fail=true; burst(1); view.fail=false;
            assert !last().valid() && FaceDetector.requests==count;
            burst(100); FaceDetector.finish((Face[])null);
            burst(1199); assert FaceDetector.requests==count+1;
            FaceDetector.crash=true; burst(1); released();
            FaceDetector.crash=false; burst(2999); released();
            assert FaceDetector.requests==count+2;
            burst(1); tracker.setEnabled(false); FaceDetector.finish(good); released();
            tracker.setEnabled(true); burst(0); FaceDetector.finish(good); assert last().valid();
            burst(100); int end=events.size();
            tracker.close(); tracker.close(); FaceDetector.finish(good); released();
            tracker.setEnabled(true); burst(5000); released();
            assert events.size()==end && FaceDetector.requests==count+5;
            System.out.println("PASS: single-flight face tracking, expiry, invalid landmarks, reset, backoff, close");
        }
    }`, 'import ' + face + '.*;');
    execFileSync('javac', ['--release', '17', '-encoding', 'UTF-8', '-d', '.', ...files], options);
    execFileSync('java', ['-ea', '-cp', '.', 'cn.smallcircle.recorder.TrackerTest'], options);
} finally {
    if (fs.realpathSync(tmp) !== tmp || path.dirname(tmp) !== root ||
        !path.basename(tmp).startsWith('circle-tracker-')) throw Error('Unexpected test directory');
    fs.rmSync(tmp, { recursive: true, maxRetries: 3 });
}
