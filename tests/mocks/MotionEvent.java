package android.view;
public class MotionEvent {
   int action, index; float x,y,x1,y1;
   private boolean multiple;
   private long time;
   public MotionEvent at(long time) {this.time=time;return this;}
   public long getEventTime() {return time;}
   public MotionEvent withSecond(float x1,float y1) {
       this.x1=x1;this.y1=y1;multiple=true;return this;
   }
   public MotionEvent(int action,float x,float y) { this.action=action; this.x=x; this.y=y; }
   public MotionEvent(int index,float x,float y,float x1,float y1) {
       this(6,x,y); this.index=index; this.x1=x1; this.y1=y1;
   }
   public int getActionIndex(){return index;}
   public int getPointerCount(){return action==6 || multiple ?2:1;}
   public float getRawX(int i){return i==0?x:x1;}
   public float getRawY(int i){return i==0?y:y1;}
   public int getActionMasked(){return action;}
   public float getRawX(){return x;}
   public float getRawY(){return y;}
}
