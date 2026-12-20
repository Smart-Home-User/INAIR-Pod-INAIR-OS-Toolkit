package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.Locale;

/**
 * Start opens Shizuku at once when Toolkit is in front, asks it to start 1.5 s later, suggests tapping
 * Start in Shizuku after 10 s, and Shizuku controls say when Toolkit saw the server stop.
 */
final class ShizukuStart934Fixture {
    private final Instrumentation inst;
    private int checks;

    private ShizukuStart934Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        ShizukuStart934Fixture fixture = new ShizukuStart934Fixture(inst);
        // The Start order checks moved to ShizukuStart935Fixture (background first now).
        fixture.statusWithStop();
        fixture.stopTimes();
        fixture.emptyAutomationsWording();
        fixture.moreHighlightFits();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void statusWithStop() {
        ShizukuControlStatus.Status ready = ShizukuControlStatus.describe(true, false, false, false, false, "",
                false, "", "", true);
        check("No service connection · Ready to start".equals(ready.text), "Baseline status: " + ready.text);
        ShizukuControlStatus.Status stopped = ShizukuControlStatus.withLastStop(ready, "Stopped at 3:12 AM");
        check("Stopped at 3:12 AM · Ready to start".equals(stopped.text), "Stop time leads the status: " + stopped.text);
        check(stopped.tone == ready.tone, "The tone stays the same");
        ShizukuControlStatus.Status start = new ShizukuControlStatus.Status(ShizukuControlStatus.NO_CONNECTION_START,
                ShizukuControlStatus.Tone.WARNING);
        check("Stopped at 3:12 AM · choose Start Shizuku".equals(
                ShizukuControlStatus.withLastStop(start, "Stopped at 3:12 AM").text), "Works for the startup status too");
        ShizukuControlStatus.Status pending = new ShizukuControlStatus.Status(ShizukuControlStatus.START_KEEP_OPEN,
                ShizukuControlStatus.Tone.WARNING);
        check(ShizukuControlStatus.withLastStop(pending, "Stopped at 3:12 AM") == pending,
                "A Start in progress keeps its own message");
        check(ShizukuControlStatus.withLastStop(ready, "") == ready, "No stop seen: status unchanged");
        check(ShizukuControlStatus.START_KEEP_OPEN.contains("keep its window open")
                        && ShizukuControlStatus.startTapHint().contains("tap Start in Shizuku"),
                "The Start messages say to keep Shizuku open and to tap Start there");
    }

