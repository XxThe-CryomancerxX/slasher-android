package com.slasher.app;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class StagingSessionStore {
    private static final String PROVIDER = "AndroidKeyStore";
    private static final String ALIAS = "slasher_staging_refresh_v1";
    private static final String VALUE = "encrypted_refresh_v1";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final int TOKEN_LENGTH = 43;
    private final SharedPreferences settings;

    StagingSessionStore(SharedPreferences settings) {
        this.settings = settings;
    }

    void save(String connection, String token) throws GeneralSecurityException, IOException {
        if (!validToken(token)) throw new GeneralSecurityException("Invalid refresh credential");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        cipher.updateAAD(connection.getBytes(StandardCharsets.UTF_8));
        byte[] encrypted = cipher.doFinal(token.getBytes(StandardCharsets.US_ASCII));
        byte[] iv = cipher.getIV();
        if (iv.length != IV_LENGTH) throw new GeneralSecurityException("Invalid Keystore IV");
        byte[] value = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        if (!settings.edit().putString(VALUE, Base64.encodeToString(value, Base64.NO_WRAP)).commit()) {
            throw new IOException("Could not save the encrypted staging session");
        }
    }

    String read(String connection) throws IOException {
        String encoded = settings.getString(VALUE, null);
        if (encoded == null) return null;
        try {
            byte[] value = Base64.decode(encoded, Base64.NO_WRAP);
            if (value.length != IV_LENGTH + TOKEN_LENGTH + TAG_BITS / 8) {
                throw new GeneralSecurityException("Invalid encrypted session");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(TAG_BITS, value, 0, IV_LENGTH));
            cipher.updateAAD(connection.getBytes(StandardCharsets.UTF_8));
            String token = new String(cipher.doFinal(value, IV_LENGTH, value.length - IV_LENGTH),
                    StandardCharsets.US_ASCII);
            if (!validToken(token)) throw new GeneralSecurityException("Invalid refresh credential");
            return token;
        } catch (GeneralSecurityException | IllegalArgumentException unusable) {
            clear();
            return null;
        }
    }

    void clear() throws IOException {
        if (!settings.edit().remove(VALUE).commit()) {
            throw new IOException("Could not clear the staging session");
        }
    }

    private static boolean validToken(String token) {
        return token.matches("[A-Za-z0-9_-]{" + TOKEN_LENGTH + "}");
    }

    private static SecretKey key(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        if (store.getKey(ALIAS, null) instanceof SecretKey key) return key;
        if (!create) throw new GeneralSecurityException("Missing staging session key");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return generator.generateKey();
    }
}
