package app.inairos.toolkit;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

/** Payload only. The privileged owner must verify and assign its exact target display. */
final class WindowScrollEvent {
    private static Method displayGetter;
    // Existing privileged helper only. A denied/absent runtime API must prevent dispatch.
    @android.annotation.SuppressLint("BlockedPrivateApi")
    static boolean assignDisplay(MotionEvent event,int display,Method setter)throws ReflectiveOperationException {
        if(display<=2||setter==null)return false;
        setter.invoke(event,display);
        if(displayGetter==null) {
            displayGetter=InputEvent.class.getDeclaredMethod("getDisplayId");displayGetter.setAccessible(true);
        }
        Object result=displayGetter.invoke(event);
        return result instanceof Integer&&(Integer)result==display;
    }
    static MotionEvent create(WindowScrollTarget.Packet packet) {
        MotionEvent.PointerProperties properties=new MotionEvent.PointerProperties();
        properties.id=0;properties.toolType=MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords coordinates=new MotionEvent.PointerCoords();
        coordinates.x=packet.x();coordinates.y=packet.y();
        coordinates.setAxisValue(MotionEvent.AXIS_HSCROLL,packet.horizontal());
        coordinates.setAxisValue(MotionEvent.AXIS_VSCROLL,packet.vertical());
        long now=SystemClock.uptimeMillis();
        return MotionEvent.obtain(now,now,MotionEvent.ACTION_SCROLL,1,
                new MotionEvent.PointerProperties[]{properties},new MotionEvent.PointerCoords[]{coordinates},
                0,0,1f,1f,0,0,InputDevice.SOURCE_MOUSE,0);
    }
}
