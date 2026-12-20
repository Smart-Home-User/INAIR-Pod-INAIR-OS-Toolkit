package app.inairos.toolkit;

/** Pure 416px dial geometry and contact ownership. The bottom gap is not a wrap point. */
final class PodVolumeArc {
    static final float X=208f,Y=244f,RADIUS=168f,START=150f,SWEEP=240f;
    static final float MUTE_Y=260f,MUTE_RADIUS=64f;
    static final int ACTION_SET_BASE=3000,ACTION_MUTE=3101,ACTION_DOWN=3102,ACTION_UP=3103;
    static final float STEP_Y=194f,STEP_LEFT=112f,STEP_RIGHT=304f,STEP_RADIUS=22f;
    static final long HOLD_MS=400L,REPEAT_MS=180L,ACK_TIMEOUT_MS=1500L;
    static int stepAt(float x,float y){if(!Float.isFinite(x)||!Float.isFinite(y))return 0;
        return Math.hypot(x-STEP_LEFT,y-STEP_Y)<=STEP_RADIUS?-1:Math.hypot(x-STEP_RIGHT,y-STEP_Y)<=STEP_RADIUS?1:0;}
    private PodVolumeArc(){}
    static float angle(int percent){return START+SWEEP*Math.max(0,Math.min(100,percent))/100f;}
    static float thumbX(int percent){return X+(float)Math.cos(Math.toRadians(angle(percent)))*RADIUS;}
    static float thumbY(int percent){return Y+(float)Math.sin(Math.toRadians(angle(percent)))*RADIUS;}
    static int level(int percent,int maximum){return maximum<=0?0:Math.round(Math.max(0,Math.min(100,percent))*maximum/100f);}
    static int percent(int level,int maximum){return maximum<=0?0:Math.round(Math.max(0,Math.min(maximum,level))*100f/maximum);}
    static boolean centerHit(float x,float y){return Float.isFinite(x)&&Float.isFinite(y)&&Math.hypot(x-X,y-Y)<=MUTE_RADIUS;}
    static boolean arcHit(float x,float y){
        double radius=Math.hypot(x-X,y-Y);
        return Float.isFinite(x)&&Float.isFinite(y)&&Math.hypot(x-208f,y-208f)<=202f
                &&Math.hypot(x-320f,y-54f)>=34f
                &&radius>=RADIUS-26f&&radius<=RADIUS+26f&&!Float.isNaN(positionAngle(x,y));
    }
    /** A sideways swipe starting here doesn't turn the page: near the arc (wider than its grab band), not its gap. */
    static boolean guards(float x,float y){
        if(!Float.isFinite(x)||!Float.isFinite(y)||Math.hypot(x-208f,y-208f)>208f||Math.hypot(x-320f,y-54f)<34f)return false;
        double radius=Math.hypot(x-X,y-Y);
        return radius>=RADIUS-40f&&radius<=RADIUS+40f&&!Float.isNaN(positionAngle(x,y));
    }
    private static float dragAngle(float x,float y){
        // Only touchdown requires the narrow track. A captured drag may drift
        // inward or toward the screen edge without losing volume ownership.
        if(!Float.isFinite(x)||!Float.isFinite(y)
                ||Math.hypot(x-208f,y-208f)>216f
                ||Math.hypot(x-X,y-Y)<MUTE_RADIUS+16f)return Float.NaN;
        return positionAngle(x,y);
    }
    private static float positionAngle(float x,float y){
        float relative=((float)Math.toDegrees(Math.atan2(y-Y,x-X))-START+720f)%360f;
        if(relative<=SWEEP)return relative;
        // Small caps enlarge both endpoints without accepting the empty bottom gap.
        if(relative<SWEEP+12f)return SWEEP;
        if(relative>348f)return 0;
        return Float.NaN;
    }
    interface Commit {void setPercent(int percent);void toggleMute();default void step(int direction){}}
    static final class Drag {
        boolean active;
        private int mode,maximum,lastStep;
        private float downX,downY,lastAngle;
        private int preview=-1;
        private long previewUntil;
        int previewPercent(){return preview;}
        long reconcilePreview(long now,int max,int currentLevel){
            if(max!=maximum || max<=0){
                cancel();
            }else if(!active && preview>=0 && (currentLevel==lastStep || now>=previewUntil)){
                preview=-1;
            }
            return !active && preview>=0 ? Math.max(1L,previewUntil-now) : -1L;
        }
        private long downAt,nextRepeatAt,waitingAt;
        private int waitingLevel=-1;
        private boolean repeated;
        void cancel(){active=false;mode=0;preview=-1;previewUntil=0;lastAngle=Float.NaN;waitingLevel=-1;repeated=false;}
        void invalidateHold(){if(mode==4||mode==5){mode=3;waitingLevel=-1;}}
        private boolean stepMode(){return active&&(mode==4||mode==5);}
        long repeatDelay(long now,int max,int currentLevel){
            if(!stepMode())return -1L;
            int direction=mode==4?-1:1;
            if(max!=maximum||max<=0||currentLevel<0||currentLevel>max||now<downAt
                    ||(direction<0?currentLevel==0:currentLevel==max)){
                invalidateHold();return -1L;
            }
            if(waitingLevel>=0){
                if(currentLevel!=waitingLevel)waitingLevel=-1;
                else if(now-waitingAt>=ACK_TIMEOUT_MS){invalidateHold();return -1L;}
                else return Math.max(1L,Math.min(REPEAT_MS,ACK_TIMEOUT_MS-(now-waitingAt)));
            }
            return Math.max(0L,nextRepeatAt-now);
        }
        void repeat(long now,int max,int currentLevel,Commit commit){
            if(repeatDelay(now,max,currentLevel)!=0L)return;
            int direction=mode==4?-1:1;
            repeated=true;waitingLevel=currentLevel;waitingAt=now;nextRepeatAt=now+REPEAT_MS;
            commit.step(direction);
        }
        boolean event(int action,float x,float y,long time,int currentPercent,int maximum,Commit commit){
            return event(action,x,y,time,currentPercent,maximum,level(currentPercent,maximum),commit);
        }
        boolean event(int action,float x,float y,long time,int currentPercent,int maximum,int currentLevel,Commit commit){
            if(action==0){
                cancel();if(maximum<=0)return false;
                int step=stepAt(x,y);
                mode=step<0?4:step>0?5:arcHit(x,y)?1:centerHit(x,y)?2:0;
                if(mode==0)return false;
                active=true;this.maximum=maximum;downX=x;downY=y;downAt=time;
                nextRepeatAt=time+HOLD_MS;
                lastStep=currentLevel;
                lastAngle=mode==1?positionAngle(x,y):Float.NaN;
                return true; // Touching the arc never jumps directly to a new level.
            }
            if(!active)return false;
            if(action==3){cancel();return true;}
            if(maximum!=this.maximum||maximum<=0){cancel();return true;}
            if(action==5||action==6){mode=3;preview=-1;waitingLevel=-1;return true;} // Multi-touch retains ownership until all-up.
            if(action==2||action==1){
                if((mode==4||mode==5)&&(Math.hypot(x-downX,y-downY)>12f||stepAt(x,y)!=(mode==4?-1:1)))mode=3;
                if(mode==2&&(Math.hypot(x-downX,y-downY)>16f||!centerHit(x,y)))mode=3;
                if(mode==1){
                    float next=dragAngle(x,y);
                    // A tap on the track is harmless. After a deliberate drag, its angle
                    // selects the volume directly, including between Android's audio steps.
                    boolean moved=preview>=0 || Math.hypot(x-downX,y-downY)>=4f;
                    boolean crossedGap=(lastAngle<SWEEP*.2f && next>SWEEP*.8f)
                            || (lastAngle>SWEEP*.8f && next<SWEEP*.2f);
                    if(moved && !Float.isNaN(next) && !crossedGap){
                        lastAngle=next;
                        preview=Math.round(next*100f/SWEEP);
                        int step=level(preview,maximum);
                        if(step!=lastStep){
                            lastStep=step;
                            commit.setPercent(preview);
                        }
                    }
                }
                if(action==1){
                    boolean mute=mode==2&&time>=downAt&&time-downAt<=600L;
                    int step=(mode==4?-1:mode==5?1:0);
                    boolean clean=!repeated&&time>=downAt&&time-downAt<=600L;
                    if(mode==1 && preview>=0 && lastStep!=currentLevel){
                        active=false;mode=0;preview=percent(lastStep,maximum);
                        previewUntil=time+ACK_TIMEOUT_MS;
                    }else cancel();
                    if(mute)commit.toggleMute();else if(clean&&step!=0&&((step<0&&currentLevel>0)||(step>0&&currentLevel<maximum)))commit.step(step);
                }
            }
            return true;
        }
    }
}
