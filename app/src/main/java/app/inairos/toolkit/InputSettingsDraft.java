package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** One modal editor. Existing setting readers and validators operate on a local copy until Done. */
final class InputSettingsDraft extends ContextWrapper {
    private final String name;
    private final Values values;

    InputSettingsDraft(Context context, String store) {
        super(context);
        if (!BluetoothMouseSettings.STORE.equals(store) && !TrackpadSettings.STORE.equals(store)
                && !ScrollSettings.STORE.equals(store) && !ReaderSettings.STORE.equals(store))
            throw new IllegalArgumentException("Unknown input settings store");
        name = store;
        values = new Values(context.getSharedPreferences(store, Context.MODE_PRIVATE));
    }

    @Override public SharedPreferences getSharedPreferences(String store, int mode) {
        return name.equals(store) ? values : super.getSharedPreferences(store, mode);
    }

    boolean save() { return values.save(); }

    /** All access comes from the popup UI thread. Other windows may independently edit the real store. */
    private static final class Values implements SharedPreferences {
        private final SharedPreferences target;
        private final Map<String,Object> initial = new HashMap<>(), current = new HashMap<>();
        private final Map<String,Object> defaults = new HashMap<>();

        Values(SharedPreferences target) {
            this.target = target;
            initial.putAll(target.getAll());
            current.putAll(initial);
        }

        private Object read(String key, Object fallback) {
            defaults.putIfAbsent(key, fallback);
            return current.getOrDefault(key, fallback);
        }

        @Override public Map<String,?> getAll() { return Collections.unmodifiableMap(new HashMap<>(current)); }
        @Override public boolean contains(String key) { return current.containsKey(key); }
        @Override public boolean getBoolean(String key, boolean fallback) { return (Boolean) read(key, fallback); }
        @Override public int getInt(String key, int fallback) { return (Integer) read(key, fallback); }
        @Override public long getLong(String key, long fallback) { return (Long) read(key, fallback); }
        @Override public float getFloat(String key, float fallback) { return (Float) read(key, fallback); }
        @Override public String getString(String key, String fallback) { return (String) read(key, fallback); }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> fallback) {
            return (Set<String>) read(key, fallback);
        }

        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {
            throw new UnsupportedOperationException("Modal settings update their views directly");
        }
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
        @Override public Editor edit() { return new Changes(); }

        private final class Changes implements Editor {
            private final Map<String,Object> changes = new HashMap<>();
            private boolean clear;
            private Editor set(String k, Object v) { changes.put(k,v); return this; }
            @Override public Editor putBoolean(String k, boolean v) { return set(k,v); }
            @Override public Editor putFloat(String k, float v) { return set(k,v); }
            @Override public Editor putInt(String k, int v) { return set(k,v); }
            @Override public Editor putLong(String k, long v) { return set(k,v); }
            @Override public Editor putString(String k, String v) { return set(k,v); }
            @Override public Editor putStringSet(String k, Set<String> v) {
                return set(k, v == null ? null : Set.copyOf(v));
            }
            @Override public Editor remove(String key) { return set(key, null); }
            @Override public Editor clear() { clear = true; return this; }
            @Override public void apply() {
                if (clear) current.clear();
                changes.forEach((key, value) -> {
                    if (value == null) current.remove(key); else current.put(key, value);
                });
                changes.clear();
                clear = false;
            }
            @Override public boolean commit() { apply(); return true; }
        }

        boolean save() {
            Set<String> keys = new HashSet<>(initial.keySet());
            keys.addAll(current.keySet());
            Editor edit = null;
            for (String key : keys) {
                Object value = current.get(key);
                if (Objects.equals(initial.get(key), value)) continue;
                // A grouped control callback can write the default for an untouched, absent key.
                if (!initial.containsKey(key) && Objects.equals(defaults.get(key), value)) continue;
                if (edit == null) edit = target.edit();
                if (value == null) edit.remove(key);
                else if (value instanceof Boolean b) edit.putBoolean(key,b);
                else if (value instanceof Float f) edit.putFloat(key,f);
                else if (value instanceof Integer i) edit.putInt(key,i);
                else if (value instanceof Long l) edit.putLong(key,l);
                else if (value instanceof String s) edit.putString(key,s);
                else throw new IllegalStateException("Unsupported input setting");
            }
            if (edit == null) return false;
            edit.apply();
            initial.clear();
            initial.putAll(current);
            return true;
        }
    }
}
