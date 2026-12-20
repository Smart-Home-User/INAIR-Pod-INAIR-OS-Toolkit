package app.inairos.toolkit;

import android.content.Context;

/**
 * App-private copy of the helper's last vouched renderer format, so a new helper (after an
 * update or reconnect) can be offered it. Runtime state only: not in settings backups.
 * The helper re-validates everything; a stale copy can only be refused.
 */
final class RendererFormatHandoffStore {
    private static final String FILE = "renderer_format_handoff", KEY = "handoff";

    /** Keeps the newest vouch for the same boot; a late report from an older helper loses. */
    static void save(Context context, long[] handoff) {
        InairFeedbackLayout.Handoff incoming = InairFeedbackLayout.Handoff.fromArray(handoff);
        if (incoming == null) return;
        InairFeedbackLayout.Handoff stored = InairFeedbackLayout.Handoff.fromArray(load(context));
        if (stored != null && Math.abs(stored.bootEpochMillis() - incoming.bootEpochMillis()) <= 1000
                && stored.validThroughMicros() > incoming.validThroughMicros()) return;
        StringBuilder value = new StringBuilder();
        for (long part : handoff) value.append(value.length() == 0 ? "" : ",").append(part);
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, value.toString()).apply();
    }

    static long[] load(Context context) {
        String value = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null);
        if (value == null || value.length() > 256) return null;
        String[] parts = value.split(",", -1);
        if (parts.length != InairFeedbackLayout.HANDOFF_FIELDS) return null;
        long[] handoff = new long[parts.length];
        try { for (int i = 0; i < parts.length; i++) handoff[i] = Long.parseLong(parts[i]); }
        catch (NumberFormatException invalid) { return null; }
        return InairFeedbackLayout.Handoff.fromArray(handoff) == null ? null : handoff;
    }

    private RendererFormatHandoffStore() {}
}
