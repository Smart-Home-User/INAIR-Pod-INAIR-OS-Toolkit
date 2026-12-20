package app.inairos.toolkit;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.BatteryManager;

/** The existing widget status row, shared without new listeners or polling. */
final class PodStatusArtwork {
    static final Rect HEADER = new Rect(130,20,286,48);
    record Snapshot(int battery,boolean powered,boolean charging,boolean unhealthy,PodWifiStatus.Snapshot wifi) {}
    private final Paint paint=new Paint(3),stroke=new Paint(3);
    private final Context context;
    private final boolean isolated;
    private final Typeface regular,bold;
    /** Re-read per frame: a helper's font image is replaced once the app sends the system font. */
    private SafeBitmapText bitmap;
    PodStatusArtwork(Context context){
        this.context=context;
        isolated=SafeBitmapText.required(context);
        regular=isolated?null:PodFonts.regular();
        bold=isolated?null:PodFonts.bold();
    }
    static Snapshot read(Context context){
        Intent battery=null;
        try{battery=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));}
        catch(RuntimeException unavailable){/* Unknown, never a fabricated full battery. */}
        int percent=-1;boolean powered=false,charging=false,unhealthy=false;
        if(battery!=null){
            int level=battery.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=battery.getIntExtra(BatteryManager.EXTRA_SCALE,100);
            if(level>=0&&scale>0)percent=Math.max(0,Math.min(100,Math.round(level*100f/scale)));
            powered=battery.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
            charging=battery.getIntExtra(BatteryManager.EXTRA_STATUS,0)==BatteryManager.BATTERY_STATUS_CHARGING;
            int health=battery.getIntExtra(BatteryManager.EXTRA_HEALTH,0);
            unhealthy=health==BatteryManager.BATTERY_HEALTH_OVERHEAT||health==BatteryManager.BATTERY_HEALTH_DEAD
                    ||health==BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE||health==BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE;
        }
        return new Snapshot(percent,powered,charging,unhealthy,PodWifiStatus.read(context));
    }
    void draw(Canvas canvas,Snapshot value){
        draw(canvas,value.battery,value.powered,value.charging,value.unhealthy,value.wifi);
    }
    void draw(Canvas canvas,int battery,boolean powered,boolean charging,boolean unhealthy,PodWifiStatus.Snapshot wifi){
        bitmap=isolated?SafeBitmapText.get(context):null;
        float centerY=37.5f;
        String badge=wifi.badge(),percentage=battery<0?"--%":battery+"%";
        float percentageWidth=width(percentage,14,true),iconWidth=18,batteryGap=7,networkGap=width("  ",14,true);
        RectF badgeInk=badge.isEmpty()?new RectF():bounds(badge,WifiSignalGeometry.LABEL_SIZE,true);
        float start=208-(percentageWidth+batteryGap+iconWidth+networkGap+WifiSignalGeometry.statusWidth(badgeInk.width()))/2;
        int percentColor=switch(BatteryIndicatorPolicy.percentageTone(battery,unhealthy)){
            case CRITICAL->PodUi.ERROR;case LOW->PodUi.WARNING;default->PodUi.TEXT;
        };
        float baseline;
        if(bitmap!=null)baseline=centerY-bitmap.bounds(percentage,14,true).centerY();
        else{prepare(14,true);Rect ink=new Rect();paint.getTextBounds(percentage,0,percentage.length(),ink);baseline=centerY-(ink.top+ink.bottom)/2f;}
        text(canvas,percentage,start,baseline,14,percentColor,true);
        float left=start+percentageWidth+batteryGap;
        stroke.setStyle(Paint.Style.STROKE);stroke.setColor(PodUi.SECONDARY);stroke.setStrokeWidth(2.2f);
        canvas.drawRoundRect(new RectF(left,32,left+iconWidth,43),2,2,stroke);
        int color=switch(BatteryIndicatorPolicy.tone(battery,powered,charging,unhealthy)){
            case CRITICAL->PodUi.ERROR;case LOW->PodUi.WARNING;case CHARGING,FULL->PodUi.SUCCESS;
            case UNKNOWN->PodUi.SECONDARY;case NORMAL->PodUi.TEXT;
        };
        paint.setStyle(Paint.Style.FILL);paint.setColor(color);
        float fill=battery<0?0:Math.max(1,14*battery/100f);
        canvas.drawRoundRect(new RectF(left+2,34,left+2+fill,41),1,1,paint);
        if(BatteryIndicatorPolicy.showBolt(powered,charging)){
            Path bolt=new Path();bolt.moveTo(left+10,32.5f);bolt.lineTo(left+6.5f,37.5f);
            bolt.lineTo(left+10,37.5f);bolt.lineTo(left+8,43);bolt.lineTo(left+14,36);
            bolt.lineTo(left+10.8f,36);bolt.close();
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(Color.rgb(10,14,18));canvas.drawPath(bolt,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);canvas.drawPath(bolt,paint);
        }
        float wifiX=left+iconWidth+networkGap+10;
        PodWifiStatus.drawSignal(canvas,paint,wifiX,WifiSignalGeometry.dotForVisualCenter(centerY),1,wifi,PodUi.TEXT,PodUi.SECONDARY,0);
        if(!badge.isEmpty()){
            float x=WifiSignalGeometry.labelLeft(wifiX)-badgeInk.left,y=centerY-badgeInk.height()/2-badgeInk.top;
            if(bitmap!=null)text(canvas,badge,x,y,WifiSignalGeometry.LABEL_SIZE,PodUi.TEXT,true);
            else{
                prepare(WifiSignalGeometry.LABEL_SIZE,true);paint.setColor(PodUi.TEXT);
                Path glyphs=new Path();paint.getTextPath(badge,0,badge.length(),0,0,glyphs);
                int saved=canvas.save();canvas.translate(x,y);canvas.drawPath(glyphs,paint);canvas.restoreToCount(saved);
            }
        }
    }
    private void prepare(float size,boolean strong){paint.setShader(null);paint.setColorFilter(null);paint.setXfermode(null);
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.LEFT);paint.setTextSize(size);paint.setTypeface(strong?bold:regular);}
    private float width(String value,float size,boolean strong){if(bitmap!=null)return bitmap.width(value,size,strong);prepare(size,strong);return paint.measureText(value);}
    private RectF bounds(String value,float size,boolean strong){
        if(bitmap!=null)return bitmap.bounds(value,size,strong);
        prepare(size,strong);Path path=new Path();paint.getTextPath(value,0,value.length(),0,0,path);RectF result=new RectF();path.computeBounds(result,true);return result;
    }
    private void text(Canvas canvas,String value,float x,float y,float size,int color,boolean strong){
        if(bitmap!=null){bitmap.draw(canvas,paint,value,x,y,size,color,Paint.Align.LEFT,strong);return;}
        prepare(size,strong);paint.setColor(color);canvas.drawText(value,x,y,paint);
    }
}
