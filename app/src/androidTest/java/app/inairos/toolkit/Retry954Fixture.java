package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;

/**
 * An automation's Window Controls tries again while INAIR rebuilds its displays after a connect (and
 * gesture mode waits for those tries); the Page indicator and Status row help name the menu's choices in bold, as a
 * list, and the app calls the middle choice "On touch", as the Pod does.
 */
final class Retry954Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Retry954Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Retry954Fixture fixture = new Retry954Fixture(inst);
        fixture.retry();
        fixture.help();
        fixture.screen();
        // The D-pad on Window Controls' Display page.
        Throwable[] failure = {null};
        int[] dpad = {0};
        inst.runOnMainSync(() -> {
            try {
                dpad[0] = new DpadSystem954(fixture.context).run();
            } catch (Throwable caught) {
                failure[0] = caught;
            }
        });
        if (failure[0] != null) throw new AssertionError("D-pad Display page", failure[0]);
        // The other window mode's actions; the Open an app menu.
        int mode = new Mode954(inst).run();
        return fixture.checks + dpad[0] + mode;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Window Controls tries again for an automation ----

    private void retry() {
        AutomationControlsRetry retry = new AutomationControlsRetry();
        check(!retry.retryAfterFailure(1_000L, false) && retry.gaveUpAt() == 1_000L,
                "A Window Controls opened by hand isn't retried");
        retry.begin(10_000L);
        check(retry.retryAfterFailure(10_100L, false) && retry.retryAfterFailure(11_300L, false)
                && retry.retryAfterFailure(12_500L, false), "An automation's request tries again 3 times");
        check(!retry.retryAfterFailure(13_700L, false) && retry.gaveUpAt() == 13_700L, "Then it gives up");
        retry.begin(20_000L);
        check(!retry.retryAfterFailure(20_100L, true) && retry.gaveUpAt() == 20_100L,
                "Not when another Toolkit popup holds the spot");
        retry.begin(30_000L);
        check(!retry.retryAfterFailure(30_000L + AutomationControlsRetry.WINDOW_MS, false),
                "Not after its time window");
        retry.begin(40_000L);
        retry.opened();
        check(!retry.retryAfterFailure(41_000L, false), "Once it opened, a later failure isn't retried");
        retry.begin(50_000L);
        retry.gaveUp(50_500L);
        check(retry.gaveUpAt() == 50_500L && !retry.retryAfterFailure(51_000L, false),
                "No verified display ends the tries");
        check(AutomationControlsRetry.showWaitMs(1_500L) == 1_500L + 3 * AutomationControlsRetry.DELAY_MS,
                "Gesture mode waits for the tries");
    }

    // ---- The help text ----

    private void help() {
        check(Arrays.equals(PageIndicator.LABELS, new String[]{"Always", "On touch", "Off"})
                        && Arrays.equals(StatusRowMode.LABELS, PageIndicator.LABELS)
                        && Arrays.equals(PodWidgetSetupLayout.INDICATOR_LABELS, PageIndicator.LABELS)
                        && Arrays.equals(PodWidgetSetupLayout.STATUS_LABELS, PageIndicator.LABELS),
                "The app and the Pod call the choices Always, On touch and Off");
        for (String intro : new String[]{WidgetDeckSettingsActivity.INDICATOR_INTRO, WidgetDeckSettingsActivity.STATUS_INTRO}) {
            String note = intro.equals(WidgetDeckSettingsActivity.INDICATOR_INTRO)
                    ? WidgetDeckSettingsActivity.INDICATOR_NOTE : WidgetDeckSettingsActivity.STATUS_NOTE;
            CharSequence text = WidgetDeckSettingsActivity.choicesHelp(context, intro, PageIndicator.LABELS,
                    WidgetDeckSettingsActivity.TOUCH_CHOICES, note);
            String plain = text.toString();
            check(plain.startsWith(intro + "\n\nChoices\nAlways: always shown.\nOn touch: shown for 3 seconds after each "
                            + "touch on the Pod’s screen, then hidden.\nOff: never shown.\n\n") && plain.endsWith(note),
                    "The help lists the menu's choices: " + plain);
            check(!plain.contains("When touched"), "No \"When touched\" left");
            Spanned spans = (Spanned) text;
            check(spans.getSpans(0, spans.length(), BulletSpan.class).length == 3, "One bullet per choice");
            int bold = 0;
            for (StyleSpan span : spans.getSpans(0, spans.length(), StyleSpan.class)) {
                String part = plain.substring(spans.getSpanStart(span), spans.getSpanEnd(span));
                if (span.getStyle() == Typeface.BOLD && List.of("Choices", "Always:", "On touch:", "Off:").contains(part)) bold++;
            }
            check(bold == 4, "\"Choices\" and each choice's name are bold");
        }
    }

    // ---- The Widget Deck page ----

    private void screen() throws Exception {
        Activity page = inst.startActivitySync(new Intent(context, WidgetDeckSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        View decor = page.getWindow().getDecorView();
        try {
            for (String[] card : new String[][]{{"widget-indicator-help", "help-954-indicator", "widget-indicator-selector"},
                    {"widget-status-help", "help-954-status", "widget-status-selector"}}) {
                List<?>[] options = new List<?>[1];
                inst.runOnMainSync(() -> {
                    if (decor.findViewWithTag(card[0]) == null) throw new AssertionError("Missing " + card[0]);
                    try {
                        java.lang.reflect.Field field = PodUi.Selector.class.getDeclaredField("options");
                        field.setAccessible(true);
                        options[0] = (List<?>) field.get(decor.findViewWithTag(card[2]));
                    } catch (ReflectiveOperationException failure) {
                        throw new AssertionError(failure);
                    }
                });
                StringBuilder labels = new StringBuilder();
                for (Object option : options[0]) labels.append(((TextView) option).getText()).append('|');
                check(labels.toString().equals("Always|On touch|Off|"), "The menu shows On touch: " + labels);
                inst.runOnMainSync(() -> decor.findViewWithTag(card[0]).performClick());
                inst.waitForIdleSync();
                TextView message = waitMessage();
                check(message != null && message.getText().toString().contains("On touch: shown for 3 seconds"),
                        "The help popup lists the choices");
                capture(card[1]);
                inst.runOnMainSync(() -> {
                    View done = globalText("Done");
                    if (done != null) done.performClick();
                });
                inst.waitForIdleSync();
            }
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    private TextView waitMessage() {
        long until = android.os.SystemClock.uptimeMillis() + 4000;
        while (android.os.SystemClock.uptimeMillis() < until) {
            TextView[] found = new TextView[1];
            inst.runOnMainSync(() -> found[0] = (TextView) globalContaining("Choices"));
            if (found[0] != null) return found[0];
            android.os.SystemClock.sleep(100);
        }
        return null;
    }

    private static View globalText(String value) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = find(window, value, true);
            if (found != null) return found;
        }
        return null;
    }

    private static View globalContaining(String value) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = find(window, value, false);
            if (found != null) return found;
        }
        return null;
    }

    private static View find(View root, String value, boolean exact) {
        if (root instanceof TextView text && text.isShown()) {
            String shown = text.getText().toString();
            if (exact ? shown.equalsIgnoreCase(value) : shown.contains(value)) return root;
        }
        if (root instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), value, exact);
                if (found != null) return found;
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
        }
    }
}
