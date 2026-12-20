package app.inairos.toolkit;
public final class LaunchLayoutInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            LaunchLayoutState state = new LaunchLayoutState(100);
            check(state.ready(1, 200));
            state.pending = true;
            check(!state.ready(1, 300));
            state.pending = false;
            check(!state.ready(2, 400));
            check(!state.ready(1, 500));
            state = new LaunchLayoutState(100);
            check(!state.ready(1, 6100));
            state = new LaunchLayoutState(100);
            state.attempts = 3;
            check(!state.ready(1, 200));
            state = new LaunchLayoutState(100);
            state.finished = true;
            check(!state.ready(2, 200));
            check(OwnWindowLayoutPolicy.isMainWindow("app.inairos.toolkit",
                    "app.inairos.toolkit/.MainActivity"));
            check(OwnWindowLayoutPolicy.isMainWindow("app.inairos.toolkit",
                    "app.inairos.toolkit/app.inairos.toolkit.MainActivity"));
            check(!OwnWindowLayoutPolicy.isMainWindow("app.inairos.toolkit",
                    "app.inairos.toolkit/.WindowLayoutAppsActivity"));
            OwnWindowLayoutPolicy own = new OwnWindowLayoutPolicy();
            check(own.arm(50, DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_LANDSCAPE, 100));
            check(!own.arm(50, DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_LANDSCAPE, 200));
            check(own.arm(50, DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_LANDSCAPE, 10_200));
            check(own.arm(51, DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_LANDSCAPE, 10_300));
            check(!own.arm(51, DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_WIDE, 10_400));
            check(!own.arm(51, -1, DisplayModePanel.LAYOUT_LANDSCAPE, 10_500));
            java.util.Map<String, Integer> rules = new java.util.HashMap<>();
            rules.put("app.inairos.toolkit", DisplayModePanel.LAYOUT_WIDE);
            check(OwnWindowLayoutPolicy.changed(false, DisplayModePanel.LAYOUT_WIDE,
                    rules, DisplayModePanel.LAYOUT_WIDE, rules));
            check(!OwnWindowLayoutPolicy.changed(true, DisplayModePanel.LAYOUT_WIDE,
                    rules, DisplayModePanel.LAYOUT_WIDE, new java.util.HashMap<>(rules)));
            check(OwnWindowLayoutPolicy.changed(true, DisplayModePanel.LAYOUT_LANDSCAPE,
                    rules, DisplayModePanel.LAYOUT_WIDE, rules));
            check(OwnWindowLayoutPolicy.armAfterPreferencePush(false,
                    DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_WIDE));
            check(!OwnWindowLayoutPolicy.armAfterPreferencePush(true,
                    DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_WIDE));
            check(OwnWindowLayoutPolicy.armAfterPreferencePush(true,
                    DisplayModePanel.LAYOUT_WIDE, DisplayModePanel.LAYOUT_LANDSCAPE));
            check(own.arm(51, DisplayModePanel.LAYOUT_WIDE,
                    DisplayModePanel.LAYOUT_LANDSCAPE, 10_600, true));
            check(!own.arm(51, DisplayModePanel.LAYOUT_WIDE,
                    DisplayModePanel.LAYOUT_LANDSCAPE, 10_700));
            Ai3dLaunchState focus = new Ai3dLaunchState();
            java.util.Set<Integer> tasks = new java.util.HashSet<>();
            tasks.add(50); tasks.add(60);
            focus.baseline(tasks, 50);
            focus.focus(60, 100);
            focus.observe(tasks, 900);
            focus.focus(50, 900);
            Ai3dLaunchState.Attempt returned = focus.claim(50, 900, 50);
            check(returned != null && returned.returning());
            check(focus.claim(50, 901, 50) == null);
            result.putString("result", "PASS: launch state, unchanged policy, one return, own-main-only guard");
            finish(-1, result);
        } catch (Throwable failure) { result.putString("result", "FAIL: " + failure); finish(0, result); }
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
}
