package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;

/** Source-grounded synthetic previews only. Never loads preferences or calls a backend. */
public final class ShizukuDesignInstrumentation extends Instrumentation {
    private String phase;
    private boolean pairingCopy;
    private boolean apkStorage;
    private boolean setupBundle;
    private boolean polishBundle;
    private int checks;
    private static final String KEY = "SYNTHETIC_UI_EXAMPLE_NOT_A_CREDENTIAL";
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase = args != null && "before".equals(args.getString("phase")) ? "before" : "after";
        pairingCopy = args != null && "1".equals(args.getString("pairingCopy"));
        apkStorage = args != null && "1".equals(args.getString("apkStorage"));
        setupBundle = args != null && "1".equals(args.getString("setupBundle"));
        polishBundle = args != null && "1".equals(args.getString("polishBundle"));
        frame1017 = args == null ? null : args.getString("frame1017");
        controls923 = args != null && "1".equals(args.getString("controls923"));
        start();
    }
    private String frame1017;
    private boolean controls923;
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Class<?> props = Class.forName("android.os.SystemProperties");
            check("1".equals(props.getMethod("get", String.class).invoke(null, "ro.kernel.qemu"))
                    && (Build.MODEL.contains("sdk") || Build.FINGERPRINT.contains("generic")), "Isolated emulator only");
            if (frame1017 != null) {
                ShizukuSetupBundleChecks.verifyFrame1017(this,frame1017);
                result.putString("result","PASS: photo-matched capture and Shizuku controls");
                finish(-1,result);
                return;
            }
            if (controls923) {
                // The redesigned popup (status card, Help icon, folded rows) plus the existing auth checks.
                // ShizukuControlUiInstrumentation can't be registered: the test APK is at Android's 100-runner limit.
                AtomicReference<Throwable> failure = new AtomicReference<>();
                runOnMainSync(() -> {
                    try { ShizukuControlsViewFixture.authMode(this); }
                    catch (Throwable error) { failure.set(error); }
                });
                if (failure.get() != null) throw new AssertionError(failure.get().getMessage(), failure.get());
                result.putString("result", "PASS: one status card, Help icon, Open Shizuku beside Uninstall, Build section with Details, padded rows, auth modes");
                finish(-1, result);
                return;
            }
            if (polishBundle) {
                ShizukuSetupBundleChecks.verifyPolish(this);
                result.putString("result", "PASS: collapsed descriptions, custom signer-gated Switch, one authorization offer per installation");
                finish(-1, result);
                return;
            }
            if (setupBundle) {
                try { Class.forName("app.inairos.toolkit.CustomShizukuSource"); }
                catch (ClassNotFoundException previous) { throw new AssertionError("Custom Shizuku source is missing", previous); }
                ShizukuSetupBundleChecks.run(this);
                result.putString("result", "PASS: Setup progress gates, signed custom sources and release scoping");
                finish(-1, result);
                return;
            }
            if (apkStorage) {
                try {
                    Class.forName("app.inairos.toolkit.ShizukuApkStore");
                } catch (ClassNotFoundException previousBuild) {
                    throw new AssertionError("Persistent Shizuku APK storage is missing", previousBuild);
                }
                ShizukuApkStoreChecks.run(this);
                result.putString("result", "PASS: Shizuku APK reuse, replacement, corruption and install validation");
                finish(-1, result);
                return;
            }
            AtomicReference<Throwable> failure = new AtomicReference<>();
            runOnMainSync(() -> {
                try {
                    if (pairingCopy) checkPairingCopy();
                    else renderAndCheck();
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            if (failure.get() != null) throw new AssertionError(failure.get());
            result.putString("result", "PASS: " + checks
                    + (pairingCopy ? " Shizuku pairing instruction checks" : " synthetic Shizuku " + phase + " checks"));
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("result", "FAIL: " + error);
            if (frame1017 != null) result.putString("stack", android.util.Log.getStackTraceString(error));
            finish(0, result);
        }
    }
    private void checkPairingCopy() {
        String dialog = "**Pair with device**";
        String notification = "**If you only get a notification**";
        check(!ShizukuBuildCatalog.pairingSteps(null).contains("**Pairing service**"), "Unknown build");
        check(!ShizukuBuildCatalog.pairingSteps(new ShizukuBuildCatalog.Build("custom-example", "Example",
                "test", "test", "")).contains("**Pairing service**"), "Custom build");
        for (ShizukuBuildCatalog.Build build : ShizukuBuildCatalog.BUILDS) {
            java.util.List<String> steps = NumberedSteps.parse(ShizukuBuildCatalog.pairingSteps(build));
            check(steps.size() == 3, "Three pairing steps for " + build.fullName());
            String first = steps.get(0);
            check(first.contains("**Open Shizuku**") && !first.contains("below")
                    && (build == ShizukuBuildCatalog.NEXT ? steps.get(1).contains("Allow notifications for Shizuku-Next and Toolkit")
                    : first.contains("Allow Android notifications for Shizuku")) && first.contains("battery optimization"),
                    "Step 1 must explain opening Shizuku and enabling Android notifications");
            for (String term : new String[]{"**Optional permissions**", "**Pairing service**",
                    "**Notifications**", "**Battery optimization**", "**Done**"}) {
                check(first.contains(term) == (build == ShizukuBuildCatalog.NEXT), "Next-only note " + term);
            }
            String help = NumberedSteps.plain(ShizukuBuildCatalog.optionalPairingNote(build));
            boolean nextBuild = build == ShizukuBuildCatalog.NEXT;
            check(help.contains("outside Google Play") == nextBuild, "Manager restriction scope");
            check(nextBuild ? NumberedSteps.plain(first).contains(help) : help.isEmpty(), "Shared Help advice");
            String note = ShizukuBuildCatalog.notificationPairingNote(build);
            check(nextBuild ? note.startsWith("To pair, see Pairing instructions") : note.isEmpty(), "Chooser note");
            String second = steps.get(1);
            check(second.contains("**Other start methods**") == nextBuild
                    && second.contains("**Default** shows **Wireless**") == nextBuild, "Next-only wireless choice");
            String setup = nextBuild ? first : second;
            check(setup.contains("multi-window mode") && setup.contains("**Developer options**")
                    && setup.contains("**USB debugging**") && setup.contains("**Wireless debugging**")
                    && second.contains("**Pair device with pairing code**"), "Debugging steps");
            if (nextBuild) {
                int notifications = first.indexOf("**Notifications**");
                int battery = first.indexOf("**Battery optimization**");
                int skip = first.indexOf("Leave **Pairing service** off");
                check(first.contains("**Optional permissions** (step 3 of 3)") && notifications < battery
                        && battery < skip && skip < first.indexOf("**Done**") && first.contains("without battery optimization"),
                        "First launch permissions and Done");
                check(first.contains("without this accessibility service") && !first.contains("Allow restricted settings"),
                        "Manual pairing skips the accessibility service");
                int toolkit = first.indexOf("**INAIR OS Toolkit**");
                int settings = first.indexOf("**Settings**");
                int manager = first.indexOf("**Shizuku-Next** last");
                check(toolkit >= 0 && toolkit < settings && settings < manager && first.contains("center"), "Launch order");
                int pair = second.indexOf("**Pair**"), manual = second.indexOf("**Manual**");
                int methods = second.indexOf("**Other start methods**");
                int wireless = second.indexOf("**Start via Wireless debugging**");
                check(second.contains("**Default** shows **Wireless**, tap **Pair**")
                        && pair < methods && methods < wireless && wireless < second.indexOf("**Pair with device**")
                        && second.indexOf("**Pair with device**") < manual, "Both wireless routes lead to Manual");
                check(pair >= 0 && pair < manual && manual < second.indexOf("**Pair device with pairing code**")
                        && !second.contains("tap **Automatic**"), "14.0.46 manual sequence");
                check(second.contains("**Notification access** to enter the code manually")
                        && steps.get(2).contains("**Reconnect**"), "Missing field");
                check(second.contains("GitHub APK") && second.contains("restrict this permission"),
                        "Downloaded Toolkit may have restricted settings");
                for (String step : steps) check(!step.contains("Automatic"), "Manual-only instructions");
            } else {
                String pair = build == ShizukuBuildCatalog.THEDJCHI ? "**Pair**" : "**Pairing**";
                int windows = second.indexOf("Shizuku and Android Settings open side by side");
                int search = second.indexOf("**Searching for pairing service**");
                check(second.contains("under **Start via Wireless debugging**")
                        && second.indexOf("**Developer options**") < windows && windows >= 0
                        && windows < second.indexOf(pair) && second.indexOf(pair) < search
                        && search < second.indexOf("**Pair device with pairing code**"),
                        "Open Settings before starting the search, then request the code");
            }
            String last = steps.get(2);
            check(last.contains("Pairing times out after about 3 minutes.") == nextBuild,
                    "Shizuku-Next pairing timeout");
            if (nextBuild) {
                check(last.contains("six-digit field appears in Toolkit") && last.contains("from Settings in Toolkit")
                        && last.contains("tap **Pair**") && !last.contains(dialog), "Manual entry");
                int lost = last.indexOf("If the field disappears");
                int restart = last.indexOf("restart pairing in Shizuku-Next");
                int manual = last.indexOf("**Manual**");
                check(lost > last.indexOf("about 3 minutes") && restart > lost && manual > restart
                        && last.indexOf("**Pair device with pairing code** in Settings for a new code") > manual,
                        "Restart manual pairing before requesting a new code");
                check(last.contains("If the field never appears, check Notification access")
                        && !last.contains("steps 2 and 3"), "Keep absent-field help independent of poster step numbers");
            } else {
                int field = last.indexOf("Shizuku’s **Pairing code**");
                int ok = last.indexOf("**OK**");
                check(last.contains("open in Settings until pairing finishes") && last.contains("six digits from Settings")
                        && last.indexOf(dialog) >= 0 && last.indexOf(dialog) < field && field < ok,
                        "Enter the Settings code in the new Shizuku popup and confirm");
                check(ok < last.indexOf(notification) && last.contains("Shizuku and INAIR OS Toolkit")
                        && last.indexOf("**Notification access**") > last.indexOf(notification)
                        && last.contains("code field appears in Toolkit"),
                        "Only offer Toolkit code entry as a notification fallback");
            }
            NumberedSteps rows = new NumberedSteps(getTargetContext());
            rows.setSteps(steps);
            for (int width : new int[]{280, 416, 720}) {
                rows.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                rows.layout(0, 0, rows.getMeasuredWidth(), rows.getMeasuredHeight());
                for (int i = 0; i < steps.size(); i++) {
                    TextView text = (TextView) ((ViewGroup) rows.getChildAt(i)).getChildAt(1);
                    check(text.getWidth() > 0 && text.getLayout().getLineCount() > 0
                            && text.getHeight() >= text.getLayout().getHeight(), "Pairing step wraps at " + width);
                    check(text.getContentDescription().toString().contains(NumberedSteps.plain(steps.get(i))),
                            "Pairing step accessibility copy");
                }
            }
        }
    }
    private void renderAndCheck() throws Exception {
        boolean[][] states = {
            {true,true,true,true,true,false,false,false},
            {true,false,false,false,false,false,false,false},
            {true,true,true,false,true,false,false,false},
            {true,false,false,false,true,true,false,false},
            {true,true,false,false,true,false,false,false},
            {true,true,true,false,true,false,false,true},
            {false,false,false,false,false,false,false,false},
            {true,false,false,false,true,false,false,false}
        };
        String[] names = {"Connected", "Missing key", "Reconnect", "Starting", "Authorize", "Root selected", "Not installed", "Ready to start"};
        Bitmap contact = Bitmap.createBitmap(1600, 1500, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(contact); canvas.drawColor(PodUi.BG);
        Paint label = new Paint(Paint.ANTI_ALIAS_FLAG); label.setTextSize(18); label.setColor(PodUi.TEXT);
        float scale = PodUi.scale(getTargetContext());
        for (int state = 0; state < states.length; state++) {
            ShizukuControlsView panel = view(states[state]);
            panel.scroll.setMaximumHeight(dp(542)); layout(panel, dp(370), dp(680));
            check(!panel.keyField.hasFocus(), "Opening never focuses key field");
            check(panel.keyField.getTransformationMethod() instanceof PasswordTransformationMethod, "Opening remains masked");
            if (phase.equals("after")) check(visibleInTree(panel.keyField) == !states[state][4], "Auth editor opens only while no key is saved");
            int x = state % 4 * 400, y = state / 4 * 750;
            canvas.drawText(names[state], x + 12, y + 25, label);
            int save = canvas.save(); canvas.translate(x + 12, y + 40); canvas.scale(1f / scale, 1f / scale);
            panel.draw(canvas); canvas.restoreToCount(save); panel.dispose();
        }
        try (FileOutputStream stream = new FileOutputStream(new File(getTargetContext().getCacheDir(), "shizuku-" + phase + ".png"))) {
            check(contact.compress(Bitmap.CompressFormat.PNG, 100, stream), "Synthetic preview saved");
        } finally { contact.recycle(); }
        for (boolean[] state : states) for (int width : new int[]{280,320,440,720}) for (int height : new int[]{360,620,720}) {
            ShizukuControlsView panel = view(state); panel.scroll.setMaximumHeight(dp(height-128)); layout(panel,dp(width),dp(height));
            check(panel.getHeight()<=dp(height), "Fits capped window");
            check(panel.start.isEnabled()==(state[0]&&!state[1]&&state[4]&&!state[5]), "Start eligibility unchanged");
            check(panel.stop.isEnabled()==(state[0]&&state[4]&&(state[1]||state[5])&&!state[6]), "Stop eligibility unchanged");
            check(panel.restart.isEnabled()==(state[0]&&state[1]&&state[4]&&!state[5]), "Restart eligibility unchanged");
            check(panel.reconnect.isEnabled()==(state[0]&&state[1]&&state[2]&&!state[5]), "Reconnect eligibility unchanged");
            check(!panel.keyField.hasFocus(), "No automatic keyboard in any layout");
            fit(panel); panel.dispose();
        }
    }
    private ShizukuControlsView view(boolean[] s) {
        ShizukuControlsView panel = new ShizukuControlsView(getTargetContext(),s[4]);
        panel.render(s[0],s[1],s[2],s[3],s[4],s[5],s[6],s[7],new ShizukuControlStatus.Status(
                s[3]?"Connected":"Synthetic connection status. Open Help for setup or recovery.",
                s[3]?ShizukuControlStatus.Tone.SUCCESS:ShizukuControlStatus.Tone.WARNING));
        return panel;
    }
    private void fit(View root) {
        if (root.getVisibility()!=View.VISIBLE) return;
        if (root instanceof TextView text && text.getLayout()!=null) {
            check(text.getLayout().getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom()+2,"Text height not clipped");
            for(int line=0;line<text.getLineCount();line++)check(text.getLayout().getEllipsisCount(line)==0,"No text ellipsis");
        }
        if(root instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++)fit(group.getChildAt(i));
    }
    // Detached bitmap fixtures have no Window parent, so View.isShown() is false.
    private static boolean visibleInTree(View view) {
        for (View current=view;current!=null;current=current.getParent() instanceof View parent?parent:null)
            if(current.getVisibility()!=View.VISIBLE)return false;
        return true;
    }
    private static void layout(View root,int width,int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.AT_MOST));
        root.layout(0,0,root.getMeasuredWidth(),root.getMeasuredHeight());
    }
    private int dp(float value){return PodUi.dp(getTargetContext(),value);}
    private void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
}
