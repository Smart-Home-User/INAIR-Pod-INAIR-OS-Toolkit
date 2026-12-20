package app.inairos.toolkit;

import android.content.Context;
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

/** Stores the QR Card's secondary field, including Wi-Fi passwords, encrypted at rest. */
final class SecureQrStorage {
    private static final String TAG = "INAIRQrStorage";
    private static final String ALIAS = "inair_os_toolkit_qr_secret";
    private static final String FILE = "inair_qr_secure";
    private static final String KEY = "value";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private SecureQrStorage() {}

    static boolean clear(Context context) {
        android.content.SharedPreferences values = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        return values.edit().remove(KEY).commit() && !values.contains(KEY);
    }

    static boolean write(Context context, String value) {
        String encrypted = encode(value);
        return encrypted != null && context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .edit().putString(KEY, encrypted).commit();
    }

    static String encode(String value) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            String stored = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                    + "." + Base64.encodeToString(encrypted, Base64.NO_WRAP);
            return stored;
        } catch (Exception exception) {
            Log.e(TAG, "Could not securely store QR data", exception);
            return null;
        }
    }

    static String read(Context context) {
        String stored = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getString(KEY, "");
        return decode(stored);
    }

    static boolean hasLegacyValue(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE).contains(KEY);
    }

    static String decode(String stored) {
        if (stored == null || stored.isBlank()) return "";
        try {
            String[] pieces = stored.split("\\.", 2);
            if (pieces.length != 2) return "";
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128,
                    Base64.decode(pieces[0], Base64.NO_WRAP)));
            return new String(cipher.doFinal(Base64.decode(pieces[1], Base64.NO_WRAP)),
                    StandardCharsets.UTF_8);
        } catch (Exception exception) {
            Log.w(TAG, "Could not read encrypted QR data", exception);
            return "";
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
