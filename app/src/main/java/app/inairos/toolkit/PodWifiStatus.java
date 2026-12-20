package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.function.Supplier;

/** Read-only link/signal status. Never scans or reads network names or credentials. */
final class PodWifiStatus {
    static final int UNKNOWN=WifiStatusPolicy.UNKNOWN, DISCONNECTED=WifiStatusPolicy.DISCONNECTED,
            CONNECTED=WifiStatusPolicy.CONNECTED, OFF=WifiStatusPolicy.OFF;
    record Snapshot(int link,int level,int standard,int frequencyMhz) {
        Snapshot(int link,int level){this(link,level,0,0);}
        Snapshot {
            if(link<UNKNOWN || link>OFF)link=UNKNOWN;
            level=link==CONNECTED && level>=0?Math.min(3,level):-1;
            if(link!=CONNECTED){standard=0;frequencyMhz=0;}
        }
        String badge(){return link==CONNECTED?WifiGeneration.badge(standard,frequencyMhz):"";}
    }
    private PodWifiStatus() {}

    static Snapshot read(Context context) {
        boolean connected=false,networkKnown=false,off=false,on=false,changing=false;
        int rssi=-127;WifiInfo connection=null;WifiManager wifi=null;
        try{
            wifi=context.getApplicationContext().getSystemService(WifiManager.class);
            if(wifi!=null){
                int state=wifi.getWifiState();off=state==WifiManager.WIFI_STATE_DISABLED;
                on=state==WifiManager.WIFI_STATE_ENABLED;
                changing=state==WifiManager.WIFI_STATE_DISABLING||state==WifiManager.WIFI_STATE_ENABLING;
            }
        }catch(RuntimeException unavailable){ /* Optional radio evidence; preserve known connectivity. */ }
        if(off)return new Snapshot(OFF,-1);
        if(changing)return new Snapshot(UNKNOWN,-1);
        try {
            ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
            if(manager==null)return new Snapshot(UNKNOWN,-1);
            Network active=manager.getActiveNetwork();
            NetworkCapabilities caps=active==null?null:manager.getNetworkCapabilities(active);
            if(caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                connected=true;rssi=rssi(caps);
                if(caps.getTransportInfo() instanceof WifiInfo info)connection=info;
            } else {
                // INAIR may give the app a different default network than the Pod.
                for(Network network:manager.getAllNetworks()) {
                    caps=manager.getNetworkCapabilities(network);
                    if(caps!=null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        connected=true;int signal=rssi(caps);
                        if(connection==null || signal>rssi){
                            if(caps.getTransportInfo() instanceof WifiInfo info)connection=info;
                            rssi=Math.max(rssi,signal);
                        }
                    }
                }
            }
            networkKnown=true;
        } catch(RuntimeException unavailable) {return new Snapshot(UNKNOWN,-1);}
        int link=WifiStatusPolicy.link(off,changing,on,networkKnown,connected);
        if(link!=CONNECTED)return new Snapshot(link,-1);
        int standard=0,frequency=0,level=-1;
        try {
            if(wifi!=null) {
                if(connection==null)connection=wifi.getConnectionInfo();
                if(!validRssi(rssi) && connection!=null) {
                    rssi=connection.getRssi();
                }
                if(validRssi(rssi)) {
                    if(Build.VERSION.SDK_INT>=30) {
                        int maximum=wifi.getMaxSignalLevel();
                        if(maximum>0)level=Math.round(wifi.calculateSignalLevel(rssi)*3f/maximum);
                    } else level=WifiManager.calculateSignalLevel(rssi,4);
                }
            }
        } catch(RuntimeException unavailable) { /* Retain known link, not invented signal. */ }
        // Optional standard access failing must not erase a valid link or signal.
        try{if(connection!=null && Build.VERSION.SDK_INT>=30){standard=connection.getWifiStandard();frequency=connection.getFrequency();}}
        catch(RuntimeException unavailable){standard=0;frequency=0;}
        return new Snapshot(CONNECTED,level,standard,frequency);
    }
    private static int rssi(NetworkCapabilities caps) {
        return caps.getTransportInfo() instanceof WifiInfo info?info.getRssi():-127;
    }
    static boolean validRssi(int value) {return value>-127 && value<0;}