    /** A compact app card's ⋮ highlight stays inside the card, clear of its edges. */
    private void moreHighlightFits() {
        Context context = inst.getTargetContext();
        int[] gaps = new int[4];
        boolean[] inset = new boolean[1];
        inst.runOnMainSync(() -> {
            PerAppAutomationsView.SavedRuleRow row = new PerAppAutomationsView.SavedRuleRow(context);
            int width = PodUi.dp(context, 640);
            row.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, width, row.getMeasuredHeight());
            android.graphics.drawable.Drawable background = row.more.getBackground();
            inset[0] = background instanceof android.graphics.drawable.InsetDrawable;
            background.setBounds(0, 0, row.more.getWidth(), row.more.getHeight());
            android.graphics.Rect visible = inset[0]
                    ? ((android.graphics.drawable.InsetDrawable) background).getDrawable().getBounds()
                    : background.getBounds();
            gaps[0] = row.more.getTop() + visible.top;                       // card top to highlight top
            gaps[1] = row.getHeight() - (row.more.getTop() + visible.bottom); // highlight bottom to card bottom
            gaps[2] = row.getWidth() - (row.more.getLeft() + visible.right);  // highlight right to card edge
            gaps[3] = row.more.getHeight();                                   // the touch target
        });
        int four = PodUi.dp(context, 4), eight = PodUi.dp(context, 8), target = PodUi.dp(context, 48);
        check(inset[0], "The ⋮ highlight is drawn inside its touch target");
        check(gaps[0] >= four - 1 && gaps[1] >= four - 1,
                "The ⋮ highlight clears the card's top and bottom by 4 dp (" + gaps[0] + ", " + gaps[1] + " px)");
        check(Math.abs(gaps[2] - eight) <= 1, "The ⋮ highlight sits 8 dp from the card's edge (" + gaps[2] + " px)");
        check(gaps[3] >= target - 1, "The ⋮ touch target stays 48 dp tall");
    }

    /** With only display or 3D automations set, the empty list talks about app automations. */
    private void emptyAutomationsWording() throws Exception {
        Context context = inst.getTargetContext();
        SharedPreferences general = context.getSharedPreferences("inair_os_toolkit", 0);
        SharedPreferences positions = context.getSharedPreferences(WindowPositionSettings.STORE, 0);
        SharedPreferences ai3d = context.getSharedPreferences(Ai3dSettings.STORE, 0);
        SharedPreferences policies = context.getSharedPreferences(PerAppAutomationSettings.STORE, 0);
        java.util.Set<String> layouts = general.getStringSet("app_window_layouts", null);
        java.util.Set<String> positionRules = positions.getStringSet(WindowPositionSettings.KEY, null);
        java.util.Set<String> ai3dRules = ai3d.getStringSet(Ai3dSettings.KEY, null);
        java.util.Set<String> scopes = policies.getStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, null);
        java.util.Set<String> fans = policies.getStringSet(PerAppAutomationSettings.FAN, null);
        ConnectAutomation.Rule[] triggers = new ConnectAutomation.Rule[ConnectAutomation.Trigger.values().length];
        for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
            triggers[trigger.ordinal()] = ConnectAutomation.load(context, trigger);
        try {
            AppPreferences.clearAppWindowLayouts(context);
            check(positions.edit().remove(WindowPositionSettings.KEY).commit()
                    && ai3d.edit().remove(Ai3dSettings.KEY).commit()
                    && policies.edit().remove(PerAppAutomationSettings.FAN)
                    .remove(PerAppAutomationSettings.LAYOUT_SCOPE).commit(), "Clear the app rules");
            for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
                ConnectAutomation.save(context, trigger, ConnectAutomation.DEFAULT);
            check(emptyWording(false), "Nothing set: 'No automations yet' and 'Add automation'");
            check(ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START,
                    ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS)), "Set a 3D mode automation");
            check(emptyWording(true), "With a 3D mode automation: 'No app automations yet' and 'Add app automation'");
            ConnectAutomation.save(context, ConnectAutomation.Trigger.MODE3D_START, ConnectAutomation.DEFAULT);
        } finally {
            for (ConnectAutomation.Trigger trigger : ConnectAutomation.Trigger.values())
                ConnectAutomation.save(context, trigger, triggers[trigger.ordinal()]);
            general.edit().putStringSet("app_window_layouts", layouts).commit();
            positions.edit().putStringSet(WindowPositionSettings.KEY, positionRules).commit();
            ai3d.edit().putStringSet(Ai3dSettings.KEY, ai3dRules).commit();
            policies.edit().putStringSet(PerAppAutomationSettings.FAN, fans)
                    .putStringSet(PerAppAutomationSettings.LAYOUT_SCOPE, scopes).commit();
        }
    }

    /** Opens Automations, reads the first-use title and button, and closes it. */
    private boolean emptyWording(boolean app) {
        Context context = inst.getTargetContext();
        android.app.Activity activity = inst.startActivitySync(new android.content.Intent(context,
                PerAppAutomationsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            String[] read = new String[2];
            boolean[] shown = new boolean[1];
            inst.runOnMainSync(() -> {
                android.view.View decor = activity.getWindow().getDecorView();
                android.view.View empty = decor.findViewWithTag("automation-empty-state");
                android.widget.TextView title = decor.findViewWithTag("automation-empty-title");
                android.widget.TextView add = decor.findViewWithTag("automation-empty-add");
                shown[0] = empty != null && empty.isShown();
                // Reading text keeps its last two words together with a no-break space.
                read[0] = title == null ? null : title.getText().toString().replace('\u00a0', ' ');
                read[1] = add == null ? null : add.getText().toString().replace('\u00a0', ' ');
            });
            String wantTitle = app ? PerAppAutomationsView.EMPTY_APP_TITLE : PerAppAutomationsView.EMPTY_TITLE;
            String wantAdd = app ? PerAppAutomationsView.ADD_APP_LABEL : PerAppAutomationsView.ADD_LABEL;
            if (!shown[0] || !wantTitle.equals(read[0]) || !wantAdd.equals(read[1]))
                throw new AssertionError("Empty Automations page read '" + read[0] + "' / '" + read[1]
                        + "' (shown " + shown[0] + "), wanted '" + wantTitle + "' / '" + wantAdd + "'");
            return true;
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
        }
    }

    private void stopTimes() {
        Locale us = Locale.US;
        Calendar now = Calendar.getInstance(us);
        now.set(2026, Calendar.NOVEMBER, 22, 14, 48, 0);
        Calendar stop = (Calendar) now.clone();
        stop.set(Calendar.HOUR_OF_DAY, 3);
        check("at ".equals(ShizukuServerStops.day(stop.getTimeInMillis(), now.getTimeInMillis(), us)), "Today: at");
        stop.add(Calendar.DAY_OF_YEAR, -1);
        check("yesterday at ".equals(ShizukuServerStops.day(stop.getTimeInMillis(), now.getTimeInMillis(), us)),
                "Yesterday: yesterday at");
        stop.add(Calendar.DAY_OF_YEAR, -1);
        String older = ShizukuServerStops.day(stop.getTimeInMillis(), now.getTimeInMillis(), us);
        check("Nov 20 at ".equals(older), "Older: the date, got '" + older + "'");

        Context context = inst.getTargetContext();
        SharedPreferences prefs = context.createDeviceProtectedStorageContext()
                .getSharedPreferences("shizuku_server_stops", Context.MODE_PRIVATE);
        long before = prefs.getLong("last_stop_ms", 0L);
        try {
            prefs.edit().clear().commit();
            check(ShizukuServerStops.label(context, System.currentTimeMillis()).isEmpty(), "Never stopped: no label");
            long t0 = System.currentTimeMillis();
            ShizukuServerStops.record(context);
            long saved = ShizukuServerStops.lastStopMs(context);
            check(saved >= t0 && saved <= System.currentTimeMillis(), "The server stop time is saved");
            String label = ShizukuServerStops.label(context, System.currentTimeMillis());
            check(label.startsWith("Stopped at "), "Just stopped reads 'Stopped at …', got '" + label + "'");
            check(prefs.getInt("last_stop_wireless", -2) >= -1 && prefs.getInt("last_stop_usb", -2) >= -1,
                    "The debugging states are saved with it");
            check(ShizukuServerStops.label(context, saved - 1L).isEmpty(), "A stop time in the future isn't shown");
            check(!SettingsBackup.EXCLUSIONS.isEmpty() && SettingsBackup.EXCLUSIONS.contains("Shizuku stop times"),
                    "Backup lists Shizuku stop times as staying on this Pod");
        } finally {
            SharedPreferences.Editor editor = prefs.edit().clear();
            if (before > 0L) editor.putLong("last_stop_ms", before);
            editor.commit();
        }
    }
}
