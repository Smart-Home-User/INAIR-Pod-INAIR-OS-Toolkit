package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

/** Reader gesture mode: how page turns are sent. App-local; portable, in backups. */
final class ReaderSettings {
    static final String STORE = "toolkit_reader";
    static final String KEY_TURN = "turn_pages";
    static final String KEY_ZOOM = "zoom_style";

    private ReaderSettings() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    static int turnMethod(Context context) {
        return ReaderGesture.method(prefs(context).getInt(KEY_TURN, ReaderGesture.DEFAULT_METHOD));
    }

    static void setTurnMethod(Context context, int method) {
        prefs(context).edit().putInt(KEY_TURN, ReaderGesture.method(method)).apply();
    }

    static int zoomStyle(Context context) {
        return ReaderGesture.zoomStyle(prefs(context).getInt(KEY_ZOOM, ReaderGesture.DEFAULT_ZOOM_STYLE));
    }

    static void setZoomStyle(Context context, int style) {
        prefs(context).edit().putInt(KEY_ZOOM, ReaderGesture.zoomStyle(style)).apply();
    }

    static void push(Context context, PrivilegeBridge bridge) {
        bridge.configureReader(turnMethod(context));
        bridge.configureReaderZoom(zoomStyle(context));
    }
}
