package app.inairos.toolkit;

import android.graphics.*;
import static app.inairos.toolkit.LgRemotePanel.*;
import static app.inairos.toolkit.PodWidgetControlPalette.*;
import static app.inairos.toolkit.BluetoothMouseArtwork.*;

final class TvDevicePickerFace {
    private static void text(Canvas c,Paint p,SafeBitmapText f,String value,float x,float y,float size,int color,boolean bold,int width){
        f.draw(c,p,f.ellipsize(value,width,size,bold),x,y,size,color,Paint.Align.CENTER,bold);
    }
    static void draw(android.content.Context context,Canvas c,Paint p,SafeBitmapText f,Frame frame){
        int[] keys=frame.keys();
        if(keys[0]==PAIRED){paired(c,p,f,frame);return;}
        if(LgRemotePanel.keypad(keys[0])){keypad(c,p,f,frame);return;}
        text(c,p,f,frame.title(),208,76,18,PodUi.TEXT,true,194);
        boolean enabled=keys[DEVICE]!=0;
        box(c,p,new RectF(82,91,334,129),enabled?FILL:DISABLED_FILL,enabled?BORDER:DISABLED_BORDER,16);
        text(c,p,f,frame.device(),198,115,14,enabled?PodUi.TEXT:PodUi.DISABLED_TEXT,true,198);
        chevron(c,p,312,110,5,enabled?PodUi.CYAN:PodUi.DISABLED_TEXT,0);
        text(c,p,f,frame.hint(),208,161,14,PodUi.SECONDARY,false,300);
        if(frame.rows().length!=0){
            box(c,p,new RectF(119,210,273,257),SELECTED_FILL,SELECTED_BORDER,19);
            text(c,p,f,frame.rows()[0],196,239,16,PodUi.TEXT,true,150);
        }else{
            text(c,p,f,enabled?"Use the device selector above":"Choose TVs or Streaming",208,289,13,PodUi.SECONDARY,false,290);
            text(c,p,f,enabled?"to choose or pair a device.":"to turn on network controls.",208,307,13,PodUi.SECONDARY,false,270);
        }
        if(keys[REFRESH]!=0){
            BluetoothMouseArtwork.drawGuideButton(context,c,p,f,guideCenter(keys));
        }
    }

