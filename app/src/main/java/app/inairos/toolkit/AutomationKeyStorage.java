package app.inairos.toolkit;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Separate Keystore identity from QR storage; never persists new plaintext keys. */
final class AutomationKeyStorage {
    static final String LEGACY = "shizuku_automation_auth_key";
    static final String ENCRYPTED = "shizuku_automation_auth_encrypted_v1";
    static final String KEYLESS_INSTALL = "shizuku_keyless_install";
    /** The Shizuku the saved key was copied from: when that app was first installed. Not a secret. */
    static final String KEY_INSTALL = "shizuku_automation_auth_install";
    /** Shizuku rejected the saved key, or a request without one. Gone with the next key or auth choice. */
    static final String REJECTED = "shizuku_automation_auth_rejected";
    private static final String ALIAS = "inair_automation_key_v1";

    static synchronized String read(SharedPreferences prefs) {
        String stored = prefs.getString(ENCRYPTED, "");
        if (stored == null || stored.isEmpty()) {
            String legacy = prefs.getString(LEGACY, "");
            if (legacy == null || legacy.isEmpty()) return "";
            // Preserve legacy storage if secure migration fails, but do not use it.
            return write(prefs, legacy) ? legacy : "";
        }
        try {
            String[] parts = stored.split("\\.", 2);
            if (parts.length != 2) return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128,
                    Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.w("INAIRAuthStorage", "Automation key unavailable; re-enter or clear key");
            return "";
        }
    }

    static synchronized boolean write(SharedPreferences prefs, String value) {
        return write(prefs, value, false);
    }

    static synchronized boolean writeAndSelectKeyed(SharedPreferences prefs, String value) {
        return write(prefs, value, true);
    }

    private static boolean write(SharedPreferences prefs, String value, boolean selectKeyed) {
        String normalized = value == null ? "" : value.trim();
        SharedPreferences.Editor update = prefs.edit().remove(LEGACY).remove(REJECTED);
        if (selectKeyed) update.remove(KEYLESS_INSTALL);
        if (normalized.isEmpty()) return update.remove(ENCRYPTED).remove(KEY_INSTALL).commit();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            String stored = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + "."
                    + Base64.encodeToString(cipher.doFinal(normalized.getBytes(StandardCharsets.UTF_8)),
                            Base64.NO_WRAP);
            // One committed transaction replaces the legacy value only after encryption.
            return update.putString(ENCRYPTED, stored).commit();
        } catch (Exception error) {
            Log.w("INAIRAuthStorage", "Could not securely save automation key");
            return false;
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
}
