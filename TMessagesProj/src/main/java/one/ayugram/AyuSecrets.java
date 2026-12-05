package one.ayugram;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.Set;

import one.ayugram.core.AyuBackupCodec;

/**
 * Isolated local storage for sensitive AyuGram credentials (translator API keys, passcode hashes).
 * Keys managed here are never serialized into {@link AyuConfig} or settings backups.
 * M1+ will upgrade the underlying backing store to Keystore-backed AEAD encryption.
 */
public final class AyuSecrets {
    private static final String PREFS_NAME = "ayu_secrets_private";

    public static final String KEY_LLM_API_KEYS = "llmApiKeys";
    public static final String KEY_DEEPL_API_KEY = "deepLApiKey";
    public static final String KEY_DEEPL_FREE_API_KEY = "deepLFreeApiKey";
    public static final String KEY_GOOGLE_CLOUD_TRANS_KEY = "googleCloudTransKey";

    private static volatile SharedPreferences preferences;

    private AyuSecrets() {
    }

    public static synchronized void init(@NonNull Context context) {
        if (preferences == null) {
            preferences = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
    }

    @NonNull
    public static Set<String> getForbiddenBackupKeys() {
        return Collections.unmodifiableSet(AyuBackupCodec.FORBIDDEN_SECRET_KEYS);
    }

    @Nullable
    public static String getSecret(@NonNull String key) {
        SharedPreferences prefs = preferences;
        if (prefs == null) {
            return null;
        }
        return prefs.getString(key, null);
    }

    public static void putSecret(@NonNull String key, @Nullable String value) {
        SharedPreferences prefs = preferences;
        if (prefs == null) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit();
        if (value == null || value.isEmpty()) {
            editor.remove(key);
        } else {
            editor.putString(key, value);
        }
        editor.apply();
    }

    public static void clearAll() {
        SharedPreferences prefs = preferences;
        if (prefs != null) {
            prefs.edit().clear().apply();
        }
    }
}
