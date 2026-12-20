package app.inairos.toolkit;

import android.view.InputDevice;
import android.view.MotionEvent;

/** Android packet adapter, with stable pointer IDs and an explicit destination. */
final class PinchEvent {
    private PinchEvent() {}
    static MotionEvent create(PinchSession.Packet packet) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[packet.count()];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[packet.count()];
        // Corner to corner, so a pinch has the window diagonal to grow into.
        double angle = Math.atan2(packet.target().height() - 16f, packet.target().width() - 16f);
        float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
        for (int i = 0; i < packet.count(); i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            float side = i == 0 ? -.5f : .5f;
            coords[i].x = packet.target().width() / 2f + side * packet.span() * dx;
            coords[i].y = packet.target().height() / 2f + side * packet.span() * dy;
            coords[i].pressure = (packet.action() == PinchSession.UP || packet.action() == PinchSession.CANCEL
                    || packet.action() == PinchSession.SECOND_UP && i == 1) ? 0f : 1f;
            coords[i].size = 1f;
        }
        return MotionEvent.obtain(packet.down(), packet.time(), packet.action(), packet.count(), properties,
                coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }
}
