package app.inairos.toolkit;

/** Bounded presentation-only targets. Never grants authority to execute an action. */
final class PodAccessFrame {
    static final int SCROLL_UP=416,SCROLL_DOWN=417,MAX_BYTES=300_000;
    // [version, help-page, count, action,left,top,right,bottom ...]
    static boolean valid(int[] shape){
        if(shape==null||shape.length<3||shape[0]!=1||(shape[1]!=0&&shape[1]!=1)
                ||shape[2]<0||shape[2]>16||shape.length!=3+shape[2]*5)return false;
        boolean[] seen=new boolean[19];  // action ids 400..418 (416/417 are the scroll codes, never targets)
        for(int i=3;i<shape.length;i+=5){
            int id=shape[i]-400,l=shape[i+1],t=shape[i+2],r=shape[i+3],b=shape[i+4];
            if(id<0||id>=seen.length||id==16||id==17||seen[id]||l<0||t<0||r>416||b>416||r-l<40||b-t<40)return false;
            seen[id]=true;
            for(int x:new int[]{l,r})for(int y:new int[]{t,b})if((x-208L)*(x-208L)+(y-208L)*(y-208L)>208L*208L)return false;
        }
        return true;
    }
    static int hit(int[] s,float x,float y){
        if(!Float.isFinite(x)||!Float.isFinite(y)||!valid(s))return 0;
        for(int i=3;i<s.length;i+=5)if(x>=s[i+1]&&x<=s[i+3]&&y>=s[i+2]&&y<=s[i+4])return s[i];
        return 0;
    }
    interface Action{void accept(long revision,int action);}
    static final class Press {
        private boolean owned,cancelled;private long revision;private int armed;private float x,y;
        boolean owned(){return owned;}
        void cancel(){owned=false;cancelled=true;armed=0;}
        boolean event(int action,float px,float py,long current,int[] shape,Action send){
            boolean panel=current>0&&valid(shape);
            if(action==0){
                owned=panel;cancelled=!Float.isFinite(px)||!Float.isFinite(py);revision=current;x=px;y=py;
                armed=panel?hit(shape,px,py):0;return owned;
            }
            if(!owned)return panel;
            if(current!=revision||!panel||!Float.isFinite(px)||!Float.isFinite(py))cancelled=true;
            if(action==3||action==5||action==6)cancelled=true;
            if(action==1){
                owned=false;
                if(!cancelled){
                    if(armed!=0&&armed==hit(shape,px,py)&&Math.hypot(px-x,py-y)<18)send.accept(revision,armed);
                    else if(shape[1]==1&&Math.abs(py-y)>40&&Math.abs(py-y)>Math.abs(px-x)*1.3f)
                        send.accept(revision,py>y?SCROLL_UP:SCROLL_DOWN);
                }
            }
            return true;
        }
    }
    private PodAccessFrame(){}
}
