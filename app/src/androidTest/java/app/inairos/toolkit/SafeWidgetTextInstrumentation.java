package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.View;
import java.lang.reflect.Field;

/** Rendering only: no activities, saved settings, input readers, sensors or device actions. */
public final class SafeWidgetTextInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Throwable[] failure = new Throwable[1];
        runOnMainSync(() -> {
            try { verify(); }
            catch (Throwable error) { failure[0] = error; }
        });
        result.putString("result", failure[0] == null
                ? "PASS: bitmap metrics, symbol units, Unicode fallback, truncation, normal-app fonts and isolated widget frames"
                : "FAIL: " + failure[0]);
        finish(failure[0] == null ? -1 : 0, result);
    }

    private void verify() throws Exception {
        Context normal = getTargetContext();
        Context isolated = new ContextWrapper(normal) {
            @Override public ApplicationInfo getApplicationInfo() {
                ApplicationInfo info = new ApplicationInfo(super.getApplicationInfo());
                info.uid = android.os.Process.myUid() == 0 ? 2000 : 0;
                return info;
            }
        };
        check(!SafeBitmapText.required(normal), "Normal app unexpectedly uses bitmap text");
        check(SafeBitmapText.required(isolated), "UID mismatch not detected");
        SafeBitmapText text = SafeBitmapText.get(isolated);
        check(text.available(), "Bundled font atlas not available");
        check(text.width("", 16f, false) == 0f, "Empty width");
        check(text.width("W", 16f, false) > text.width("i", 16f, false), "Atlas advances ignored");
        check(Math.abs(text.width("123", 32f, true) - text.width("123", 16f, true) * 2f) < .01f,
                "Text does not scale linearly");
        check(text.width("😀", 16f, false) == text.width("□", 16f, false),
                "Unknown code point split into surrogate boxes");
        check(text.width("10µT", 16f, false) > text.width("10T", 16f, false), "Micro prefix disappeared");
        check(text.bounds("N", 16f, true).bottom == text.bounds("E", 16f, true).bottom,
                "Cardinal baselines differ");
        for (boolean boldWeight : new boolean[] {false, true}) {
            for (float size : new float[] {12f, 16f, 58f}) {
                android.graphics.RectF digit = text.bounds("7", size, boldWeight);
                android.graphics.RectF decimal = text.bounds(".", size, boldWeight);
                android.graphics.RectF comma = text.bounds(",", size, boldWeight);
                check(Math.abs(decimal.bottom - digit.bottom) < .001f,
                        "Decimal is not on the digit baseline");
                check(decimal.top > digit.centerY(), "Decimal looks like a middle dot");
                check(comma.bottom > digit.bottom && comma.top < digit.bottom,
                        "Comma does not cross the baseline");
            }
        }
        String fitted = text.ellipsize("A long widget title with 😀", 80f, 16f, false);
        check(text.width(fitted, 16f, false) <= 80f, "Ellipsis exceeds its box");
        check(text.ellipsize("Too wide", 1f, 16f, false).isEmpty(), "Tiny width overflows");
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        try {
            NoNativeTextCanvas canvas = new NoNativeTextCanvas(bitmap);
            text.draw(canvas, new Paint(), "-12.3° · 45µT ✓ ↑ ↓ ▾ 😀", 208f, 50f,
                    16f, Color.WHITE, Paint.Align.CENTER, true);
            PodWidgetDeckActivity.PodDeckView view = view(isolated);
            Field regular = view.getClass().getDeclaredField("regularTypeface");
            Field bold = view.getClass().getDeclaredField("boldTypeface");
            regular.setAccessible(true); bold.setAccessible(true);
            check(regular.get(view) == null && bold.get(view) == null, "Isolated renderer initialized fonts");
            for (int page : new int[] {0, 1, 2, 3, 5, 7}) {
                view.setPage(page);
                view.draw(canvas);
            }
            for (int sensor = 0; sensor <= 4; sensor++) {
                for (boolean horizontal : new boolean[] {false, true}) {
                    view.setDeckState(new PodWidgetDeckActivity.DeckState(
                            0, 12345L, true, 1, sensor, 40f, 12f, -4f, 3,
                            false, false, 100f, horizontal, 70f, 60f, 80f, 0, true, false,
                            50f, 30f, 0f, 40f, 3, 45f, 45f, 50f));
                    view.setPage(3);
                    view.draw(canvas);
                }
            }
            // QR formatting is private; test it without reading any saved QR payload.
            java.lang.reflect.Method qr = view.getClass().getDeclaredMethod("fitQrText",
                    String.class, float.class, float.class, boolean.class);
            qr.setAccessible(true);
            String qrLabel = (String) qr.invoke(view, "An intentionally long test label", 90f, 13f, false);
            check(text.width(qrLabel, 13f, false) <= 90f, "QR label exceeds its box");
            PodWidgetDeckActivity.PodDeckView normalView = view(normal);
            Field bitmapField = view.getClass().getDeclaredField("bitmapText");
            bitmapField.setAccessible(true);
            check(bitmapField.get(normalView) == null, "Normal UI unexpectedly changed font backend");
            // Some Android builds have no standalone Roboto-Regular/Bold.ttf files.
            // The pre-existing null Typeface fallback intentionally uses Android's
            // normal default font; verify rendered native text, not file availability.
            NativeTextCanvas normalCanvas = new NativeTextCanvas(bitmap);
            normalView.setPage(0);
            normalView.draw(normalCanvas);
            check(normalCanvas.labels >= 4, "Normal UI did not render native text");
        } finally { bitmap.recycle(); }
    }

    private static PodWidgetDeckActivity.PodDeckView view(Context context) {
        PodWidgetDeckActivity.PodDeckView view = new PodWidgetDeckActivity.PodDeckView(context,
                new PodWidgetDeckActivity.PodDeckView.Host() {
                    @Override public void onExit() { throw new AssertionError("Unexpected exit"); }
                    @Override public void onMediaAction(String token,int action) { throw new AssertionError("Unexpected media action"); }
                    @Override public void onVolume(int direction) { throw new AssertionError("Unexpected volume action"); }
                    @Override public String privilegeStatus() { return "Test"; }
                    @Override public String controllerStatus() { return "Stopped"; }
                    @Override public PodWifiStatus.Snapshot wifiStatus() { return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1); }
                    @Override public int volumePercent() { return 50; }
                });
        view.setBattery(80);
        int spec = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec); view.layout(0, 0, 416, 416);
        return view;
    }

    private static final class NoNativeTextCanvas extends Canvas {
        NoNativeTextCanvas(Bitmap bitmap) { super(bitmap); }
        @Override public void drawText(String text, float x, float y, Paint paint) {
            throw new AssertionError("Isolated widget attempted native drawText");
        }
    }

    private static final class NativeTextCanvas extends Canvas {
        int labels;
        NativeTextCanvas(Bitmap bitmap) { super(bitmap); }
        @Override public void drawText(String text, float x, float y, Paint paint) {
            if (text != null && !text.isEmpty()) {
                float width = paint.measureText(text);
                check(Float.isFinite(width) && width > 0f, "Normal UI has invalid native text metrics");
                labels++;
            }
            super.drawText(text, x, y, paint);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
