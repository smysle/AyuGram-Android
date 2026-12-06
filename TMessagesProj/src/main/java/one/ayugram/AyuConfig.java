package one.ayugram;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import java.util.List;

import one.ayugram.core.AyuBackupCodec;
import one.ayugram.core.AyuBackupImportResult;
import one.ayugram.core.AyuGhostAccountSettings;
import one.ayugram.core.AyuGhostConfig;
import one.ayugram.core.AyuSettingsModel;
import one.ayugram.core.AyuUrlHygiene;
import one.ayugram.core.LinkPreviewRule;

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
    public static String exportBackupPrettyJson() {
        return AyuBackupCodec.exportDiffPrettyJson(currentSettings);
    }

    @NonNull
    public static AyuBackupImportResult importBackupJson(@NonNull String json) {
        // Deliberately preserves AyuSecrets untouched.
        AyuBackupImportResult result = AyuBackupCodec.importJson(json);
        if (result.getValid() && result.getSettings() != null) {
            updateSettings(result.getSettings());
        }
        return result;
    }

    public static synchronized void resetToDefaults() {
        // Deliberately preserves AyuSecrets untouched.
        updateSettings(AyuSettingsModel.DEFAULT);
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

    public static synchronized void setFiltersEnabled(boolean enabled) {
        updateSettings(currentSettings.withFiltersEnabled(enabled));
    }

    public static synchronized void setFiltersEnabledInChats(boolean enabled) {
        updateSettings(currentSettings.withFiltersEnabledInChats(enabled));
    }

    public static synchronized void setHideFromBlocked(boolean enabled) {
        updateSettings(currentSettings.withHideFromBlocked(enabled));
    }

    public static synchronized void setHideRepliesToBlocked(boolean enabled) {
        updateSettings(currentSettings.withHideRepliesToBlocked(enabled));
    }

    public static synchronized void setShadowBanIds(@NonNull List<Long> ids) {
        updateSettings(currentSettings.withShadowBanIds(ids));
    }

    public static synchronized void setTranslationProvider(@NonNull String provider) {
        updateSettings(currentSettings.withTranslationProvider(provider));
    }

    public static synchronized void setKeepOriginalAfterTranslation(boolean enabled) {
        updateSettings(currentSettings.withKeepOriginalAfterTranslation(enabled));
    }

    public static synchronized void setDeepLMode(@NonNull String mode) {
        updateSettings(currentSettings.withDeepLMode(mode));
    }

    public static synchronized void setDeepLFormality(@NonNull String formality) {
        updateSettings(currentSettings.withDeepLFormality(formality));
    }

    public static synchronized void setDeepLxCustomApi(@NonNull String api) {
        updateSettings(currentSettings.withDeepLxCustomApi(api));
    }

    public static synchronized void setLlmApiFormat(@NonNull String format) {
        updateSettings(currentSettings.withLlmApiFormat(format));
    }

    public static synchronized void setLlmApiUrl(@NonNull String url) {
        updateSettings(currentSettings.withLlmApiUrl(url));
    }

    public static synchronized void setLlmModel(@NonNull String model) {
        updateSettings(currentSettings.withLlmModel(model));
    }

    public static synchronized void setLlmSystemPrompt(@NonNull String prompt) {
        updateSettings(currentSettings.withLlmSystemPrompt(prompt));
    }

    public static synchronized void setLlmTemperature(double temperature) {
        updateSettings(currentSettings.withLlmTemperature(temperature));
    }

    public static synchronized void setLlmUseContext(boolean enabled) {
        updateSettings(currentSettings.withLlmUseContext(enabled));
    }

    public static synchronized void setStripUrlTrackingParams(boolean enabled) {
        updateSettings(currentSettings.withStripUrlTrackingParams(enabled));
    }

    public static synchronized void setImproveLinkPreviews(boolean enabled) {
        updateSettings(currentSettings.withImproveLinkPreviews(enabled));
    }

    public static synchronized void setDisableOpenLinkWarning(boolean enabled) {
        updateSettings(currentSettings.withDisableOpenLinkWarning(enabled));
    }

    public static synchronized void setLinkPreviewRules(@NonNull List<LinkPreviewRule> rules) {
        updateSettings(currentSettings.withLinkPreviewRules(rules));
    }

    public static synchronized void setStreamerMode(boolean enabled) {
        updateSettings(currentSettings.withStreamerMode(enabled));
    }

    public static synchronized void setShowStreamerToggleInDrawer(boolean enabled) {
        updateSettings(currentSettings.withShowStreamerToggleInDrawer(enabled));
    }

    public static synchronized void setDisableAds(boolean enabled) {
        updateSettings(currentSettings.withDisableAds(enabled));
    }

    public static synchronized void setDisableStories(boolean enabled) {
        updateSettings(currentSettings.withDisableStories(enabled));
    }

    public static synchronized void setShowPeerId(int mode) {
        updateSettings(currentSettings.withShowPeerId(mode));
    }

    public static synchronized void setShowMessageSeconds(boolean enabled) {
        updateSettings(currentSettings.withShowMessageSeconds(enabled));
    }

    public static synchronized void setShowForwardedOriginalDate(boolean enabled) {
        updateSettings(currentSettings.withShowForwardedOriginalDate(enabled));
    }

    public static synchronized void setDisableGreetingSticker(boolean enabled) {
        updateSettings(currentSettings.withDisableGreetingSticker(enabled));
    }

    public static synchronized void setHideNotificationCounters(boolean enabled) {
        updateSettings(currentSettings.withHideNotificationCounters(enabled));
    }

    public static synchronized void setHideNotificationBadge(boolean enabled) {
        updateSettings(currentSettings.withHideNotificationBadge(enabled));
    }

    public static synchronized void setFilterZalgo(boolean enabled) {
        updateSettings(currentSettings.withFilterZalgo(enabled));
    }

    public static synchronized void setBlockDangerousAutoDownload(boolean enabled) {
        updateSettings(currentSettings.withBlockDangerousAutoDownload(enabled));
    }

    public static synchronized void setAppIcon(@NonNull String appIcon) {
        updateSettings(currentSettings.withAppIcon(appIcon != null ? appIcon : "default"));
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
