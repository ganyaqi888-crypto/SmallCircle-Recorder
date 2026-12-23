package cn.smallcircle.recorder;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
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
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int CAMERA=11, AUDIO=12, NOTICE=13, OVERLAY=14, SCREEN=15, AUDIO_CONFIRM=16;
    private static final int DARK=0xff162827, TEAL=0xff00786b, GREY=0xff526b69, PALE=0xffedf3f2,
            PRIMARY=0xffe9453d, WHITE=Color.WHITE, MATCH=-1, WRAP=-2;
    private static final String[] CAMERAS={"仅屏幕","前置","后置","前后双摄"};
    private static final String[] SOUNDS={"静音","麦克风","手机内录","双声源"};
    private static final String[] SOUND_TIPS={"不录声音。需要讲解时请选择麦克风。",
            "只收麦克风，适合边操作边讲解。",
            "只录允许采集的应用声音，不开启麦克风。",
            "手机声音和麦克风混在一起，建议戴耳机。"};
    private static final int[] PRESETS={22,28,34};
    private final Handler main=new Handler(Looper.getMainLooper());
    private final TextView[] cameraButtons=new TextView[4], audioButtons=new TextView[4],
            sizeButtons=new TextView[3], zoomLabels=new TextView[2];
    private final SeekBar[] sliders=new SeekBar[2];
    private final LinearLayout[] zoomRows=new LinearLayout[2];
    private SharedPreferences preferences;
    private LinearLayout beautyPanel, beautyRow;
    private Switch beautySwitch;
    private SeekBar beautySlider;
    private TextView beautyValue;
    private boolean beautyEnabled;
    private int beautyLevel;
    private FrameLayout sample;
    private LinearLayout adjustments;
    private TextView note, summary, start, pause, playback, tag, hint;
    private CameraGroup preview;
    private int mode, sound, pendingMode, pendingSound;
    private int[] sizes={22,22};
    private float[] pos={-1,-1,-1,-1}, zoom={1f,1f};
    private boolean visible, choosing, awaiting, sawService, notified, hideOnStart, previewReady;
    private Intent screenPermission;
    private long requestTime,lastShownSecond=-1;
    private String lastState="";

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        preferences=getPreferences(MODE_PRIVATE);
        beautyEnabled=preferences.getBoolean("beautyEnabled",false);
        beautyLevel=Math.max(1,Math.min(100,preferences.getInt("beautyLevel",40)));
        if(state!=null){
            mode=state.getInt("mode");sound=state.getInt("sound");
            pendingMode=state.getInt("pendingMode");pendingSound=state.getInt("pendingSound");
            choosing=state.getBoolean("choosing");notified=state.getBoolean("notified");
            sawService=state.getBoolean("sawService");
            if(state.getIntArray("sizes")!=null)sizes=state.getIntArray("sizes");
            if(state.getFloatArray("pos")!=null)pos=state.getFloatArray("pos");
            if(state.getFloatArray("zoom")!=null)zoom=state.getFloatArray("zoom");
        }
        buildPanel();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putInt("mode",CaptureService.active||awaiting?0:mode);
        state.putInt("sound",sound);
        state.putInt("pendingMode",pendingMode);state.putInt("pendingSound",pendingSound);
        state.putBoolean("choosing",choosing);state.putBoolean("notified",notified);
        state.putBoolean("sawService",sawService||CaptureService.active);
        state.putIntArray("sizes",sizes.clone());state.putFloatArray("pos",pos.clone());
        state.putFloatArray("zoom",zoom.clone());
    }
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    private void button(TextView v,int bg,int r){
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22001c1a),rounded(bg,r),null));
        v.setGravity(Gravity.CENTER);v.setFocusable(true);
    }
    private TextView text(String s,float sp,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(sp);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    private LinearLayout group(int orientation){
        LinearLayout g=new LinearLayout(this);g.setOrientation(orientation);g.setGravity(Gravity.CENTER_VERTICAL);return g;
    }
    private void add(LinearLayout parent,View v,int w,int h,int top,int left,float weight){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h,weight);
        p.topMargin=dp(top);p.leftMargin=dp(left);parent.addView(v,p);
    }
    private void row(LinearLayout p,View v,int top){add(p,v,MATCH,WRAP,top,0,0);}
    private ImageView icon(int res){ImageView im=new ImageView(this);im.setImageResource(res);return im;}
    private LinearLayout card(LinearLayout parent,String title,int res){
        LinearLayout box=group(LinearLayout.VERTICAL);box.setBackground(rounded(WHITE,20));
        box.setPadding(dp(14),dp(13),dp(14),dp(14));row(parent,box,12);
        LinearLayout head=group(LinearLayout.HORIZONTAL);
        ImageView glyph=icon(res);
        add(head,glyph,dp(21),dp(21),0,0,0);
        add(head,text(title,16,DARK,true),0,WRAP,0,8,1);
        row(box,head,0);return box;
    }
    private LinearLayout picker(TextView[] buttons,String[] labels,java.util.function.IntConsumer click){
        LinearLayout bar=group(LinearLayout.HORIZONTAL);bar.setBackground(rounded(PALE,14));
        bar.setPadding(dp(3),dp(3),dp(3),dp(3));bar.setBaselineAligned(false);
        for(int i=0;i<labels.length;i++){
            final int n=i;
            TextView t=buttons[i]=text(labels[i],labels.length==3?14:13,GREY,true);
            t.setMinHeight(dp(41));t.setPadding(dp(1),dp(6),dp(1),dp(6));
            t.setOnClickListener(v->click.accept(n));
            add(bar,t,0,MATCH,0,0,1);
        }
        return bar;
    }
    private void select(TextView[] list,int n,boolean locked){
        for(int i=0;i<list.length;i++){
            TextView t=list[i];t.setSelected(i==n);t.setEnabled(!locked);
            t.setTextColor(i==n?WHITE:GREY);button(t,i==n?TEAL:Color.TRANSPARENT,11);
        }
    }
    private int beautyAmount(){
        return (mode&1)!=0 && beautyEnabled ? beautyLevel : 0;
    }
    private void applyBeauty(){
        int amount=beautyAmount();
        if(preview!=null)preview.setBeauty(amount);
        else if(CaptureService.recording)CaptureService.updateBeauty(amount);
    }
    private void saveBeauty(){
        preferences.edit().putBoolean("beautyEnabled",beautyEnabled)
                .putInt("beautyLevel",beautyLevel).apply();
    }
    private String beautyLabel(){
        String style=beautyLevel<30?"轻柔":beautyLevel<65?"自然":"增强";
        return String.format(java.util.Locale.getDefault(),"%s %d%%",style,beautyLevel);
    }
    private void showBeautyControls(){
        boolean front=(mode&1)!=0, editable=front && (!busy()||CaptureService.recording);
        beautyPanel.setVisibility(front?View.VISIBLE:View.GONE);
        beautySwitch.setEnabled(editable);
        if(beautySwitch.isChecked()!=beautyEnabled)beautySwitch.setChecked(beautyEnabled);
        beautyRow.setVisibility(beautyEnabled?View.VISIBLE:View.GONE);
        beautySlider.setEnabled(editable && beautyEnabled);
        beautySlider.setProgress(beautyLevel);
        beautyValue.setText(beautyLabel());
    }
    private void buildBeautyControls(){
        // Keep the slider close to the preview so both stay in view on small screens.
        beautyPanel=group(LinearLayout.VERTICAL);
        beautyPanel.setBackground(rounded(0xfff1f8f6,14));
        beautyPanel.setPadding(dp(11),dp(5),dp(9),dp(5));
        LinearLayout head=group(LinearLayout.HORIZONTAL);
        LinearLayout labels=group(LinearLayout.VERTICAL);
        row(labels,text("前置美颜",14,DARK,true),0);
        String tip=Build.VERSION.SDK_INT>=33?"提亮肤色，支持时轻磨皮，保留脸型":"当前系统仅支持柔和提亮";
        row(labels,text(tip,12,GREY,false),3);
        add(head,labels,0,WRAP,0,0,1);
        beautySwitch=new Switch(this);
        beautySwitch.setContentDescription("前置美颜");
        beautySwitch.setShowText(false);
        beautySwitch.setSwitchMinWidth(dp(44));
        beautySwitch.setOnCheckedChangeListener((button,on)->{
            if(on==beautyEnabled || !button.isEnabled())return;
            beautyEnabled=on;
            showBeautyControls();
            applyBeauty();
            saveBeauty();
        });
        head.setOnClickListener(v->{if(beautySwitch.isEnabled())beautySwitch.performClick();});
        head.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(head,beautySwitch,dp(50),dp(48),0,4,0);
        row(beautyPanel,head,0);
        beautyRow=group(LinearLayout.HORIZONTAL);
        add(beautyRow,text("强度",13,DARK,false),WRAP,WRAP,0,0,0);
        beautySlider=new SeekBar(this);
        beautySlider.setMin(1);beautySlider.setMax(100);
        beautySlider.setContentDescription("前置美颜强度");
        add(beautyRow,beautySlider,0,dp(48),0,2,1);
        beautyValue=text(beautyLabel(),13,TEAL,true);
        beautyValue.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        beautyValue.setMinWidth((int)Math.ceil(beautyValue.getPaint().measureText("增强 100%")));
        add(beautyRow,beautyValue,WRAP,WRAP,0,0,0);
        beautySlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            private boolean dragging;
            public void onProgressChanged(SeekBar bar,int value,boolean fromUser){
                if(!fromUser || !bar.isEnabled() || value==beautyLevel)return;
                beautyLevel=value;
                beautyValue.setText(beautyLabel());
                applyBeauty();
                if(!dragging)saveBeauty();
            }
            public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            public void onStopTrackingTouch(SeekBar bar){dragging=false;saveBeauty();}
        });
        row(beautyPanel,beautyRow,0);
        row(adjustments,beautyPanel,10);
    }
    private void buildPanel(){
        LinearLayout root=group(LinearLayout.VERTICAL);root.setGravity(Gravity.CENTER_HORIZONTAL);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((view,insets)->{
            Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        int width=Math.min(480,getResources().getConfiguration().screenWidthDp),margin=width<360?12:18;
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(false);
        add(root,scroll,dp(width),0,0,0,1);
        LinearLayout body=group(LinearLayout.VERTICAL);body.setPadding(dp(margin),dp(14),dp(margin),dp(10));
        scroll.addView(body,new FrameLayout.LayoutParams(MATCH,WRAP));
        LinearLayout head=group(LinearLayout.HORIZONTAL);
        add(head,icon(R.drawable.logo),dp(42),dp(42),0,0,0);
        LinearLayout titles=group(LinearLayout.VERTICAL);
        row(titles,text("小圆录屏",22,DARK,true),0);
        row(titles,text("SmallCircle Recorder",12,TEAL,true),2);
        add(head,titles,0,WRAP,0,10,1);
        playback=text("查看录像",13,TEAL,true);button(playback,0xffdff1ed,18);
        playback.setPadding(dp(12),dp(8),dp(12),dp(8));playback.setOnClickListener(v->openLast());
        add(head,playback,WRAP,WRAP,0,4,0);row(body,head,0);
        sample=new FrameLayout(this);sample.setBackground(rounded(WHITE,21));sample.setClipToOutline(true);
        ImageView landscape=icon(R.drawable.lake);landscape.setScaleType(ImageView.ScaleType.CENTER_CROP);
        sample.addView(landscape,MATCH,MATCH);
        tag=text("效果预览",12,WHITE,true);tag.setBackground(rounded(0xaa103139,16));
        tag.setPadding(dp(11),dp(5),dp(11),dp(5));
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.START|Gravity.BOTTOM);
        badge.setMargins(dp(12),0,0,dp(12));sample.addView(tag,badge);
        add(body,sample,MATCH,dp(Math.max(164,(width-2*margin)*.52f)),14,0,0);
        LinearLayout vision=card(body,"摄像头",R.drawable.ic_cam);
        row(vision,picker(cameraButtons,CAMERAS,this::changeCamera),10);
        adjustments=group(LinearLayout.VERTICAL);
        buildBeautyControls();
        LinearLayout sizeLine=group(LinearLayout.HORIZONTAL);
        add(sizeLine,text("圆窗大小",14,DARK,true),0,WRAP,0,0,1);
        add(sizeLine,picker(sizeButtons,new String[]{"小","中","大"},index->{
            if((busy()&&!CaptureService.recording)||mode==0)return;
            for(int k=0;k<2;k++)if((mode&(1<<k))!=0)sizes[k]=PRESETS[index];
            if(preview!=null)preview.setSizePreset(PRESETS[index]);
            else if(CaptureService.recording)CaptureService.updateWindows(PRESETS[index]);
            refresh();
        }),dp(Math.min(202,(width-2*margin-28)*.63f)),WRAP,0,6,0);
        row(adjustments,sizeLine,10);
        for(int i=0;i<2;i++){
            final int k=i;
            LinearLayout zoomRow=zoomRows[i]=group(LinearLayout.HORIZONTAL);
            String label=i==0?"前置变焦":"后置变焦";
            add(zoomRow,text(label,14,DARK,false),WRAP,WRAP,0,0,0);
            SeekBar s=sliders[i]=new SeekBar(this);s.setMax(20);s.setProgress(Math.round((zoom[i]-1)*10));
            s.setContentDescription(label+"，一至三倍数字变焦");
            add(zoomRow,s,0,dp(44),0,4,1);
            TextView amount=zoomLabels[i]=text(getString(R.string.scale_value,zoom[i]),14,TEAL,true);
            amount.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);add(zoomRow,amount,dp(45),WRAP,0,0,0);
            s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar bar,int value,boolean fromUser){
                    if(!fromUser||(busy()&&!CaptureService.recording))return;
                    zoom[k]=1f+value/10f;amount.setText(getString(R.string.scale_value,zoom[k]));
                    if(preview!=null)preview.setZoomRatios(zoom);
                    else if(CaptureService.recording)CaptureService.updateZoom(zoom);
                }
                public void onStartTrackingTouch(SeekBar bar){}
                public void onStopTrackingTouch(SeekBar bar){}
            });
            row(adjustments,zoomRow,1);
        }
        row(adjustments,text("双指捏合调整圆窗大小，滑杆调节数字变焦。",12,GREY,false),2);
        row(vision,adjustments,0);
        LinearLayout soundBox=card(body,"声音来源",R.drawable.ic_mic);
        row(soundBox,picker(audioButtons,SOUNDS,this::changeSound),10);
        note=text("",13,GREY,false);row(soundBox,note,9);
        hint=text("",13,GREY,false);hint.setGravity(Gravity.CENTER);hint.setLineSpacing(dp(2),1f);row(body,hint,13);
        LinearLayout footer=group(LinearLayout.VERTICAL);
        footer.setPadding(dp(margin),dp(4),dp(margin),dp(6));
        summary=text("",13,TEAL,true);summary.setGravity(Gravity.CENTER);row(footer,summary,0);
        LinearLayout actions=group(LinearLayout.HORIZONTAL);
        pause=text("暂停",17,TEAL,true);button(pause,0xffd9eeea,30);
        pause.setOnClickListener(v->sendControl(CaptureService.TOGGLE));
        add(actions,pause,dp(104),dp(56),0,0,0);
        start=text("开始录屏",18,WHITE,true);button(start,PRIMARY,30);
        start.setMinHeight(dp(56));start.setOnClickListener(v->{
            if(CaptureService.active)sendControl(CaptureService.STOP);
            else if(!busy())prepare();
        });
        add(actions,start,0,WRAP,0,0,1);row(footer,actions,8);
        TextView legal=text("仅限非商业使用  ·  Non-commercial use only",11,GREY,false);
        legal.setGravity(Gravity.CENTER);legal.setPadding(0,dp(7),0,dp(3));
        legal.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("SmallCircle Recorder 0.4.0")
                .setMessage("小圆录屏 · 仅限非商业使用\n\n未经权利人另行书面许可，禁止商业使用、售卖、付费捆绑、商业分发或在商业服务中使用本版软件及其修改版。非商业分享与修改须保留许可说明。\n\n本应用没有网络权限，录像保存在手机相册。完整许可和历史版本说明见项目 LICENSE。")
                .setPositiveButton("知道了",null).show());
        row(footer,legal,0);
        add(root,footer,dp(width),WRAP,0,0,0);setContentView(root);
    }

    private void changeCamera(int next){
        if(busy()||next==mode)return;
        if(next!=0&&!allowed(Manifest.permission.CAMERA)){
            pendingMode=next;requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);return;
        }
        if(next==3&&!CameraGroup.supportsDual(this)){
            message("系统未开放前后双摄组合，请选择单个镜头");return;
        }
        dropPreview();mode=next;refresh();
    }
    private void changeSound(int next){
        if(busy()||sound==next)return;
        if(next!=0&&!allowed(Manifest.permission.RECORD_AUDIO)){
            pendingSound=next;
            if(next==2)new AlertDialog.Builder(this).setTitle("授权手机内录")
                    .setMessage("Android 要求内录也申请录音权限。选择「手机内录」时，应用只采集允许录制的播放声音，不读取麦克风。")
                    .setPositiveButton("继续",(d,w)->requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO))
                    .setNegativeButton("取消",null).show();
            else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO);
            return;
        }
        sound=next;refresh();
    }
    private void dropPreview(){
        if(preview!=null){CameraGroup g=preview;preview=null;g.close();}
        previewReady=false;
    }
    private boolean allowed(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private boolean busy(){return CaptureService.active||awaiting||choosing;}
    private void message(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void refresh(){
        boolean active=CaptureService.active, locked=busy(), live=CaptureService.recording;
        if(active){
            mode=CaptureService.cameraMode;sound=CaptureService.soundMode;
            if(CaptureService.windowSizes!=null)sizes=CaptureService.windowSizes.clone();
            if(mode!=0)zoom=CaptureService.lensZoom.clone();
            if((mode&1)!=0 && live){
                int amount=CaptureService.beauty;
                beautyEnabled=amount>0;
                if(beautyEnabled)beautyLevel=Math.min(100,amount);
            }
        }
        if(!visible||mode==0||locked)dropPreview();
        select(cameraButtons,mode,locked);select(audioButtons,sound,locked);
        adjustments.setVisibility(mode==0?View.GONE:View.VISIBLE);
        showBeautyControls();
        int pick=-1;
        for(int i=0;i<3;i++)if(((mode&1)==0||sizes[0]==PRESETS[i])&&((mode&2)==0||sizes[1]==PRESETS[i]))pick=i;
        select(sizeButtons,pick,locked&&!live);
        for(int i=0;i<2;i++){
            zoomRows[i].setVisibility((mode&(1<<i))==0?View.GONE:View.VISIBLE);
            sliders[i].setEnabled(!locked||live);
            sliders[i].setProgress(Math.round((zoom[i]-1)*10));
            zoomLabels[i].setText(getString(R.string.scale_value,zoom[i]));
        }
        note.setText(SOUND_TIPS[sound]);
        playback.setVisibility(!locked && CaptureService.lastUri!=null?View.VISIBLE:View.GONE);
        summary.setText(getString(R.string.setup_summary,CAMERAS[mode],SOUNDS[sound]));
        lastShownSecond=-1;
        if(live)refreshTime();else tag.setText(active?CaptureService.lastMessage:"效果预览");
        pause.setVisibility(live?View.VISIBLE:View.GONE);pause.setText(CaptureService.paused?"继续":"暂停");
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)start.getLayoutParams();
        lp.leftMargin=live?dp(12):0;start.setLayoutParams(lp);
        boolean saving=active&&CaptureService.lastMessage.contains("保存");
        boolean waiting=mode!=0&&!locked&&!previewReady;
        start.setEnabled(!waiting&&!saving&&(active||!locked));
        start.setAlpha(start.isEnabled()?1f:.66f);
        start.setText(active?(live?"停止并保存":saving?"保存中…":"取消录屏"):locked?"准备中…":waiting?"正在打开镜头…":"开始录屏");
        start.setCompoundDrawablesWithIntrinsicBounds(!locked&&!waiting?R.drawable.ic_record:0,0,0,0);
        start.setCompoundDrawablePadding(dp(9));
        start.setPadding(dp(8),dp(4),dp(8),dp(4));
        if(!locked&&!waiting)start.post(()->{
            if(busy()||start.getWidth()==0||(mode!=0&&!previewReady))return;
            int x=Math.max(0,(start.getWidth()-dp(32)-(int)Math.ceil(start.getPaint().measureText("开始录屏")))/2-dp(2));
            start.setPadding(x,dp(4),x,dp(4));
        });
        hint.setText(mode!=0?"录制时长按圆窗 2 秒暂停，继续按到 3 秒停止。\n暂停后按满 2 秒松手即可继续。"
                :"在通知栏或回到这里暂停、继续和停止录屏。");
        if(visible&&mode!=0&&!locked&&preview==null){
            final int current=mode;
            preview=new CameraGroup(this,mode,sizes,pos,()->{
                if(preview!=null&&current==mode){previewReady=true;refresh();}
            },()->{
                dropPreview();mode=0;refresh();
                message(current==3?"双摄启动失败，请关闭占用摄像头的应用或选择单摄":"无法打开镜头，请检查权限或镜头占用");
            },null,null,null,()->false);
            preview.setZoomRatios(zoom);
            preview.setBeauty(beautyAmount());
            preview.setResizeListener(()->sample.post(()->{if(visible && preview!=null)refresh();}));
            preview.showIn(sample);
        }
    }
    @Override protected void onResume(){
        super.onResume();visible=true;
        if(screenPermission!=null)launch();
        else if(!CaptureService.active&&!choosing){
            if(!allowed(Manifest.permission.CAMERA))mode=0;
            if(!allowed(Manifest.permission.RECORD_AUDIO))sound=0;
        }
        poll.run();refresh();
    }
    @Override protected void onPause(){
        visible=false;main.removeCallbacks(poll);dropPreview();super.onPause();
    }
    private void refreshTime(){
        long seconds=CaptureService.elapsedMs()/1000;
        if(seconds==lastShownSecond)return;
        lastShownSecond=seconds;
        tag.setText(getString(CaptureService.paused?R.string.elapsed_paused:R.string.elapsed_live,
                android.text.format.DateUtils.formatElapsedTime(seconds)));
    }
    private final Runnable poll=new Runnable(){
        @Override public void run(){
            if(!visible)return;
            if(CaptureService.active){
                sawService=true;awaiting=false;
                if(hideOnStart&&CaptureService.recording){
                    hideOnStart=false;
                    if(hasControls())moveTaskToBack(true);
                }
            }else if(sawService||(awaiting&&SystemClock.elapsedRealtime()-requestTime>5000)){
                sawService=awaiting=hideOnStart=false;mode=0;refresh();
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
        return manager.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
    }
    private void prepare(){
        if(mode!=0&&!allowed(Manifest.permission.CAMERA)){mode=0;refresh();message("请重新选择并授权摄像头");return;}
        if(sound!=0&&!allowed(Manifest.permission.RECORD_AUDIO)){sound=0;refresh();message("请重新选择并授权录音");return;}
        if(mode!=0&&!Settings.canDrawOverlays(this)){
            new AlertDialog.Builder(this).setTitle("允许圆窗显示在其他应用上方")
                    .setMessage("在设置中找到「小圆录屏」（SmallCircle Recorder），开启显示悬浮窗。仅录屏幕时无需开启。")
                    .setPositiveButton("去设置",(d,w)->{
                        choosing=true;refresh();
                        try{startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:"+getPackageName())),OVERLAY);}
                        catch(RuntimeException e){cancel("请在系统设置中允许显示悬浮窗");}
                    }).setNegativeButton("取消",null).show();
            return;
        }
        if(Build.VERSION.SDK_INT>=33&&!allowed(Manifest.permission.POST_NOTIFICATIONS)&&!notified){
            notified=true;choosing=true;refresh();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTICE);return;
        }
        String details=mode!=0?"请选择「整个屏幕」，让圆窗一起入镜。长按 2 秒暂停，继续按到 3 秒停止。":"将录制整个屏幕。";
        if(beautyAmount()>0)details+="\n\n前置美颜已开启，"+beautyLabel()+"。";
        details+="\n\n"+SOUND_TIPS[sound];
        if((sound&2)!=0)details+=" 部分应用不允许内录。";
        details+="\n\n请留意屏幕上的私人消息。";
        details+=hasControls()?"可在通知栏暂停或停止。":"通知已关闭，请回到应用暂停或停止。";
        AlertDialog.Builder ask=new AlertDialog.Builder(this)
                .setTitle(getString(R.string.setup_summary,CAMERAS[mode],SOUNDS[sound])).setMessage(details)
                .setNegativeButton("取消",null).setPositiveButton(sound!=0?"继续":"无声录制",(d,w)->share());
        if(sound==0)ask.setNeutralButton("打开麦克风",(d,w)->{
            if(allowed(Manifest.permission.RECORD_AUDIO)){sound=1;refresh();prepare();}
            else{pendingSound=1;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},AUDIO_CONFIRM);}
        });
        ask.show();
    }
    private void share(){
        choosing=true;refresh();
        try{
            MediaProjectionManager mp=getSystemService(MediaProjectionManager.class);
            Intent ask=Build.VERSION.SDK_INT>=34?
                    mp.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()):
                    mp.createScreenCaptureIntent();
            startActivityForResult(ask,SCREEN);
        }catch(RuntimeException e){cancel("当前系统无法发起录屏");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] result){
        super.onRequestPermissionsResult(code,permissions,result);
        boolean ok=result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED;
        if(code==NOTICE){notified=true;choosing=false;refresh();if(!isFinishing())prepare();return;}
        if(code==CAMERA&&ok)changeCamera(pendingMode);
        if((code==AUDIO||code==AUDIO_CONFIRM)&&ok)sound=pendingSound;
        if(!ok)message("未获得授权，可在系统的应用权限中开启");
        refresh();
        if(code==AUDIO_CONFIRM&&ok&&!isFinishing())prepare();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==OVERLAY){
            choosing=false;
            if(!Settings.canDrawOverlays(this)){cancel("未获得悬浮窗权限，仍可选择仅屏幕");return;}
            if(!isFinishing())prepare();
        }else if(request==SCREEN){
            if(result!=RESULT_OK||data==null){cancel("已取消录屏");return;}
            screenPermission=data;if(visible)launch();
        }
    }
    private void cancel(String info){screenPermission=null;choosing=awaiting=hideOnStart=false;refresh();message(info);}
    private void launch(){
        Intent grant=screenPermission;screenPermission=null;
        if((mode!=0&&(!allowed(Manifest.permission.CAMERA)||!Settings.canDrawOverlays(this)))||
                (sound!=0&&!allowed(Manifest.permission.RECORD_AUDIO))){
            cancel("权限已变化，请检查后重新开始");return;
        }
        dropPreview();choosing=false;awaiting=hideOnStart=true;
        requestTime=SystemClock.elapsedRealtime();
        try{
            startForegroundService(new Intent(this,CaptureService.class).putExtra("data",grant)
                    .putExtra("mode",mode).putExtra("sound",sound).putExtra("sizes",sizes.clone())
                    .putExtra("beauty",beautyAmount())
                    .putExtra("positions",pos.clone()).putExtra("zoom",zoom.clone()));
        }catch(RuntimeException e){cancel("系统未允许启动录屏，请重新授权");}
    }
    private void sendControl(String action){
        if(CaptureService.active)startService(new Intent(this,CaptureService.class)
                .putExtra("wasPaused",CaptureService.paused).setAction(action));
    }
    private void openLast(){
        Uri uri=CaptureService.lastUri;if(uri==null)return;
        try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(RuntimeException e){message("请到手机相册的「小圆录屏」中查看");}
    }
}
