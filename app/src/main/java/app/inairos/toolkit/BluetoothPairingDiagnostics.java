package app.inairos.toolkit;

/** Fixed numeric stages. Values never contain a code, address, name or challenge token. */
final class BluetoothPairingDiagnostics {
    static final int DECISION = 1, DECISION_ADMISSION = 2, DISPATCH = 3, PEER_BONDING = 4,
            DECISION_RUNNABLE = 5, BRIDGE_RESPONSE = 6, BRIDGE_EXECUTOR = 7,
            BRIDGE_REMOTE_CALL = 8, BRIDGE_EVENT_RECEIVED = 9, BRIDGE_EVENT_ADMITTED = 10,
            COORDINATOR_EVENT_RECEIVED = 11, COORDINATOR_EVENT_ADMITTED = 12,
            SUBMISSION_EVENT_ADMITTED = 13, BOND_BROADCAST = 14, BOND_READ = 15,
            BUDGET_EXHAUSTED = 16, PROMPT_CLEARED = 17;

    static int event(int event, int reason) {
        return event >= 1 && event <= 5 && reason >= 0 && reason <= 17 ? event * 32 + reason : -1;
    }

    static int bond(int bond, boolean awaiting) {
        return bond >= 10 && bond <= 12 ? bond * 2 + (awaiting ? 1 : 0) : -1;
    }

    static int bondStageIndex(int stage) {
        return switch (stage) {
            case PEER_BONDING -> 0;
            case BOND_BROADCAST -> 1;
            case BOND_READ -> 2;
            default -> -1;
        };
    }

    static boolean valid(int stage, int value) {
        return switch (stage) {
            case DECISION, DECISION_ADMISSION, PEER_BONDING, DECISION_RUNNABLE,
                    BRIDGE_REMOTE_CALL, SUBMISSION_EVENT_ADMITTED -> value == 0 || value == 1;
            case DISPATCH -> value >= 0 && value <= 8;
            case BRIDGE_RESPONSE -> value >= 0 && value <= 3;
            case BRIDGE_EXECUTOR -> value >= 0 && value <= 6;
            case BRIDGE_EVENT_RECEIVED, BRIDGE_EVENT_ADMITTED,
                    COORDINATOR_EVENT_RECEIVED, COORDINATOR_EVENT_ADMITTED ->
                    value >= 32 && value / 32 <= 5 && value % 32 <= 17;
            case BOND_BROADCAST, BOND_READ -> value == -1 || value >= 20 && value <= 25;
            case BUDGET_EXHAUSTED -> value == 0 || value == 1;
            case PROMPT_CLEARED -> value == 0;
            default -> false;
        };
    }

    private BluetoothPairingDiagnostics() { }
}
