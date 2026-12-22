package cn.smallcircle.recorder;

final class MovementTest {
    public static void main(String[] args) {
        int dimTests = 0, dragTests = 0;
        for (int w : new int[]{360,480,720,1080,1220,1440,2160}) {
            for (int p : new int[]{22,28,34}) {
                for (int[] frame : new int[][] {{w,2*w-90},{2*w-90,w},{w-90,w/4},{w-120,w/3},{w-120,120},{w/2,0}}) {
                    int width = frame[0], height = frame[1];
                    int d = FaceBubble.diameter(w,p,48,width,height);
                    int wanted = (int)Math.round(w * p / 100.0);
                    assert d == (height == 0 ? wanted : Math.min(Math.min(width,height),wanted));
                    dimTests++;
                    for (int extent : frame) {
                        if (extent == 0) continue;
                        int max = extent-d;
                        for (int drag : new int[]{Integer.MIN_VALUE, -1, 0, max/2, max, max+1, Integer.MAX_VALUE}) {
                            int placed = FaceBubble.clamp(drag,max);
                            assert placed >= 0 && placed + d <= extent;
                            if (drag >= 0 && drag <= max) assert placed == drag;
                            else assert placed == (drag < 0 ? 0 : max);
                            dragTests++;
                        }
                    }
                }
            }
        }
        System.out.println(dimTests + " sizing and " + dragTests + " drag assertions passed");
    }
}
