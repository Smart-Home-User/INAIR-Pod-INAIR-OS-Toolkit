package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;

/** INAIR's keyboard-only command. No keys, focus changes, or pointer/display routing. */
final class NativeKeyboardDismiss {
    private static boolean keyboardVisible(Context context) {
        DisplayManager manager=context.getSystemService(DisplayManager.class);
        if(manager==null) return true;
        for(Display display:manager.getDisplays()) {
            String name=display.getName().replace("vitual_","virtual_");
            if(name.equals("virtual_display_keyboard")) return display.getState()!=Display.STATE_OFF;
        }
        return false;
    }

    static void beforePopup(Context context,Handler handler,
            java.util.function.BooleanSupplier wanted,Runnable ready,Runnable failed) {
        if(!wanted.getAsBoolean()) return;
        if(!keyboardVisible(context)) { ready.run(); return; }
        if(!request()) { failed.run(); return; }
        long deadline=SystemClock.uptimeMillis()+1200L;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if(!wanted.getAsBoolean()) return;
                if(!keyboardVisible(context)) {
                    Log.i("INAIRKeyboard","Keyboard OFF confirmed before interactive popup");
                    ready.run();
                } else if(SystemClock.uptimeMillis()>=deadline) {
                    Log.w("INAIRKeyboard","Keyboard remained visible; popup opening cancelled");
                    failed.run();
                } else handler.postDelayed(this,60L);
            }
        },60L);
    }

    static boolean request() {
        try {
            Class<?> type=Class.forName("android.service.duoping.ChannelData");
            Object command=type.getMethod("createInstance").invoke(null);
            type.getMethod("setAction",int.class).invoke(command,1050);
            Bundle payload=new Bundle();
            payload.putString("command_type","HIDE_IME");
            type.getMethod("setBundle",Bundle.class).invoke(command,payload);
            Object service=Class.forName("android.duoping.DpManager").getMethod("getService").invoke(null);
            Object result=Class.forName("android.duoping.IDpManager")
                    .getMethod("writeChannel",long.class,type).invoke(service,16L,command);
            boolean accepted=result instanceof Integer && (Integer)result>=0;
            Log.i("INAIRKeyboard","Popup keyboard writeChannel dismissal dispatched accepted="+accepted
                    +"; not a visibility confirmation");
            return accepted;
        } catch(ReflectiveOperationException | RuntimeException failure) {
            Log.w("INAIRKeyboard","Keyboard dismissal unavailable; no key-injection fallback",failure);
            return false;
        }
    }
}
