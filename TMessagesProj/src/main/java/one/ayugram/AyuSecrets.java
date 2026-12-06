package one.ayugram;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.FileLog;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.UnrecoverableKeyException;
import java.util.HashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Isolated local storage for sensitive AyuGram credentials (translator API keys, passcode hashes).
 * Keys managed here are never serialized into {@link AyuConfig} or settings backups.
 * Backed by Android Keystore AES-256-GCM encryption with transparent migration for legacy entries.
 */
public final class AyuSecrets {
    private static final String PREFS_NAME = "ayu_secrets_private";
    private static final String KEYSTORE_PROVIDER = "AndroidKeyStore";
    private static final String KEY_ALIAS = "ayu_secrets_aes_gcm_v1";
    private static final String CIPHER_TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String ENCRYPTED_PREFIX = "v1:";
    private static final String PLAINTEXT_FALLBACK_PREFIX = "plain:";
    private static final int KEY_SIZE_BITS = 256;
    private static final int GCM_IV_LENGTH_BYTES = 12;
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final String MISSING_SENTINEL = "";

    public static final String KEY_LLM_API_KEYS = "llmApiKeys";
    public static final String KEY_DEEPL_API_KEY = "deepLApiKey";

    private static final Object LOCK = new Object();
    private static final HashMap<String, String> CACHE = new HashMap<>();
    private static volatile SharedPreferences preferences;

    private AyuSecrets() {
    }

    public static void init(@NonNull Context context) {
        synchronized (LOCK) {
            if (preferences == null) {
                preferences = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                CACHE.clear();
            }
        }
    }

    @Nullable
    public static String getSecret(@NonNull String key) {
        synchronized (LOCK) {
            if (CACHE.containsKey(key)) {
                String cached = CACHE.get(key);
                return (cached == null || cached.isEmpty()) ? null : cached;
            }
            SharedPreferences prefs = preferences;
            if (prefs == null) {
                return null;
            }
            String stored = prefs.getString(key, null);
            if (stored == null || stored.isEmpty()) {
                CACHE.put(key, MISSING_SENTINEL);
                return null;
            }
            if (stored.startsWith(ENCRYPTED_PREFIX)) {
                String decrypted = decryptLocked(stored);
                if (decrypted != null) {
                    CACHE.put(key, decrypted);
                }
                return decrypted;
            }
            if (stored.startsWith(PLAINTEXT_FALLBACK_PREFIX)) {
                String plaintext = stored.substring(PLAINTEXT_FALLBACK_PREFIX.length());
                String encrypted = encryptLocked(plaintext);
                if (encrypted != null) {
                    prefs.edit().putString(key, encrypted).apply();
                }
                CACHE.put(key, plaintext);
                return plaintext;
            }
            // Legacy unprefixed plaintext entry: transparently re-encrypt on first read.
            String encrypted = encryptLocked(stored);
            if (encrypted != null) {
                prefs.edit().putString(key, encrypted).apply();
            }
            CACHE.put(key, stored);
            return stored;
        }
    }

    public static void putSecret(@NonNull String key, @Nullable String value) {
        synchronized (LOCK) {
            SharedPreferences prefs = preferences;
            if (prefs == null) {
                return;
            }
            SharedPreferences.Editor editor = prefs.edit();
            if (value == null || value.isEmpty()) {
                editor.remove(key);
                CACHE.put(key, MISSING_SENTINEL);
            } else {
                String encrypted = encryptLocked(value);
                editor.putString(key, encrypted != null ? encrypted : (PLAINTEXT_FALLBACK_PREFIX + value));
                CACHE.put(key, value);
            }
            editor.apply();
        }
    }

    @NonNull
    private static SecretKey getOrCreateSecretKeyLocked() throws Exception {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
        keyStore.load(null);
        if (keyStore.containsAlias(KEY_ALIAS)) {
            try {
                Key existing = keyStore.getKey(KEY_ALIAS, null);
                if (existing instanceof SecretKey) {
                    return (SecretKey) existing;
                }
            } catch (UnrecoverableKeyException | KeyStoreException e) {
                FileLog.e("AyuSecrets: Keystore alias unrecoverable, regenerating", e);
                deleteAliasQuietly(keyStore);
            }
        }
        return generateSecretKeyLocked();
    }

    @NonNull
    private static SecretKey regenerateSecretKeyLocked() throws Exception {
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
            keyStore.load(null);
            deleteAliasQuietly(keyStore);
        } catch (Exception ignored) {
        }
        return generateSecretKeyLocked();
    }

    @NonNull
    private static SecretKey generateSecretKeyLocked() throws Exception {
        KeyGenerator keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build();
        keyGenerator.init(spec);
        return keyGenerator.generateKey();
    }

    private static void deleteAliasQuietly(@NonNull KeyStore keyStore) {
        try {
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS);
            }
        } catch (Exception ignored) {
        }
    }

    @Nullable
    private static String encryptLocked(@NonNull String plaintext) {
        try {
            SecretKey key = getOrCreateSecretKeyLocked();
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            try {
                cipher.init(Cipher.ENCRYPT_MODE, key);
            } catch (KeyPermanentlyInvalidatedException e) {
                FileLog.e("AyuSecrets: Keystore key invalidated during encrypt, regenerating", e);
                key = regenerateSecretKeyLocked();
                cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
                cipher.init(Cipher.ENCRYPT_MODE, key);
            }
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != GCM_IV_LENGTH_BYTES) {
                return null;
            }
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return ENCRYPTED_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Exception e) {
            FileLog.e("AyuSecrets: Keystore encryption failed", e);
            return null;
        }
    }

    @Nullable
    private static String decryptLocked(@NonNull String encoded) {
        try {
            if (!encoded.startsWith(ENCRYPTED_PREFIX)) {
                return null;
            }
            byte[] combined = Base64.decode(encoded.substring(ENCRYPTED_PREFIX.length()), Base64.NO_WRAP);
            if (combined == null || combined.length <= GCM_IV_LENGTH_BYTES) {
                return null;
            }
            SecretKey key = getOrCreateSecretKeyLocked();
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH_BITS, combined, 0, GCM_IV_LENGTH_BYTES);
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, spec);
            } catch (KeyPermanentlyInvalidatedException e) {
                FileLog.e("AyuSecrets: Keystore key invalidated during decrypt, clearing alias", e);
                try {
                    KeyStore keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER);
                    keyStore.load(null);
                    deleteAliasQuietly(keyStore);
                } catch (Exception ignored) {
                }
                return null;
            }
            byte[] plaintext = cipher.doFinal(combined, GCM_IV_LENGTH_BYTES, combined.length - GCM_IV_LENGTH_BYTES);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (Exception e) {
            FileLog.e("AyuSecrets: Keystore decryption failed", e);
            return null;
        }
    }
}
