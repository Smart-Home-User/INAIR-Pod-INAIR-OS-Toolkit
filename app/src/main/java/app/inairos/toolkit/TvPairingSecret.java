package app.inairos.toolkit;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import android.media.session.PlaybackState;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Authenticated records bind each saved TV credential to its protocol, endpoint and pinned public key. */
final class TvPairingSecret {
    private TvPairingSecret(){}
    private static final Object KEY_LOCK=new Object();
    private static SecretKey key(String alias,boolean create) throws Exception {
        synchronized(KEY_LOCK){return loadKey(alias,create);}
    }
    private static SecretKey loadKey(String alias,boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        SecretKey existing=(SecretKey)store.getKey(alias,null);
        if(existing!=null)return existing;
        if(!create)throw new IOException();
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static byte[] contextBytes(String id,String host,String pin){return (id+"\n"+host+"\n"+pin).getBytes(StandardCharsets.UTF_8);}
    static JSONObject seal(String alias,String id,String host,String pin,String clientKey)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(alias,true));
        cipher.updateAAD(contextBytes(id,host,pin));
        return new JSONObject().put("host",host).put("pin",pin)
                .put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .put("credential",Base64.encodeToString(cipher.doFinal(clientKey.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
    }
    static String decrypt(String alias,String id,JSONObject data) throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(alias,false),
                new GCMParameterSpec(128,Base64.decode(data.getString("iv"),Base64.NO_WRAP)));
        cipher.updateAAD(contextBytes(id,data.getString("host"),data.getString("pin")));
        return new String(cipher.doFinal(Base64.decode(data.getString("credential"),Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
}
