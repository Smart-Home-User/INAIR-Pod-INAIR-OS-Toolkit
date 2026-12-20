package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;

/**
 * A real screen capture taken once the page has drawn: right after an activity starts, the screen can still be in
 * its opening fade and come out nearly black. Takes captures every 150 ms for up to 3 s until enough bright pixels
 * (text, card edges) show below the status bar; returns the last capture either way (null if none).
 */
final class SettledScreenshot {
    private SettledScreenshot() { }

    static Bitmap take(Instrumentation instrumentation) {
        long deadline = SystemClock.uptimeMillis() + 3000L;
        Bitmap shot = null;
        while (true) {
            if (shot != null) shot.recycle();
            shot = instrumentation.getUiAutomation().takeScreenshot();
            if (shot == null || drawn(shot) || SystemClock.uptimeMillis() >= deadline) return shot;
            SystemClock.sleep(150L);
        }
    }

    /** At least 0.5% of sampled pixels below the status bar are bright (luma over 110). */
    static boolean drawn(Bitmap shot) {
        int width = shot.getWidth(), height = shot.getHeight();
        int top = Math.min(height, Math.max(48, height / 20)), bottom = Math.max(top, height - 24);
        int bright = 0, total = 0;
        for (int y = top; y < bottom; y += 6) {
            for (int x = 0; x < width; x += 6) {
                int c = shot.getPixel(x, y);
                int luma = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000;
                if (luma > 110) bright++;
                total++;
            }
        }
        return total > 0 && bright * 200 >= total;
    }
}
