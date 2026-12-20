package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import java.util.Map;

/**
 * A named automation's card shows the name as its title (one line); below it the app, or the trigger in
 * short, in cyan, a dot and the actions. Unnamed cards are unchanged. The wait chips stay readable on hover.
 */
final class Cards943Fixture {
    private static final char NBSP = (char) 0xa0, DOT = (char) 0xb7;
    private static final String APP = "com.android.settings";
    /** 40 characters: the longest name Toolkit keeps. */
    private static final String LONG_NAME = "Evening reading with the lights down low";
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Cards943Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        // These read the cards' full action text (Show action details on cards, off by default).
        PerAppAutomationSettings.setCardDetails(inst.getTargetContext(), true);
        Cards943Fixture fixture = new Cards943Fixture(inst);
        fixture.chipColors();
        Saved saved = fixture.save();
        try {
            fixture.cards();
            fixture.realChip();
        } finally {
            fixture.restore(saved);
        }
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Wait chips on hover ----

    private void chipColors() {
        check(LONG_NAME.length() == AutomationNames.MAX_LENGTH, "The long test name is the longest kept");
        // The wait chips' rest fills (set: faint cyan with cyan text; built in: faint white with grey text).
        int[][] chips = {
                {Color.argb(26, 101, 230, 255), Color.argb(90, 101, 230, 255), PodUi.CYAN},
                {Color.argb(13, 255, 255, 255), Color.argb(41, 255, 255, 255), PodUi.SECONDARY},
        };
        for (int[] chip : chips) {
            StateListDrawable states = PodUi.interactiveRect(chip[0], chip[1], 10, context);
            states.setState(new int[]{android.R.attr.state_enabled, android.R.attr.state_hovered});
            int hovered = fill(states.getCurrent());
            check(Color.alpha(hovered) < 255, "A see-through chip's hover stays see-through (was opaque and light)");
            check(hovered == PodUi.HOVER_FILL, "It uses the shared hover blue");
            double contrast = contrast(chip[2], over(hovered, PodUi.BG));
            check(contrast >= 4.5, "Its time stays readable on hover: contrast " + contrast);
            states.setState(new int[]{android.R.attr.state_enabled});
            check(fill(states.getCurrent()) == chip[0], "At rest it keeps its tint");
        }
        StateListDrawable solid = PodUi.interactiveRect(PodUi.SURFACE, PodUi.SURFACE, 10, context);
        solid.setState(new int[]{android.R.attr.state_enabled, android.R.attr.state_hovered});
        check(Color.alpha(fill(solid.getCurrent())) == 255, "Solid buttons keep their own hover");
    }

