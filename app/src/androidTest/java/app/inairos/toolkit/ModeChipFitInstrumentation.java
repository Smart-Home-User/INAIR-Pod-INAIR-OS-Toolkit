package app.inairos.toolkit;

public final class ModeChipFitInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            for(int update=0;update<10;update++) {
                float[] pod=PodWindowHost.podWidgetPlacement(416,416);
                if(pod[0]!=1f||pod[1]!=0f||pod[2]!=0f)throw new AssertionError("Widgets must cover physical Pod edge to edge");
            }
            for(int[] invalid:new int[][]{{415,416},{416,415},{3840,2160},{0,0}}) {
                boolean rejected=false;
                try{PodWindowHost.podWidgetPlacement(invalid[0],invalid[1]);}catch(IllegalArgumentException expected){rejected=true;}
                if(!rejected)throw new AssertionError("Reject non-Pod widget geometry");
            }
            for (int[] d : new int[][] {{416,416},{810,1080},{1440,1080},{1920,1080},{3840,1080},{3840,2160}}) {
                for (int[] b : new int[][] {{1552,180},{3000,500},{500,3000},{992,158}}) {
                    float[] p = PodWindowHost.modeChipPlacement(b[0],b[1],d[0],d[1]);
                    float margin = Math.min(d[0],d[1])*0.04f;
                    if (p[0] > 1 || p[0] <= 0 || p[1] < margin-0.01f || p[2] < margin-0.01f
                            || p[1]+b[0]*p[0] > d[0]-margin+0.01f
                            || p[2]+b[1]*p[0] > d[1]-margin+0.01f)
                        throw new AssertionError("Clipped banner");
                }
            }
            result.putString("result", "PASS: Pod widgets remain unscaled and edge-to-edge; popup safe margins unchanged for portrait, landscape, wide and 4K");
            finish(-1,result);
        } catch (Throwable e) { result.putString("result", "FAIL: "+e); finish(0,result); }
    }
}
