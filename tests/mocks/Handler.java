package android.os;
public class Handler {
    public Handler(Looper l) {}
    private java.util.Map<Runnable,Long> pending;
    public boolean postAtTime(Runnable r,long t) {
        if(pending==null) pending=new java.util.LinkedHashMap<>();
        pending.put(r,t); return true;
    }
    public void removeCallbacks(Runnable r) { if(pending!=null) pending.remove(r); }
    public void removeCallbacksAndMessages(Object token) { if(pending!=null) pending.clear(); }
    public void advance(long time) {
        if(pending==null) return;
        for(Runnable key : new java.util.ArrayList<>(pending.keySet())) {
            if(pending.containsKey(key) && pending.get(key)<=time) {
                pending.remove(key);
                key.run();
            }
        }
    }
}
