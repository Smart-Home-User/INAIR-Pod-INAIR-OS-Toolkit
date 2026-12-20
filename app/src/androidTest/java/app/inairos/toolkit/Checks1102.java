package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 1102 emulator checks. Home is also the Pod's wake key: the press that wakes the Pod only wakes it (the widgets stay
 * and their reopening isn't cancelled). The Pod's Wi-Fi page and the Pod access page draw the same chevrons as the
 * other Pod pages instead of typed ‹ › characters; Wi-Fi's arrows take a tap only when drawn bright.
 */
final class Checks1102 {
    private Checks1102() { }

    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }

    static String run(Instrumentation test) {
        Context context = test.getTargetContext().getApplicationContext();
        Throwable[] failure = new Throwable[1];
        test.runOnMainSync(() -> {
            try {
                homeWakeRule();
                wifiChevrons(context);
                accessChevrons(context);
            } catch (Throwable t) { failure[0] = t; }
        });
        if (failure[0] instanceof AssertionError a) throw a;
        if (failure[0] != null) throw new AssertionError(failure[0].toString(), failure[0]);
        return "the Home press that wakes the Pod keeps the widgets (screen off when it went down or at the release; a "
                + "press that began with the screen on closes them); Wi-Fi and Pod access draw the shared back and page "
                + "chevrons, Wi-Fi arrows dim and take no tap without a page that way or while busy";
    }

    // ---- Home is also the wake key ----

    private static void homeWakeRule() throws Exception {
        Method wake;
        try {
            wake = Class.forName("app.inairos.toolkit.HomeWakePolicy")
                    .getDeclaredMethod("wakePress", boolean.class, boolean.class);
        } catch (ClassNotFoundException | NoSuchMethodException missing) {
            throw new AssertionError("No Home wake rule");
        }
        wake.setAccessible(true);
        // (screen on now, screen off when the press went down)
        check((boolean) wake.invoke(null, false, true), "A Home press while the screen is off only wakes the Pod");
        check((boolean) wake.invoke(null, false, false), "Screen off at the release: a wake press");
        check((boolean) wake.invoke(null, true, true),
                "Screen off when the press went down: the wake press, even if it's on by the release");
        check(!(boolean) wake.invoke(null, true, false),
                "A press that began with the screen on (a second Home right after waking, Home after Power) "
                        + "is Home on the widgets");
    }

    // ---- Chevrons like the other Pod pages ----

    private static Bitmap render(java.util.function.Consumer<Canvas> draw) {
        Bitmap bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        draw.accept(canvas);
        return bitmap;
    }

    /** Pixels differing by more than 8 in any channel inside the box. */
    private static int differences(Bitmap a, Bitmap b, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
            int p = a.getPixel(x, y), q = b.getPixel(x, y);
            if (Math.abs(Color.red(p) - Color.red(q)) > 8 || Math.abs(Color.green(p) - Color.green(q)) > 8
                    || Math.abs(Color.blue(p) - Color.blue(q)) > 8) count++;
        }
        return count;
    }

    private static int lit(Bitmap a, int left, int top, int right, int bottom) {
        int count = 0;
        for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) {
            int p = a.getPixel(x, y);
            if (Color.red(p) + Color.green(p) + Color.blue(p) > 120) count++;
        }
        return count;
    }

    private static Paint stroke(int color, float width) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(color);
        return paint;
    }

    private static void pageChevron(Canvas c, Paint p, float x, float y, int direction) {
        c.drawLine(x - direction * 4, y - 6, x + direction * 3, y, p);
        c.drawLine(x + direction * 3, y, x - direction * 4, y + 6, p);
    }

    private static void wifiChevrons(Context context) {
        SafeBitmapText font = SafeBitmapText.get(context);
        PodWifiBrowser.State list = new PodWifiBrowser.State();
        list.open = true; list.enabled = true;
        list.networks = List.of(new PodWifiBrowser.Network("t1", "Home", 0, -50, true, false, true, 0),
                new PodWifiBrowser.Network("t2", "Office", 3, -60, false, false, true, 0),
                new PodWifiBrowser.Network("t3", "Guest", 0, -70, false, false, true, 0),
                new PodWifiBrowser.Network("t4", "Studio", 3, -75, false, false, true, 0));
        Bitmap page = render(c -> PodWifiBrowser.draw(c, font, list));
        Bitmap back = render(c -> WidgetNavigationGlyphs.drawBackChevron(c, stroke(PodUi.SECONDARY, 3f), 96f, 54f));
        Bitmap arrows = render(c -> {
            pageChevron(c, stroke(PodUi.BORDER, 2.8f), 136, 351, -1);      // No earlier page
            pageChevron(c, stroke(PodUi.SECONDARY, 2.8f), 280, 351, 1);    // A second page
        });
        PodWifiBrowser.State busy = list.copy();
        busy.busy = true;
        Bitmap busyPage = render(c -> PodWifiBrowser.draw(c, font, busy));
        Bitmap dim = render(c -> {
            pageChevron(c, stroke(PodUi.BORDER, 2.8f), 136, 351, -1);
            pageChevron(c, stroke(PodUi.BORDER, 2.8f), 280, 351, 1);
        });
        try {
            check(lit(page, 84, 40, 110, 70) > 10, "The Wi-Fi back chevron is drawn");
            check(differences(page, back, 80, 36, 112, 74) == 0,
                    "The Wi-Fi back chevron is the shared one (no typed <)");
            check(differences(page, arrows, 124, 337, 148, 365) == 0 && differences(page, arrows, 268, 337, 292, 365) == 0,
                    "The Wi-Fi page arrows are drawn like the other Pod lists (no typed ‹ ›)");
            check(differences(busyPage, dim, 124, 337, 148, 365) == 0 && differences(busyPage, dim, 268, 337, 292, 365) == 0,
                    "While busy (the list takes no taps) both arrows are dim");
        } finally {
            page.recycle(); back.recycle(); arrows.recycle(); busyPage.recycle(); dim.recycle();
        }
        // An arrow takes a tap only when it's bright: a page that way and not busy.
        int[] first = list.shape();
        check(PodWifiPanel.tapAction(first, 136, 351, 136, 351) == 0, "The dim previous arrow on the first page takes no tap");
        check(PodWifiPanel.operation(PodWifiPanel.tapAction(first, 280, 351, 280, 351)) == PodWifiPanel.NEXT,
                "The next arrow takes a tap when there's a next page");
        PodWifiBrowser.State second = list.copy();
        second.offset = 3;
        int[] last = second.shape();
        check(PodWifiPanel.operation(PodWifiPanel.tapAction(last, 136, 351, 136, 351)) == PodWifiPanel.PREVIOUS,
                "The previous arrow takes a tap on the last page");
        check(PodWifiPanel.tapAction(last, 280, 351, 280, 351) == 0, "The dim next arrow on the last page takes no tap");
        check(PodWifiPanel.tapAction(busy.shape(), 280, 351, 280, 351) == 0, "No arrow takes a tap while busy");
        PodWifiBrowser.State detail = list.copy();
        detail.screen = PodWifiPanel.DETAIL; detail.selected = list.networks.get(1);
        check((detail.shape()[6] & (PodWifiPanel.HAS_PREVIOUS | PodWifiPanel.HAS_NEXT)) == 0,
                "A details page's layout doesn't carry the list's page arrows");
    }

    /** By its spoken name (the back button also carries a ‹). */
    private static TextView find(View root, String name) {
        if (root instanceof TextView t && t.getContentDescription() != null
                && name.contentEquals(t.getContentDescription())) return t;
        if (root instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) {
            TextView found = find(g.getChildAt(i), name);
            if (found != null) return found;
        }
        return null;
    }

    private static void accessChevrons(Context context) {
        PodAccessState access = new PodAccessState();
        access.ready = true; access.running = true; access.authorized = true; access.keySaved = true;
        access.controllerRequested = true; access.position = 2; access.count = 3; access.status = "Shizuku running";
        PodAccessView view = new PodAccessView(context, action -> { });
        view.setState(access);
        view.measure(View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 416, 416);
        TextView previous = find(view, "Previous widget"), next = find(view, "Next widget");
        check(previous != null && next != null, "Pod access shows its page arrows");
        check(previous.getWidth() == 44 && next.getWidth() == 44, "Page arrows at full size (the view is 416 wide)");
        for (TextView button : new TextView[]{previous, next}) {
            int direction = button == next ? 1 : -1;
            Bitmap drawn = Bitmap.createBitmap(button.getWidth(), button.getHeight(), Bitmap.Config.ARGB_8888);
            Bitmap expected = Bitmap.createBitmap(button.getWidth(), button.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                button.draw(new Canvas(drawn));
                Canvas reference = new Canvas(expected);
                if (button.getBackground() != null) button.getBackground().draw(reference);
                float scale = button.getWidth() / 44f;
                reference.scale(scale, scale);
                pageChevron(reference, stroke(button.getCurrentTextColor(), 2.8f), 22, 22, direction);
                int diff = 0, ink = 0;
                for (int y = 0; y < drawn.getHeight(); y++) for (int x = 0; x < drawn.getWidth(); x++) {
                    int p = drawn.getPixel(x, y), q = expected.getPixel(x, y);
                    if (Color.alpha(p) > 60) ink++;
                    if (Math.abs(Color.alpha(p) - Color.alpha(q)) > 8 || Math.abs(Color.red(p) - Color.red(q)) > 8
                            || Math.abs(Color.blue(p) - Color.blue(q)) > 8) diff++;
                }
                check(ink > 10, "Pod access page arrow drawn");
                check(diff == 0, "Pod access page arrows are drawn chevrons (no typed ‹ ›)");
            } finally {
                drawn.recycle(); expected.recycle();
            }
        }
    }
}
