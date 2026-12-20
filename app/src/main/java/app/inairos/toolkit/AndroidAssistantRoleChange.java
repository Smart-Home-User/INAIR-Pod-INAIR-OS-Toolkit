package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** A single user-requested assistant-role change; never writes Secure settings directly. */
final class AndroidAssistantRoleChange {
    private static final String ROLE = "android.app.role.ASSISTANT";

    static synchronized String apply(Context context, String requested, int userId) {
        if (context == null || userId < 0 || userId > 1000 || !validRequest(requested)) {
            return "invalid";
        }
        if (!requested.isEmpty() && !isCandidate(context, requested)) return "invalid";
        long deadline = SystemClock.elapsedRealtime() + 9_000L;
        String user = Integer.toString(userId);
        String[] command = requested.isEmpty()
                ? new String[]{"/system/bin/cmd", "role", "clear-role-holders", "--user", user, ROLE}
                : new String[]{"/system/bin/cmd", "role", "add-role-holder", "--user", user, ROLE, requested};
        Result change = run(deadline, command);
        if (!change.ok) return change.completed ? "rejected" : "unknown";
        // The role controller updates the actual Assist component asynchronously.
        // Verify both layers before telling the app to save the shortcut.
        for (int attempt = 0; attempt < 8; attempt++) {
            if (SystemClock.elapsedRealtime() >= deadline) break;
            Result holders = run(deadline, "/system/bin/cmd", "role", "get-role-holders", "--user", user, ROLE);
            Result secure = run(deadline, "/system/bin/settings", "get", "secure", "--user", user, "assistant");
            if (holders.ok && secure.ok && roleMatches(holders.output, requested)
                    && assistantMatches(secure.output, requested)) return "applied";
            try { Thread.sleep(200L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return "unknown"; }
        }
        // A timeout is an uncertain outcome; callers must read state, not retry the mutation.
        return "unknown";
    }

    static boolean validRequest(String requested) {
        return requested != null && requested.length() <= 255
                && (requested.isEmpty() || requested.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"));
    }

    private static boolean isCandidate(Context context, String requested) {
        try {
            for (ResolveInfo info : context.getPackageManager().queryIntentServices(
                    new Intent("android.service.voice.VoiceInteractionService").setPackage(requested),
                    PackageManager.MATCH_ALL)) {
                if (info.serviceInfo != null && requested.equals(info.serviceInfo.packageName)) return true;
            }
            for (ResolveInfo info : context.getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_ASSIST).setPackage(requested), PackageManager.MATCH_ALL)) {
                if (info.activityInfo != null && requested.equals(info.activityInfo.packageName)) return true;
            }
        } catch (RuntimeException unavailable) { return false; }
        return false;
    }

    static boolean roleMatches(String holders, String requested) {
        String value = holders == null ? "" : holders.trim();
        return requested.isEmpty() ? value.isEmpty() : value.equals(requested);
    }

    static boolean assistantMatches(String flattened, String requested) {
        String value = flattened == null ? "" : flattened.trim();
        if (requested.isEmpty()) return value.isEmpty() || value.equals("null");
        ComponentName component = ComponentName.unflattenFromString(value);
        return component != null && requested.equals(component.getPackageName());
    }

    private static Result run(long deadline, String... command) {
        Process process = null;
        try {
            long remaining = Math.min(5_000L, deadline - SystemClock.elapsedRealtime());
            if (remaining <= 0) return new Result(false, false, "");
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(remaining, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return new Result(false, false, "");
            }
            byte[] buffer = new byte[512];
            int count = process.getInputStream().read(buffer);
            return new Result(process.exitValue() == 0, true,
                    count <= 0 ? "" : new String(buffer, 0, count, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException unavailable) {
            return new Result(false, false, "");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Result(false, false, "");
        } finally {
            if (process != null) process.destroy();
        }
    }

    private record Result(boolean ok, boolean completed, String output) {}
    private AndroidAssistantRoleChange() {}
}
