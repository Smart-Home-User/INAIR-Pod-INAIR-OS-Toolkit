package app.inairos.toolkit;

/** Selectable Hidden profiles and slot navigation. Never detects hardware or changes display state. */
final class HiddenModeChoices {
    private HiddenModeChoices() {}

    static int[] choices(boolean connected, boolean classificationKnown, boolean xr,
            boolean hd1080Supported, boolean wideSupported) {
        if (!connected || !classificationKnown) return new int[0];
        int wide = xr ? 1 : 2;
        if (hd1080Supported && wideSupported) return new int[]{0, wide};
        if (hd1080Supported) return new int[]{0};
        return wideSupported ? new int[]{wide} : new int[0];
    }

    static boolean contains(int[] choices, int choice) {
        if (choices == null) return false;
        for (int candidate : choices) if (candidate == choice) return true;
        return false;
    }

    static int at(int[] choices, float fraction) {
        if (choices == null || choices.length == 0 || !Float.isFinite(fraction)) return -1;
        int slot = Math.max(0, Math.min(choices.length - 1, (int)(fraction * choices.length)));
        return choices[slot];
    }

    static int selected(int[] choices, int current) {
        return contains(choices, current) ? current
                : choices == null || choices.length == 0 ? -1 : choices[0];
    }

    static int next(int[] choices, int current, int step) {
        if (choices == null || choices.length == 0 || (step != 1 && step != -1)) return -1;
        for (int slot = 0; slot < choices.length; slot++)
            if (choices[slot] == current) return choices[Math.floorMod(slot + step, choices.length)];
        return step > 0 ? choices[0] : choices[choices.length - 1];
    }
}