    private void realChip() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            double[] contrast = new double[2];
            inst.runOnMainSync(() -> {
                TextView chip = decor.findViewWithTag("automation-connect-wait");
                if (chip == null || chip.getWidth() == 0) return;
                contrast[0] = 1;
                chip.setHovered(true);
                Bitmap image = Bitmap.createBitmap(chip.getWidth(), chip.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(image);
                canvas.drawColor(PodUi.BG);
                chip.draw(canvas);
                // Inside the chip, left of its text (12 dp padding).
                int behind = image.getPixel(PodUi.dp(context, 5), chip.getHeight() / 2);
                image.recycle();
                contrast[1] = contrast(chip.getCurrentTextColor(), behind);
            });
            check(contrast[0] == 1, "The display automation's wait chip is on the page");
            check(contrast[1] >= 4.5, "The real wait chip's time is readable on hover: contrast " + contrast[1]);
            capture("cards-943-chip");
            inst.runOnMainSync(() -> ((TextView) decor.findViewWithTag("automation-connect-wait")).setHovered(false));
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Named cards ----

    private void cards() throws Exception {
        ConnectAutomation.Trigger connect = ConnectAutomation.Trigger.CONNECT;
        ConnectAutomation.Trigger start = ConnectAutomation.Trigger.MODE3D_START;
        String gesture = "Gesture: " + PerAppAutomationsActivity.gestureLabel(4);
        // 1083: the cards' lines name each trigger by its tab.
        check("Connects".equals(PerAppAutomationsActivity.tabName(connect))
                && "Starts".equals(PerAppAutomationsActivity.tabName(start))
                && "Ends".equals(PerAppAutomationsActivity.tabName(ConnectAutomation.Trigger.MODE3D_END)),
                "Each trigger has a short label");
        check(ConnectAutomation.save(context, connect, ConnectAutomation.DEFAULT.withDesktopFirst(true).withGesture(4)
                .withOpen(ConnectAutomation.WINDOW_CONTROLS)) && AutomationNames.set(context, connect.resultKey, "Movie night"),
                "A named display automation");
        check(ConnectAutomation.save(context, start, ConnectAutomation.DEFAULT.withGesture(4))
                && AutomationNames.set(context, start.resultKey, "Late show"), "A named 3D automation");
        AutomationNames.set(context, ConnectAutomation.Trigger.MODE3D_END.resultKey, "");
        PerAppAutomationSettings.Rule before = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        check(PerAppAutomationSettings.save(context, APP, before, PerAppAutomationSettings.DEFAULT.withGesture(4))
                && AutomationNames.set(context, APP, LONG_NAME), "A named app automation with a long name");

        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            Object[] card = new Object[4];
            inst.runOnMainSync(() -> readCard(decor, "automation-connect-card", card));
            check("Movie night".equals(card[0]) && (int) card[1] == 1, "The name is the display card's title, one line");
            // On the All tab, Go to desktop first (Multi-window only) follows the actions both modes share.
            check(String.valueOf(card[2]).startsWith("Display connects " + DOT + " ")
                            && String.valueOf(card[2]).contains(gesture)
                            && String.valueOf(card[2]).endsWith("Multi-window: Switch to multi-window layout"),
                    "Below it: the trigger in short, a dot, the actions: " + card[2]);
            check((boolean) card[3], "The trigger in short is cyan, the actions are not");
            inst.runOnMainSync(() -> readCard(decor, "automation-mode3d-start-card", card));
            check("Late show".equals(card[0]) && String.valueOf(card[2]).startsWith("3D starts " + DOT + " ")
                    && (boolean) card[3], "The 3D card works the same way: " + card[2]);
            inst.runOnMainSync(() -> readCard(decor, "automation-mode3d-end-card", card));
            check(ConnectAutomation.Trigger.MODE3D_END.title.equals(card[0])
                    && !String.valueOf(card[2]).startsWith("3D ends"), "An unnamed card keeps its own title");
            String[] spoken = new String[1];
            inst.runOnMainSync(() -> spoken[0] = String.valueOf(decor.findViewWithTag("automation-connect-card")
                    .getContentDescription()));
            check(spoken[0].contains("Movie night") && spoken[0].contains(connect.title) && spoken[0].contains(gesture),
                    "It announces the name, the trigger and the actions");

            Object[] app = new Object[5];
            scrollToApp(decor);
            inst.runOnMainSync(() -> readAppCard(decor, LONG_NAME, "Settings " + DOT + " " + gesture, app));
            check(app[0] != null, "The app card's title is its name");
            check((int) app[1] == 1, "A long name stays on one line");
            check((boolean) app[2], "It ends with ... when it doesn't fit");
            check((boolean) app[3], "Below it: the app in cyan, a dot and the actions");
            check(String.valueOf(app[4]).contains(LONG_NAME) && String.valueOf(app[4]).contains("Settings")
                    && String.valueOf(app[4]).contains(gesture), "It announces the name, the app and the actions");
            capture("cards-943-list");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }

        // Without names the cards are as before.
        AutomationNames.set(context, connect.resultKey, "");
        AutomationNames.set(context, APP, "");
        Activity again = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = again.getWindow().getDecorView();
            Object[] card = new Object[4];
            inst.runOnMainSync(() -> readCard(decor, "automation-connect-card", card));
            // On the All tab, Go to desktop first (Multi-window only) follows the actions both modes share.
            check(connect.title.equals(card[0]) && !String.valueOf(card[2]).startsWith("Display connects")
                            && String.valueOf(card[2]).endsWith("Multi-window: Switch to multi-window layout")
                            && !(boolean) card[3],
                    "Unnamed: the trigger is the title and the actions start the line: " + card[2]);
            boolean[] plain = new boolean[2];
            scrollToApp(decor);
            inst.runOnMainSync(() -> {
                plain[0] = findText(decor, "Settings") != null;
                TextView summary = findText(decor, gesture);
                plain[1] = summary != null && !(summary.getText() instanceof Spanned spanned
                        && spanned.getSpans(0, spanned.length(), ForegroundColorSpan.class).length > 0);
            });
            check(plain[0] && plain[1], "Unnamed app card: app name as title, actions below with no cyan");
        } finally {
            inst.runOnMainSync(again::finish);
            inst.waitForIdleSync();
        }
    }

    /** In portrait the display cards and the list tabs fill the first screen; bring the app's card into view. */
    private void scrollToApp(View decor) {
        inst.runOnMainSync(() -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            try {
                java.lang.reflect.Field field = AutomationRuleList.class.getDeclaredField("items");
                field.setAccessible(true);
                java.util.List<?> items = (java.util.List<?>) field.get(list);
                for (int i = 0; i < items.size(); i++)
                    if (APP.equals(((AutomationRuleList.Item) items.get(i)).pkg())) list.scrollToRule(i, 0);
            } catch (ReflectiveOperationException missing) {
                throw new AssertionError(missing);
            }
        });
        inst.waitForIdleSync();
    }

    /** card: title, title lines, summary (spaces normalized), whether only a leading part of the summary is cyan. */
    private static void readCard(View decor, String tag, Object[] card) {
        View root = decor.findViewWithTag(tag);
        TextView title = root.findViewWithTag("automation-display-title");
        TextView summary = root.findViewWithTag("automation-display-summary");
        // Titles keep their last two words together with a no-break space (ReadingText).
        card[0] = title.getText().toString().replace(NBSP, ' ');
        card[1] = title.getLineCount();
        card[2] = summary.getText().toString().replace(NBSP, ' ');
        card[3] = leadingCyan(summary.getText());
    }

    private static void readAppCard(View decor, String name, String summaryText, Object[] app) {
        TextView title = findText(decor, name);
        app[0] = title;
        app[1] = title == null ? 0 : title.getLineCount();
        boolean ellipsized = false;
        if (title != null) {
            Layout layout = title.getLayout();
            float width = title.getPaint().measureText(name);
            float room = title.getWidth() - title.getTotalPaddingLeft() - title.getTotalPaddingRight();
            ellipsized = width <= room || (layout != null && layout.getEllipsisCount(0) > 0);
        }
        app[2] = ellipsized;
        TextView summary = findText(decor, summaryText);
        app[3] = summary != null && leadingCyan(summary.getText());
        String spoken = null;
        for (ViewParent parent = title == null ? null : title.getParent(); parent instanceof View view;
             parent = view.getParent()) {
            if (view.getContentDescription() != null) {
                spoken = view.getContentDescription().toString();
                break;
            }
        }
        app[4] = spoken;
    }

    /** True when the text starts with a cyan part that ends right before " · ". */
    private static boolean leadingCyan(CharSequence text) {
        if (!(text instanceof Spanned spanned)) return false;
        ForegroundColorSpan[] spans = spanned.getSpans(0, spanned.length(), ForegroundColorSpan.class);
        if (spans.length != 1 || spans[0].getForegroundColor() != PodUi.CYAN) return false;
        int start = spanned.getSpanStart(spans[0]), end = spanned.getSpanEnd(spans[0]);
        String rest = text.toString().substring(end).replace(NBSP, ' ');
        return start == 0 && end > 0 && rest.startsWith(" " + DOT + " ");
    }

    // ---- Colors ----

    private static int fill(Drawable drawable) {
        if (drawable instanceof GradientDrawable gradient && gradient.getColor() != null) {
            return gradient.getColor().getDefaultColor();
        }
        if (drawable instanceof ColorDrawable color) return color.getColor();
        return Color.TRANSPARENT;
    }

    private static int over(int top, int below) {
        float a = Color.alpha(top) / 255f;
        return Color.rgb(Math.round(Color.red(top) * a + Color.red(below) * (1 - a)),
                Math.round(Color.green(top) * a + Color.green(below) * (1 - a)),
                Math.round(Color.blue(top) * a + Color.blue(below) * (1 - a)));
    }

    private static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * channel(Color.red(color)) + 0.7152 * channel(Color.green(color))
                + 0.0722 * channel(Color.blue(color));
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    // ---- Helpers ----

    private record Saved(ConnectAutomation.Rule connect, String connectName, ConnectAutomation.Rule start,
                         String startName, String endName, PerAppAutomationSettings.Rule app, Map<String, String> names) {}

    private Saved save() {
        return new Saved(ConnectAutomation.load(context, ConnectAutomation.Trigger.CONNECT),
                AutomationNames.get(context, ConnectAutomation.Trigger.CONNECT.resultKey),
                ConnectAutomation.load(context, ConnectAutomation.Trigger.MODE3D_START),
                AutomationNames.get(context, ConnectAutomation.Trigger.MODE3D_START.resultKey),
                AutomationNames.get(context, ConnectAutomation.Trigger.MODE3D_END.resultKey),
                PerAppAutomationSettings.load(context).getOrDefault(APP, PerAppAutomationSettings.DEFAULT),
                AutomationNames.apps(context));
    }

    private void restore(Saved saved) {
        ConnectAutomation.save(context, ConnectAutomation.Trigger.CONNECT, saved.connect());
        AutomationNames.set(context, ConnectAutomation.Trigger.CONNECT.resultKey, saved.connectName());
        ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START, saved.start());
        AutomationNames.set(context, ConnectAutomation.Trigger.MODE3D_START.resultKey, saved.startName());
        AutomationNames.set(context, ConnectAutomation.Trigger.MODE3D_END.resultKey, saved.endName());
        PerAppAutomationSettings.Rule now = PerAppAutomationSettings.load(context)
                .getOrDefault(APP, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.save(context, APP, now, saved.app());
        context.getSharedPreferences(PerAppAutomationSettings.STORE, Context.MODE_PRIVATE).edit()
                .putStringSet(AutomationNames.APP_NAMES, AutomationNames.encode(saved.names())).commit();
    }

    private static TextView findText(View node, String text) {
        if (!node.isShown()) return null;
        if (node instanceof TextView view && view.getText().toString().replace(NBSP, ' ').equals(text)) return view;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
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
