package app.inairos.toolkit;

/** Android's connection-standard values, not link speed, router name or hardware capability. */
final class WifiGeneration {
    static String badge(int standard,int frequencyMhz) {
        return switch(standard) {
            case 4 -> "4"; // WIFI_STANDARD_11N
            case 5 -> "5"; // WIFI_STANDARD_11AC
            case 6 -> frequencyMhz==5935 || frequencyMhz>=5955 && frequencyMhz<=7115 ? "6E" : "6";
            case 8 -> "7"; // WIFI_STANDARD_11BE; value 7 is 802.11ad, NOT Wi-Fi 7.
            default -> ""; // Unknown/legacy/11ad do not identify a numbered generation.
        };
    }
}
