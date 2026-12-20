package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Path;
import android.view.MotionEvent;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.IntConsumer;

/** Circular debugging page; all private data is transient and never printed. */
final class PodDebuggingWidget {
    static final int CONFIRM_OFF=1,PAIRING=2,CLIENTS=3,DETAIL=4,CONFIRM_FORGET=5;
    static final int TOGGLE=300,START_PAIR=301,DEVICES=302,BACK=303,DISABLE=304,
            REFRESH=305,NEXT=306,PREVIOUS=307,ASK_FORGET=308,FORGET=309,KEEP_AWAKE=310;
    static final int CLIENT_BASE=320;
    static final int CLIENT_ROWS=4;
    static final int DETAIL_LINES=5;
    static final String STILL_LISTED="Still listed · try restarting Pod";
    static final float RELOAD_X=318,RELOAD_Y=120;
    static final float CLIENT_TOP=140,CLIENT_STEP=52,CLIENT_HEIGHT=48,CLIENT_FOOTER_Y=368;
    static final float HEADER_BOTTOM=68,MAIN_CONTENT_TOP=112;
    static final float STATUS_TEXT_SIZE=13,STATUS_TEXT_WIDTH=270,STATUS_TEXT_Y=322;
    static final float AWAKE_TEXT_SIZE=13;
    static final String NO_LONGER_LISTED="No longer listed";
    static final class Client{String name,id="";boolean connected,known;}
    static final class State{
        boolean available,busy,clientsKnown,portKnown,keepAwake=true;int enabled=-1,port,pairPort,mode,first,seconds,revision,detailScroll;
        String detailName="",detailId="";boolean detailConnected,detailKnown;
        String ip="",code="",message="Checking debugging status…";
        final ArrayList<Client> clients=new ArrayList<>();
        void parse(String value){parse(value,false);}
        void parse(String value,boolean keepClients){
            try{JSONObject data=new JSONObject(value==null?"{}":value);
                available=!data.has("error")&&data.optBoolean("available");enabled=data.optInt("enabled",-1);
                if(enabled!=0&&enabled!=1)enabled=-1;
                port=data.optInt("port");ip=data.optString("ip");
                portKnown=!data.has("error")&&data.optBoolean("portKnown",data.has("port"));
                if(!ip.matches("[0-9.]{7,15}"))ip="";
                if(enabled==0||port<1||port>65535)port=0;
                message=data.has("error")?data.optString("error"):data.optString("message");
                if(keepClients&&!data.has("error"))return;
                String before=clientSignature();clients.clear();JSONArray list=data.optJSONArray("clients");
                clientsKnown=!data.has("error")&&list!=null&&data.optBoolean("clientsKnown",true);
                if(clientsKnown&&list!=null)for(int i=0;i<Math.min(32,list.length());i++){JSONObject entry=list.optJSONObject(i);if(entry==null)continue;
                    Client client=new Client();client.name=WirelessDebuggingBackend.safe(entry.optString("name"));
                    String id=entry.optString("id");client.id=WirelessDebuggingBackend.validToken(id)?id:"";
                    client.connected=entry.optBoolean("connected");client.known=entry.optBoolean("connectionKnown");clients.add(client);}
                if(!before.equals(clientSignature()))revision++;
                if(mode==DETAIL||mode==CONFIRM_FORGET){int matches=0;for(Client client:clients)if(!detailId.isEmpty()&&client.id.equals(detailId)){
                    matches++;detailName=client.name;detailConnected=client.connected;detailKnown=client.known;
                }if(matches!=1){detailConnected=false;detailKnown=false;}}
                first=Math.max(0,Math.min(first,Math.max(0,clients.size()-CLIENT_ROWS)));
            }catch(Exception invalid){available=false;enabled=-1;port=0;ip="";clientsKnown=false;clients.clear();revision++;message="Debugging status unavailable";}
        }
        void clearPrivate(){code="";pairPort=0;seconds=0;}
        boolean canForget(){if(!available||busy||!clientsKnown||detailId.isEmpty())return false;int matches=0;for(Client client:clients)if(detailId.equals(client.id))matches++;return matches==1;}
        private String clientSignature(){StringBuilder out=new StringBuilder();for(Client client:clients)out.append(client.id).append(client.name).append('\u0000').append(client.connected).append(client.known);return out.toString();}
        int[] shape(){return new int[]{mode,enabled,available?1:0,busy?1:0,clients.size(),mode==DETAIL?detailScroll:first,revision,keepAwake?1:0};}
    }
    static boolean modal(int[] shape){return shape!=null&&(shape.length==7||shape.length==8)&&shape[0]!=0;}
    static int at(int[] s,float x,float y){
        if(s==null||(s.length!=7&&s.length!=8)||!Float.isFinite(x)||!Float.isFinite(y))return 0;
        if(s[0]==0&&x>=86&&x<=330&&y>=323&&y<364)return KEEP_AWAKE;
        if(s[0]!=0&&Math.hypot(x-96,y-60)<26)return BACK;
        if(s[0]==PAIRING)return y>=303&&y<=355&&x>=132&&x<=284?BACK:0;
        if(s[0]==CONFIRM_OFF&&y>=267&&y<=321)return x>=80&&x<=198?BACK:x>=218&&x<=336?DISABLE:0;
        if(s[0]==CONFIRM_FORGET&&y>=267&&y<=321)return x>=80&&x<=198?BACK:x>=218&&x<=336&&s[2]==1&&s[3]==0?FORGET:0;
        if(s[0]==CLIENTS){
            if(Math.hypot(x-RELOAD_X,y-RELOAD_Y)<18&&y<CLIENT_TOP)return REFRESH;
            if(x>=78&&x<=338&&y>=CLIENT_TOP&&y<CLIENT_TOP+CLIENT_ROWS*CLIENT_STEP){int row=(int)((y-CLIENT_TOP)/CLIENT_STEP);if(row<CLIENT_ROWS&&s[5]+row<s[4]&&y-CLIENT_TOP-row*CLIENT_STEP<=CLIENT_HEIGHT)return CLIENT_BASE+row;}
            if(y>=350&&y<=384)return x>=100&&x<=184&&s[5]>0?PREVIOUS:x>=232&&x<=316&&s[5]+CLIENT_ROWS<s[4]?NEXT:0;
            return 0;
        }
        if(s[0]==DETAIL){
            if(y>=274&&y<=318&&x>=132&&x<=284&&s[2]==1&&s[3]==0)return ASK_FORGET;
            if(y>=321&&y<=365)return x>=100&&x<=184?PREVIOUS:x>=232&&x<=316?NEXT:0;
        }
        if(s[0]==0&&s[3]==0){
            if(y>=110&&y<=162&&x>=102&&x<=314&&s[2]==1)return TOGGLE;
            if(y>=239&&y<=291)return x>=76&&x<=204&&s[1]==1&&s[2]==1?START_PAIR:x>=212&&x<=340?DEVICES:0;
        }
        return 0;
    }
    static final class Press{
        boolean owned,moved,invalid;float x,y;int[] shape;
        boolean event(int action,float px,float py,int[] current,IntConsumer result){
            if(action==MotionEvent.ACTION_DOWN){cancel();
                owned=at(current,px,py)!=0||modal(current)&&py>=90&&py<=374&&Math.hypot(px-208,py-208)<208;
                if(owned){x=px;y=py;shape=current.clone();}
            }
            if(!owned)return false;
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP)invalid=true;
            if(!Float.isFinite(px)||!Float.isFinite(py))invalid=true;
            if(Math.hypot(px-x,py-y)>12)moved=true;
            if(action==MotionEvent.ACTION_UP){int picked=0;
                if(!invalid&&Arrays.equals(shape,current)){
                    if(!moved&&at(shape,x,y)==at(shape,px,py))picked=at(shape,px,py);
                    else if((shape[0]==CLIENTS||shape[0]==DETAIL)&&Math.abs(py-y)>44&&Math.abs(py-y)>Math.abs(px-x)*1.3f
                            &&x>=76&&x<=340&&y>=112&&y<=330) picked=py<y?NEXT:PREVIOUS;
                }
                cancel();if(picked!=0)result.accept(picked);
            }else if(action==MotionEvent.ACTION_CANCEL)cancel();
            return true;
        }
        void cancel(){owned=false;moved=false;invalid=false;shape=null;}
    }
    static void draw(Context context,Canvas c,State s){
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);SafeBitmapText font=SafeBitmapText.get(context);
        text(c,p,font,"Wireless debugging",208,titleBaseline(font),WidgetPages.TITLE_SIZE,PodUi.TEXT,true);
        if(s.mode!=0){p.setColor(PodUi.SECONDARY);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.8f);p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(101,54,94,60,p);c.drawLine(94,60,101,66,p);p.setStyle(Paint.Style.FILL);}
        if(s.mode==CONFIRM_OFF){
            text(c,p,font,"Disable wireless debugging?",208,155,17,PodUi.TEXT,true);
            text(c,p,font,"Wireless ADB disconnects.",208,195,13,PodUi.SECONDARY,false);
            text(c,p,font,"Shizuku may need setup again.",208,217,13,PodUi.WARNING,false);
            button(c,p,font,80,275,198,313,"Cancel",true);button(c,p,font,218,275,336,313,"Disable",true);return;  // 38 px drawn, same touch area
        }
        if(s.mode==CONFIRM_FORGET){
            text(c,p,font,"Forget this device?",208,146,18,PodUi.TEXT,true);
            text(c,p,font,ellipsize(font,s.detailName,14,256),208,178,14,PodUi.SECONDARY,false);
            text(c,p,font,"It will need pairing again.",208,218,13,PodUi.SECONDARY,false);
            text(c,p,font,"An active connection will close.",208,239,12,PodUi.WARNING,false);
            button(c,p,font,80,275,198,313,"Cancel",true);button(c,p,font,218,275,336,313,"Forget",s.canForget());return;
        }
        if(s.mode==PAIRING){
            text(c,p,font,"Pairing code",208,132,14,PodUi.SECONDARY,false);
            text(c,p,font,s.code.isEmpty()?"Waiting…":s.code.substring(0,3)+" "+s.code.substring(3),208,186,32,PodUi.TEXT,true);
            text(c,p,font,s.ip.isEmpty()?"IP unavailable":s.ip,208,223,18,PodUi.TEXT,false);
            text(c,p,font,"Pairing port: "+(s.pairPort>0?s.pairPort:"Waiting…"),208,252,15,PodUi.SECONDARY,false);
            text(c,p,font,"Expires in "+s.seconds+"s",208,283,12,PodUi.SECONDARY,false);
            button(c,p,font,132,311,284,349,"Cancel pairing",true);return;
        }
        if(s.mode==CLIENTS){
            reload(c,p,RELOAD_X,RELOAD_Y,s.busy);
            int connected=0;for(Client device:s.clients)if(device.connected)connected++;
            String summary=s.message.startsWith("Forget")||s.message.equals(NO_LONGER_LISTED)||s.message.equals(STILL_LISTED)?s.message:
                    s.clientsKnown?s.clients.size()+" paired · "+connected+" connected":"Device list unavailable";
            font.draw(c,p,font.ellipsize(summary,205,12,false),85,126,12,PodUi.SECONDARY,Paint.Align.LEFT,false);
            if(s.clients.isEmpty())text(c,p,font,s.clientsKnown?"No paired devices":"Try refresh",208,216,16,PodUi.SECONDARY,false);
            for(int i=0;i<CLIENT_ROWS&&s.first+i<s.clients.size();i++){
                Client client=s.clients.get(s.first+i);float y=CLIENT_TOP+i*CLIENT_STEP;
                card(c,p,new RectF(78,y,338,y+CLIENT_HEIGHT),13,true);
                deviceIcon(c,p,100,y+23);
                font.draw(c,p,ellipsize(font,client.name,13,193),123,y+20,13,PodUi.TEXT,Paint.Align.LEFT,false);
                p.setColor(client.connected?PodUi.SUCCESS:PodUi.BORDER);c.drawCircle(126,y+34,2.5f,p);
                font.draw(c,p,client.connected?"Connected":client.known?"Paired":"Status unavailable",135,y+38,11,
                        client.connected?PodUi.SUCCESS:PodUi.SECONDARY,Paint.Align.LEFT,false);
            }
            if(s.clients.size()>CLIENT_ROWS){
                chevron(c,p,142,CLIENT_FOOTER_Y,-1,s.first>0);chevron(c,p,274,CLIENT_FOOTER_Y,1,s.first+CLIENT_ROWS<s.clients.size());
                text(c,p,font,(s.first+1)+"–"+Math.min(s.first+CLIENT_ROWS,s.clients.size())+" / "+s.clients.size(),208,CLIENT_FOOTER_Y+5,11,PodUi.SECONDARY,false);
            }
            return;
        }
        if(s.mode==DETAIL){
            text(c,p,font,"Device details",208,132,15,PodUi.SECONDARY,false);
            ArrayList<String> lines=wrap(font,s.detailName,14,246);
            int first=Math.min(s.detailScroll,Math.max(0,lines.size()-DETAIL_LINES));
            for(int i=0;i<DETAIL_LINES&&first+i<lines.size();i++)font.draw(c,p,lines.get(first+i),85,158+i*19,14,PodUi.TEXT,Paint.Align.LEFT,false);
            text(c,p,font,s.detailConnected?"Connected":s.detailKnown?"Paired · not connected":"Connection status unavailable",208,260,13,
                    s.detailConnected?PodUi.SUCCESS:PodUi.SECONDARY,false);
            button(c,p,font,132,277,284,315,"Forget device",s.canForget());
            if(lines.size()>DETAIL_LINES){chevron(c,p,142,343,-1,first>0);chevron(c,p,274,343,1,first+DETAIL_LINES<lines.size());}
            return;
        }
        // A 34 px row, lower than the 38 px buttons, with a
        // 34x20 switch and a 14 px thumb. Touch area 110..162 unchanged.
        card(c,p,new RectF(102,119,314,153),17,s.available);
        font.draw(c,p,"Debugging",123,141,14,s.available?PodUi.TEXT:PodUi.SECONDARY,Paint.Align.LEFT,false);
        // Unknown state: no label and a centered, dimmed thumb; the status line says Checking or why.
        if(s.enabled==1||s.enabled==0)text(c,p,font,s.enabled==1?"On":"Off",249,140,11,s.enabled==1?PodUi.ACTIVE:PodUi.SECONDARY,false);
        // Quiet translucent track; the opaque thumb below stays clearly visible on or off.
        p.setColor(s.enabled==1?PodWidgetControlPalette.tint(0x78B2FF,0xB8):PodWidgetControlPalette.tint(0x44444A,0xCC));c.drawRoundRect(new RectF(270,126,304,146),10,10,p);
        p.setColor(s.enabled==1||s.enabled==0?PodUi.TEXT:PodUi.SECONDARY);c.drawCircle(s.enabled==1?294:s.enabled==0?280:287f,136,7,p);
        text(c,p,font,s.ip.isEmpty()?"IP unavailable":s.ip,208,194,19,PodUi.TEXT,false);
        text(c,p,font,"Connection port: "+(s.port>0?s.port:"Unavailable"),208,219,14,PodUi.SECONDARY,false);
        card(c,p,new RectF(76,246,204,284),16,s.enabled==1&&s.available&&!s.busy);card(c,p,new RectF(212,246,340,284),16,true);  // 38 px drawn
        // The two action cards: cyan icon, white label (like the Pod Settings cards).
        p.setColor(s.enabled==1&&s.available&&!s.busy?PodUi.CYAN:PodUi.BORDER);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);
        c.drawRoundRect(new RectF(91,257,113,273),4,4,p);p.setStyle(Paint.Style.FILL);
        text(c,p,font,"123",102,269,10,s.enabled==1&&s.available&&!s.busy?PodUi.CYAN:PodUi.BORDER,false);
        deviceIcon(c,p,232,263,PodUi.CYAN);
        text(c,p,font,"Pair code",153,270,13,s.enabled==1&&s.available&&!s.busy?PodUi.TEXT:PodUi.SECONDARY,false);
        text(c,p,font,s.clientsKnown?"Devices · "+s.clients.size():"Devices",288,270,12,PodUi.TEXT,false);
        String note=s.message;
        if(s.busy)note="Checking…";else if(s.enabled==1&&s.port==0&&s.portKnown&&note.isEmpty())note="Starting · approval may be needed";
        else if(s.enabled!=1&&s.enabled!=0&&note.isEmpty())note="On/Off state unavailable";
        text(c,p,font,font.ellipsize(note,STATUS_TEXT_WIDTH,STATUS_TEXT_SIZE,false),208,STATUS_TEXT_Y,STATUS_TEXT_SIZE,PodUi.SECONDARY,false);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.5f);p.setColor(s.keepAwake?PodUi.ACTIVE:PodUi.SECONDARY);
        String awakeLabel="Keep screen awake on this page";
        float left=208f-(28f+font.width(awakeLabel,AWAKE_TEXT_SIZE,false))*.5f;
        // Center in the free band between the action cards and footer; stay above footer touch ownership.
        float center=(291f+SketchNavigation.Y-SketchNavigation.CHEVRON_HALF_HEIGHT)*.5f;
        c.drawRoundRect(new RectF(left,center-9,left+18,center+9),3,3,p);
        if(s.keepAwake){c.drawLine(left+4,center-1,left+8,center+3,p);c.drawLine(left+8,center+3,left+15,center-5,p);}
        p.setStyle(Paint.Style.FILL);
        font.draw(c,p,awakeLabel,left+28,center-font.bounds(awakeLabel,AWAKE_TEXT_SIZE,false).centerY(),AWAKE_TEXT_SIZE,PodUi.SECONDARY,Paint.Align.LEFT,false);
    }
    static float titleBaseline(SafeBitmapText font){
        RectF ink=font.bounds("Wireless debugging",WidgetPages.TITLE_SIZE,true);
        return (HEADER_BOTTOM+MAIN_CONTENT_TOP-ink.top-ink.bottom)/2f;
    }
    static void reload(Canvas c,Paint p,float x,float y,boolean busy){
        Paint.Join oldJoin=p.getStrokeJoin();
        float scale=.88f;
        p.setColor(busy?PodUi.BORDER:PodUi.CYAN);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2f*scale);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        float radius=10.5f*scale;c.drawArc(new RectF(x-radius,y-radius,x+radius,y+radius),227,-322,false,p);
        double angle=Math.toRadians(-95);float ex=x+radius*(float)Math.cos(angle),ey=y+radius*(float)Math.sin(angle);
        // Open, outlined arrowhead at the top; the two ends of the circle stay separate.
        Path arrow=new Path();arrow.moveTo(ex+4.8f*scale,ey-2.7f*scale);arrow.lineTo(ex,ey);arrow.lineTo(ex+3.4f*scale,ey+4.5f*scale);
        c.drawPath(arrow,p);p.setStrokeJoin(oldJoin);p.setStyle(Paint.Style.FILL);
    }
    /** Translucent Pod control fill with a 1px edge inset inside the bounds; leaves the paint filling. */
    private static void card(Canvas c,Paint p,RectF r,float radius,boolean enabled){
        p.setStyle(Paint.Style.FILL);p.setColor(enabled?PodWidgetControlPalette.FILL:PodWidgetControlPalette.DISABLED_FILL);c.drawRoundRect(r,radius,radius,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1f);p.setColor(enabled?PodWidgetControlPalette.BORDER:PodWidgetControlPalette.DISABLED_BORDER);
        c.drawRoundRect(new RectF(r.left+.5f,r.top+.5f,r.right-.5f,r.bottom-.5f),radius-.5f,radius-.5f,p);p.setStyle(Paint.Style.FILL);
    }
    private static void text(Canvas c,Paint p,SafeBitmapText f,String value,float x,float y,float size,int color,boolean bold){f.draw(c,p,value,x,y,size,color,Paint.Align.CENTER,bold);}
    /** A button: cyan label, red for Forget, grey while it can't be used. */
    private static void button(Canvas c,Paint p,SafeBitmapText f,float l,float t,float r,float b,String label,boolean enabled){
        card(c,p,new RectF(l,t,r,b),14,enabled);
        text(c,p,f,label,(l+r)/2,(t+b)/2+5,13,!enabled?PodUi.SECONDARY:label.startsWith("Forget")?PodUi.ERROR:PodUi.CYAN,false);
    }
    static ArrayList<String> wrap(SafeBitmapText font,String value,float size,float width){
        ArrayList<String> lines=new ArrayList<>();String rest=value==null?"":value;
        while(!rest.isEmpty()){int end=1;while(end<rest.length()&&font.width(rest.substring(0,end+1),size,false)<=width)end++;
            if(end<rest.length()){int space=rest.lastIndexOf(' ',end);if(space>0)end=space;}
            lines.add(rest.substring(0,end));rest=rest.substring(end).trim();}
        if(lines.isEmpty())lines.add("Paired device");return lines;
    }
    static String ellipsize(SafeBitmapText font,String value,float size,float width){
        String name=value==null||value.isEmpty()?"Paired device":value;
        if(font.width(name,size,false)<=width)return name;
        int end=name.length();
        while(end>0&&font.width(name.substring(0,end)+"…",size,false)>width)end=name.offsetByCodePoints(end,-1);
        return name.substring(0,end).trim()+"…";
    }
    private static void deviceIcon(Canvas c,Paint p,float x,float y){deviceIcon(c,p,x,y,PodUi.SECONDARY);}
    private static void deviceIcon(Canvas c,Paint p,float x,float y,int color){
        p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);
        c.drawRoundRect(new RectF(x-11,y-8,x+11,y+7),3,3,p);c.drawLine(x,y+7,x,y+12,p);c.drawLine(x-6,y+12,x+6,y+12,p);p.setStyle(Paint.Style.FILL);
    }
    private static void chevron(Canvas c,Paint p,float x,float y,int direction,boolean enabled){
        p.setColor(enabled?PodUi.SECONDARY:PodUi.BORDER);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.8f);p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x-direction*4,y-6,x+direction*3,y,p);c.drawLine(x+direction*3,y,x-direction*4,y+6,p);p.setStyle(Paint.Style.FILL);
    }
}
