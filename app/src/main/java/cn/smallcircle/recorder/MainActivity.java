package cn.smallcircle.recorder;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int CAMERA = 11, AUDIO = 12, NOTICE = 13, OVERLAY = 14, SCREEN = 15, AUDIO_CONFIRM = 16;
    private static final int DARK = 0xff162827, TEAL = 0xff00786b, GREY = 0xff637474,
            PRIMARY = 0xffed4a40, WHITE = Color.WHITE, MATCH = -1, WRAP = -2;
    private static final int[] PERCENT = {22,28,34};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextView[] sizes = new TextView[3];
    private FrameLayout sample;
    private LinearLayout cameraRow, micRow;
    private Toggle camSwitch, micSwitch;
    private TextView camText, micText, hint, start, pause, playback, tag, sizeLabel;
    private long lastShownSecond=-1;
    private FaceBubble preview;
    private int size;
    private float u=-1, v=-1;
    private boolean cam, mic, visible, choosing, awaiting, sawService, notified, hideOnStart;
    private Intent screenPermission;
    private long requestTime;
    private String lastState="";

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            size=saved.getInt("size");
            cam=saved.getBoolean("cam");
            mic=saved.getBoolean("mic");
            u=saved.getFloat("u",-1); v=saved.getFloat("v",-1);
            choosing=saved.getBoolean("choosing");
            notified=saved.getBoolean("notified");
            sawService=saved.getBoolean("sawService");
        }
        buildPanel();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        remember();
        state.putInt("size", size);
        state.putBoolean("cam",cam && !CaptureService.active && !awaiting); state.putBoolean("mic",mic);
        state.putBoolean("notified",notified);
        state.putBoolean("sawService",sawService || CaptureService.active);
        state.putBoolean("choosing",choosing);
        state.putFloat("u",u); state.putFloat("v",v);
    }

    private int dp(float value) { return Math.round(getResources().getDisplayMetrics().density * value); }
    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        return d;
    }

    private void button(TextView v,int bg,int radius) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20001c1a),rounded(bg,radius),null));
        v.setFocusable(true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(6),dp(4),dp(6),dp(4));
    }
    private TextView text(String value,float sp,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextColor(color); t.setTextSize(sp);
        t.setGravity(Gravity.CENTER_VERTICAL); t.setIncludeFontPadding(false);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private LinearLayout group(int orientation) {
        LinearLayout g=new LinearLayout(this);
        g.setOrientation(orientation);
        g.setGravity(Gravity.CENTER_VERTICAL);
        return g;
    }
    private void add(LinearLayout root,View child,int width,int height,int top,int left,float weight) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width,height,weight);
        p.topMargin=dp(top); p.leftMargin=dp(left);
        root.addView(child,p);
    }
    private void row(LinearLayout root,View child,int top) {
        add(root,child,MATCH,WRAP,top,0,0);
    }
    private ImageView icon(int resource) {
        ImageView image=new ImageView(this); image.setImageResource(resource); return image;
    }
    private final class Toggle extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean on;
        Toggle(){ super(MainActivity.this); }
        @Override protected void onDraw(Canvas canvas) {
            int h=getHeight(),w=getWidth();
            paint.setColor(on?TEAL:0xffbac6c6);
            canvas.drawRoundRect(0,0,w,h,h/2f,h/2f,paint);
            paint.setColor(WHITE);
            canvas.drawCircle(on?w-h/2f:h/2f,h/2f,h*.39f,paint);
        }
        void update(boolean state) {on=state; invalidate();}
    }
    private LinearLayout option(boolean camera) {
        LinearLayout row=group(LinearLayout.HORIZONTAL);
        row.setPadding(dp(18),dp(15),dp(18),dp(15));
        row.setMinimumHeight(dp(camera?90:86));
        row.setFocusable(true);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1300786b),null,rounded(WHITE,20)));
        ImageView image=icon(camera ? R.drawable.ic_cam : R.drawable.ic_mic);
        image.setBackground(rounded(0xffe4f4ef,22));image.setPadding(dp(9),dp(9),dp(9),dp(9));
        add(row,image,dp(42),dp(42),0,0,0);
        LinearLayout labels=group(LinearLayout.VERTICAL);
        row(labels,text(camera?"前置摄像头":"麦克风",17,DARK,true),0);
        TextView explanation=text(camera?"":"录下你的讲解声",13,GREY,false);
        row(labels,explanation,5);
        add(row,labels,0,WRAP,0,11,1);
        Toggle sw=new Toggle();
        add(row,sw,dp(50),dp(30),0,5,0);
        if(camera){camSwitch=sw;camText=explanation;}else{micSwitch=sw;micText=explanation;}
        row.setOnClickListener(view -> changeInput(camera));
        return row;
    }
    private void buildPanel() {
        ScrollView scroll=new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        if (Build.VERSION.SDK_INT>=35) {
            scroll.setOnApplyWindowInsetsListener((view,insets)->{
                Insets safe=insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets;
            });
        }
        LinearLayout body=group(LinearLayout.VERTICAL);
        int w=Math.min(480,getResources().getConfiguration().screenWidthDp);
        scroll.addView(body,new FrameLayout.LayoutParams(dp(w),WRAP,Gravity.CENTER_HORIZONTAL));
        int margin=w<360?14:20;
        body.setPadding(dp(margin),dp(22),dp(margin),dp(28));
        LinearLayout title=group(LinearLayout.HORIZONTAL);
        add(title,icon(R.drawable.logo),dp(37),dp(37),0,0,0);
        add(title,text("小圆录屏",25,DARK,true),0,WRAP,0,11,1);
        playback=text("查看录像",14,TEAL,true);
        button(playback,0xffe4f4ef,15);
        playback.setOnClickListener(a->openLast());
        add(title,playback,WRAP,dp(42),0,4,0);
        row(body,title,0);
        sample=new FrameLayout(this);
        sample.setBackground(rounded(WHITE,23));sample.setClipToOutline(true);
        ImageView landscape=icon(R.drawable.lake);
        landscape.setScaleType(ImageView.ScaleType.CENTER_CROP);
        sample.addView(landscape,MATCH,MATCH);
        tag=text("效果预览",13,WHITE,false);
        tag.setBackground(rounded(0xaa103139,16));
        tag.setPadding(dp(12),dp(5),dp(12),dp(5));
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.TOP|Gravity.START);
        badge.setMargins(dp(13),dp(13),0,0); sample.addView(tag,badge);
        add(body,sample,MATCH,dp((w-2*margin)*.577f),23,0,0);
        LinearLayout card=group(LinearLayout.VERTICAL);card.setBackground(rounded(WHITE,22));
        cameraRow=option(true);row(card,cameraRow,0);
        View divider=new View(this);divider.setBackgroundColor(0xffe9eeee);
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(MATCH,dp(1));
        rule.setMargins(dp(20),0,dp(20),0);card.addView(divider,rule);
        LinearLayout sizeRow=group(LinearLayout.HORIZONTAL);
        sizeRow.setPadding(dp(20),dp(20),dp(20),dp(20));
        sizeRow.setMinimumHeight(dp(91));sizeLabel=text("圆窗大小",16,DARK,false);
        add(sizeRow,sizeLabel,0,WRAP,0,0,1);
        LinearLayout picker=group(LinearLayout.HORIZONTAL);
        picker.setPadding(dp(4),dp(4),dp(4),dp(4));picker.setBackground(rounded(0xffeff3f3,15));
        for(int i=0;i<3;i++){
            final int index=i;
            sizes[i]=text(new String[]{"小","中","大"}[i],16,GREY,true);
            sizes[i].setOnClickListener(a->{
                if(index==size || busy() || !cam) return;
                dropPreview();size=index;refresh();
            });
            add(picker,sizes[i],0,dp(40),0,0,1);
        }
        add(sizeRow,picker,dp(Math.round((w-2*margin-40)*.65f)),WRAP,0,5,0);
        row(card,sizeRow,0);row(body,card,21);
        LinearLayout soundCard=group(LinearLayout.VERTICAL);soundCard.setBackground(rounded(WHITE,22));
        micRow=option(false);row(soundCard,micRow,0);row(body,soundCard,14);
        hint=text("",14,GREY,false); hint.setGravity(Gravity.CENTER);hint.setMinimumHeight(dp(28));row(body,hint,18);
        LinearLayout actions=group(LinearLayout.HORIZONTAL);
        pause=text("暂停",18,TEAL,true);button(pause,0xffd9eeea,31);
        pause.setOnClickListener(a -> sendControl(CaptureService.TOGGLE));
        add(actions,pause,dp(104),dp(62),0,0,0);
        start=text("",19,WHITE,true);button(start,PRIMARY,31);start.setMinimumHeight(dp(62));
        start.setOnClickListener(a -> {
            if(CaptureService.active)sendControl(CaptureService.STOP);
            else if(!busy())prepare();
        });
        add(actions,start,0,WRAP,0,0,1);row(body,actions,20);
        setContentView(scroll);
    }

    private void changeInput(boolean camera) {
        if (busy()) return;
        String permission=camera?Manifest.permission.CAMERA:Manifest.permission.RECORD_AUDIO;
        if (!(camera?cam:mic) && !allowed(permission)) {
            requestPermissions(new String[]{permission},camera?CAMERA:AUDIO);
            return;
        }
        if(camera)cam=!cam; else mic=!mic;
        refresh();
    }
    private void remember() {
        if(preview!=null){u=preview.getU(); v=preview.getV();}
    }
    private void dropPreview() {
        if(preview!=null){remember();preview.close();preview=null;}
    }
    private boolean allowed(String p) {return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private boolean busy(){return CaptureService.active || awaiting || choosing;}
    private void message(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void refresh() {
        boolean active=CaptureService.active, locked=busy(), live=CaptureService.recording;
        if(active){
            cam=CaptureService.usingCamera;
            mic=CaptureService.usingMic;
            for(int i=0;i<3;i++)if(PERCENT[i]==CaptureService.selectedSize)size=i;
        }
        if (!visible || !cam || locked) dropPreview();
        camSwitch.update(cam);micSwitch.update(mic);
        cameraRow.setEnabled(!locked);micRow.setEnabled(!locked);
        cameraRow.setContentDescription("前置摄像头，"+(cam?"已开启":"已关闭"));
        micRow.setContentDescription("麦克风，"+(mic?"已开启":"已关闭"));
        camText.setText(cam?"人像小窗会一起录进视频":"只录屏幕，不露脸");
        micText.setText(mic?"录下你的讲解声":"已关闭，视频将没有声音");
        sizeLabel.setTextColor(cam?DARK:0xff839291);
        for(int i=0;i<3;i++){
            boolean chosen=cam && i==size;
            sizes[i].setEnabled(cam&&!locked);sizes[i].setSelected(chosen);
            sizes[i].setTextColor(chosen?TEAL:cam?GREY:0xff879594);
            button(sizes[i],chosen?WHITE:Color.TRANSPARENT,11);
            sizes[i].setElevation(chosen?dp(1):0);
        }
        playback.setVisibility(!locked && CaptureService.lastUri!=null?View.VISIBLE:View.GONE);
        lastShownSecond=-1;
        if(live) refreshTime();
        else tag.setText(active?CaptureService.lastMessage:"效果预览");
        pause.setVisibility(live?View.VISIBLE:View.GONE);pause.setText(CaptureService.paused?"继续":"暂停");
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)start.getLayoutParams();
        lp.leftMargin=live?dp(12):0; start.setLayoutParams(lp);
        boolean saving=active && "正在保存视频".equals(CaptureService.lastMessage);
        start.setEnabled(!saving && (active || !locked));
        start.setText(active?(live?"停止并保存":saving?"保存中…":"取消录屏"):locked?"准备中…":"开始录屏");
        start.setCompoundDrawablesWithIntrinsicBounds(locked?0:R.drawable.ic_record,0,0,0);
        start.setCompoundDrawablePadding(dp(10));
        start.setPadding(locked?dp(8):dp(35),dp(6),locked?dp(8):dp(35),dp(6));
        // TextView puts a compound drawable at the outer edge. Center the icon and label as one unit.
        if(!locked) start.post(()->{
            if(busy() || start.getWidth()<=0)return;
            int extra=Math.max(0,(start.getWidth()-dp(32)-(int)Math.ceil(start.getPaint().measureText("开始录屏")))/2-dp(2));
            start.setPadding(extra,dp(6),extra,dp(6));
        });
        hint.setText(active?(live?(mic?"正在使用麦克风 · 请在通知栏或此处控制":"无声录制 · 请在通知栏或此处控制"):CaptureService.lastMessage):
                locked?"请按系统提示授权录屏":cam?"按住圆窗拖动，避开要演示的内容":"想露脸时，打开前置摄像头");
        if(visible && cam && !locked && preview==null) {
            preview=new FaceBubble(this,PERCENT[size],()->{},()->{
                preview=null;cam=false;refresh();message("无法预览前置摄像头，请检查相机权限或占用情况");
            });
            preview.setPosition(u,v);
            preview.showIn(sample);
        }
    }

    @Override protected void onResume() {
        super.onResume();visible=true;
        if(screenPermission!=null) launch();
        else if (!CaptureService.active && !choosing) {
            if (!allowed(Manifest.permission.CAMERA)) cam=false;
            if (!allowed(Manifest.permission.RECORD_AUDIO)) mic=false;
        }
        poll.run();refresh();
    }
    @Override protected void onPause() {
        visible=false;main.removeCallbacks(poll);dropPreview();super.onPause();
    }
    private void refreshTime(){
        long seconds=CaptureService.elapsedMs()/1000;
        if(seconds==lastShownSecond)return;
        lastShownSecond=seconds;
        tag.setText(getString(CaptureService.paused ? R.string.elapsed_paused : R.string.elapsed_live,
                android.text.format.DateUtils.formatElapsedTime(seconds)));
    }
    private final Runnable poll=new Runnable(){
        @Override public void run() {
            if(!visible)return;
            if(CaptureService.active){
                sawService=true;awaiting=false;
                if(hideOnStart && CaptureService.recording){
                    hideOnStart=false;
                    if(hasControls())moveTaskToBack(true);
                }
            }else if(sawService || (awaiting && SystemClock.elapsedRealtime()-requestTime>3500)){
                sawService=awaiting=hideOnStart=false;
                cam=false;
                refresh();
            }
            String state=CaptureService.active+" "+CaptureService.lastMessage;
            if(!state.equals(lastState)){lastState=state;refresh();}
            if(CaptureService.recording)refreshTime();
            if(visible)main.postDelayed(this,hideOnStart?40:300);
        }
    };
    private boolean hasControls(){
        NotificationManager manager=getSystemService(NotificationManager.class);
        android.app.NotificationChannel channel=manager.getNotificationChannel(CaptureService.CHANNEL);
        return manager.areNotificationsEnabled() && (channel==null || channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    private void prepare() {
        if(cam && !allowed(Manifest.permission.CAMERA)){cam=false;refresh();message("请重新开启并授权摄像头");return;}
        if(mic && !allowed(Manifest.permission.RECORD_AUDIO)){mic=false;refresh();message("请重新开启并授权麦克风");return;}
        if(cam && !Settings.canDrawOverlays(this)){
            new AlertDialog.Builder(this).setTitle("让圆窗显示在其他应用上方")
                    .setMessage("请在系统设置里允许「小圆录屏」显示悬浮窗。只录屏幕时可以关闭前置摄像头。")
                    .setPositiveButton("去设置",(d,w)->{
                        choosing=true;refresh();
                        try{startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:"+getPackageName())),OVERLAY);}
                        catch(RuntimeException e){cancel("请在系统设置中允许显示悬浮窗");}
                    }).setNegativeButton("取消",null).show();
            return;
        }
        if(Build.VERSION.SDK_INT>=33 && !allowed(Manifest.permission.POST_NOTIFICATIONS) && !notified){
            notified=true;choosing=true;refresh();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTICE);return;
        }
        String details=cam?"请选择「整个屏幕」，让圆窗随画面一起录入。首次使用请先试录几秒并回放确认。":"将录制整个屏幕。";
        details+=mic?"麦克风会录下你的声音。":"本次录制没有声音。";
        details+="\n\n屏幕上的消息也可能入镜。";
        details+=hasControls()
                ?"可在通知栏暂停或停止录屏。":"通知已关闭，请返回小圆录屏暂停或停止。";
        AlertDialog.Builder ask=new AlertDialog.Builder(this)
                .setTitle((cam?"录屏和人像":"录制屏幕")+(mic?" · 含讲解声":" · 无声"))
                .setMessage(details)
                .setNegativeButton("取消",null).setPositiveButton(mic?"继续":"无声录制",(d,w)->share());
        if(!mic)ask.setNeutralButton("打开麦克风",(d,w)->{
            if(allowed(Manifest.permission.RECORD_AUDIO)){
                mic=true;refresh();prepare();
            }else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO_CONFIRM);
        });
        ask.show();
    }
    private void share(){
        choosing=true;refresh();
        try{
            MediaProjectionManager mp=getSystemService(MediaProjectionManager.class);
            Intent ask=Build.VERSION.SDK_INT>=34 ?
                    mp.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) :
                    mp.createScreenCaptureIntent();
            startActivityForResult(ask,SCREEN);
        } catch(RuntimeException e){cancel("当前系统无法发起录屏");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] result) {
        super.onRequestPermissionsResult(code,permissions,result);
        boolean ok=result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED;
        if (code==NOTICE){notified=true;choosing=false;refresh();if(!isFinishing())prepare();return;}
        if(code==CAMERA)cam=ok;
        if(code==AUDIO || code==AUDIO_CONFIRM)mic=ok;
        if(!ok)message("没有获得授权，可在应用权限设置中开启");
        refresh();
        if(code==AUDIO_CONFIRM && ok && !isFinishing())prepare();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==OVERLAY){
            choosing=false;
            if(!Settings.canDrawOverlays(this)){cancel("未获得悬浮窗权限，仍可关闭摄像头后录制");return;}
            if(!isFinishing())prepare();
        }else if(request==SCREEN){
            if(result!=RESULT_OK || data==null){cancel("已取消录屏");return;}
            screenPermission=data;
            if(visible)launch();
        }
    }
    private void cancel(String info){screenPermission=null;choosing=awaiting=hideOnStart=false;refresh();message(info);}
    private void launch(){
        Intent grant=screenPermission;screenPermission=null;
        if((cam&&(!allowed(Manifest.permission.CAMERA)||!Settings.canDrawOverlays(this))) ||
                (mic&&!allowed(Manifest.permission.RECORD_AUDIO))){
            cancel("权限已变化，请检查后重新开始");return;
        }
        dropPreview();choosing=false;awaiting=hideOnStart=true;
        requestTime=SystemClock.elapsedRealtime();
        try {
            startForegroundService(new Intent(this,CaptureService.class).putExtra("data",grant)
                    .putExtra("camera",cam).putExtra("mic",mic).putExtra("size",PERCENT[size])
                    .putExtra("u",u).putExtra("v",v));
        }catch(RuntimeException e){cancel("系统未允许启动录屏，请重新授权");}
    }
    private void sendControl(String action){
        if(CaptureService.active)startService(new Intent(this,CaptureService.class).setAction(action));
    }
    private void openLast(){
        Uri uri=CaptureService.lastUri;if(uri==null)return;
        try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(RuntimeException e){message("请到手机相册的「小圆录屏」中查看");}
    }
}
