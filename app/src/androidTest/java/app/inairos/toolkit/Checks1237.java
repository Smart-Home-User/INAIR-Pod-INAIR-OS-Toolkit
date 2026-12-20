package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The Settings page's card order in one and two columns, the note under its Multi-window dropdown, and the wording of
 * eight gesture popups. The previous build runs the same checks and fails them.
 */
final class Checks1237 {
    private static final String ALL = "All settings", STARTUP = "Startup & recovery", BACKUP = "Backup, restore & reset",
            HAPTIC = "Haptic strength", WINDOWS = "App window behavior", DISTANCE = "Multi-window distance", AUTOMATIONS = "Automations";
    private static final String NOTE = "Multi-window only: Applies when Toolkit’s App Drawer or an automation opens a new app window. "
            + "Apps opened from INAIR Home or the Dock aren’t affected.";
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private final List<String> problems = new ArrayList<>();
    private int checked;

    private Checks1237(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1116.stopControls(inst.getTargetContext());
        Checks1237 checks = new Checks1237(inst);
        String done = switch (part) {
            case "note" -> checks.note();
            case "popups" -> checks.popups();
            default -> checks.cards();
        };
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": " + String.join(" | ", checks.problems));
        return done + ", " + checks.checked + " checks";
    }

    private void check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
    }

    private Activity settings() {
        Activity page = inst.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .putExtra(SettingsSearch.EXTRA_HUB_PAGE, "SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        SystemClock.sleep(700L);
        return page;
    }

    // ---- the card order ----

    private String cards() throws Exception {
        Activity page = settings();
        SettingsCardsLayout grid = find(page.getWindow().getDecorView(), SettingsCardsLayout.class);
        List<List<View>> columns = new ArrayList<>();
        inst.runOnMainSync(() -> {
            for (int c = 0; c < grid.getChildCount(); c++) {
                List<View> cards = new ArrayList<>();
                ViewGroup stack = (ViewGroup) grid.getChildAt(c);
                for (int i = 0; i < stack.getChildCount(); i++) cards.add(stack.getChildAt(i));
                columns.add(cards);
            }
        });
        boolean two = grid.getWidth() >= PodUi.dp(page, 720);
        check(columns.size() == (two ? 2 : 1), columns.size() + " columns at " + width + " px");
        if (two) {
            check(titles(columns.get(0)).startsWith(ALL + " > " + HAPTIC + " > "), "left column: " + titles(columns.get(0)));
            check(titles(columns.get(1)).startsWith(BACKUP + " > " + STARTUP + " > "), "right column: " + titles(columns.get(1)));
            check(titles(columns.get(0)).contains(DISTANCE) && titles(columns.get(1)).contains(WINDOWS), "The cards below changed columns: "
                    + titles(columns.get(0)) + " / " + titles(columns.get(1)));
            View all = columns.get(0).get(0), backup = columns.get(1).get(0);
            check(all.getTop() == 0 && backup.getTop() == 0, "The first row doesn't start level");
            check(Math.abs(all.getHeight() - backup.getHeight()) <= PodUi.dp(page, 28), "The first row's cards differ by "
                    + Math.abs(all.getHeight() - backup.getHeight()) + " px");
            int gap = PodUi.dp(page, 11);
            for (List<View> column : columns) for (int i = 1; i < column.size(); i++)
                check(column.get(i).getTop() - column.get(i - 1).getBottom() == gap, titles(column) + ": uneven gap above card " + (i + 1));
        } else {
            String order = titles(columns.get(0));
            check(order.startsWith(String.join(" > ", ALL, STARTUP, BACKUP, HAPTIC) + " > "), "one column: " + order);
            check(order.indexOf(WINDOWS) < order.indexOf(DISTANCE) && order.endsWith(AUTOMATIONS), "The cards below changed order: " + order);
        }
        // Every card is there once.
        int cards = 0;
        for (List<View> column : columns) cards += column.size();
        check(cards == (InairSettings.supported() ? 9 : 8), cards + " cards");
        save("cards");
        inst.runOnMainSync(page::finish);
        if (problems.isEmpty()) order(page);  // an older build has no listed order: report its page instead
        return "Settings cards at " + width + " px";
    }

    /** The layout itself: a listed order only in two columns, hidden cards, an odd last card and bad input. */
    private void order(Context c) {
        android.widget.LinearLayout source = new android.widget.LinearLayout(c);
        View[] v = new View[7];
        for (int i = 0; i < v.length; i++) {
            v[i] = new View(c);
            v[i].setMinimumHeight(PodUi.dp(c, 40 + 10 * i));
            source.addView(v[i]);
        }
        SettingsCardsLayout grid = new SettingsCardsLayout(c, source);
        grid.setPairedOrder(0, 2, 3, 1);
        for (int round = 0; round < 2; round++) {
            lay(grid, c, 1000);
            check(inOrder(grid, 0, v[0], v[3], v[4]) && inOrder(grid, 1, v[2], v[1], v[5], v[6])
                    || inOrder(grid, 0, v[0], v[3], v[4], v[6]) && inOrder(grid, 1, v[2], v[1], v[5]), "Two columns, round " + round);
            lay(grid, c, 600);
            check(inOrder(grid, 0, v), "One column keeps the added order, round " + round);
        }
        v[2].setVisibility(View.GONE);
        lay(grid, c, 1000);
        check(v[3].getParent() == grid.getChildAt(1) && v[1].getParent() == grid.getChildAt(0) && v[3].getTop() == 0, "A hidden card takes no place");
        v[2].setVisibility(View.VISIBLE);
        grid.setMatchRowHeights(true);
        lay(grid, c, 1000);
        check(v[0].getHeight() == v[2].getHeight() && v[3].getHeight() == v[1].getHeight() && v[1].getTop() == v[3].getTop(), "Rows share heights in the listed order");
        boolean refused = false;
        try {
            grid.setPairedOrder(1, 1);
        } catch (IllegalArgumentException expected) {
            refused = true;
        }
        check(refused, "A card listed twice is refused");
    }

    private static boolean inOrder(SettingsCardsLayout grid, int column, View... cards) {
        ViewGroup stack = (ViewGroup) grid.getChildAt(column);
        if (stack.getChildCount() != cards.length) return false;
        for (int i = 0; i < cards.length; i++) if (stack.getChildAt(i) != cards[i]) return false;
        return true;
    }

    private static void lay(View view, Context c, int units) {
        view.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(c, units), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static String titles(List<View> cards) {
        List<String> names = new ArrayList<>();
        for (View card : cards) {
            TextView first = find(card, TextView.class);
            names.add(first == null ? "?" : plain(first.getText()));
        }
        return String.join(" > ", names);
    }

    // ---- the note under the Multi-window dropdown ----

    private String note() throws Exception {
        int saved = AppPreferences.getFullWindowPolicy(app);
        try {
            for (int policy : new int[]{WindowCapacity.KEEP, 0}) {
                AppPreferences.setFullWindowPolicy(app, policy);
                Activity page = settings();
                View card = page.getWindow().getDecorView().findViewWithTag("settings-window-behavior");
                View multi = card.findViewWithTag("settings-full-window-policy"), single = card.findViewWithTag("settings-previous-window-policy");
                ViewGroup group = (ViewGroup) card;
                TextView note = (TextView) group.getChildAt(group.getChildCount() - 1);
                String text = plain(note.getText()), want = policy == WindowCapacity.KEEP ? NOTE + " When all six are open, Toolkit skips the new app." : NOTE;
                check(want.equals(text), "policy " + policy + ": " + text);
                boolean bold = false;
                if (note.getText() instanceof Spanned styled)
                    for (StyleSpan span : styled.getSpans(0, styled.length(), StyleSpan.class))
                        bold |= span.getStyle() == Typeface.BOLD && styled.getSpanStart(span) == 0 && styled.getSpanEnd(span) == "Multi-window only:".length();
                check(bold, "The label isn't bold");
                int[] a = new int[2], b = new int[2], s = new int[2];
                inst.runOnMainSync(() -> {
                    multi.getLocationOnScreen(a);
                    note.getLocationOnScreen(b);
                    single.getLocationOnScreen(s);
                });
                float unit = PodUi.dp(page, 100) / 100f;
                int below = Math.round((b[1] - a[1] - multi.getHeight()) / unit), between = Math.round((a[1] - s[1] - single.getHeight()) / unit);
                check(below >= 6 && below <= 10, "The note is " + below + " units below its dropdown");
                check(below < between, "The note isn't closer to its dropdown (" + below + ") than the two dropdowns are to each other (" + between + ")");
                if (policy == 0) {
                    inst.runOnMainSync(() -> {
                        for (android.view.ViewParent p = card.getParent(); p != null; p = p.getParent()) if (p instanceof ScrollView scroll) {
                            android.graphics.Rect box = new android.graphics.Rect(0, 0, card.getWidth(), card.getHeight());
                            scroll.offsetDescendantRectToMyCoords(card, box);
                            scroll.scrollTo(0, Math.max(0, box.top - 12));
                            break;
                        }
                    });
                    SystemClock.sleep(400L);
                    save("note");
                }
                inst.runOnMainSync(page::finish);
                inst.waitForIdleSync();
            }
        } finally {
            AppPreferences.setFullWindowPolicy(app, saved);
        }
        String listed = allSettingsText();
        check(listed.contains("Applies when Toolkit's App Drawer or an automation opens a new app window. Apps opened from INAIR Home or the Dock aren't affected."),
                "All settings: " + listed);
        return "Multi-window note at " + width + " px";
    }

    private static String allSettingsText() throws Exception {
        for (java.lang.reflect.Field field : AllSettingsCatalog.class.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(field.getType()) || !java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            Object value = ((Map<?, ?>) field.get(null)).get(SettingsHubActivity.MULTI_WINDOW_LABEL);
            if (value instanceof String text) return text;
        }
        return "no description";
    }

    // ---- the popups ----

    private String popups() throws Exception {
        Map<String, byte[]> shown = ControllerFeedbackAssets.render(app);
        String[][] cards = {
                {ControllerFeedbackAssets.DPAD_ARMED, "D-pad · Tap again for OK", "Tap the center of the Pod screen", "w"},
                {ControllerFeedbackAssets.RECENTER_REQUESTED, "Recentering view", "Your windows keep their places", "s"},
                {ControllerFeedbackAssets.AI3D_ON, "AI 3D on", "This app now shows in AI 3D", "s"},
                {ControllerFeedbackAssets.AI3D_OFF, "AI 3D off", "This app is back to its normal picture", "s"},
                {ControllerFeedbackAssets.STARTING, "Starting Toolkit…", "This can take a few seconds", "w"},
                {ControllerFeedbackAssets.STARTED, "Toolkit started", "Gestures and shortcuts are ready", "s"}};
        List<Bitmap> pictures = new ArrayList<>();
        float scale = PodUi.scale(app);
        for (String[] card : cards) {
            byte[] png = shown.get(card[0]);
            check(java.util.Arrays.equals(png, ModeChipRenderer.render(app, card[1], card[2], card[3].equals("w") ? PodUi.WARNING : PodUi.SUCCESS)), card[0] + " doesn't say " + card[1] + " / " + card[2]);
            TextPaint title = new TextPaint(TextPaint.ANTI_ALIAS_FLAG), hint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextSize(20 * scale);
            hint.setTextSize(18 * scale);
            check(title.measureText(card[1]) <= 440 * scale && hint.measureText(card[2]) <= 440 * scale, card[0] + " widens the card");
            pictures.add(BitmapFactory.decodeByteArray(png, 0, png.length));
        }
        for (String key : new String[]{ControllerFeedbackAssets.STARTING, ControllerFeedbackAssets.STARTED}) {
            String[] card = key.equals(ControllerFeedbackAssets.STARTING) ? cards[4] : cards[5];
            byte[] png = shown.get(key + "_pod");
            check(java.util.Arrays.equals(png, ModeChipRenderer.renderPodHint(card[1], card[2])), key + " on the Pod screen");
            TextPaint hint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
            hint.setTextSize(19);
            StaticLayout lines = StaticLayout.Builder.obtain(card[2], 0, card[2].length(), hint, 276).setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build();
            int last = lines.getLineCount() - 1;
            check(last <= 1, key + " takes three lines on the Pod screen");
            check(last == 0 || card[2].substring(lines.getLineStart(last)).trim().contains(" "), key + " ends with one word alone on the Pod screen");
            pictures.add(BitmapFactory.decodeByteArray(png, 0, png.length));
        }
        guide(shown, pictures, CircularGestureView.Mode.SCROLL, ControllerFeedbackAssets.MODE_SCROLL, GestureIconRenderer.Type.SCROLL, PodUi.SUCCESS,
                "Swipe up/down — Scroll the area you start in: left, center or right", "Swipe left/right — Scroll the focused window",
                "Hold near an edge — Continue scrolling", "Move inward or lift — Stop repeating");
        guide(shown, pictures, CircularGestureView.Mode.SWIPE, ControllerFeedbackAssets.MODE_SWIPE, GestureIconRenderer.Type.SWIPE, 0xFFFF8FD1,
                "Drag — Swipe content as you move", "Flick and lift — Keep scrolling after you lift", "Two-finger pinch in or out — Zoom at the window center");
        sheet(pictures);
        return "popup wording";
    }

    private void guide(Map<String, byte[]> shown, List<Bitmap> pictures, CircularGestureView.Mode mode, String key, GestureIconRenderer.Type icon, int accent, String... rows) {
        byte[] png = shown.get(key), want = ModeChipRenderer.renderGestureGuide(app, GestureNoticePolicy.title(mode.name()), icon, rows, accent);
        check(java.util.Arrays.equals(png, want) && java.util.Arrays.equals(want, ControllerFeedbackAssets.modeGuide(app, mode, accent)), mode + " guide wording");
        TextPaint body = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        body.setTextSize(20 * PodUi.scale(app));
        for (String row : rows) check(body.measureText(row) <= 660 * PodUi.scale(app), "Wraps: " + row);
        pictures.add(BitmapFactory.decodeByteArray(png, 0, png.length));
    }

    private void sheet(List<Bitmap> pictures) throws Exception {
        int gap = 24, wide = 0, high = gap;
        for (Bitmap picture : pictures) {
            wide = Math.max(wide, picture.getWidth());
            high += picture.getHeight() + gap;
        }
        Bitmap all = Bitmap.createBitmap(wide + 2 * gap, high, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(all);
        canvas.drawColor(0xFF3A4450);
        int y = gap;
        for (Bitmap picture : pictures) {
            canvas.drawBitmap(picture, gap, y, null);
            y += picture.getHeight() + gap;
        }
        write(all, "popups");
    }

    // ---- shared ----

    private static String plain(CharSequence text) { return text.toString().replace(LastWords.NO_BREAK, ' '); }

    private static <T extends View> T find(View from, Class<T> type) {
        if (type.isInstance(from) && from.getVisibility() == View.VISIBLE) return type.cast(from);
        if (from instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            T found = find(group.getChildAt(i), type);
            if (found != null) return found;
        }
        return null;
    }

    private void save(String name) throws Exception {
        write(inst.getUiAutomation().takeScreenshot(), name);
    }

    private void write(Bitmap picture, String name) throws Exception {
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new37-" + name + "-" + width + ".png"))) {
            picture.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