    /** Four signal levels: the dot plus up to three arcs. Unknown signal stays neutral. */
    static void draw(Canvas canvas,Paint paint,float x,float y,Snapshot status) {
        draw(canvas,paint,x,y,status,0f);
    }
    static void draw(Canvas canvas,Paint paint,float x,float y,Snapshot status,float badgeWidth) {
        drawSignal(canvas,paint,x,y+5f,1f,status,PodUi.TEXT,PodUi.SECONDARY,badgeWidth);
    }
    static void drawSignal(Canvas canvas,Paint paint,float x,float dotY,float scale,Snapshot status,
            int connectedColor,int neutralColor,float badgeWidth) {
        drawSignal(canvas,paint,x,dotY,scale,status,connectedColor,neutralColor,badgeWidth,6f);
    }
    static void drawSignal(Canvas canvas,Paint paint,float x,float dotY,float scale,Snapshot status,
            int connectedColor,int neutralColor,float badgeWidth,float badgeHeight) {
        boolean connected=status.link()==CONNECTED;
        RectF notch=null;
        if(connected&&!status.badge().isEmpty()&&badgeWidth>0)
            notch=new RectF(x+(WifiSignalGeometry.BADGE_LEFT-WifiSignalGeometry.BADGE_PADDING)*scale,
                    WifiSignalGeometry.fanTop(dotY,scale)-WifiSignalGeometry.BADGE_PADDING*scale,
                    x+(WifiSignalGeometry.BADGE_LEFT+badgeWidth+WifiSignalGeometry.BADGE_PADDING)*scale,
                    WifiSignalGeometry.fanTop(dotY,scale)+(badgeHeight+WifiSignalGeometry.BADGE_PADDING)*scale);
        if(status.link()==DISCONNECTED) {
            notch=new RectF(x+3.8f*scale,dotY-8.7f*scale,x+9f*scale,dotY-3.2f*scale);
        }
        int dotColor=connected?connectedColor:neutralColor;
        if(status.link()==UNKNOWN)dotColor=Color.argb(Color.alpha(neutralColor)/2,
                Color.red(neutralColor),Color.green(neutralColor),Color.blue(neutralColor));
        Path slash=null;
        int cutoutSave=-1;
        if(status.link()==OFF) {
            float cy=WifiSignalGeometry.visualCenter(dotY,scale);
            slash=new Path();
            slash.moveTo(x-WifiSignalGeometry.SLASH_HALF_WIDTH*scale,cy-WifiSignalGeometry.SLASH_HALF_HEIGHT*scale);
            slash.lineTo(x+WifiSignalGeometry.SLASH_HALF_WIDTH*scale,cy+WifiSignalGeometry.SLASH_HALF_HEIGHT*scale);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth((WifiSignalGeometry.SLASH_STROKE+2f*WifiSignalGeometry.SLASH_GAP)*scale);
            Path corridor=new Path();paint.getFillPath(slash,corridor);
            // Clip only the icon: preserve the real page background and transparent screenshots.
            cutoutSave=canvas.save();canvas.clipOutPath(corridor);
        }
        WifiSignalArtwork.draw(canvas,paint,x,dotY,scale,connected?status.level():-1,
                dotColor,PodUi.BORDER,notch);
        if(cutoutSave!=-1)canvas.restoreToCount(cutoutSave);
        if(status.link()==OFF) {
            paint.setColor(neutralColor);paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(WifiSignalGeometry.SLASH_STROKE*scale);
            canvas.drawPath(slash,paint);
        } else if(status.link()==DISCONNECTED) {
            paint.setColor(neutralColor);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.3f*scale);
            float cx=x+6.3f*scale,cy=dotY-5.7f*scale,r=1.4f*scale;
            canvas.drawLine(cx-r,cy-r,cx+r,cy+r,paint);canvas.drawLine(cx-r,cy+r,cx+r,cy-r,paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Registers only while its UI is visible; coalesces events and releases all callbacks. */
    static final class Monitor {
        private final Context context;
        private final Runnable changed;
        private final Supplier<Snapshot> reader;
        private final Handler main=new Handler(Looper.getMainLooper());
        private boolean active,receiverRegistered,callbackRegistered;
        private ConnectivityManager connectivity;
        private Snapshot current=new Snapshot(UNKNOWN,-1);
        private final Runnable update=this::updateNow;
        private void updateNow(){
            if(!active)return;
            Snapshot next=reader.get();
            if(!next.equals(current)){current=next;changed.run();}
        }
        private final BroadcastReceiver receiver=new BroadcastReceiver(){
            @Override public void onReceive(Context c,Intent i){signal();}
        };
        private final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network network){signal();}
            @Override public void onLost(Network network){signal();}
            @Override public void onCapabilitiesChanged(Network network,NetworkCapabilities caps){signal();}
        };
        Monitor(Context context,Runnable changed){this(context,changed,null);}
        Monitor(Context context,Runnable changed,Supplier<Snapshot> reader){
            this.context=context.getApplicationContext();this.changed=changed;
            this.reader=reader==null?()->read(this.context):reader;
        }
        Snapshot snapshot(){return active && (receiverRegistered || callbackRegistered)?current:reader.get();}
        boolean isActive(){return active;}
        void signal(){main.post(()->{if(active){main.removeCallbacks(update);main.postDelayed(update,200L);}});}
        void setVisible(boolean visible){if(visible)start();else stop();}
        void start(){
            if(active)return;
            active=true;current=reader.get();
            IntentFilter filter=new IntentFilter(WifiManager.RSSI_CHANGED_ACTION);
            filter.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
            filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
            try {
                if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED);
                else context.registerReceiver(receiver,filter);
                receiverRegistered=true;
            } catch(RuntimeException unavailable) { /* Existing page refresh is a safe fallback. */ }
            try {
                connectivity=context.getSystemService(ConnectivityManager.class);
                if(connectivity!=null) {
                    connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),callback);
                    callbackRegistered=true;
                }
            } catch(RuntimeException unavailable) { /* Wi-Fi broadcasts remain available. */ }
        }
        void stop(){
            active=false;main.removeCallbacksAndMessages(null);
            if(receiverRegistered){try{context.unregisterReceiver(receiver);}catch(RuntimeException ignored){}receiverRegistered=false;}
            if(callbackRegistered){try{connectivity.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}callbackRegistered=false;}
            connectivity=null;
        }
    }
}
