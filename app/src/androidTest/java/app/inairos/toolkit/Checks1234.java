package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.function.BooleanSupplier;

/**
 * The first setup's automatic service start, the main page's auth key card, the installed Shizuku app's own name and
 * GitHub's release notes. Synthetic keys, names and notes only: no grants, privileged calls or Pod settings.
 */
final class Checks1234 {
    private static final String KEY = "SYNTHETIC_1234_NOT_A_REAL_KEY";
    private final Instrumentation inst;
    private final Context app;
    private final int width;
    private int checks;

    private Checks1234(Instrumentation inst) {
        this.inst = inst;
        app = inst.getTargetContext();
        width = app.getResources().getDisplayMetrics().widthPixels;
    }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1234 test = new Checks1234(inst);
        inst.waitForIdleSync();  // The app itself has finished starting
        switch (part) {
            case "notes" -> test.notes();
            case "names" -> test.names();
            case "card" -> test.card();
            case "start" -> test.start();
            case "dump" -> test.dump();
            default -> throw new AssertionError(part);
        }
        return test.checks + " " + part + " checks at " + test.width + " px";
    }

    /** A failed check is reported here instead of ending the app's process. */
    private void onMain(Runnable step) {
        Throwable[] failure = new Throwable[1];
        inst.runOnMainSync(() -> {
            try {
                step.run();
            } catch (Throwable error) {
                failure[0] = error;
            }
        });
        if (failure[0] instanceof Error error) throw error;
        if (failure[0] instanceof RuntimeException error) throw error;
    }

    private void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what + " (" + width + " px)");
        checks++;
    }

    private static String plain(CharSequence text) { return text == null ? "" : text.toString().replace('\u00a0', ' '); }

    // ---- release notes -------------------------------------------------------------------------------------------------
    private static final String NOTES = "<h2>What's Changed</h2><ul><li><strong>start:</strong> bullet one<ul><li>nested bullet</li></ul></li></ul>"
            + "<h3>Steps</h3><ol><li>first step</li><li>second step</li></ol><ol start=\"7\"><li>seventh step</li></ol>"
            + "<ul class=\"contains-task-list\"><li class=\"task-list-item\"><input type=\"checkbox\" disabled=\"\" checked=\"\"> done task</li>"
            + "<li class=\"task-list-item\"><input type=\"checkbox\" disabled=\"\"> open task</li></ul><hr>"
            + "<markdown-accessiblity-table><table><thead><tr><th>Build</th><th>Starts</th><th>Notes</th></tr></thead><tbody>"
            + "<tr><td>Next</td><td><code>yes</code></td><td>Starts and stops with a key, and this cell is long enough to wrap onto another line in the panel</td></tr>"
            + "<tr><td>Original</td><td>no</td><td>Start it there</td></tr></tbody></table></markdown-accessiblity-table>"
            + "<details><summary>chores (2 changes)</summary><h3>Chores</h3><ul><li>hidden chore</li></ul></details>"
            + "<details open=\"\"><summary>open section</summary><p>shown detail</p></details>"
            + "<blockquote><p>quoted words</p></blockquote><pre>code  line 1\ncode line 2</pre>"
            + "<p>press <kbd>OK</kbd> <a href=\"https://example.com/a\">a link</a> <a href=\"javascript:bad()\">no link</a></p>"
            + "<p><img src=\"https://example.com/p.png\" alt=\"a picture\"></p><p>last words</p>";

    private void notes() throws Exception {
        String text = plain(ReleaseNotesRenderer.render(1.5f, NOTES, ""));
        check(!text.contains("hidden chore") && text.contains("chores (2 changes)"), "A collapsed section starts closed, as on GitHub: " + text);
        check(text.contains("shown detail"), "One GitHub shows open starts open");
        for (String part : new String[]{"What's Changed", "bullet one", "nested bullet", "first step", "second step", "seventh step",
                "done task", "open task", "Build", "Original", "Start it there", "quoted words", "code  line 1", "code line 2", "OK",
                "a link", "no link", "[a picture]", "last words"}) check(text.contains(part), "Nothing is missing: " + part);
        check(text.indexOf('\uE000') < 0 && !text.contains("toolkit"), "No marks of its own are left in the text");
        check(text.contains("Build\tStarts\tNotes\n") && text.contains("Next\tyes\tStarts and stops"), "Table cells stay in columns");
        Activity page = open(SettingsHubActivity.class);
        try {
            TextView[] view = new TextView[1];
            onMain(() -> {
                view[0] = ReleaseNotesRenderer.view(page);
                ReleaseNotesRenderer.show(view[0], NOTES, "");
                ((ViewGroup) page.getWindow().getDecorView()).addView(view[0],
                        new FrameLayout.LayoutParams(Math.min(PodUi.dp(page, 420), width), -2));
            });
            SystemClock.sleep(250L);
            save(view[0], "notes-closed");
            onMain(() -> {
                Spanned shown = (Spanned) view[0].getText();
                ClickableSpan[] spans = shown.getSpans(0, shown.length(), ClickableSpan.class);
                check(spans.length == 3, "Two sections and one web link can be tapped: " + spans.length);
                for (ClickableSpan span : spans)
                    if (shown.toString().startsWith("\u25B8 chores", shown.getSpanStart(span))) span.onClick(view[0]);
                check(plain(view[0].getText()).contains("hidden chore") && plain(view[0].getText()).contains("\u25BE chores"),
                        "A tap opens the section");
                check(plain(view[0].getText()).contains("shown detail"), "The other section keeps its state");
            });
            SystemClock.sleep(250L);
            save(view[0], "notes-open");
            onMain(() -> {
                Layout layout = view[0].getLayout();
                String all = view[0].getText().toString();
                int next = layout.getLineForOffset(all.indexOf("Next\t")), original = layout.getLineForOffset(all.indexOf("Original\t"));
                float a = layout.getPrimaryHorizontal(all.indexOf("Starts and stops")), b = layout.getPrimaryHorizontal(all.indexOf("Start it there"));
                check(Math.abs(a - b) < 1f && a > 0, "The last column lines up: " + a + " and " + b);
                check(original > next + 1 && Math.abs(layout.getPrimaryHorizontal(layout.getLineStart(next + 1)) - a) < 1f,
                        "A long cell wraps inside its own column");
            });
        } finally {
            close(page);
        }
    }

    /** Renders the real release notes pushed beside the app's files, closed and opened, for a comparison on the computer. */
    private void dump() throws Exception {
        File folder = app.getExternalFilesDir(null);
        File[] inputs = folder.listFiles((dir, name) -> name.startsWith("real-") && name.endsWith(".html"));
        check(inputs != null && inputs.length > 0, "Real notes to render");
        for (File input : inputs) {
            String html = new String(java.nio.file.Files.readAllBytes(input.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            java.util.Set<Integer> every = new java.util.HashSet<>();
            for (int i = 0; i < 40; i++) every.add(i);
            String closed = ReleaseNotesRenderer.render(1.5f, html, "").toString();
            String opened = ReleaseNotesRenderer.render(1.5f, html, "", every, new android.graphics.Paint(), section -> {}).toString();
            try (FileOutputStream out = new FileOutputStream(new File(folder, input.getName().replace(".html", ".txt")))) {
                out.write((closed + "\f" + opened).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            checks++;
        }
    }

    // ---- the app's own name --------------------------------------------------------------------------------------------
    /** Pretends the installed Shizuku app is called this; null reads the real one again. */
    private static void name(String label) throws Exception {
        Field name = ShizukuApp.class.getDeclaredField("name"), at = ShizukuApp.class.getDeclaredField("checkedAt");
        Field readFor = ShizukuApp.class.getDeclaredField("readFor");
        for (Field field : new Field[]{name, at, readFor}) field.setAccessible(true);
        name.set(null, label == null ? "Shizuku" : label);
        at.setLong(null, label == null ? 0L : SystemClock.elapsedRealtime() + 600_000L);  // not read again meanwhile
        if (label == null) readFor.setLong(null, -1L);
    }

    private void names() throws Exception {
        check("Shizuku-Next".equals(ShizukuApp.usable(" Shizuku-Next ")) && "Shizuku".equals(ShizukuApp.usable("Shizuku"))
                && "Shizuku (beta)".equals(ShizukuApp.usable("Shizuku (beta)")), "An ordinary app name is used as it is");
        for (String bad : new String[]{null, "", "  ", "**Delete**", "Semi; colon", "A very long Shizuku name indeed", "シズク", "-x"})
            check("Shizuku".equals(ShizukuApp.usable(bad)), "Not usable in a sentence: " + bad);
        try {
            name("Shizuku-Next");
            String[] texts = {ShizukuApp.open(), ShizukuControlStatus.startTapHint(), ShizukuControlStatus.startTapHintToast(),
                    ShizukuControlStatus.startHelp(), ShizukuControlStatus.stopHelp(), ShizukuControlStatus.providerWaiting(),
                    ShizukuControlStatus.providerHelp(), ShizukuControlStatus.manualStart(), ShizukuControlStatus.noConnectionNoKey(),
                    ShizukuControlStatus.stopFailureToast(), ShizukuStartSupport.boxIntro(), ShizukuStartSupport.noteBody(),
                    ShizukuStartSupport.toastCannotStart(), ShizukuStartSupport.toastCannotStop(), ShizukuStartSupport.statusStartInApp(),
                    ShizukuSetupGuide.pairedLabel(), ShizukuControlsView.runsAsNote(), MainActivity.runsAsNeedsKey(),
                    MainActivity.runsAsStopping(), MainActivity.runsAsStartWireless(), PodAccessState.cannotStartHelp(),
                    PodAccessState.startBlocked(true), BackendSwitch.offerMessage(false), ShizukuRootStart.timedOut(),
                    ShizukuRootStart.notConfirmed(), ShizukuBuildCatalog.tokenHint(null),
                    ShizukuStartSupport.steps(ShizukuBuildCatalog.NEXT), WidgetStartupProgress.SHIZUKU_UNAVAILABLE.line1(),
                    WidgetStartupProgress.SHIZUKU_DELAYED.line1(), WidgetStartupProgress.SHIZUKU_PERMISSION.line1(),
                    ShizukuBootStart.State.UNKNOWN.status(null)};
            for (String text : texts) {
                check(text.contains("Shizuku-Next"), "Names the app it opens: " + text);
                check(!text.matches("(?s).*\\b[Oo]pen Shizuku(?!-Next).*") && !text.contains("the Shizuku app"), "No other name for it: " + text);
            }
            check(ShizukuBuildCatalog.pairingSteps(ShizukuBuildCatalog.NEXT).contains("**Open Shizuku-Next**"),
                    "The pairing steps name the button as it reads");
            name("Shizuku");
            check("Open Shizuku".equals(ShizukuApp.open()) && "the Shizuku app".equals(ShizukuApp.theApp())
                    && MainActivity.runsAsStartWireless().equals("Start Shizuku in the Shizuku app with wireless debugging."),
                    "With one name for both, the app is called the Shizuku app");
        } finally {
            name(null);
        }
        check(ShizukuControlsView.AUTH_REQUIRED.equals("Require the auth token is on by default in Shizuku-Next. Keeping it on is "
                + "recommended. If it's off, any app can start or stop Shizuku."), "The approved words about the token switch");
        Activity page = open(SettingsHubActivity.class);
        try {
            onMain(() -> {
                ShizukuControlsView panel = new ShizukuControlsView(page);
                panel.setAutomationAuthMode(true, false, true);
                check(said(panel, ShizukuControlsView.AUTH_REQUIRED + " Choose No Auth Key only if you turned it off.") != null,
                        "Manage Shizuku explains the switch the same way");
                panel.setAutomationAuthMode(true, true, true);
                check(said(panel, ShizukuControlsView.AUTH_KEYLESS) != null, "And what No Auth Key means");
                panel.dispose();
            });
        } finally {
            close(page);
        }
    }

    // ---- the card ------------------------------------------------------------------------------------------------------
    private static final class Host implements ShizukuKeyCard.Host {
        final ShizukuStartSupport support;
        boolean noKey, saveOk = true, chosen;
        String saved;
        int opened, finished, skipped;

        Host(ShizukuBuildCatalog.Build build) { support = new ShizukuStartSupport(ShizukuStartSupport.Kind.KEY, build); }

        @Override public ShizukuStartSupport startSupport() { return support; }
        @Override public boolean noKeyOffered() { return noKey; }
        @Override public boolean saveKey(String key) {
            if (saveOk) saved = key;
            return saveOk;
        }
        @Override public boolean chooseNoKey() {
            chosen = noKey;
            return noKey;
        }
        @Override public void openShizukuApp() { opened++; }
        @Override public void keyCardFinished(boolean skip) {
            finished++;
            if (skip) skipped++;
        }
    }

    private void card() throws Exception {
        SharedPreferences store = app.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        java.util.Map<String, ?> before = new java.util.HashMap<>(store.getAll());
        Activity page = open(MainActivity.class);
        try {
            everyday(page);
            View own = tagged(page, "main-shizuku-key-card");
            check(own != null && own.getVisibility() == View.GONE, "The main page has the card, hidden without a first setup");
            ViewGroup content = (ViewGroup) own.getParent();
            check(content.indexOfChild(own) == 0, "It sits above the sections");
            Host next = new Host(ShizukuBuildCatalog.NEXT);
            next.noKey = true;
            name("Shizuku-Next");
            ShizukuKeyCard card = put(page, content, own, next);
            closed(page, card, "Recommended");
            save(page, "card-closed");
            onMain(() -> part(card, "-toggle").performClick());
            SystemClock.sleep(350L);
            opened(page, card, next, "Shizuku-Next", "Settings → Tools → Intents");
            save(page, "card-open");
            behaves(card, next);
            onMain(() -> content.removeView(card));

            name("Shizuku");
            Host fork = new Host(ShizukuBuildCatalog.THEDJCHI);
            ShizukuKeyCard other = put(page, content, own, fork);
            onMain(() -> other.setOpen(true));
            SystemClock.sleep(250L);
            opened(page, other, fork, "Shizuku", "Automation → View intents");
            save(page, "card-fork");
            onMain(() -> content.removeView(other));

            ShizukuBuildCatalog.Build source = new ShizukuBuildCatalog.Build("custom-someone", "Shizuku", "someone", "shizuku-fork", "ab".repeat(32));
            check(source.custom(), "A custom source");
            Host trusted = new Host(source);
            ShizukuKeyCard custom = put(page, content, own, trusted);
            closed(page, custom, "Optional");
            save(page, "card-custom-closed");
            onMain(() -> custom.setOpen(true));
            SystemClock.sleep(250L);
            opened(page, custom, trusted, "Shizuku", "Intents or Automation");
            check(part(custom, "-untested").isShown(), "A custom build says Toolkit wasn't tested with it");
            save(page, "card-custom");
            onMain(() -> content.removeView(custom));
        } finally {
            name(null);
            close(page);
            SharedPreferences.Editor editor = store.edit().clear();
            before.forEach((key, value) -> {
                if (value instanceof Boolean flag) editor.putBoolean(key, flag);
                else if (value instanceof Long number) editor.putLong(key, number);
            });
            editor.commit();
        }
    }

    private ShizukuKeyCard put(Activity page, ViewGroup content, View own, Host host) throws Exception {
        ShizukuKeyCard[] card = new ShizukuKeyCard[1];
        float title = size(page, "mainControlTitleSize"), body = size(page, "mainBodySize");
        onMain(() -> {
            card[0] = new ShizukuKeyCard(page, host, title, body);
            content.addView(card[0], 0, new LinearLayout.LayoutParams((LinearLayout.LayoutParams) own.getLayoutParams()));
        });
        SystemClock.sleep(350L);
        return card[0];
    }

    private static float size(Activity page, String method) throws Exception {
        java.lang.reflect.Method call = MainActivity.class.getDeclaredMethod(method);
        call.setAccessible(true);
        return (float) call.invoke(page);
    }

    private static View part(View card, String name) { return card.findViewWithTag("main-shizuku-key-card" + name); }

    private void closed(Activity page, ShizukuKeyCard card, String tag) {
        onMain(() -> {
            TextView title = (TextView) part(card, "-title"), detail = (TextView) part(card, "-detail");
            String first = plain(title.getText()).replace('\u2002', ' '), second = plain(detail.getText());
            check(first.equals(ShizukuKeyCard.TITLE + " " + tag) && second.equals(ShizukuKeyCard.WHAT)
                    || first.equals(ShizukuKeyCard.TITLE) && second.equals(tag + " · " + ShizukuKeyCard.WHAT),
                    "Title, one tag and what it is for: " + first + " / " + second);
            check(cut(title) == 0 && title.getLineCount() <= (width < 600 ? 5 : width < 800 ? 4 : 1), "The whole title shows: " + title.getLineCount());
            check(cut(detail) == 0 && detail.getLineCount() <= (width < 600 ? 9 : width < 800 ? 4 : 2), "The whole line under it shows: " + detail.getLineCount());
            boolean tiny = card.getWidth() < PodUi.dp(page, 260);  // no room: Skip for now is inside
            check(!part(card, "-body").isShown() && part(card, "-dismiss").isShown() != tiny, "Closed: no steps, and a × to dismiss it");
            check((tiny || part(card, "-dismiss").getWidth() >= PodUi.dp(page, 44)) && part(card, "-toggle").getHeight() >= PodUi.dp(page, 44),
                    "The targets are big enough");
            check(tiny || !Rect.intersects(bounds(part(card, "-dismiss")), bounds(part(card, "-toggle"))), "And apart");
            inside(card, card);
            String spoken = part(card, "-toggle").getContentDescription().toString();
            check(spoken.contains(ShizukuKeyCard.TITLE) && spoken.contains(tag), "Read out as one button");
        });
    }

    private void opened(Activity page, ShizukuKeyCard card, Host host, String name, String path) {
        onMain(() -> {
            check(card.isOpen() && part(card, "-body").isShown() && !part(card, "-dismiss").isShown(), "Open: steps and key box, no ×");
            ViewGroup steps = (ViewGroup) part(card, "-steps");
            check(steps.getChildCount() == 3, "Three steps");
            String first = plain(((TextView) ((ViewGroup) steps.getChildAt(0)).getChildAt(1)).getText());
            check(first.startsWith("Open " + name + " and ") && first.contains(path), "The first step names the app and its menu: " + first);
            check(plain(((TextView) ((ViewGroup) steps.getChildAt(2)).getChildAt(1)).getText()).equals("Paste it here and tap Save key."),
                    "The last step");
            check(("Open " + name).equals(plain(((TextView) part(card, "-open-app")).getText())), "The link opens that app");
            View field = part(card, "-field"), skip = part(card, "-skip"), save = part(card, "-save");
            Rect left = bounds(steps), right = bounds(field), a = bounds(skip), b = bounds(save);
            if (card.getWidth() >= PodUi.dp(page, ShizukuKeyCard.WIDE_DP))
                check(left.right < right.left && Math.abs(left.width() - bounds((View) field.getParent()).width()) <= 2,
                        "Side by side: steps on the left, the key on the right, equal halves");
            else check(bounds(part(card, "-open-app")).bottom <= right.top && Math.abs(left.left - right.left) <= 1,
                    "Stacked: the key under the steps, on the same left edge");
            boolean tiny = card.getWidth() < PodUi.dp(page, 260);
            check((tiny ? a.bottom < b.top && a.left == b.left : a.top == b.top && a.right < b.left)
                            && Math.abs(a.width() - b.width()) <= 1 && a.height() >= PodUi.dp(page, 44),
                    "Skip for now and Save key are equal buttons, in one row when they fit");
            check(((TextView) field).getTransformationMethod() != null && ((TextView) field).length() == 0 && !field.hasFocus(),
                    "The key box is masked, empty and not focused");
            check(!save.isEnabled(), "Save key waits for a key");
            check(part(card, "-why").isShown() == host.noKey && part(card, "-no-key").isShown() == host.noKey,
                    "The no-key choice only where the build allows it");
            if (host.noKey) check(plain(((TextView) part(card, "-why")).getText()).equals(ShizukuControlsView.AUTH_REQUIRED)
                    && plain(((TextView) part(card, "-no-key")).getText()).equals(ShizukuKeyCard.NO_KEY), "With its explanation first");
            inside(card, card);
        });
    }

    private void behaves(ShizukuKeyCard card, Host host) {
        onMain(() -> {
            EditText field = (EditText) part(card, "-field");
            Button save = (Button) part(card, "-save");
            TextView error = (TextView) part(card, "-error");
            centered(part(card, "-no-key"), "The no-key link");
            part(card, "-open-app").performClick();
            check(host.opened == 1 && card.isOpen(), "The link opens the app and leaves the card open");
            field.setText("   ");
            check(!save.isEnabled(), "Spaces aren't a key");
            field.setText("  " + KEY + " ");
            check(save.isEnabled() && save.getCurrentTextColor() == PodUi.BG, "A pasted key makes Save key the main action");
            part(card, "-toggle").performClick();
            check(!card.isOpen() && KEY.equals(field.getText().toString().trim()), "Closing it keeps what was pasted");
            part(card, "-toggle").performClick();
            host.saveOk = false;
            save.performClick();
            check(error.getVisibility() == View.VISIBLE && plain(error.getText()).equals(ShizukuKeyCard.SAVE_FAILED) && host.finished == 0,
                    "A failed save says so and keeps the card");
            ShizukuKeyCard rebuilt = new ShizukuKeyCard((Activity) card.getContext(), host, 14f, 12f);
            rebuilt.adopt(card);
            check(rebuilt.isOpen() && KEY.equals(((EditText) part(rebuilt, "-field")).getText().toString().trim()) && field.length() == 0,
                    "A rebuilt page keeps the card open with the key, in one place");
            card.adopt(rebuilt);
            android.util.SparseArray<android.os.Parcelable> state = new android.util.SparseArray<>();
            card.saveHierarchyState(state);
            check(state.size() == 0, "The key isn't written to saved state");
            host.saveOk = true;
            save.performClick();
            check(KEY.equals(host.saved) && host.finished == 1 && host.skipped == 0 && field.length() == 0,
                    "Save key hands over the trimmed key once and clears the box");
            part(card, "-no-key").performClick();
            check(host.chosen && host.finished == 2 && host.skipped == 0, "Going on without a key ends it");
            host.noKey = false;
            part(card, "-no-key").performClick();
            check(host.finished == 2 && plain(error.getText()).equals(ShizukuKeyCard.NO_KEY_FAILED), "Unless the build refuses");
            host.noKey = true;
            part(card, "-skip").performClick();
            check(host.finished == 3 && host.skipped == 1, "Skip for now ends it as skipped");
            card.setOpen(false);
        });
        SystemClock.sleep(250L);
        onMain(() -> {
            if (part(card, "-dismiss").isShown()) centered(part(card, "-dismiss"), "The ×");
            part(card, "-dismiss").performClick();
            check(host.finished == 4 && host.skipped == 2, "So does the ×");
        });
    }

    private void centered(View view, String what) {
        float[] at = HighlightCenter.measure(view);
        boolean wrapped = view instanceof TextView words && words.getLineCount() > 1;  // lines of unequal length
        check(at != null && (wrapped || Math.abs(at[0]) <= PodUi.dp(app, 1)) && Math.abs(at[1]) <= PodUi.dp(app, 1),
                what + "'s highlight is centered: " + java.util.Arrays.toString(at));
    }

    // ---- the first start -----------------------------------------------------------------------------------------------
    private void start() throws Exception {
        check(FirstSetupStart.step(true, false, false) == FirstSetupStart.Step.START
                && FirstSetupStart.step(true, true, true) == FirstSetupStart.Step.SHOW_READY
                && FirstSetupStart.step(true, true, false) == FirstSetupStart.Step.NOTHING
                && FirstSetupStart.step(false, false, false) == FirstSetupStart.Step.NOTHING
                && FirstSetupStart.step(false, true, true) == FirstSetupStart.Step.NOTHING,
                "Started once, never after the user stopped it, and never outside a first setup");
        SharedPreferences main = app.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE);
        SharedPreferences store = app.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        boolean had = main.contains("controller_requested"), was = main.getBoolean("controller_requested", false);
        boolean fallback = main.getBoolean("native_fallback_pending", false);
        String state = main.getString("controller_state", null);
        boolean pending = store.getBoolean("first_start_pending", false);
        try {
            main.edit().remove("controller_requested").remove("controller_state").commit();
            store.edit().remove("first_start_pending").commit();
            check(!FirstSetupStart.pending(app) && FirstSetupStart.take(app) == FirstSetupStart.Step.NOTHING, "Nothing noted, nothing starts");
            FirstSetupStart.note(app);
            check(FirstSetupStart.pending(app) && FirstSetupStart.take(app) == FirstSetupStart.Step.START
                    && !FirstSetupStart.pending(app) && FirstSetupStart.take(app) == FirstSetupStart.Step.NOTHING, "It happens once");
            AppPreferences.setControllerRequested(app, false);
            FirstSetupStart.note(app);
            check(!FirstSetupStart.pending(app), "A service that was stopped before isn't noted");
            main.edit().remove("controller_requested").commit();
            FirstSetupStart.note(app);
            AppPreferences.setControllerRequested(app, false);
            check(FirstSetupStart.take(app) == FirstSetupStart.Step.NOTHING, "Stopped between the two: it stays stopped");
            main.edit().remove("controller_requested").commit();
            FirstSetupStart.note(app);
            String backup = new String(SettingsBackup.encode(SettingsBackup.capture(app)), java.nio.charset.StandardCharsets.UTF_8);
            check(!backup.contains("first_start") && !backup.contains("auth_step") && !backup.contains("shizuku_setup"), "None of it is in a backup");
            store.edit().remove("first_start_pending").commit();
            ready(main);
        } finally {
            SharedPreferences.Editor editor = main.edit().putBoolean("native_fallback_pending", fallback);
            if (had) editor.putBoolean("controller_requested", was); else editor.remove("controller_requested");
            if (state != null) editor.putString("controller_state", state); else editor.remove("controller_state");
            editor.commit();
            if (pending) store.edit().putBoolean("first_start_pending", true).commit(); else store.edit().remove("first_start_pending").commit();
        }
    }

    private void ready(SharedPreferences main) throws Exception {
        Activity page = open(MainActivity.class);
        try {
            everyday(page);
            Field mode = MainActivity.class.getDeclaredField("firstReadyMode"), until = MainActivity.class.getDeclaredField("firstReadyUntil");
            java.lang.reflect.Method refresh = MainActivity.class.getDeclaredMethod("refreshControllerState");
            for (java.lang.reflect.AccessibleObject item : new java.lang.reflect.AccessibleObject[]{mode, until, refresh}) item.setAccessible(true);
            mode.set(page, AppPreferences.PrivilegeMode.SHIZUKU);
            main.edit().putString("controller_state", "NATIVE").putBoolean("native_fallback_pending", false).commit();
            long begun = SystemClock.uptimeMillis();
            onMain(() -> call(refresh, page));
            TextView value = text(page, "modeStatusValue"), detail = text(page, "modeStatusDetail");
            check("TOOLKIT IS READY".contentEquals(value.getText()) && value.getCurrentTextColor() == PodUi.SUCCESS
                    && "Shizuku connected · Service started".contentEquals(detail.getText()), "The status card says Toolkit is ready");
            SystemClock.sleep(200L);
            save(page, "ready");
            check(until(9000L, () -> "NATIVE AIR MOUSE".contentEquals(value.getText())), "Then goes back to its usual words");
            long took = SystemClock.uptimeMillis() - begun;
            check(took >= 5500L && took <= 8500L && "Gesture service ready".contentEquals(detail.getText()), "After about 6 s: " + took);
            onMain(() -> call(refresh, page));
            check("NATIVE AIR MOUSE".contentEquals(value.getText()), "And doesn't say it again");
            mode.set(page, AppPreferences.PrivilegeMode.ROOT);
            until.setLong(page, 0L);
            onMain(() -> call(refresh, page));
            check("Root connected · Service started".contentEquals(detail.getText()), "Root's own words");
            main.edit().putString("controller_state", "ACTIVE").commit();
            onMain(() -> call(refresh, page));
            check(!"TOOLKIT IS READY".contentEquals(value.getText()), "A chosen gesture mode shows right away");
            main.edit().putString("controller_state", "STOPPED").commit();
            onMain(() -> call(refresh, page));
            check("SERVICE OFF".contentEquals(value.getText()), "A stopped service shows as stopped");
        } finally {
            close(page);
        }
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------
    /** Without Shizuku or Root the page shows its setup guide; show the everyday page instead. */
    private void everyday(Activity page) throws Exception {
        java.util.Map<String, Integer> rows = java.util.Map.of("serviceControlsRow", View.VISIBLE, "settingsSearchRow", View.VISIBLE,
                "bodyRowView", View.VISIBLE, "setupBlock", View.GONE);  // setupNote stays, or the page puts its guide back
        for (String name : rows.keySet()) {
            Field field = MainActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            View row = (View) field.get(page);
            onMain(() -> row.setVisibility(rows.get(name)));
        }
        SystemClock.sleep(250L);
    }

    private static TextView text(Activity page, String name) throws Exception {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return (TextView) field.get(page);
    }

    private static void call(java.lang.reflect.Method method, Object on) {
        try {
            method.invoke(on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static int cut(TextView text) {
        Layout layout = text.getLayout();
        int cut = 0;
        for (int line = 0; line < layout.getLineCount(); line++) cut += layout.getEllipsisCount(line);
        return cut + (layout.getHeight() > text.getHeight() - text.getPaddingTop() - text.getPaddingBottom() + 2 ? 1 : 0);
    }

    private static Rect bounds(View view) {
        int[] at = new int[2];
        view.getLocationInWindow(at);
        return new Rect(at[0], at[1], at[0] + view.getWidth(), at[1] + view.getHeight());
    }

    private void inside(View view, View card) {
        if (view != card && view.isShown() && view.getWidth() > 0)
            check(bounds(card).contains(bounds(view)), "Stays inside the card: " + view.getTag() + " " + bounds(view) + " in " + bounds(card));
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) inside(group.getChildAt(i), card);
    }

    private Activity open(Class<? extends Activity> type) {
        Activity page = inst.startActivitySync(new Intent(app, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        return page;
    }

    private void close(Activity page) {
        onMain(page::finish);
        inst.waitForIdleSync();
    }

    private boolean until(long wait, BooleanSupplier ready) {
        long end = SystemClock.uptimeMillis() + wait;
        boolean[] done = {false};
        while (SystemClock.uptimeMillis() < end) {
            onMain(() -> done[0] = ready.getAsBoolean());
            if (done[0]) return true;
            SystemClock.sleep(50L);
        }
        return false;
    }

    private static View tagged(Activity page, String tag) { return page.getWindow().getDecorView().findViewWithTag(tag); }

    private static View said(View view, String words) {
        if (view instanceof TextView text && words.contentEquals(plain(text.getText())) && view.getVisibility() == View.VISIBLE) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View found = said(group.getChildAt(i), words);
            if (found != null) return found;
        }
        return null;
    }

    private void save(Activity page, String name) throws Exception { save(page.getWindow().getDecorView(), name); }

    private void save(View view, String name) throws Exception {
        Bitmap image = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        onMain(() -> {
            Canvas canvas = new Canvas(image);
            if (view instanceof TextView) canvas.drawColor(PodUi.BG);
            view.draw(canvas);
        });
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