    static final String PAIR_TV="Pair a TV",PAIR_STREAMING="Pair a streaming device",PAIR_DEVICE="Pair a device",ADD_IR="Add an IR remote",IR_BLASTERS="Compatible IR blasters";
    /** Where the All, TVs and Streaming tabs end. IR takes the rest. */
    static final float ALL_END=122,TVS_END=184,STREAMING_END=288;
    private static final float TAB_LEFT=64,TAB_TOP=92,TAB_RIGHT=352,TAB_BOTTOM=136,TAB_RADIUS=17;
    private static void paired(Canvas c,Paint p,SafeBitmapText f,Frame frame){
        int[] keys=frame.keys();
        int tab=keys[ALL]==0?0:keys[TVS]==0?1:keys[STREAMING]==0?2:3;
        boolean empty=frame.rows().length==0;
        // Between the status icons and the tabs, clear of Back and Close.
        boolean add=keys[ADD]!=0;
        // Without a blaster the IR tab's link opens the compatible blasters (an open link, not an add one).
        boolean info=tab==3 && IrBlaster.NEEDS.equals(frame.hint());
        // A group with none of this tab's devices keeps the top link: the list's own empty page isn't shown.
        boolean top=!empty || keys[GROUP]!=0;
        if(top && add && info)PodEmptyFace.openLink(c,p,f,IR_BLASTERS,208,(44+TAB_TOP)/2f,15,186);
        else if(top && add)PodEmptyFace.link(c,p,f,tab==0?PAIR_DEVICE:tab==1?PAIR_TV:tab==2?PAIR_STREAMING:ADD_IR,208,(44+TAB_TOP)/2f,15,166);
        box(c,p,new RectF(TAB_LEFT,TAB_TOP,TAB_RIGHT,TAB_BOTTOM),0xff111a21,0xff425361,TAB_RADIUS);
        float[] edges={TAB_LEFT,ALL_END,TVS_END,STREAMING_END,TAB_RIGHT};
        // Only the outer corners of the selected tab are round.
        float l=tab==0?TAB_RADIUS-1:0,r=tab==3?TAB_RADIUS-1:0;
        Path half=new Path();
        half.addRoundRect(new RectF(edges[tab]+(tab==0?.75f:0),TAB_TOP+.75f,edges[tab+1]-(tab==3?.75f:0),TAB_BOTTOM-.75f),
                new float[]{l,l,r,r,r,r,l,l},Path.Direction.CW);
        p.setStyle(Paint.Style.FILL);p.setColor(0xff214352);c.drawPath(half,p);
        // A thin line parts the two tabs that aren't selected.
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.1f);p.setColor(0xff34444f);
        for(int i=1;i<4;i++)if(i!=tab && i!=tab+1)c.drawLine(edges[i],TAB_TOP+11,edges[i],TAB_BOTTOM-11,p);
        p.setStyle(Paint.Style.FILL);
        String[] names={"All","TVs","Streaming","IR"};
        for(int i=0;i<4;i++)text(c,p,f,names[i],(edges[i]+edges[i+1])/2,119,14,i==tab?PodUi.TEXT:PodUi.SECONDARY,true,Math.round(edges[i+1]-edges[i]-8));
        if(keys[NETWORK_ENABLE]!=0){
            text(c,p,f,"Network media controls",208,181,18,PodUi.TEXT,true,312);
            text(c,p,f,tab==2?"Turn on to use streaming devices":"Turn on to use TVs",208,211,14,PodUi.SECONDARY,false,308);
            text(c,p,f,"on your network.",208,231,14,PodUi.SECONDARY,false,300);
            box(c,p,new RectF(128,254,288,302),SELECTED_FILL,SELECTED_BORDER,19);
            text(c,p,f,"Turn on",208,284,16,PodUi.TEXT,true,135);
            return;
        }
        boolean grouped=keys[GROUP]!=0;
        if(grouped)groupMenu(c,p,f,frame.title());
        if(empty && grouped){
            text(c,p,f,frame.hint(),208,206,13,PodUi.SECONDARY,false,280);
            return;
        }
        if(empty){
            PodEmptyFace.icon(c,p,tab==2?PodEmptyFace.STREAMING:PodEmptyFace.TV,193);
            text(c,p,f,frame.title(),208,255,18,PodUi.TEXT,true,300);
            if(add && info)PodEmptyFace.openLink(c,p,f,frame.hint(),208,292,15,280);
            else if(add)PodEmptyFace.link(c,p,f,frame.hint(),208,292,17,260);
            else text(c,p,f,frame.hint(),208,290,13,PodUi.SECONDARY,false,270);
            return;
        }
        if(!grouped)text(c,p,f,frame.title(),208,169,19,PodUi.TEXT,true,300);
        text(c,p,f,frame.hint(),208,grouped?195:191,13,PodUi.SECONDARY,false,280);
        DeviceListScroll.draw(c,p,f,frame);
    }
    /** The group menu where the title was: the group shown, and a chevron that opens the others. */
    static void groupMenu(Canvas c,Paint p,SafeBitmapText f,String label){
        RemoteFace.picker(c,p,163,176,32);
        float size=15;
        while(size>11 && f.width(label,size,true)>132)size-=.5f;
        text(c,p,f,label,198,169.5f,size,PodUi.TEXT,true,140);
        PodKeyArtwork.chevron(c,278,163,180,.5f,PodUi.CYAN,2.4f);
    }
    static void guide(Canvas c,Paint p,SafeBitmapText f,Frame frame){
        text(c,p,f,frame.title(),208,80,18,PodUi.TEXT,true,242);
        IrCatalogProgress.Reading progress=frame.progress();
        if(progress!=null){
            if(progress.percent()>=0){
                text(c,p,f,progress.percent()+"%",208,153,34,PodUi.CYAN,true,220);
                p.setStyle(Paint.Style.FILL);
                p.setColor(PodUi.CONTROL_BORDER);
                c.drawRoundRect(80,173,336,183,5,5,p);
                if(progress.percent()>0){
                    p.setColor(PodUi.CYAN);
                    c.drawRoundRect(80,173,80+256*progress.percent()/100f,183,5,5,p);
                }
                text(c,p,f,progress.amount(),208,217,16,PodUi.TEXT,true,286);
                text(c,p,f,progress.status(),208,247,15,PodUi.SECONDARY,false,292);
            }else{
                text(c,p,f,progress.amount(),208,170,19,PodUi.TEXT,true,280);
                text(c,p,f,progress.status(),208,205,16,PodUi.CYAN,true,266);
                text(c,p,f,"Your saved catalog stays available.",208,250,13,PodUi.SECONDARY,false,280);
            }
        }
        String[] lines=frame.rows();
        for(int i=0;i+2<lines.length;i+=3){
            int y=114+i/3*65;
            text(c,p,f,lines[i],208,y,15,PodUi.TEXT,true,248);
            text(c,p,f,lines[i+1],208,y+20,13,PodUi.TEXT,false,284);
            text(c,p,f,lines[i+2],208,y+36,13,PodUi.TEXT,false,284);
        }
        box(c,p,new RectF(132,311,284,355),SELECTED_FILL,SELECTED_BORDER,19);
        text(c,p,f,frame.input().isEmpty()?"Paired devices":frame.input(),208,338,15,PodUi.TEXT,true,142);
    }
    static float guideCenter(int[] keys){return keys[FIRST]==0?208f:BluetoothMouseLayout.GUIDE_CX;}
    static final String[] DIGITS={"1","2","3","4","5","6","7","8","9",".","0","⌫"};
    private static final String[] CODE_NUMBERS = {"1","2","3","4","5","6","7","8","9","A–F","0","⌫"};
    private static final String[] CODE_HEX = {"A","B","C","D","E","F","","","","0–9","","⌫"};
    static String[] keypadLabels(int mode) {
        if (mode == CODE_DIGITS) return CODE_NUMBERS;
        if (mode == CODE_LETTERS) return CODE_HEX;
        return DIGITS;
    }
    static final int KEY_LEFT=92, KEY_TOP=149, KEY_W=77, KEY_H=41;
    static int digitAt(float x,float y){
        if(x<KEY_LEFT||x>=KEY_LEFT+3*KEY_W||y<KEY_TOP||y>=KEY_TOP+4*KEY_H)return 0;
        return 1+(int)((x-KEY_LEFT)/KEY_W)+3*(int)((y-KEY_TOP)/KEY_H);
    }
    private static void keypad(Canvas c,Paint p,SafeBitmapText f,Frame frame){
        boolean channel=frame.hint().isEmpty();
        if(channel){
            text(c,p,f,frame.title(),208,86,14,PodUi.SECONDARY,false,194);
            text(c,p,f,frame.device().isEmpty()?"Channel":frame.device(),208,122,frame.device().isEmpty()?20:27,
                    frame.device().isEmpty()?PodUi.DISABLED_TEXT:PodUi.TEXT,true,258);
        }else{
            text(c,p,f,frame.title(),208,76,18,PodUi.TEXT,true,194);
            text(c,p,f,frame.device().isEmpty()?"—":frame.device(),208,110,18,PodUi.TEXT,true,258);
            text(c,p,f,frame.hint(),208,136,12,PodUi.SECONDARY,false,284);
        }
        String[] labels = frame.keys()[0]==NAME_ENTRY?java.util.Arrays.copyOfRange(frame.rows(),1,13):keypadLabels(frame.keys()[0]);
        for(int i=0;i<labels.length;i++){
            if (labels[i].isEmpty()) continue;
            float x=208+(i%3-1)*KEY_W,y=KEY_TOP+KEY_H*(i/3+.5f);
            boolean on=frame.keys()[i+1]!=0;
            int color=on?PodKeyArtwork.GLYPH:PodKeyArtwork.GLYPH_OFF;
            PodKeyArtwork.key(c,x,y,70,35,on,false);
            switch(labels[i]){
                case "⌫" -> erase(c,x,y,color);
                case "-" -> PodKeyArtwork.bar(c,color,x,y,11,2.6f);
                case "." -> PodKeyArtwork.bar(c,color,x,y+5,4.4f,4.4f);
                default -> text(c,p,f,labels[i],x,y+(labels[i].length()==1?6.8f:5.3f),labels[i].length()==1?19:15,color,true,60);
            }
        }
        boolean ready=frame.keys()[SUBMIT]!=0;
        if(frame.keys()[KEYPAD_CANCEL]!=0){
            // Pairing: Cancel beside the blue button.
            float cancelX=(CANCEL_LEFT+CANCEL_RIGHT)/2f,submitX=(SPLIT_SUBMIT_LEFT+SPLIT_SUBMIT_RIGHT)/2f;
            PodKeyArtwork.key(c,cancelX,344,CANCEL_RIGHT-CANCEL_LEFT,38,true,false);
            text(c,p,f,"Cancel",cancelX,349.6f,16,PodUi.CYAN,true,88);
            PodKeyArtwork.blue(c,submitX,344,SPLIT_SUBMIT_RIGHT-SPLIT_SUBMIT_LEFT,38,ready,false);
            text(c,p,f,frame.rows()[0],submitX,349.6f,16,ready?PodUi.TEXT:PodKeyArtwork.GLYPH_OFF,true,88);
            return;
        }
        if(frame.keys()[KEYPAD_PREV]!=0 && frame.rows().length>=15){
            // Typing: Prev and Next either side of a narrower Save, each showing the letters it goes to.
            pageKey(c,p,f,104,true,frame.rows()[13]);
            pageKey(c,p,f,312,false,frame.rows()[14]);
            PodKeyArtwork.blue(c,208,344,NARROW_SUBMIT_RIGHT-NARROW_SUBMIT_LEFT,38,ready,false);
            text(c,p,f,frame.rows()[0],208,349.6f,16,ready?PodUi.TEXT:PodKeyArtwork.GLYPH_OFF,true,104);
            return;
        }
        PodKeyArtwork.blue(c,208,344,136,38,ready,false);
        text(c,p,f,frame.rows()[0],208,349.6f,16,ready?PodUi.TEXT:PodKeyArtwork.GLYPH_OFF,true,118);
        if(frame.ir()!=null)IrFace.tvMarks(c,p,frame);
    }
    /** Prev (left, chevron first) or Next (right, chevron last) on the typing keypad. */
    private static void pageKey(Canvas c,Paint p,SafeBitmapText f,float x,boolean prev,String label){
        PodKeyArtwork.key(c,x,344,64,38,true,false);
        PodKeyArtwork.chevron(c,x+(prev?-19:19),344,prev?-90:90,.5f,PodKeyArtwork.GLYPH,2.4f);
        f.draw(c,p,label,x+(prev?6:-6),348.6f,13,0xffccdae3,Paint.Align.CENTER,true);
    }
    private static void erase(Canvas c,float x,float y,int color){
        Path mark=new Path();
        mark.moveTo(x-10,y);mark.lineTo(x-4.5f,y-6.5f);mark.lineTo(x+10,y-6.5f);mark.lineTo(x+10,y+6.5f);mark.lineTo(x-4.5f,y+6.5f);mark.close();
        mark.moveTo(x,y-2.7f);mark.lineTo(x+5.4f,y+2.7f);mark.moveTo(x,y+2.7f);mark.lineTo(x+5.4f,y-2.7f);
        c.drawPath(mark,PodKeyArtwork.line(color,1.8f));
    }
}
