package one.ayugram;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import one.ayugram.core.AyuBackupCodec;
import one.ayugram.core.AyuBackupImportResult;
import one.ayugram.core.AyuGhostAccountSettings;
import one.ayugram.core.AyuGhostConfig;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.core.AyuUrlHygiene;

/**
 * M0 configuration bridge backed by {@link SharedPreferences} and {@link AyuSettingsModel}.
 * Secret keys are deliberately excluded and stored exclusively in {@link AyuSecrets}.
 */
public final class AyuConfig {
    private static final String PREFS_NAME = "ayu_config";
    private static final String KEY_SETTINGS_JSON = "settings_v1_json";

    private static volatile SharedPreferences preferences;
    private static volatile AyuSettingsModel currentSettings = AyuSettingsModel.DEFAULT;

    private AyuConfig() {
    }

    public static synchronized void init(@NonNull Context context) {
        if (preferences != null) {
            return;
        }
        preferences = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String savedJson = preferences.getString(KEY_SETTINGS_JSON, null);
        if (savedJson != null && !savedJson.isEmpty()) {
            AyuBackupImportResult result = AyuBackupCodec.importJson(savedJson);
            if (result.getValid() && result.getSettings() != null) {
                currentSettings = result.getSettings();
            }
        }
    }

    @NonNull
    public static AyuSettingsModel getSettings() {
        return currentSettings;
    }

    public static synchronized void updateSettings(@NonNull AyuSettingsModel settings) {
        AyuSettingsModel validated = settings.validated();
        currentSettings = validated;
        if (preferences != null) {
            preferences.edit()
                    .putString(KEY_SETTINGS_JSON, AyuBackupCodec.exportDiffJson(validated))
                    .apply();
        }
    }

    @NonNull
    public static String exportBackupJson() {
        return AyuBackupCodec.exportDiffJson(currentSettings);
    }

    @NonNull
    public static AyuBackupImportResult importBackupJson(@NonNull String json) {
        AyuBackupImportResult result = AyuBackupCodec.importJson(json);
        if (result.getValid() && result.getSettings() != null) {
            updateSettings(result.getSettings());
        }
        return result;
    }

    @NonNull
    public static AyuGhostConfig getGhostConfig() {
        return currentSettings.ghostConfig();
    }

    public static boolean isGhostModeActive(@NonNull String accountUserId) {
        return currentSettings.ghostConfig().isGhostModeActive(accountUserId);
    }

    @NonNull
    public static AyuGhostAccountSettings getGhostAccountSettings(@NonNull String accountUserId) {
        return currentSettings.ghostConfig().resolveAccount(accountUserId);
    }

    public static synchronized void updateGhostAccountSettings(
            @NonNull String accountUserId,
            @NonNull AyuGhostAccountSettings accountSettings
    ) {
        AyuGhostConfig updated = currentSettings.ghostConfig()
                .withAccountSettings(accountUserId, accountSettings);
        updateSettings(currentSettings.withGhostModeSettings(updated.getAccounts()));
    }

    public static synchronized void setUseGlobalGhostMode(boolean useGlobal) {
        updateSettings(currentSettings.withUseGlobalGhostMode(useGlobal));
    }

    public static synchronized void setSaveDeletedMessages(boolean enabled) {
        updateSettings(currentSettings.withSaveDeletedMessages(enabled));
    }

    public static synchronized void setSaveMessagesHistory(boolean enabled) {
        updateSettings(currentSettings.withSaveMessagesHistory(enabled));
    }

    public static synchronized void setSaveForBots(boolean enabled) {
        updateSettings(currentSettings.withSaveForBots(enabled));
    }

    public static synchronized void setSemiTransparentDeletedMessages(boolean enabled) {
        updateSettings(currentSettings.withSemiTransparentDeletedMessages(enabled));
    }

    public static synchronized void setDeletedMark(@NonNull String mark) {
        updateSettings(currentSettings.withDeletedMark(mark));
    }

    public static synchronized void setEditedMark(@NonNull String mark) {
        updateSettings(currentSettings.withEditedMark(mark));
    }

    public static synchronized void setShowGhostToggleInDrawer(boolean enabled) {
        updateSettings(currentSettings.withShowGhostToggleInDrawer(enabled));
    }

    @NonNull
    public static String sanitizeUrl(@NonNull String url) {
        AyuSettingsModel model = currentSettings;
        String result = url;
        if (model.getStripUrlTrackingParams()) {
            result = AyuUrlHygiene.stripTrackingParams(result);
        }
        if (model.getImproveLinkPreviews()) {
            result = AyuUrlHygiene.rewriteLinkPreviewUrl(result, model.getLinkPreviewRules());
        }
        return result;
    }
}
