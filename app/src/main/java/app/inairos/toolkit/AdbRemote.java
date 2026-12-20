package app.inairos.toolkit;

import android.content.Context;
import android.view.KeyEvent;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Remote buttons for a saved ADB device, over one connection that stays open while its remote does. */
final class AdbRemote extends KeyRemote {
    private final Context app;
    private final AdbMediaDevices.Device device;
    private final BooleanSupplier valid;
    private AdbMediaNetwork lan;
    private volatile AdbMediaWire wire;
    private volatile boolean closed;

    AdbRemote(Context app,String id,BooleanSupplier valid){
        this.app=app;device=AdbMediaDevices.device(id);
        this.valid=()->!closed && valid.getAsBoolean() && device!=null && AdbMediaDevices.device(id)==device && !AdbMediaDevices.needsRepair();
    }
    @Override LgRemotePanel.PowerState open()throws Exception{
        if(!valid.getAsBoolean())throw new IOException();
        lan=AdbMediaNetwork.current(app);
        if(!lan.permits(device))throw new AdbMediaNetwork.ConsentRequired();
        AdbMediaWire opened=new AdbMediaWire(lan.network,device.host,device.port);
        wire=opened;
        if(!valid.getAsBoolean()){opened.close();throw new IOException();}
        lan.requireCurrent(app,device.host);
        opened.sendOnlyTo(device);
        within(opened,10000,()->opened.authorize(device.alias,false));
        return LgRemotePanel.PowerState.UNKNOWN;
    }
    private void key(int code)throws Exception{
        if(!valid.getAsBoolean())return;
        lan.requireCurrent(app,device.host);
        AdbMediaWire open=wire;
        within(open,6000,()->open.press(code));
    }
    /** A device that answers too slowly loses its connection, so waiting taps end too. */
    private static void within(AdbMediaWire open,long ms,LanSetup.Job job)throws Exception{
        Runnable late=open::close;
        TvRemoteDevices.MAIN.postDelayed(late,ms);
        try{job.run();}finally{TvRemoteDevices.MAIN.removeCallbacks(late);}
    }
    @Override void press(WebOsWire.NavKey key)throws Exception{
        key(switch(key){
            case UP -> KeyEvent.KEYCODE_DPAD_UP;case DOWN -> KeyEvent.KEYCODE_DPAD_DOWN;
            case LEFT -> KeyEvent.KEYCODE_DPAD_LEFT;case RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT;
            case OK -> KeyEvent.KEYCODE_DPAD_CENTER;case BACK -> KeyEvent.KEYCODE_BACK;
            case HOME -> KeyEvent.KEYCODE_HOME;case MENU,SETTINGS -> KeyEvent.KEYCODE_MENU;
        });
    }
    @Override void volume(int key)throws Exception{key(key);}
    @Override void power()throws Exception{key(KeyEvent.KEYCODE_POWER);}
    /** Play or pause exactly, for a voice command. */
    void playback(boolean play)throws Exception{key(play?KeyEvent.KEYCODE_MEDIA_PLAY:KeyEvent.KEYCODE_MEDIA_PAUSE);}
    @Override public void close(){
        closed=true;
        AdbMediaWire open=wire;
        if(open!=null)open.close();
        super.close();
    }
}
