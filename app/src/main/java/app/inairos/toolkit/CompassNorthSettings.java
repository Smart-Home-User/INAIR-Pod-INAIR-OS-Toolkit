package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.GeomagneticField;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.location.LocationRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The compass north reference and the declination true north uses. Only the declination is kept, never a
 * location. true_north is portable (backed up); the declination and its source are device/location data (not).
 */
final class CompassNorthSettings {
    static final String STORE = "toolkit_compass";
    static final String KEY_TRUE_NORTH = "true_north";
    static final String KEY_DECLINATION = "declination";
    static final String KEY_SOURCE = "declination_source";
    static final String KEY_SAVED_AT = "declination_saved_at";
    static final int SOURCE_NONE = 0, SOURCE_LOCATION = 1, SOURCE_MANUAL = 2;
    /** How long one search may wait for a fix. 3 minutes: a GPS start without internet help takes
     *  minutes even with sky view. Wi-Fi location, when on, answers in seconds. */
    static final long LOCATION_TIMEOUT_MS = 180_000L;

    private CompassNorthSettings() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(STORE, Context.MODE_PRIVATE); }

    static boolean trueNorth(Context c) { return prefs(c).getBoolean(KEY_TRUE_NORTH, false); }
    static void setTrueNorth(Context c, boolean value) { prefs(c).edit().putBoolean(KEY_TRUE_NORTH, value).apply(); }

    /** The saved declination in degrees (east positive), or NaN when none is set. */
    static float declination(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getInt(KEY_SOURCE, SOURCE_NONE) == SOURCE_NONE) return Float.NaN;
        float value = p.getFloat(KEY_DECLINATION, Float.NaN);
        return CompassNorth.validDeclination(value) ? value : Float.NaN;
    }
    static int source(Context c) {
        int source = prefs(c).getInt(KEY_SOURCE, SOURCE_NONE);
        return Float.isFinite(declination(c)) ? source : SOURCE_NONE;
    }
    static boolean saveDeclination(Context c, float degrees, int source) {
        if (!CompassNorth.validDeclination(degrees) || (source != SOURCE_LOCATION && source != SOURCE_MANUAL)) return false;
        prefs(c).edit().putFloat(KEY_DECLINATION, degrees).putInt(KEY_SOURCE, source)
                .putLong(KEY_SAVED_AT, System.currentTimeMillis()).apply();
        return true;
    }
    static void clearDeclination(Context c) {
        prefs(c).edit().remove(KEY_DECLINATION).remove(KEY_SOURCE).remove(KEY_SAVED_AT).apply();
    }

    /** "12.3° E from your location", "4.0° W (entered)" or "" when none. */
    static String offsetSummary(Context c) {
        float value = declination(c);
        if (!Float.isFinite(value)) return "";
        return CompassNorth.offsetLabel(value) + (source(c) == SOURCE_MANUAL ? " (entered)" : " from your location");
    }

    static boolean locationPermitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Precise location lets Android run GPS at full power; with approximate only it runs low-power with a
     *  10-minute interval. The offset itself is equally accurate either way (declination barely changes over km). */
    static boolean precisePermitted(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Wi-Fi/network location (the quick indoor source); off on the test Pod. */
    static boolean wifiLocationOn(Context c) {
        LocationManager manager = c.getSystemService(LocationManager.class);
        try { return manager != null && manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER); }
        catch (RuntimeException unavailable) { return false; }
    }

    /** Declination at a position now (Android's built-in world magnetic model; no network). */
    static float declinationAt(double latitude, double longitude, double altitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || Math.abs(latitude) > 90 || Math.abs(longitude) > 180)
            return Float.NaN;
        float value = new GeomagneticField((float) latitude, (float) longitude,
                Double.isFinite(altitude) ? (float) altitude : 0f, System.currentTimeMillis()).getDeclination();
        return CompassNorth.validDeclination(value) ? value : Float.NaN;
    }

    private static float declinationOf(Location location) {
        return location == null ? Float.NaN
                : declinationAt(location.getLatitude(), location.getLongitude(), location.hasAltitude() ? location.getAltitude() : 0);
    }

    /** Declination from the newest last-known location of any provider, or NaN. Never asks for a new fix. */
    static float fromLastKnown(Context c) {
        if (!locationPermitted(c)) return Float.NaN;
        LocationManager manager = c.getSystemService(LocationManager.class);
        if (manager == null) return Float.NaN;
        Location newest = null;
        try {
            List<String> providers = manager.getProviders(true);
            for (String provider : providers) {
                Location location = manager.getLastKnownLocation(provider);
                if (location != null && (newest == null || location.getTime() > newest.getTime())) newest = location;
            }
        } catch (SecurityException | IllegalArgumentException unavailable) {
            return Float.NaN;
        }
        return declinationOf(newest);
    }

    /**
     * One search: location updates at high accuracy from fused, network and GPS (whichever are on), stopped at the
     * first usable fix, after LOCATION_TIMEOUT_MS, or when the returned signal is cancelled. {@code done} runs once on
     * the main thread with the declination, or NaN on timeout/failure; never after cancellation. Updates, not
     * getCurrentLocation, because Android ends a getCurrentLocation request after 30 s.
     */
    static CancellationSignal requestCurrent(Context c, Consumer<Float> done) {
        CancellationSignal caller = new CancellationSignal();
        Handler main = new Handler(Looper.getMainLooper());
        LocationManager manager = c.getSystemService(LocationManager.class);
        List<LocationListener> listeners = new ArrayList<>();
        Object timeout = new Object();
        boolean[] finished = {false};
        Runnable stop = () -> {
            main.removeCallbacksAndMessages(timeout);
            for (LocationListener listener : listeners) {
                try { if (manager != null) manager.removeUpdates(listener); } catch (RuntimeException ignored) { }
            }
            listeners.clear();
        };
        Consumer<Float> finish = value -> main.post(() -> {
            if (finished[0]) return;
            finished[0] = true;
            stop.run();
            if (!caller.isCanceled()) done.accept(value);
        });
        caller.setOnCancelListener(() -> main.post(() -> { finished[0] = true; stop.run(); }));
        if (manager == null || !locationPermitted(c)) {
            finish.accept(Float.NaN);
            return caller;
        }
        List<String> providers;
        try { providers = manager.getProviders(true); }
        catch (RuntimeException unavailable) { finish.accept(Float.NaN); return caller; }
        for (String provider : new String[]{LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER}) {
            if (!providers.contains(provider)) continue;
            LocationListener listener = new LocationListener() {
                @Override public void onLocationChanged(Location location) {
                    float value = declinationOf(location);
                    if (Float.isFinite(value)) finish.accept(value);
                }
                // Overridden for API 29, where these are not default methods.
                @SuppressWarnings("deprecation")
                @Override public void onStatusChanged(String name, int status, Bundle extras) { }
                @Override public void onProviderEnabled(String name) { }
                @Override public void onProviderDisabled(String name) { }
            };
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    LocationRequest request = new LocationRequest.Builder(1000L)
                            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                            .setDurationMillis(LOCATION_TIMEOUT_MS).build();
                    manager.requestLocationUpdates(provider, request, c.getMainExecutor(), listener);
                } else {
                    manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper());
                }
                listeners.add(listener);
            } catch (SecurityException | IllegalArgumentException unavailable) {
                // Provider gone or permission withdrawn meanwhile: the others (or the timeout) still finish.
            }
        }
        if (listeners.isEmpty()) { finish.accept(Float.NaN); return caller; }
        main.postAtTime(() -> finish.accept(Float.NaN), timeout,
                android.os.SystemClock.uptimeMillis() + LOCATION_TIMEOUT_MS);
        return caller;
    }
}
