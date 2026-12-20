package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * When Toolkit last saw the Shizuku server stop, and whether wireless and USB debugging were on then.
 * On the Pod the main log only holds a few minutes, so this keeps the time on the device: Shizuku controls show
 * "Stopped at 3:12 AM" while Shizuku isn't running. Device history only: never backed up or restored.
 * Also whether Wi-Fi was on and the Pod screen awake, so the status can say why when it's clear (on
 * battery INAIR's deep sleep turns Wi-Fi off, which ends wireless debugging and with it the Shizuku server).
 */
final class ShizukuServerStops {
    private static final String TAG = "INAIRPrivilege";
    private static final String PREFS = "shizuku_server_stops";
    private static final String KEY_TIME = "last_stop_ms";
    private static final String KEY_WIRELESS = "last_stop_wireless";
    private static final String KEY_USB = "last_stop_usb";
    private static final String KEY_WIFI = "last_stop_wifi", KEY_AWAKE = "last_stop_awake";
    static final String WIFI_ASLEEP = "Wi-Fi went off while the Pod slept", WIFI_OFF = "Wi-Fi went off",
            WIRELESS_OFF = "wireless debugging went off";

    private ShizukuServerStops() {}

    /** Called when the server's Binder dies. Reads two public settings; changes nothing. */
    static void record(Context context) {
        if (context == null) return;
        int wireless = global(context, "adb_wifi_enabled");
        int usb = global(context, Settings.Global.ADB_ENABLED);
        int wifi = wifiOn(context), awake = awake(context);
        long now = System.currentTimeMillis();
        try {
            preferences(context).edit().putLong(KEY_TIME, now).putInt(KEY_WIRELESS, wireless)
                    .putInt(KEY_USB, usb).putInt(KEY_WIFI, wifi).putInt(KEY_AWAKE, awake).apply();
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Shizuku stop time could not be saved");
        }
        Log.i(TAG, "Shizuku server stopped (Binder died); wireless debugging " + state(wireless)
                + ", USB debugging " + state(usb) + ", Wi-Fi " + state(wifi) + ", screen " + (awake == 1 ? "awake"
                : awake == 0 ? "asleep" : "unknown"));
    }

    static long lastStopMs(Context context) {
        try {
            return preferences(context).getLong(KEY_TIME, 0L);
        } catch (RuntimeException unavailable) {
            return 0L;
        }
    }

    /** "Stopped at 3:12 AM", "Stopped yesterday at 11:40 PM" or "Stopped Nov 21 at 3:12 AM"; "" if never seen. */
    static String label(Context context, long nowMs) {
        long stop = lastStopMs(context);
        if (stop <= 0L || stop > nowMs) return "";
        String time = android.text.format.DateFormat.getTimeFormat(context).format(new Date(stop));
        return "Stopped " + day(stop, nowMs, Locale.getDefault()) + time;
    }

    /** Why it stopped, when the saved states say so; "" otherwise (or when never seen). */
    static String reason(Context context) {
        try {
            SharedPreferences prefs = preferences(context);
            if (prefs.getLong(KEY_TIME, 0L) <= 0L) return "";
            return reason(prefs.getInt(KEY_WIRELESS, -1), prefs.getInt(KEY_WIFI, -1), prefs.getInt(KEY_AWAKE, -1));
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    /** Pure: wireless debugging off with Wi-Fi off (and the screen asleep) says so; otherwise nothing is guessed. */
    static String reason(int wireless, int wifi, int awake) {
        if (wireless != 0) return "";
        if (wifi == 0) return awake == 0 ? WIFI_ASLEEP : WIFI_OFF;
        return WIRELESS_OFF;
    }

    /** "Stopped at 3:12 AM · Wi-Fi went off while the Pod slept", or just the time; "" if never seen. */
    static String labelWithReason(Context context, long nowMs) {
        String label = label(context, nowMs);
        if (label.isEmpty()) return label;
        String why = reason(context);
        return why.isEmpty() ? label : label + " · " + why;
    }

    /** "at ", "yesterday at " or "Nov 21 at "; pure so the fixture can check it. */
    static String day(long stopMs, long nowMs, Locale locale) {
        Calendar stop = Calendar.getInstance(locale);
        stop.setTimeInMillis(stopMs);
        Calendar now = Calendar.getInstance(locale);
        now.setTimeInMillis(nowMs);
        if (sameDay(stop, now)) return "at ";
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(stop, now)) return "yesterday at ";
        String date = android.text.format.DateFormat.format(
                android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd"), stopMs).toString();
        return date + " at ";
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private static String state(int value) {
        return value == 1 ? "on" : value == 0 ? "off" : "unknown";
    }

    private static int wifiOn(Context context) {
        try {
            android.net.wifi.WifiManager wifi = context.getApplicationContext().getSystemService(
                    android.net.wifi.WifiManager.class);
            return wifi == null ? -1 : wifi.isWifiEnabled() ? 1 : 0;
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private static int awake(Context context) {
        try {
            android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
            return power == null ? -1 : power.isInteractive() ? 1 : 0;
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private static int global(Context context, String name) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), name, -1);
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
