package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.view.Display;

import java.lang.reflect.Method;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** One selected assistant, launched through INAIR's verified launcher display. */
final class InairAssistantLauncher {
    private static final String GOOGLE = GoogleVoiceRoute.PACKAGE;
    private static final String LAUNCH_FLAGS = "0x10200000";

    private InairAssistantLauncher() { }

    private static Object displayValue(Display display, String method)
            throws ReflectiveOperationException {
        Method access = Display.class.getDeclaredMethod(method);
        access.setAccessible(true);
        return access.invoke(display);
    }

    /** INAIR's launcher display, found by its exact vendor identity; INVALID_DISPLAY if unsure. */
    static int launcherDisplay(Context context) throws ReflectiveOperationException {
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        if (manager == null) return Display.INVALID_DISPLAY;
        int selected = Display.INVALID_DISPLAY;
        for (Display display : manager.getDisplays()) {
            if (display == null || !DockDisplayIdentityPolicy.HOME_NAME.equals(display.getName()))
                continue;
            Object uid = displayValue(display, "getOwnerUid");
            boolean matches = display.isValid() && uid instanceof Integer
                    && DockDisplayIdentityPolicy.matches(display.getName(),
                    (String) displayValue(display, "getUniqueId"),
                    (String) displayValue(display, "getOwnerPackageName"),
                    (Integer) uid, display.getDisplayId(), false);
            if (!matches || selected != Display.INVALID_DISPLAY)
                return Display.INVALID_DISPLAY;
            selected = display.getDisplayId();
        }
        return selected;
    }

