package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import android.text.Spanned;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1089: the Pod-screen TV setup page opens on the Pod screen (INAIR's Pod-activity flags) and its refusals say why;
 * every paused search offers Continue on Pod and Open setup on display; an ended display wait says so and offers Wait
 * again (its own redraws don't count as moving on); the words heard so far count when the recognizer stops early;
 * automation cards show a cyan count per tab that opens their actions; the Voice commands gear sits inside its row and
 * the two remapping cards keep their rows the same height. Synthetic data only; no helper runs.
 */
final class Checks1089 {
    private static final String APP = "com.android.settings";
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** For exact 1088: its Pod-screen TV setup launch has no Pod-activity flags, so INAIR moves the page. */
    static String previous(Instrumentation test) {
        String[] command = WidgetSetupPolicy.podTvCommand(32);
        if (!Arrays.asList(command).contains("-f")) throw new AssertionError("No Pod-screen launch flags");
        return "the launch already has flags";
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        Context context = test.getTargetContext();
        boolean details = PerAppAutomationSettings.cardDetails(context);
        try {
            launch();
            heard();
            lists();
            resume(test, context);
            refusals();
            cards(test, context);
            gear(test, context);
        } catch (AssertionError failure) {
            throw failure;
        } catch (Throwable failure) {
            Throwable cause = failure;
            while ((cause instanceof java.lang.reflect.InvocationTargetException
                    || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof AssertionError assertion) throw assertion;
            throw new AssertionError(cause.toString(), failure);
        } finally {
            PerAppAutomationSettings.setCardDetails(context, details);
        }
        return checks + " checks: Pod-screen TV setup keeps INAIR's Pod-activity flags and names its refusals; paused "
                + "searches offer both ways; an ended display wait offers Wait again; the words heard so far count; cyan "
                + "counts on automation cards open their actions; the Voice commands gear is inside its row; matched rows";
    }

    // ---- Pod-screen launch ---------------------------------------------------------------------------------------
    private static void launch() {
        List<String> command = Arrays.asList(WidgetSetupPolicy.podTvCommand(32));
        int flag = command.indexOf("-f");
        require(flag > 0 && NativeRecoveryLaunch.FLAGS.equals(command.get(flag + 1)), "INAIR's Pod-activity flags");
        require("0x18110000".equals(NativeRecoveryLaunch.FLAGS), "The flags INAIR leaves on display 0");
        int display = command.indexOf("--display");
        require(display > 0 && "0".equals(command.get(display + 1)), "Display 0, the Pod screen");
        require(command.contains(WidgetSetupPolicy.POD_TV_COMPONENT), "The Pod TV setup page");
        try {
            WidgetSetupPolicy.podTvCommand(0);
            throw new AssertionError("A zero ticket is refused");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    // ---- The words heard so far ----------------------------------------------------------------------------------
    private static void heard() {
        HeardWords words = new HeardWords();
        require(!words.any() && words.words().isEmpty(), "Nothing heard at first");
        require(!words.update((String) null) && !words.update("   ") && !words.update(List.of(" ", "")), "Blank partials don't count");
        require(words.update(" open settings "), "New words start the pause wait");
        require(!words.update("open settings"), "The same words don't restart it");
        require("open settings".equals(words.words()), "Trimmed words kept");
        require(words.update("open settings now") && "open settings now".equals(words.words()), "Newer words replace");
        // Every alternative is kept, so a "no" or "cancel" in any guess still counts.
        require(words.update(List.of(" yes ", "no")) && words.all().equals(List.of("yes", "no"))
                && "yes".equals(words.words()), "All alternatives, best first");
        require(!words.update(List.of("yes", "yes please")) && words.all().size() == 2, "Same best guess: no new pause");
        // A newer result with a blank best guess replaces it in place: its "no" counts, nothing else can confirm.
        require(words.update(List.of("", "no")) && words.all().equals(List.of("", "no")) && words.any()
                && words.words().isEmpty(), "A blank best guess stays first");
        words.clear();
        require(!words.any() && words.all().isEmpty(), "A new listen starts empty");
        require(HeardWords.useAfter(SpeechRecognizer.ERROR_NO_MATCH)
                && HeardWords.useAfter(SpeechRecognizer.ERROR_SPEECH_TIMEOUT), "Stopped early: use the words");
        require(!HeardWords.useAfter(SpeechRecognizer.ERROR_NETWORK)
                && !HeardWords.useAfter(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS), "Real failures stay failures");
        require(HeardWords.SETTLE_MS >= 1_000L && HeardWords.SETTLE_MS <= 1_500L, "About a second after the words stop");
    }

    // ---- Action lists (pure) -------------------------------------------------------------------------------------
    private static void lists() {
        List<ActionList.Item> items = ActionList.items("App: Browser · Wait: 2 s · Gesture: Media");
        require(items.size() == 3 && items.get(1).pause() && !items.get(0).pause(), "A card summary's parts; waits marked");
        ActionList same = ActionList.of("Opens", items, new ArrayList<>(items));
        require(same.sections().size() == 1 && ActionList.BOTH.equals(same.sections().get(0).title()),
                "The same list in both modes is one section");
        require(same.count() == 2 && "2 actions".equals(same.countLabel()), "Waits aren't counted");
        ActionList fan = ActionList.of("Opens", ActionList.items("App: Browser · Fan: Silent"),
                ActionList.items("Position: Center · Fan: Silent"));
        require(fan.sections().size() == 3 && ActionList.BOTH.equals(fan.sections().get(2).title())
                        && fan.sections().get(2).items().get(0).text().equals("Fan: Silent"),
                "A fan mode set for both moves to its own section");
        require(fan.count() == 3, "Each action once: " + fan.count());
        require(ActionList.of("Opens", ActionList.items(""), null).empty(), "Nothing set: empty");
        require("1 action".equals(ActionList.plain("Disconnects", null, ActionList.items("Show: Preferred widget"))
                .countLabel()), "One action");
        require(same.spoken().startsWith("Opens: 2 actions"), "Read out with its count");
    }

    // ---- Paused searches and the display wait --------------------------------------------------------------------
    private static void resume(Instrumentation test, Context app) throws Exception {
        boolean controls = AppPreferences.areRemoteCastControlsEnabled(app);
        AppPreferences.setRemoteCastControlsEnabled(app, true);  // TV Remote takes taps only with network media controls on
        LgRemoteController widget = onMain(test, () -> {
            LgRemoteController made = new LgRemoteController(app, () -> {});
            made.visible(true);
            return made;
        });
        try {
            boolean external = ExternalDisplayMonitor.isExternalOrMiracastActive(app);
            LgRemoteController.ForegroundSearch request = new LgRemoteController.ForegroundSearch(null, "192.168.4.9:3001");
            int[] retried = new int[1];
            Method paused = LgRemoteController.class.getDeclaredMethod("networkPaused",
                    LgRemoteController.ForegroundSearch.class, WebOsDiscovery.Stage.class, Runnable.class, Runnable.class);
            paused.setAccessible(true);
            onMain(test, () -> paused.invoke(widget, request, WebOsDiscovery.Stage.BLOCKED,
                    (Runnable) () -> retried[0]++, (Runnable) () -> {}));
            List<String> rows = Arrays.asList(widget.frame().rows());
            if (external) {
                require(rows.equals(List.of("Network access paused", LgRemoteController.OPEN_ON_DISPLAY, "Search again")),
                        "With a display: only Open setup on display: " + rows);
            } else {
                require(rows.equals(List.of("Network access paused", LgRemoteController.CONTINUE_ON_POD,
                        LgRemoteController.OPEN_ON_DISPLAY, "Search again")), "Both ways past a paused search: " + rows);
            }
            shot(test, app, widget, "paused-both");
            // A saved remote reconnects on the Pod page, which closes when a display connects: one way, as in 1088.
            LgRemoteController.ForegroundSearch saved = LgRemoteController.ForegroundSearch.androidRemote("tv-1089");
            onMain(test, () -> paused.invoke(widget, saved, WebOsDiscovery.Stage.BLOCKED, (Runnable) () -> {}, (Runnable) () -> {}));
            List<String> reconnect = Arrays.asList(widget.frame().rows());
            require(reconnect.size() == 3 && reconnect.get(2).equals("Connect again")
                    && reconnect.get(1).equals(external ? LgRemoteController.OPEN_ON_DISPLAY : LgRemoteController.CONTINUE_ON_POD),
                    "A saved remote's reconnect: one way: " + reconnect);
            onMain(test, () -> paused.invoke(widget, request, WebOsDiscovery.Stage.BLOCKED,
                    (Runnable) () -> retried[0]++, (Runnable) () -> {}));
            // A tap counts; the page's own redraws don't.
            int before = widget.taps();
            onMain(test, () -> { widget.frame(); return null; });
            require(widget.taps() == before, "Reading the page isn't a tap");
            int retry = rows.indexOf("Search again");
            onMain(test, () -> { widget.act(widget.frame().keys()[DeviceListScroll.slot(retry)]); return null; });
            require(retried[0] == 1 && widget.taps() == before + 1, "Search again ran and counted as a tap");

            // A paused Samsung YouTube / Cast search offers both too.
            Method results = LgRemoteController.class.getDeclaredMethod("mediaResults",
                    ManualMediaAddress.Kind.class, List.class, String.class);
            results.setAccessible(true);
            onMain(test, () -> results.invoke(widget, ManualMediaAddress.Kind.SAMSUNG, List.of(),
                    WebOsDiscovery.Stage.BLOCKED.title));
            List<String> media = Arrays.asList(widget.frame().rows());
            require(media.contains(LgRemoteController.OPEN_ON_DISPLAY)
                    && media.contains(LgRemoteController.CONTINUE_ON_POD) != external, "Media search offers both: " + media);

            // The display wait running out on its page: say so and offer Wait again; nothing opens by itself.
            long ticket = WidgetSetupHandoff.requestTv(app, request);
            require(ticket > 0, "A display request");
            onMain(test, () -> { widget.showDisplayWait(request, ticket, false); return null; });
            Runnable expire = displayWait(widget);
            require(expire != null, "The wait is timed");
            // The three minutes are really up: the request no longer counts as waiting.
            require(WidgetSetupHandoff.store(app).edit().putLong("deadline", SystemClock.elapsedRealtime() - 1).commit()
                    && WidgetSetupHandoff.tvRequest(app, ticket) == null, "The deadline has passed");
            onMain(test, () -> { widget.frame(); expire.run(); return null; });  // A redraw meanwhile doesn't count
            List<String> ended = Arrays.asList(widget.frame().rows());
            // 1098: no Back row (the top-left chevron is the page's Back).
            require(ended.equals(List.of(LgRemoteController.DISPLAY_ENDED, LgRemoteController.WAIT_AGAIN)),
                    "Setup on the display ended, Wait again: " + ended);
            require(WidgetSetupHandoff.store(app).getLong("token", 0) == 0, "The ended request is gone; it can't open later");
            shot(test, app, widget, "display-ended");
            // Wait again: a new request and the wait page again (or, with Toolkit's service stopped as here, where to go).
            onMain(test, () -> {
                widget.act(widget.frame().keys()[DeviceListScroll.slot(ended.indexOf(LgRemoteController.WAIT_AGAIN))]);
                return null;
            });
            List<String> again = Arrays.asList(widget.frame().rows());
            require(again.equals(List.of("Cancel")) && WidgetSetupHandoff.token(app) != 0
                    || again.equals(List.of("Couldn’t open setup on display")) && widget.frame().hint().startsWith("Open "),
                    "Wait again: " + again);
            WidgetSetupHandoff.cancelTv(app, WidgetSetupHandoff.token(app));
            // A tap meanwhile (Cancel) means the page moved on: the old timer does nothing.
            long next = WidgetSetupHandoff.requestTv(app, request);
            onMain(test, () -> { widget.showDisplayWait(request, next, false); return null; });
            require(Arrays.asList(widget.frame().rows()).equals(List.of("Cancel")), "The wait page");
            Runnable stale = displayWait(widget);
            require(stale != null, "The new wait is timed");
            onMain(test, () -> { widget.act(widget.frame().keys()[DeviceListScroll.slot(0)]); return null; });
            String[] after = widget.frame().rows();
            onMain(test, () -> { stale.run(); return null; });
            require(Arrays.equals(after, widget.frame().rows())
                            && !Arrays.asList(widget.frame().rows()).contains(LgRemoteController.DISPLAY_ENDED),
                    "After a tap the old timer leaves the page alone");
            require(WidgetSetupHandoff.token(app) == 0, "Cancel removed the request");
            // Setup that already opened on the display: the page goes back instead of saying it ended.
            long used = WidgetSetupHandoff.requestTv(app, request);
            onMain(test, () -> { widget.showDisplayWait(request, used, false); return null; });
            Runnable done = displayWait(widget);
            WidgetSetupHandoff.cancelTv(app, used);
            onMain(test, () -> { done.run(); return null; });
            require(!Arrays.asList(widget.frame().rows()).contains(LgRemoteController.DISPLAY_ENDED),
                    "Already opened there: no ended page");
        } finally {
            WidgetSetupHandoff.cancelTv(app, WidgetSetupHandoff.token(app));
            onMain(test, () -> { widget.visible(false); return null; });
            AppPreferences.setRemoteCastControlsEnabled(app, controls);
        }
    }

    private static Runnable displayWait(LgRemoteController widget) throws Exception {
        Field field = LgRemoteController.class.getDeclaredField("displayWait");
        field.setAccessible(true);
        return (Runnable) field.get(widget);
    }

    private static void shot(Instrumentation test, Context app, LgRemoteController widget, String name) throws Exception {
        LgRemotePanel.Frame frame = widget.frame();
        onMain(test, () -> {
            PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
            state.tvRemote = frame;
            android.graphics.Bitmap image = PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state,
                    WidgetPages.TV_REMOTE);
            File dir = new File(app.getExternalFilesDir(null), "audit/checks1089");
            require(dir.isDirectory() || dir.mkdirs(), "Preview directory");
            try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            } finally {
                image.recycle();
            }
            return null;
        });
    }

    // ---- Refusals ------------------------------------------------------------------------------------------------
    private static void refusals() {
        String unknown = ControlOverlayService.podTvRefusal(12345L);
        require("service_unavailable".equals(unknown) || "request_unknown".equals(unknown),
                "An unknown request is refused with its reason: " + unknown);
        require(ControlOverlayService.podTvRefusal(0) != null && !ControlOverlayService.ownsPodTvRequest(12345L),
                "No ticket, no page");
    }

    // ---- Tidy automation cards -----------------------------------------------------------------------------------
    private static void cards(Instrumentation test, Context context) throws Exception {
        PerAppAutomationSettings.Rule saved = PerAppAutomationSettings.load(context).get(APP);
        PerAppAutomationSettings.Rule rule = PerAppAutomationSettings.DEFAULT
                .withPosition(WindowPositionRules.CENTER).withGesture(2);
        require(PerAppAutomationSettings.save(context, APP,
                saved == null ? PerAppAutomationSettings.DEFAULT : saved, rule), "A Settings automation");
        require(PerAppAutomationSettings.setCardDetails(context, false), "Card details off (the default)");
        Activity page = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            test.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            onMain(test, () -> { View all = decor.findViewWithTag("automation-tab-all"); if (all != null) all.performClick(); return null; });
            test.waitForIdleSync();
            scrollTo(test, decor);
            TextView summary = onMain(test, () -> {
                View row = savedRow(decor);
                return row == null ? null : summaryOf(row);
            });
            require(summary != null, "The Settings card is listed");
            String[] tabs = onMain(test, () -> {
                CharSequence text = summary.getText();
                ActionListPopup.CountSpan[] spans = text instanceof Spanned spanned
                        ? spanned.getSpans(0, spanned.length(), ActionListPopup.CountSpan.class)
                        : new ActionListPopup.CountSpan[0];
                String[] out = new String[spans.length + 1];
                out[0] = text.toString().replace(' ', ' ');
                for (int i = 0; i < spans.length; i++) out[i + 1] = spans[i].list.tab() + "=" + spans[i].list.count();
                return out;
            });
            require(tabs.length > 1, "A cyan count per tab: " + tabs[0]);
            require(tabs[0].contains("Opens · ") && tabs[0].contains("action"), "Opens · N actions: " + tabs[0]);
            require(!tabs[0].contains("Gesture"), "No action text on the card: " + tabs[0]);
            picture(test, page, "cards-tidy");
            // Tap the count: the list stays open with an X, its actions and Edit automation.
            onMain(test, () -> { tapSpan(summary); return null; });
            test.waitForIdleSync();
            View list = onMain(test, () -> globalTagged("automation-action-list"));
            require(list != null, "Tapping the count opens the list");
            int[] parts = onMain(test, () -> new int[]{count(list, "automation-action-list-item"),
                    list.findViewWithTag("automation-action-list-close") != null ? 1 : 0,
                    list.findViewWithTag("automation-action-list-edit") != null ? 1 : 0});
            require(parts[0] >= 2 && parts[1] == 1 && parts[2] == 1, "Its actions, an X and Edit automation: "
                    + Arrays.toString(parts));
            picture(test, page, "cards-list");
            onMain(test, () -> { list.findViewWithTag("automation-action-list-close").performClick(); return null; });
            test.waitForIdleSync();
            require(onMain(test, () -> globalTagged("automation-action-list")) == null, "The X closes it");
            // The ⋮ menu's Show actions opens the same list (D-pad, screen readers).
            onMain(test, () -> { savedRow(decor).findViewWithTag("automation-rule-more").performClick(); return null; });
            test.waitForIdleSync();
            View show = onMain(test, () -> globalTagged("automation-menu-show-actions"));
            require(show != null && show.isEnabled(), "The card menu offers Show actions");
            onMain(test, () -> { show.performClick(); return null; });
            test.waitForIdleSync();
            View all = onMain(test, () -> globalTagged("automation-action-list"));
            require(all != null && onMain(test, () -> count(all, "automation-action-list-item")) >= 2,
                    "Show actions lists them");
            require(onMain(test, () -> count(all, "automation-action-list-edit")) == 1, "An Edit automation per tab (Opens only)");
            // The list goes with its card: a layout that leaves the card in place keeps it, a moved card closes it.
            Method scrolled = View.class.getDeclaredMethod("onScrollChanged", int.class, int.class, int.class, int.class);
            scrolled.setAccessible(true);
            AutomationRuleList cardList = onMain(test, () -> decor.findViewWithTag("automation-rule-list"));
            onMain(test, () -> scrolled.invoke(cardList, 0, 0, 0, 0));
            test.waitForIdleSync();
            require(onMain(test, () -> globalTagged("automation-action-list")) != null, "A layout pass keeps the list open");
            onMain(test, () -> { savedRow(decor).offsetTopAndBottom(PodUi.dp(context, 40)); return scrolled.invoke(cardList, 0, 0, 0, 0); });
            test.waitForIdleSync();
            require(onMain(test, () -> globalTagged("automation-action-list")) == null, "Its card moving closes the list");
            onMain(test, () -> { savedRow(decor).offsetTopAndBottom(-PodUi.dp(context, 40)); return null; });
            // Details on: the actions written out again, no counts.
            require(PerAppAutomationSettings.setCardDetails(context, true), "Card details on");
            onMain(test, () -> { page.finish(); return null; });
            test.waitForIdleSync();
            Activity fresh = test.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            test.waitForIdleSync();
            View freshDecor = fresh.getWindow().getDecorView();
            onMain(test, () -> { View tab = freshDecor.findViewWithTag("automation-tab-all"); if (tab != null) tab.performClick(); return null; });
            test.waitForIdleSync();
            scrollTo(test, freshDecor);
            String full = onMain(test, () -> {
                View row = savedRow(freshDecor);
                TextView text = row == null ? null : summaryOf(row);
                return text == null ? "" : text.getText().toString().replace(' ', ' ');
            });
            require(full.contains("Gesture"), "With details on, the actions: " + full);
            onMain(test, () -> { fresh.finish(); return null; });
        } finally {
            onMain(test, () -> { ActionListPopup.dismiss(); page.finish(); return null; });
            test.waitForIdleSync();
            PerAppAutomationSettings.save(context, APP, rule, saved == null ? PerAppAutomationSettings.DEFAULT : saved);
        }
    }

    private static void tapSpan(TextView text) {
        Spanned spanned = (Spanned) text.getText();
        ActionListPopup.CountSpan span = spanned.getSpans(0, spanned.length(), ActionListPopup.CountSpan.class)[0];
        android.text.Layout layout = text.getLayout();
        int start = spanned.getSpanStart(span), end = spanned.getSpanEnd(span);
        int line = layout.getLineForOffset(start);
        float x = text.getTotalPaddingLeft() + (layout.getPrimaryHorizontal(start)
                + (layout.getLineForOffset(end) == line ? layout.getPrimaryHorizontal(end) : layout.getLineRight(line))) / 2f;
        float y = text.getTotalPaddingTop() + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f;
        long now = SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now + 40, android.view.MotionEvent.ACTION_UP, x, y, 0);
        text.dispatchTouchEvent(down);
        text.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    private static int count(View node, String tag) {
        int found = tag.equals(node.getTag()) ? 1 : 0;
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) found += count(group.getChildAt(i), tag);
        return found;
    }

    private static View globalTagged(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private static void scrollTo(Instrumentation test, View decor) throws Exception {
        onMain(test, () -> {
            AutomationRuleList list = decor.findViewWithTag("automation-rule-list");
            if (list == null) return null;
            Field items = AutomationRuleList.class.getDeclaredField("items");
            items.setAccessible(true);
            List<?> all = (List<?>) items.get(list);
            for (int i = 0; i < all.size(); i++)
                if (((AutomationRuleList.Item) all.get(i)).pkg().equals(APP)) list.setSelection(i + list.getNumColumns());
            return null;
        });
        test.waitForIdleSync();
    }

    private static View savedRow(View node) {
        if (node instanceof PerAppAutomationsView.SavedRuleRow row && APP.equals(row.boundPackage) && row.isShown())
            return row;
        if (node instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = savedRow(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static TextView summaryOf(View row) throws ReflectiveOperationException {
        Field field = PerAppAutomationsView.SavedRuleRow.class.getDeclaredField("summary");
        field.setAccessible(true);
        return (TextView) field.get(row);
    }

    // ---- The gear inside its row; matched rows -------------------------------------------------------------------
    private static void gear(Instrumentation test, Context context) throws Exception {
        AppPreferences.HomeAction standalone = AppPreferences.getStandaloneHomeAction(context);
        int single = AppPreferences.getExternalActionCode(context, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LONG_HOME);
        int multi = AppPreferences.getExternalActionCode(context, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME);
        int voice = AppPreferences.ShortcutAction.VOICE_COMMANDS.code;
        try {
            AppPreferences.setStandaloneHomeAction(context, AppPreferences.HomeAction.VOICE_COMMANDS);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LONG_HOME, voice);
            // Different choices per window mode: the external row gets two lines, the Pod row one.
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME,
                    AppPreferences.ShortcutAction.NONE.code);
            Activity remap = test.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                test.waitForIdleSync();
                SystemClock.sleep(300L);
                onMain(test, () -> {
                    View decor = remap.getWindow().getDecorView();
                    LinearLayout cards = decor.findViewWithTag("remapping-contexts");
                    require(cards != null && cards.getChildCount() == 2, "The two remapping cards");
                    List<View> rows = new ArrayList<>();
                    collect(decor, "remapping-voice-row", rows);
                    require(rows.size() == 2, "A Voice commands row in each card: " + rows.size());
                    for (View view : rows) {
                        require(view instanceof Button && (view.getParent() == cards.getChildAt(0)
                                || view.getParent() == cards.getChildAt(1)), "The row sits in its card, no wrapper beside it");
                        Spanned text = (Spanned) ((Button) view).getText();
                        android.text.style.ImageSpan[] gears = text.getSpans(0, text.length(), android.text.style.ImageSpan.class);
                        require(gears.length == 1, "One gear in the row");
                        int at = text.getSpanStart(gears[0]);
                        String before = text.subSequence(0, at).toString().replace(' ', ' ').trim();
                        require(before.endsWith("Voice commands"), "The gear right after Voice commands: " + before);
                    }
                    if (cards.getOrientation() == LinearLayout.HORIZONTAL) {
                        LinearLayout left = (LinearLayout) cards.getChildAt(0), right = (LinearLayout) cards.getChildAt(1);
                        int pairs = Math.min(left.getChildCount(), right.getChildCount());
                        for (int i = 0; i < pairs; i++) {
                            require(left.getChildAt(i).getHeight() == right.getChildAt(i).getHeight(),
                                    "Row " + i + " the same height in both cards: " + left.getChildAt(i).getHeight()
                                            + " / " + right.getChildAt(i).getHeight());
                        }
                    } else {
                        checks++;  // Stacked: each card's own heights
                    }
                    return null;
                });
                picture(test, remap, "remapping-gear-inline");
                Instrumentation.ActivityMonitor monitor = test.addMonitor(VoiceCommandsActivity.class.getName(), null, false);
                Activity opened = null;
                try {
                    // Screen readers: an action on the row; touch: the gear's own area inside the row.
                    require(onMain(test, () -> {
                        View row = remap.getWindow().getDecorView().findViewWithTag("remapping-voice-row");
                        android.view.accessibility.AccessibilityNodeInfo info = row.createAccessibilityNodeInfo();
                        boolean listed = false;
                        for (android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction action : info.getActionList())
                            listed |= action.getId() == R.id.remapping_voice_gear_action
                                    && ButtonRemappingActivity.VOICE_GEAR_ACTION.equals(String.valueOf(action.getLabel()));
                        return listed;
                    }), "Screen readers get Voice commands settings on the row");
                    onMain(test, () -> { tapGear(remap); return null; });
                    opened = test.waitForMonitorWithTimeout(monitor, 5000);
                    require(opened != null, "Tapping the gear opens the Voice commands page");
                } finally {
                    test.removeMonitor(monitor);
                    Activity done = opened;
                    onMain(test, () -> { if (done != null) done.finish(); return null; });
                    test.waitForIdleSync();
                }
                // Elsewhere on the row: its choices, not the Voice commands page.
                Instrumentation.ActivityMonitor second = test.addMonitor(VoiceCommandsActivity.class.getName(), null, false);
                try {
                    onMain(test, () -> {
                        Button row = remap.getWindow().getDecorView().findViewWithTag("remapping-voice-row");
                        long now = SystemClock.uptimeMillis();
                        float x = row.getTotalPaddingLeft() + 4, y = row.getHeight() / 2f;
                        android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, 6, 0);
                        android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now + 40, android.view.MotionEvent.ACTION_UP, x, 6, 0);
                        row.dispatchTouchEvent(down);
                        row.dispatchTouchEvent(up);
                        down.recycle();
                        up.recycle();
                        return null;
                    });
                    require(test.waitForMonitorWithTimeout(second, 1500) == null, "The rest of the row opens its choices");
                } finally {
                    test.removeMonitor(second);
                }
            } finally {
                onMain(test, () -> { remap.finish(); return null; });
                test.waitForIdleSync();
            }
        } finally {
            AppPreferences.setStandaloneHomeAction(context, standalone);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.SINGLE, ExternalShortcutPolicy.LONG_HOME, single);
            AppPreferences.setExternalActionCode(context, ExternalShortcutPolicy.MULTI, ExternalShortcutPolicy.LONG_HOME, multi);
        }
    }

    /** A tap in the middle of the first row's gear. */
    private static void tapGear(Activity remap) {
        Button row = remap.getWindow().getDecorView().findViewWithTag("remapping-voice-row");
        Spanned text = (Spanned) row.getText();
        android.text.style.ImageSpan gear = text.getSpans(0, text.length(), android.text.style.ImageSpan.class)[0];
        int at = text.getSpanStart(gear);
        android.text.Layout layout = row.getLayout();
        int line = layout.getLineForOffset(at);
        float x = row.getTotalPaddingLeft() + layout.getPrimaryHorizontal(at) + PodUi.dp(row.getContext(), 9);
        float y = row.getTotalPaddingTop() + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f;
        long now = SystemClock.uptimeMillis();
        android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0);
        android.view.MotionEvent up = android.view.MotionEvent.obtain(now, now + 40, android.view.MotionEvent.ACTION_UP, x, y, 0);
        row.dispatchTouchEvent(down);
        row.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
    }

    private static void collect(View node, String tag, List<View> out) {
        if (tag.equals(node.getTag())) out.add(node);
        if (node instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), tag, out);
    }

    private static void picture(Instrumentation test, Activity page, String name) throws Exception {
        test.waitForIdleSync();
        SystemClock.sleep(300L);
        android.graphics.Bitmap image = test.getUiAutomation().takeScreenshot();
        if (image == null) return;
        File dir = new File(test.getTargetContext().getExternalFilesDir(null), "audit/checks1089");
        require(dir.isDirectory() || dir.mkdirs(), "Picture directory");
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
