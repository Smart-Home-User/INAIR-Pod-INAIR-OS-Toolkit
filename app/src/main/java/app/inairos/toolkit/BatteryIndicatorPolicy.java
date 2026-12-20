package app.inairos.toolkit;

/** Android-reported state only; charge is never inferred from percentage or plug alone. */
final class BatteryIndicatorPolicy {
    enum Tone { UNKNOWN, NORMAL, LOW, CRITICAL, CHARGING, FULL }
    static boolean showBolt(boolean powered, boolean charging) { return powered && charging; }
    static Tone tone(int level, boolean powered, boolean charging, boolean unhealthy) {
        if (unhealthy) return Tone.CRITICAL;
        if (showBolt(powered, charging)) return Tone.CHARGING;
        Tone warning = percentageTone(level,false);
        if (warning == Tone.CRITICAL || warning == Tone.LOW) return warning;
        if (level < 0) return Tone.UNKNOWN;
        if (powered && level >= 100) return Tone.FULL;
        return Tone.NORMAL;
    }
    static Tone percentageTone(int level, boolean unhealthy) {
        if (unhealthy || level >= 0 && level <= 10) return Tone.CRITICAL;
        if (level >= 0 && level <= 20) return Tone.LOW;
        return level < 0 ? Tone.UNKNOWN : Tone.NORMAL;
    }
}
