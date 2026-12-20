package app.inairos.toolkit;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Portable format v1. The version fixes the KDF parameters and all field sizes. */
final class BackupEnvelope {
    private static final byte[] MAGIC = {'I','N','A','I','R','B','K'};
    private static final int VERSION = 1;
    private static final int SALT_START = MAGIC.length + 1;
    private static final int NONCE_START = SALT_START + 16;
    private static final int HEADER = NONCE_START + 12;
    private static final int TAG_BYTES = 16;
    static final int MAX_BYTES = SettingsBackup.MAX_BYTES + HEADER + TAG_BYTES;
    static final int MAX_PASSWORD = 256;
    static final int MIN_PASSWORD = 12;

    private BackupEnvelope() {}

    static boolean isProtected(byte[] data) {
        if (data.length < MAGIC.length) return false;
        for (int i = 0; i < MAGIC.length; i++) if (data[i] != MAGIC[i]) return false;
        return true;
    }

    static boolean validNewPassword(CharSequence password) {
        if (password.length() > MAX_PASSWORD || Character.codePointCount(password, 0, password.length()) < MIN_PASSWORD)
            return false;
        int first = Character.codePointAt(password, 0);
        boolean varied = false;
        for (int i = 0; i < password.length();) {
            int point = Character.codePointAt(password, i);
            if (point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE) return false;
            varied |= point != first;
            i += Character.charCount(point);
        }
        return varied;
    }

    static byte[] encrypt(byte[] plain, char[] password) throws GeneralSecurityException {
        if (plain.length == 0 || plain.length > SettingsBackup.MAX_BYTES || !validNewPassword(java.nio.CharBuffer.wrap(password)))
            throw new GeneralSecurityException("Invalid backup or password length");
        byte[] header = new byte[HEADER];
        new SecureRandom().nextBytes(header);
        System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
        header[MAGIC.length] = VERSION;
        Cipher cipher = cipher(Cipher.ENCRYPT_MODE, header, password);
        byte[] file = Arrays.copyOf(header, HEADER + plain.length + TAG_BYTES);
        int count = cipher.doFinal(plain, 0, plain.length, file, HEADER);
        if (count != file.length - HEADER) throw new GeneralSecurityException("Invalid backup length");
        return file;
    }

    static byte[] decrypt(byte[] file, char[] password) throws GeneralSecurityException {
        if (file.length <= HEADER + TAG_BYTES || file.length > MAX_BYTES || !isProtected(file)
                || file[MAGIC.length] != VERSION) throw new GeneralSecurityException("Invalid protected backup");
        Cipher cipher = cipher(Cipher.DECRYPT_MODE, file, password);
        return cipher.doFinal(file, HEADER, file.length - HEADER);
    }

    private static Cipher cipher(int mode, byte[] header, char[] password) throws GeneralSecurityException {
        if (password.length == 0 || password.length > MAX_PASSWORD) throw new GeneralSecurityException("Invalid password length");
        PBEKeySpec spec = new PBEKeySpec(password, Arrays.copyOfRange(header, SALT_START, NONCE_START), 600_000, 256);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, header, NONCE_START, 12));
                cipher.updateAAD(header, 0, HEADER);
                return cipher;
            } finally { Arrays.fill(key, (byte) 0); }
        } finally { spec.clearPassword(); }
    }
}
