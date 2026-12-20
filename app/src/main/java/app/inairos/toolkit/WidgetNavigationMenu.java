package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import java.util.ArrayList;

/** Owned, scrollable options surface within the Pod circle. Opening release never selects an option. */
final class WidgetNavigationMenu {
    static final int ARRANGE=100, HIDDEN=101, BACK=102, CONFIRM_HIDE=103;
    record Row(String title,String description,int action,int page){}
    final ArrayList<Row> rows=new ArrayList<>();
    boolean open, confirm, hiddenView;
    int selected=-1;
    float offset;
    private boolean contact,moved,invalid;
    private float downX,downY,downOffset;
    private int pressed=-1;
    private boolean railGesture,railDragging;
    private int railArrow;
    private float railGrab;
    static final float TOP_CONTROLS_BOTTOM=62f;
    static final float OPTIONS_X=96f, OPTIONS_Y=54f;
    private static final float ROWS_TOP=115f, ROWS_BOTTOM=335f;
    private static final float VIEWPORT_HEIGHT=ROWS_BOTTOM-ROWS_TOP;
    // Match the Android Widget page's top-left Menu target.
    static boolean optionsAt(float x,float y){return Float.isFinite(x)&&Float.isFinite(y)
            &&Math.hypot(x-OPTIONS_X,y-OPTIONS_Y)<30f;}
    void show(WidgetNavigationState state,int page){show(state,page,-1);}
    void show(WidgetNavigationState state,int page,int preferred){
        close();open=true;selected=page;
        rows.add(new Row(state.independent?"Switch to widget page order":"Switch to shortcuts only",
                state.independent?"Arrange buttons and pages together.":"Arrange buttons only.",WidgetNavigationState.SWITCH,-1));
        if(page>=0&&WidgetNavigationState.contains(state.enabled,page))
            rows.add(new Row(page==preferred?"Preferred widget ✓":"Make preferred widget","",WidgetNavigationState.SET_PREFERRED,page));
        rows.add(new Row(state.independent?"Reorder shortcuts":"Reorder pages","",ARRANGE,page));
        rows.add(new Row("Show hidden…","",HIDDEN,-1));
        if(page>=0&&page!=WidgetPages.SHORTCUTS){
            if(state.independent)rows.add(new Row("Hide from list","You can still swipe to this widget.",WidgetNavigationState.HIDE_SHORTCUT,page));
            if(java.util.Arrays.stream(state.enabled).filter(id->id!=WidgetPages.SHORTCUTS).count()>1)
                rows.add(new Row("Hide widget page…","Keep its content and settings.",CONFIRM_HIDE,page));
        }
        if((page<0||page==WidgetPages.SHORTCUTS)&&WidgetNavigationState.contains(state.enabled,WidgetPages.SHORTCUTS))
            rows.add(new Row("Hide Widget Navigation…","Restore it from the app.",CONFIRM_HIDE,WidgetPages.SHORTCUTS));
    }
    void showHidden(WidgetNavigationState state){
        rows.clear();offset=0;hiddenView=true;
        for(int id:state.full){
            if(!WidgetNavigationState.contains(state.enabled,id))rows.add(new Row(WidgetShortcutList.label(id),"Show widget page",WidgetNavigationState.SHOW_PAGE,id));
            else if(id!=WidgetPages.SHORTCUTS&&state.independent&&WidgetNavigationState.contains(state.hidden,id))rows.add(new Row(WidgetShortcutList.label(id),"Show shortcut button",WidgetNavigationState.SHOW_SHORTCUT,id));
        }
    }
    void confirmHide(int page){rows.clear();offset=0;confirm=true;selected=page;
        rows.add(new Row(page==WidgetPages.SHORTCUTS?"Hide Widget Navigation?":"Hide this widget page?",
                page==WidgetPages.SHORTCUTS?"Restore in the app's Widget Deck.":"Restore it from Show hidden.",WidgetNavigationState.HIDE_PAGE,page));}
    private boolean separated(int index){return index>0&&rows.get(index).action==CONFIRM_HIDE&&rows.get(index).page==WidgetPages.SHORTCUTS;}
    private boolean rightHalf(int index){return !hiddenView&&!confirm&&index>0
            &&rows.get(index).action==HIDDEN&&rows.get(index-1).action==ARRANGE;}
    private boolean leftHalf(int index){return index+1<rows.size()&&rightHalf(index+1);}
    private boolean compact(int index){return leftHalf(index)||rightHalf(index);}
    float rowHeight(int index){return compact(index)?44f:50f;}
    float rowLeft(int index){return rightHalf(index)?205.5f:77f;}
    float rowRight(int index){return leftHalf(index)?197.5f:326f;}
    float rowTop(int index){
        float y=ROWS_TOP+index*54f;
        for(int i=1;i<=index;i++){
            if(rightHalf(i))y-=54f;
            if(i<index&&rightHalf(i))y-=6f;
            if(separated(i))y+=4f;
        }
        return y;
    }
    private float contentHeight(){return rows.isEmpty()?0:rowTop(rows.size()-1)-ROWS_TOP+rowHeight(rows.size()-1)+4f;}
    float maxOffset(){return Math.max(0,contentHeight()-VIEWPORT_HEIGHT);}
    private int at(float x,float y){
        if(y>=341&&y<=382&&x>=80&&x<=336)return -2;
        if(x<77||x>326||y<ROWS_TOP||y>ROWS_BOTTOM)return -1;
        float pos=y+offset;
        for(int i=0;i<rows.size();i++){
            float top=rowTop(i);
            if(x>=rowLeft(i)&&x<=rowRight(i)&&pos>=top&&pos<=top+rowHeight(i))return i;
        }
        return -1;
    }
    Row event(int action,float x,float y){
        if(!open){cancelContact();return null;}
        if(action==MotionEvent.ACTION_DOWN){
            contact=true;moved=false;invalid=false;downX=x;downY=y;downOffset=offset;pressed=at(x,y);
            railGesture=maxOffset()>0&&railContains(x,y);railDragging=false;railArrow=0;
            if(railGesture){
                pressed=-1;
                float height=railThumbHeight(),top=133f+(195f-height)*offset/maxOffset();
                railArrow=y<top?-1:y>top+height?1:0;
                railGrab=y>=top&&y<=top+height?y-top:height*.5f;
                railDragging=railArrow==0;
            }
        }
        if(!contact)return null;
        if(!Float.isFinite(x)||!Float.isFinite(y)||action!=MotionEvent.ACTION_DOWN&&action!=MotionEvent.ACTION_MOVE&&action!=MotionEvent.ACTION_UP){invalid=true;return null;}
        if(railGesture){
            if(invalid)return null;
            if(Math.hypot(x-downX,y-downY)>12f){moved=true;railDragging=true;}
            if(railDragging&&(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP))railMove(y);
            if(action==MotionEvent.ACTION_UP){
                if(!moved&&!railDragging&&railContains(x,y)
                        &&railArrow!=0&&railDirection(y)==railArrow)
                    offset=Math.max(0f,Math.min(maxOffset(),offset+railArrow*VIEWPORT_HEIGHT*2f/3f));
                cancelContact();
            }
            return null;
        }
        if(action==MotionEvent.ACTION_MOVE){if(Math.hypot(x-downX,y-downY)>12)moved=true;
            if(moved&&pressed!=-2&&!invalid)offset=Math.max(0,Math.min(maxOffset(),downOffset-(y-downY)));}
        if(action==MotionEvent.ACTION_UP){contact=false;boolean tap=!moved&&!invalid&&Math.hypot(x-downX,y-downY)<=12&&pressed==at(x,y);
            if(tap&&pressed==-2)return new Row("","",BACK,-1);
            if(tap&&pressed>=0)return rows.get(pressed);
        }
        return null;
    }
    private static boolean railContains(float x,float y){
        return Float.isFinite(x)&&Float.isFinite(y)&&x>=330f&&x<=352f&&y>=101f&&y<=365f;
    }
    private float railThumbHeight(){return Math.max(24f,195f*VIEWPORT_HEIGHT/contentHeight());}
    private int railDirection(float y){
        float height=railThumbHeight(),top=133f+(195f-height)*offset/maxOffset();
        return y<top?-1:y>top+height?1:0;
    }
    private void railMove(float y){
        float progress=(y-133f-railGrab)/Math.max(1f,195f-railThumbHeight());
        offset=Math.max(0f,Math.min(1f,progress))*maxOffset();
    }
    void cancelContact(){contact=false;invalid=true;railGesture=false;railDragging=false;railArrow=0;pressed=-1;}
    void close(){open=false;confirm=false;hiddenView=false;rows.clear();offset=0;cancelContact();}
    void draw(Context context,Canvas c){
        if(!open)return;Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);SafeBitmapText t=SafeBitmapText.get(context);
        p.setColor(0xD8000000);c.drawCircle(208,208,208,p);
        p.setColor(PodUi.BG);c.drawRoundRect(new RectF(60,74,356,383),20,20,p);
        t.draw(c,p,confirm?"Hide page":hiddenView?"Hidden widgets":selected>=0?WidgetShortcutList.label(selected):"Navigation options",208,102,18,PodUi.TEXT,Paint.Align.CENTER,true);
        int save=c.save();c.clipRect(77,ROWS_TOP,326,ROWS_BOTTOM);
        if(rows.isEmpty())t.draw(c,p,"Nothing hidden",208,230,15,PodUi.SECONDARY,Paint.Align.CENTER,false);
        for(int i=0;i<rows.size();i++){
            Row row=rows.get(i);float y=rowTop(i)-offset;
            float left=rowLeft(i),right=rowRight(i),height=rowHeight(i);
            if(separated(i)){
                p.setColor(PodUi.BORDER);p.setStrokeWidth(1f);c.drawLine(87,y-4,316,y-4,p);
            }
            p.setColor(contact&&!moved&&!invalid&&pressed==i?PodWidgetControlPalette.PRESSED_FILL:PodWidgetControlPalette.ROW_FILL);
            c.drawRoundRect(new RectF(left,y,right,y+height),10,10,p);
            if(compact(i)){
                float size=13f;
                String label=t.ellipsize(row.title,right-left-12f,size,false);
                t.draw(c,p,label,(left+right)*.5f,y+height*.5f-t.bounds(label,size,false).centerY(),
                        size,PodUi.TEXT,Paint.Align.CENTER,false);
            }else t.draw(c,p,row.title,87,y+(row.description.isEmpty()?31:22),14,PodUi.TEXT,Paint.Align.LEFT,false);
            if(!row.description.isEmpty())t.draw(c,p,row.description,87,y+40,11,PodUi.SECONDARY,Paint.Align.LEFT,false);
        }
        c.restoreToCount(save);
        if(maxOffset()>0){
            float railTop=133f, railBottom=328f;
            float railHeight=railBottom-railTop;
            float h=Math.max(24,railHeight*VIEWPORT_HEIGHT/contentHeight());float y=railTop+(railHeight-h)*offset/maxOffset();
            ScrollRailArtwork.track(c,p,339,railTop,railBottom,y,h,1f,ScrollRailArtwork.POD,contact&&railGesture&&!invalid);
            ScrollRailArtwork.arrows(c,p,339,116f,350f,1f,ScrollRailArtwork.POD,offset>.5f,offset<maxOffset()-.5f,contact&&railGesture&&!invalid);
        }
        t.draw(c,p,confirm?"Cancel":hiddenView?"Back":"Done",208,367,15,PodUi.CYAN,Paint.Align.CENTER,false);
    }
}
