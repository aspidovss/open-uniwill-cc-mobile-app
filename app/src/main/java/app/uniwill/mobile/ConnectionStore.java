package app.uniwill.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class ConnectionStore {
    private static final String ALIAS = "uwcc-connection";
    private final SharedPreferences preferences;

    ConnectionStore(Context context) {
        preferences = context.getSharedPreferences("connection", Context.MODE_PRIVATE);
    }

    LaptopApi.Connection load() throws Exception {
        String token = preferences.getString("token", null);
        if (token == null) return null;
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        byte[] iv = Base64.decode(preferences.getString("iv", ""), Base64.NO_WRAP);
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        byte[] clear = cipher.doFinal(Base64.decode(token, Base64.NO_WRAP));
        return new LaptopApi.Connection(preferences.getString("address", ""),
                new String(clear, StandardCharsets.UTF_8), preferences.getString("fingerprint", ""));
    }

    void save(LaptopApi.Connection config, String pairedMac) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] encrypted = cipher.doFinal(config.token.getBytes(StandardCharsets.UTF_8));
        SharedPreferences.Editor editor = preferences.edit();
        if (!pairedMac.isEmpty()) {
            editor.putString("wake_mac", pairedMac);
        } else if (!config.address.equals(preferences.getString("address", ""))
                || !config.fingerprint.equals(preferences.getString("fingerprint", ""))) {
            editor.remove("wake_mac");
        }
        if (!editor.putString("address", config.address).putString("fingerprint", config.fingerprint)
                .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .putString("token", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) {
            throw new LaptopApi.Problem(R.string.save_connection_failed);
        }
    }

    String wakeMac() {
        return preferences.getString("wake_mac", "");
    }

    void saveWakeMac(String mac) {
        preferences.edit().putString("wake_mac", mac).apply();
    }

    void clear() {
        preferences.edit().clear().apply();
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
}