    static String launch(Context context, String packageName) {
        if (context == null || !"Pod".equals(Build.MODEL) || Build.VERSION.SDK_INT != 34
                || packageName == null || packageName.length() > 180
                || !packageName.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))
            return "unavailable";
        try {
            int displayId = launcherDisplay(context);
            if (displayId <= 2) return "display_unavailable";
            PackageManager packages = context.getPackageManager();
            // Google opens straight into voice whether or not it is Android's default assistant.
            GoogleVoiceRoute.Target googleVoice = GOOGLE.equals(packageName)
                    ? GoogleVoiceRoute.choose(target -> declares(packages, target)) : null;
            String voiceLink = AssistantChoices.voiceLink(packageName);
            // A live mode opens its app (Gemini or Grok); every other choice is the app itself.
            String app = AssistantChoices.appPackage(packageName);
            ComponentName assist = AssistantChoices.section(packageName) == AssistantChoices.Section.OTHER
                    ? assistScreen(packages, packageName) : null;
            List<String> args = new ArrayList<>();
            args.add("/system/bin/am");
            args.add("start");
            args.add("--display");
            args.add(Integer.toString(displayId));
            if (AssistantChoices.isGeminiLive(packageName) && android.os.Process.myUid() == 0) {
                // Root: Gemini Live through Gemini's own widget trampoline (feature=liveconv for
                // voice, livescreen for screen share, livevideo for the camera). That activity is
                // not exported, so only root can start it. Shizuku opens Gemini's main screen below
                // and the helper then presses its Live button (LiveButtonPlan).
                ComponentName trampoline = new ComponentName(AssistantChoices.GEMINI,
                        "com.google.android.apps.bard.widget.RobinWidgetEntryPointActivity");
                // Fail clearly if Gemini is gone or renamed the trampoline (am start can exit 0 even
                // when the class is missing), so the shortcut shows a failure instead of nothing.
                try { packages.getActivityInfo(trampoline, 0); }
                catch (PackageManager.NameNotFoundException missing) { return "app_unavailable"; }
                args.add("-n");
                args.add(trampoline.flattenToShortString());
                args.add("--es");
                args.add("feature");
                args.add(AssistantChoices.geminiLiveFeature(packageName));
                args.add("--es");
                args.add("grid_size");
                args.add("4x1");
            } else if (voiceLink != null) {
                // ChatGPT's /voice link and Grok's xai-grok://voice link (every Grok Live mode
                // starts in Voice), each kept to its own app.
                Intent voice = new Intent(Intent.ACTION_VIEW, Uri.parse(voiceLink)).setPackage(app);
                ResolveInfo resolved = packages.resolveActivity(voice,
                        PackageManager.MATCH_DEFAULT_ONLY);
                if (resolved == null || resolved.activityInfo == null
                        || !app.equals(resolved.activityInfo.packageName)
                        || !resolved.activityInfo.exported) return "voice_unavailable";
                args.add("-a");
                args.add(Intent.ACTION_VIEW);
                args.add("-d");
                args.add(voiceLink);
                args.add("-p");
                args.add(app);
            } else if (googleVoice != null) {
                args.add("-a");
                args.add(googleVoice.action());
                args.add("-n");
                args.add(new ComponentName(GOOGLE, googleVoice.activity()).flattenToShortString());
            } else if (assist != null) {
                // Automation tools and launchers: the screen they declare for the assistant gesture.
                args.add("-a");
                args.add(Intent.ACTION_ASSIST);
                args.add("-n");
                args.add(assist.flattenToShortString());
            } else {
                Intent launch = packages.getLaunchIntentForPackage(app);
                ComponentName component = launch == null ? null : launch.getComponent();
                if (component == null || !openToAnyApp(packages, component, app))
                    return "app_unavailable";
                args.add("-a");
                args.add(Intent.ACTION_MAIN);
                args.add("-c");
                args.add(launch.hasCategory(Intent.CATEGORY_LAUNCHER)
                        ? Intent.CATEGORY_LAUNCHER : Intent.CATEGORY_INFO);
                args.add("-n");
                args.add(component.flattenToShortString());
            }
            return start(args);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return "unavailable";
        }
    }

    /**
     * A plain app (its own launcher activity, resolved here, never taken from the
     * caller) on INAIR's launcher display, the same route as the assistant apps above.
     */
    static String launchApp(Context context, String packageName) {
        if (!podReady(context) || !LaunchTarget.validPackage(packageName)) return "unavailable";
        try {
            int displayId = launcherDisplay(context);
            if (displayId <= 2) return "display_unavailable";
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(packageName);
            ComponentName component = launch == null ? null : launch.getComponent();
            if (component == null
                    || !openToAnyApp(context.getPackageManager(), component, packageName))
                return "app_unavailable";
            List<String> args = displayArgs(displayId);
            args.add("-a");
            args.add(Intent.ACTION_MAIN);
            args.add("-c");
            args.add(launch.hasCategory(Intent.CATEGORY_LAUNCHER)
                    ? Intent.CATEGORY_LAUNCHER : Intent.CATEGORY_INFO);
            args.add("-n");
            args.add(component.flattenToShortString());
            return start(args);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return "unavailable";
        }
    }

    /**
     * The resolved launcher activity is one any app could open: exported, enabled, no permission
     * and in the expected package. A shell or root helper could otherwise start an activity the
     * app keeps behind a permission.
     */
    private static boolean openToAnyApp(PackageManager packages, ComponentName component,
            String packageName) {
        if (!packageName.equals(component.getPackageName())) return false;
        try {
            android.content.pm.ActivityInfo info = packages.getActivityInfo(component, 0);
            return info.exported && info.isEnabled() && info.permission == null
                    && packageName.equals(info.packageName);
        } catch (PackageManager.NameNotFoundException missing) {
            return false;
        }
    }

    /**
     * One activity of another app, only when that app exports it with no permission
     * (a root helper could otherwise start anything, and backups are a trust boundary).
     */
    static String launchActivity(Context context, String packageName, String className) {
        if (!podReady(context) || !LaunchTarget.validPackage(packageName)
                || !LaunchTarget.validClass(className)) return "unavailable";
        if (BuildConfig.APPLICATION_ID.equals(packageName)) return "activity_unavailable";
        try {
            int displayId = launcherDisplay(context);
            if (displayId <= 2) return "display_unavailable";
            ComponentName component = new ComponentName(packageName, className);
            android.content.pm.ActivityInfo info;
            try {
                info = context.getPackageManager().getActivityInfo(component, 0);
            } catch (PackageManager.NameNotFoundException missing) {
                try {
                    context.getPackageManager().getApplicationInfo(packageName, 0);
                    return "activity_unavailable";
                } catch (PackageManager.NameNotFoundException gone) {
                    return "app_unavailable";
                }
            }
            if (!info.exported || !info.isEnabled() || info.permission != null
                    || !packageName.equals(info.packageName)) return "activity_unavailable";
            List<String> args = displayArgs(displayId);
            args.add("-a");
            args.add(Intent.ACTION_MAIN);
            args.add("-n");
            args.add(component.flattenToShortString());
            return start(args);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return "unavailable";
        }
    }

    private static boolean podReady(Context context) {
        return context != null && "Pod".equals(Build.MODEL) && Build.VERSION.SDK_INT == 34;
    }

    private static List<String> displayArgs(int displayId) {
        List<String> args = new ArrayList<>();
        args.add("/system/bin/am");
        args.add("start");
        args.add("--display");
        args.add(Integer.toString(displayId));
        return args;
    }

    /** One non-waiting am start with INAIR's launch flags. Never retried: it may have started. */
    private static String start(List<String> args) {
        args.add("-f");
        args.add(LAUNCH_FLAGS);
        try {
            java.lang.Process process = new ProcessBuilder(args)
                    .redirectOutput(new File("/dev/null"))
                    .redirectError(new File("/dev/null")).start();
            try {
                if (!process.waitFor(5L, TimeUnit.SECONDS)) {
                    process.destroy();
                    return "unknown"; // It may have started; never auto-retry this side effect.
                }
                return process.exitValue() == 0 ? "accepted" : "rejected";
            } finally {
                process.destroy();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "unknown";
        } catch (RuntimeException | java.io.IOException failure) {
            return "unavailable";
        }
    }

    /** The one exported activity this app declares for the assistant gesture, or null. */
    private static ComponentName assistScreen(PackageManager packages, String packageName) {
        List<ResolveInfo> found = packages.queryIntentActivities(
                new Intent(Intent.ACTION_ASSIST).setPackage(packageName), 0);
        if (found.size() != 1) return null;
        ResolveInfo only = found.get(0);
        if (only.activityInfo == null || !only.activityInfo.exported
                || !packageName.equals(only.activityInfo.packageName)) return null;
        return new ComponentName(packageName, only.activityInfo.name);
    }

    /** Google's exported activity for this target still handles its action. */
    private static boolean declares(PackageManager packages, GoogleVoiceRoute.Target target) {
        ResolveInfo resolved = packages.resolveActivity(new Intent(target.action()).setPackage(GOOGLE),
                PackageManager.MATCH_DEFAULT_ONLY);
        return resolved != null && resolved.activityInfo != null
                && GOOGLE.equals(resolved.activityInfo.packageName)
                && target.activity().equals(resolved.activityInfo.name)
                && resolved.activityInfo.exported;
    }
}
