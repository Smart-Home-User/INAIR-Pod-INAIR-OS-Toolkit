package app.inairos.toolkit;

import java.util.Arrays;

/** Session-local task identity. Never logged, persisted, or used to select another task. */
final class NativePopupTask {
    enum ReadStatus { READY, OUT_OF_SCOPE, API_UNAVAILABLE, MALFORMED_RESULT,
        NO_ROOT, MULTIPLE_ROOTS, INVALID_TASK }
    static final class Identity {
        private final Object token, top;
        private final int display, root;
        private final int[] children;
        Identity(Object token, int display, int root, Object top, int[] children) {
            if (token == null || display < 3 || root < 0 || top == null
                    || children == null || children.length > 128)
                throw new IllegalArgumentException("Verified task identity required");
            java.util.HashSet<Integer> seen = new java.util.HashSet<>();
            for (int child : children)
                if (child < 0 || !seen.add(child)) throw new IllegalArgumentException("Invalid task identity");
            this.token = token; this.display = display; this.root = root; this.top = top;
            this.children = children.clone();
        }
        int display() { return display; }

        String homePackage() {
            if (!(top instanceof android.content.ComponentName component)) return null;
            String pkg = component.getPackageName();
            return ("com.android.inairlauncher3".equals(pkg) || "com.android.dplauncher3".equals(pkg)) ? pkg : null;
        }

        boolean containsTask(int taskId) {
            if (root == taskId) return true;
            for (int child : children) if (child == taskId) return true;
            return false;
        }

        boolean lastTask(int taskId) {
            return children.length <= 1 && (root == taskId || (children.length == 1 && children[0] == taskId));
        }
    }
    record Observation(Identity identity, ReadStatus status) {
        Observation {
            if (status == null || (status == ReadStatus.READY) != (identity != null))
                throw new IllegalArgumentException("Consistent task observation required");
        }
    }
    private NativePopupTask() {}
    static boolean same(Identity opening, Identity current) {
        return opening != null && current != null && opening.display == current.display
                && opening.root == current.root && opening.token.equals(current.token)
                && sameApp(opening.top, current.top) && Arrays.equals(opening.children, current.children);
    }

    /**
     * The same app
     * moving between its own screens in the same task is the same window. Another app on top still isn't.
     */
    static boolean sameApp(Object opening, Object current) {
        if (opening instanceof android.content.ComponentName a && current instanceof android.content.ComponentName b)
            return a.getPackageName().equals(b.getPackageName());
        return opening.equals(current);
    }
}
