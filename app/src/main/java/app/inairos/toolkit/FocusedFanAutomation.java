package app.inairos.toolkit;

/** Owns a temporary fan setting and releases it only while its saved value is still ours. */
final class FocusedFanAutomation {
    static final String JOURNAL = "inair_toolkit_fan_restore";

    interface Driver {
        int savedMode();
        int journal();
        boolean journal(int value);
        boolean apply(int mode);
    }

    record Target(int task, String pkg, int mode) {}

    /** Fan modes are ordered Default, Silent, Off. Ties are independent of focus. */
    static Target choose(int sceneMode, int focusedTask, java.util.List<Target> visible) {
        Target best = null;
        for (Target target : visible) {
            if (sceneMode == ExternalShortcutPolicy.SINGLE) {
                if (target.task() == focusedTask) return target;
            } else if (sceneMode == ExternalShortcutPolicy.MULTI && (best == null
                    || target.mode() < best.mode()
                    || target.mode() == best.mode() && target.task() < best.task())) {
                best = target;
            }
        }
        return best;
    }

    private Target observed;
    private Target owner;
    private int baseline;
    private boolean initialized;
    private boolean releasedByUser;
    private boolean manualOverride;
    private boolean undoPending;

    /** Serialized on the same lock as INAIR Settings changes. */
    boolean update(Driver driver, Target next, java.util.function.BooleanSupplier current) {
        return update(driver, next, -1, current);
    }

    boolean update(Driver driver, Target next, int idleMode, java.util.function.BooleanSupplier current) {
        if (releasedByUser) {
            if (!driver.journal(0)) return true;
            releasedByUser = false;
            initialized = true;
        }
        if (!initialized || undoPending) {
            if (!restore(driver, -1)) return true;
            initialized = true;
            undoPending = false;
        }
        if (!current.getAsBoolean()) return owner != null;
        if (owner != null) {
            int saved = driver.savedMode();
            if (saved < 0) return true;
            if (saved != owner.mode()) {
                userChangedMode(driver);
                return releasedByUser;
            }
        }
        if (next == null) {
            if (owner != null && (!current.getAsBoolean() || !restore(driver, idleMode))) return true;
            observed = null;
            manualOverride = false;
            return false;
        }
        if (manualOverride) return false;
        if (owner != null) {
            if (owner.mode() == next.mode()) {
                owner = observed = next;
                return true;
            }
            // Record both possible applied modes until the handoff is confirmed.
            int token = 10 + baseline * 9 + owner.mode() * 3 + next.mode();
            if (!current.getAsBoolean() || !driver.journal(token)) return true;
            if (!current.getAsBoolean()) {
                driver.journal(1 + baseline * 3 + owner.mode());
                return true;
            }
            return apply(driver, next, current);
        }
        if (java.util.Objects.equals(next, observed)) return false;
        baseline = driver.savedMode();
        if (baseline < 0) return true;
        if (!current.getAsBoolean()) return false;
        if (baseline == next.mode() && idleMode < 0) {
            observed = next;
            return false;
        }
        int token = 1 + baseline * 3 + next.mode();
        if (!driver.journal(token)) return true;
        if (!current.getAsBoolean()) return !driver.journal(0);
        if (baseline == next.mode()) { owner = observed = next; return true; }
        return apply(driver, next, current);
    }

    private boolean apply(Driver driver, Target next, java.util.function.BooleanSupplier current) {
        // Keep the journal even if the write reply is lost. Read-back decides recovery.
        owner = next;
        if (!driver.apply(next.mode()) || !current.getAsBoolean()) {
            undoPending = !restore(driver, -1);
            return true;
        }
        observed = next;
        driver.journal(1 + baseline * 3 + next.mode());
        return true;
    }

    Target winner() { return manualOverride || undoPending ? null : observed; }

    void userChangedMode(Driver driver) {
        manualOverride |= owner != null || observed != null;
        owner = null;
        undoPending = false;
        releasedByUser = !driver.journal(0);
    }

    private boolean restore(Driver driver, int idleMode) {
        int token = driver.journal();
        if (token < 0) return false;
        if (token > 0 && token <= 36) {
            boolean handoff = token >= 10;
            int prior = handoff ? (token - 10) / 9 : (token - 1) / 3;
            int applied = handoff ? (token - 10) % 3 : (token - 1) % 3;
            int beforeHandoff = handoff ? (token - 10) / 3 % 3 : applied;
            int restoreMode = idleMode < 0 ? prior : idleMode;
            int current = driver.savedMode();
            if (current < 0 || ((current == applied || current == beforeHandoff)
                    && restoreMode != current && !driver.apply(restoreMode))) {
                return false;
            }
        }
        if (token != 0 && !driver.journal(0)) return false;
        owner = null;
        observed = null;
        undoPending = false;
        return true;
    }
}
