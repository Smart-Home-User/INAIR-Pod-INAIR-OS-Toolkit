package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

/**
 * The external display cards show XR glasses in front of a monitor, with the monitor's stand in view;
 * grey with a slash on the disconnect card. Renders the real cards' icons in a 100-unit box (4 px per unit).
 */
final class Icon944Fixture {
    private static final int SIZE = 400;
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Icon944Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Icon944Fixture fixture = new Icon944Fixture(inst);
        fixture.cards();
        fixture.header();
        return fixture.checks;
    }

    /** "When [icon] Settings is open" with its chevron two spaces after "open". */
    private void header() throws Exception {
        String app = "com.android.settings";
        PerAppAutomationSettings.Rule before = PerAppAutomationSettings.load(context)
                .getOrDefault(app, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT.withGesture(4);
        check(PerAppAutomationSettings.save(context, app, before, rule), "Set up an app automation");
        Activity page = null;
        try {
            page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, app)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            CharSequence[] text = new CharSequence[1];
            int[] lines = new int[1];
            inst.runOnMainSync(() -> {
                android.widget.TextView header = findHeader(decor);
                if (header == null) return;
                text[0] = header.getText();
                lines[0] = header.getLineCount();
            });
            check(text[0] != null, "The editor shows its When ... is open line");
            String plain = text[0].toString();
            int end = plain.length();
            check(plain.endsWith("is open" + NBSP + NBSP + OBJECT),
                    "The chevron comes two spaces after open: " + plain.replace(NBSP, '_').replace(OBJECT, '>'));
            check(text[0] instanceof android.text.Spanned spanned
                            && spanned.getSpans(end - 1, end, PerAppAutomationsActivity.HeaderChevronSpan.class).length == 1,
                    "The chevron is drawn at the end of the line");
            float[] centres = new float[4];
            inst.runOnMainSync(() -> {
                android.widget.TextView header = findHeader(decor);
                if (header != null) measureChevron(header, centres);
            });
            check(centres[2] > 0 && centres[3] > 0, "Both the chevron and the letter o have ink");
            check(Math.abs(centres[0] - centres[1]) <= 2.5f,
                    "The chevron's middle lines up with the middle of the lowercase letters: chevron "
                            + centres[0] + " px, o " + centres[1] + " px from the baseline");
            check(centres[2] >= 0.45f * centres[3] && centres[2] <= 0.9f * centres[3],
                    "The chevron is about half a letter high or more: " + centres[2] + " vs o " + centres[3]);
            int chevrons = 0, images = 0;
            if (text[0] instanceof android.text.Spanned spanned) {
                chevrons = spanned.getSpans(0, end, PerAppAutomationsActivity.HeaderChevronSpan.class).length;
                // The only picture left in the line is the app icon, before the name.
                for (android.text.style.ImageSpan span : spanned.getSpans(0, end, android.text.style.ImageSpan.class)) {
                    if (spanned.getSpanStart(span) > plain.indexOf("When") + 5) images++;
                }
            }
            check(chevrons == 1 && images == 0, "Only one chevron, after open (the app icon comes before the name)");
            check(lines[0] >= 1, "The line is laid out");
            // Each inline dropdown's chevron is about half a letter
            // wide and centred on its value's lowercase letters.
            java.util.List<float[]> rows = new java.util.ArrayList<>();
            // The Multi-window tab has the most dropdowns (layout, position, when it opens, gesture mode).
            inst.runOnMainSync(() -> {
                View multi = decor.findViewWithTag("automation-edit-multi");
                if (multi != null) multi.performClick();
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> collectInline(decor, rows));
            check(rows.size() >= 3, "The editor shows its inline dropdowns: " + rows.size());
            for (float[] row : rows) {
                check(row[0] >= 0.38f && row[0] <= 0.65f,
                        "A row chevron is about half a letter wide: " + row[0] + " em");
                check(Math.abs(row[1]) <= 2.5f,
                        "A row chevron's middle is on its letters' middle: " + row[1] + " px off");
                check(row[2] >= 4f, "A row chevron keeps a gap after its text: " + row[2] + " px");
            }
            capture("icon-944-header");
        } finally {
            if (page != null) {
                Activity open = page;
                inst.runOnMainSync(open::finish);
                inst.waitForIdleSync();
            }
            PerAppAutomationSettings.Rule now = PerAppAutomationSettings.load(context)
                    .getOrDefault(app, PerAppAutomationSettings.DEFAULT);
            PerAppAutomationSettings.save(context, app, now, before);
        }
    }

    private static final char NBSP = (char) 0xa0, OBJECT = (char) 0xfffc;

    /**
     * Draws the header's text layout and measures ink: {chevron middle, o middle} as distances above the baseline,
     * then {chevron ink height, o ink height}, in px.
     */
    private static void measureChevron(android.widget.TextView header, float[] out) {
        android.text.Layout layout = header.getLayout();
        if (layout == null) return;
        String plain = layout.getText().toString();
        int chevron = plain.lastIndexOf(OBJECT), o = plain.lastIndexOf("open");
        if (chevron < 0 || o < 0) return;
        Bitmap image = Bitmap.createBitmap(Math.max(1, layout.getWidth()), Math.max(1, layout.getHeight()),
                Bitmap.Config.ARGB_8888);
        layout.draw(new Canvas(image));
        float[] chev = ink(image, layout, chevron, chevron + 1);
        float[] letter = ink(image, layout, o, o + 1);
        image.recycle();
        out[0] = chev[0];
        out[1] = letter[0];
        out[2] = chev[1];
        out[3] = letter[1];
    }

    /**
     * For each shown inline selector trigger (PodUi.Selector's Trigger in inline mode): {chevron ink width in ems,
     * chevron middle minus the x-height middle in px, gap between the text's ink and the chevron in px}.
     */
    private static void collectInline(View node, java.util.List<float[]> out) {
        if (!node.isShown()) return;
        if (node instanceof android.widget.TextView view && view.getClass().getName().endsWith("PodUi$Selector$Trigger")
                && isInline(view) && view.getWidth() > 0 && view.getHeight() > 0) {
            float[] row = measureInline(view);
            if (row != null) out.add(row);
        }
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectInline(group.getChildAt(i), out);
        }
    }

    private static boolean isInline(android.widget.TextView view) {
        try {
            java.lang.reflect.Field field = view.getClass().getDeclaredField("inline");
            field.setAccessible(true);
            return field.getBoolean(view);
        } catch (ReflectiveOperationException unavailable) {
            return false;
        }
    }

    private static float[] measureInline(android.widget.TextView view) {
        android.text.Layout layout = view.getLayout();
        if (layout == null) return null;
        Bitmap image = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        // Drawn as it is: at rest its background is fully transparent. (Swapping the background out and back
        // would reset the view's side padding to the background's own.)
        view.draw(new Canvas(image));
        int textRight = Math.round(view.getCompoundPaddingLeft() + layout.getLineRight(0));
        int lastText = -1, chevronLeft = -1, chevronRight = -1, top = -1, bottom = -1;
        for (int x = 0; x < image.getWidth(); x++) {
            boolean any = false;
            int columnTop = -1, columnBottom = -1;
            for (int y = 0; y < image.getHeight(); y++) {
                if (Color.alpha(image.getPixel(x, y)) > 96) {
                    any = true;
                    if (columnTop < 0) columnTop = y;
                    columnBottom = y;
                }
            }
            if (!any) continue;
            if (x <= textRight) { lastText = x; continue; }
            if (chevronLeft < 0) chevronLeft = x;
            chevronRight = x;
            top = top < 0 ? columnTop : Math.min(top, columnTop);
            bottom = Math.max(bottom, columnBottom);
        }
        image.recycle();
        if (chevronLeft < 0 || lastText < 0) return null;
        float size = view.getPaint().getTextSize();
        android.graphics.Rect x = new android.graphics.Rect();
        view.getPaint().getTextBounds("x", 0, 1, x);
        float xMiddle = view.getBaseline() - x.height() / 2f;
        return new float[]{(chevronRight - chevronLeft + 1) / size, (top + bottom) / 2f - xMiddle,
                chevronLeft - lastText - 1};
    }

    /** {middle above the baseline, ink height} of the characters [start, end) on their line. */
    private static float[] ink(Bitmap image, android.text.Layout layout, int start, int end) {
        int line = layout.getLineForOffset(start);
        int left = (int) Math.floor(Math.min(layout.getPrimaryHorizontal(start), layout.getPrimaryHorizontal(end)));
        int right = (int) Math.ceil(Math.max(layout.getPrimaryHorizontal(start), layout.getPrimaryHorizontal(end)));
        if (end >= layout.getText().length()) right = image.getWidth();
        int first = -1, last = -1;
        for (int y = layout.getLineTop(line); y < layout.getLineBottom(line) && y < image.getHeight(); y++) {
            for (int x = Math.max(0, left); x < Math.min(right, image.getWidth()); x++) {
                if (Color.alpha(image.getPixel(x, y)) > 96) {
                    if (first < 0) first = y;
                    last = y;
                    break;
                }
            }
        }
        if (first < 0) return new float[]{0, 0};
        float baseline = layout.getLineBaseline(line);
        return new float[]{baseline - (first + last) / 2f, last - first + 1};
    }

    private static android.widget.TextView findHeader(View node) {
        if (!node.isShown()) return null;
        if (node instanceof android.widget.TextView view && view.getText().toString().contains("is open")
                && view.getText().toString().startsWith("When")) return view;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.TextView found = findHeader(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void cards() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            Bitmap[] icons = new Bitmap[2];
            int[] sizes = new int[2];
            inst.runOnMainSync(() -> {
                icons[0] = render(icon(decor, "automation-connect-card"));
                icons[1] = render(icon(decor, "automation-disconnect-card"));
                ImageView shown = icon(decor, "automation-connect-card");
                sizes[0] = shown.getWidth();
                sizes[1] = shown.getHeight();
            });
            int icon = PodUi.dp(context, 34);
            check(sizes[0] == icon && sizes[1] == icon, "The icon keeps its 34 dp size: " + sizes[0] + "x" + sizes[1]);
            for (int i = 0; i < 2; i++) {
                Bitmap image = icons[i];
                String card = i == 0 ? "connect" : "disconnect";
                int color = i == 0 ? PodUi.CYAN : PodUi.SECONDARY;
                // The monitor's stand: neck (x 33, y 62..72) and base (x 20..46, y 73).
                check(line(image, 33, 67, color), "The monitor stand's neck is drawn (" + card + ")");
                check(line(image, 22, 73, color) && line(image, 44, 73, color),
                        "The monitor stand's base is drawn in full (" + card + ")");
                // The monitor's frame left of the glasses.
                check(line(image, 4, 40, color) && line(image, 25, 20, color) && line(image, 25, 62, color),
                        "The monitor's frame is drawn (" + card + ")");
                // The glasses: top bar and lens bottoms.
                check(line(image, 85, 56, color) && line(image, 61.5f, 77, color) && line(image, 82.5f, 77, color),
                        "The glasses' top bar and lenses are drawn (" + card + ")");
                // In front: a gap where the monitor's right edge meets the glasses, and inside the left lens only
                // the display panel shows where the monitor's lower edge would be.
                check(clear(image, 66, 51) && clear(image, 61, 70),
                        "The monitor's corner is hidden behind the glasses (" + card + ")");
                // The display panel inside each lens is a lighter fill.
                int left = image.getPixel(px(56), px(63.5f)), right = image.getPixel(px(83), px(61.75f));
                check(Color.alpha(left) > 90 && Color.alpha(left) < 200 && Color.alpha(right) > 90 && Color.alpha(right) < 200,
                        "Each lens shows its display panel (" + card + "): " + Color.alpha(left) + "/" + Color.alpha(right));
                // Nothing outside the drawing.
                check(clear(image, 2, 95) && clear(image, 98, 10) && clear(image, 50, 5) && clear(image, 50, 96),
                        "Nothing is drawn outside the icon (" + card + ")");
            }
            // The disconnect card adds the slash; the connect card doesn't have one.
            check(line(icons[1], 50, 51, PodUi.SECONDARY) && line(icons[1], 30, 30.4f, PodUi.SECONDARY),
                    "The disconnect icon is slashed");
            check(clear(icons[0], 30, 30.4f), "The connect icon has no slash");
            capture("icon-944-cards");
            for (Bitmap image : icons) image.recycle();
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private static ImageView icon(View decor, String tag) {
        View card = decor.findViewWithTag(tag);
        if (card == null) throw new AssertionError("No " + tag);
        ImageView found = firstImage(card);
        if (found == null) throw new AssertionError("No icon on " + tag);
        return found;
    }

    private static ImageView firstImage(View node) {
        if (node instanceof ImageView image && image.getDrawable() != null) return image;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ImageView found = firstImage(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The drawable at its real bounds, enlarged to 400 x 400 px (line widths enlarge with it). */
    private static Bitmap render(ImageView view) {
        Drawable drawable = view.getDrawable();
        Rect bounds = drawable.getBounds();
        if (bounds.isEmpty()) throw new AssertionError("The icon has no size");
        Bitmap image = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(SIZE / (float) bounds.width(), SIZE / (float) bounds.height());
        canvas.translate(-bounds.left, -bounds.top);
        drawable.draw(canvas);
        return image;
    }

    private static int px(float units) {
        return Math.round(units * SIZE / 100f);
    }

    /** A line of the icon's colour passes through this point. */
    private static boolean line(Bitmap image, float x, float y, int color) {
        int pixel = image.getPixel(px(x), px(y));
        return Color.alpha(pixel) > 200 && Math.abs(Color.red(pixel) - Color.red(color)) < 24
                && Math.abs(Color.green(pixel) - Color.green(color)) < 24
                && Math.abs(Color.blue(pixel) - Color.blue(color)) < 24;
    }

    private static boolean clear(Bitmap image, float x, float y) {
        return Color.alpha(image.getPixel(px(x), px(y))) < 16;
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
