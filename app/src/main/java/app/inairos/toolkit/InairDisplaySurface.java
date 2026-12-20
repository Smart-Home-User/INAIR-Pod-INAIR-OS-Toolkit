package app.inairos.toolkit;

/** Shared surface identities, not display IDs or permission to route input. */
final class InairDisplaySurface {
    private InairDisplaySurface() {}

    static String canonicalName(String name) {
        if (name == null) return "";
        String normalized = name.toLowerCase(java.util.Locale.ROOT);
        // Firmware spells the prefix "vitual"; accept its corrected alias too.
        return normalized.startsWith("vitual_display_")
                ? "virtual_display_" + normalized.substring("vitual_display_".length())
                : normalized;
    }

    static int appSlot(String name) {
        // Exact identities: never promote arbitrary virtual/auxiliary displays.
        return switch (canonicalName(name)) {
            case "virtual_display_main" -> 1;
            case "virtual_display_second" -> 2;
            case "virtual_display_third" -> 3;
            case "virtual_display_fourth" -> 4;
            case "virtual_display_fifth" -> 5;
            case "virtual_display_sixth" -> 6;
            default -> 0;
        };
    }

    static boolean isApp(String name) { return appSlot(name) != 0; }
    static boolean isLauncher(String name) {
        return canonicalName(name).equals("virtual_display_launcher");
    }
    static boolean isKeyboard(String name) {
        return canonicalName(name).equals("virtual_display_keyboard");
    }

    static boolean pointerEligible(int id, String name, boolean on, boolean off,
            int liveFocused) {
        if (id <= 2) return false;
        // Only live Home focus permits INAIR's known OFF override. Never an app.
        return isApp(name) && on
                || isLauncher(name) && (on || off && id == liveFocused);
    }

    static int pointerFallbackScore(String name) {
        // Preserve existing ordering; every supported app slot precedes Home.
        return switch (appSlot(name)) {
            case 1 -> 500;
            case 2 -> 450;
            case 3 -> 400;
            case 4 -> 375;
            case 5 -> 350;
            case 6 -> 325;
            default -> isLauncher(name) ? 300 : Integer.MIN_VALUE;
        };
    }
}
