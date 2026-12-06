package one.ayugram.polish;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.LauncherIconController;

import one.ayugram.AyuConfig;
import one.ayugram.AyuInfra;
import one.ayugram.core.AyuPolishPolicy;

/**
 * Bidirectional bridge synchronizing {@code AyuConfig.appIcon} with Telegram-Android's
 * {@link LauncherIconController} activity aliases without cold-start launcher flicker.
 */
public final class AyuAppIconBridge {
    private static final Object ICON_LOCK = new Object();
    private static int applyingDepth = 0;

    private AyuAppIconBridge() {
    }

    @NonNull
    public static LauncherIconController.LauncherIcon toLauncherIcon(@Nullable String appIconKey) {
        String normalized = AyuPolishPolicy.normalizeAndroidAppIconKey(appIconKey);
        switch (normalized) {
            case "vintage":
                return LauncherIconController.LauncherIcon.VINTAGE;
            case "aqua":
                return LauncherIconController.LauncherIcon.AQUA;
            case "premium":
                return LauncherIconController.LauncherIcon.PREMIUM;
            case "turbo":
                return LauncherIconController.LauncherIcon.TURBO;
            case "nox":
                return LauncherIconController.LauncherIcon.NOX;
            case "default":
            default:
                return LauncherIconController.LauncherIcon.DEFAULT;
        }
    }

    @NonNull
    public static String fromLauncherIcon(@Nullable LauncherIconController.LauncherIcon icon) {
        if (icon == null) {
            return "default";
        }
        switch (icon) {
            case VINTAGE:
                return "vintage";
            case AQUA:
                return "aqua";
            case PREMIUM:
                return "premium";
            case TURBO:
                return "turbo";
            case NOX:
                return "nox";
            case DEFAULT:
            default:
                return "default";
        }
    }

    @NonNull
    public static String getCurrentAppIconKey() {
        return AyuPolishPolicy.normalizeAndroidAppIconKey(AyuConfig.getSettings().getAppIcon());
    }

    public static void applyAppIcon(@NonNull String appIconKey, boolean persist) {
        final String normalized = AyuPolishPolicy.normalizeAndroidAppIconKey(appIconKey);
        if (persist) {
            AyuConfig.setAppIcon(normalized);
        }
        final LauncherIconController.LauncherIcon target = toLauncherIcon(normalized);
        setLauncherIconSafely(target);
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(
                        NotificationCenter.ayuAppearanceSettingsChanged
                )
        );
    }

    public static void reconcileLauncherIconOnStartup() {
        final LauncherIconController.LauncherIcon desired = toLauncherIcon(AyuConfig.getSettings().getAppIcon());
        setLauncherIconSafely(desired);
    }

    public static void onUpstreamIconChanged(@Nullable LauncherIconController.LauncherIcon icon) {
        if (!AyuInfra.isInitialized() || icon == null) {
            return;
        }
        final boolean changed;
        synchronized (ICON_LOCK) {
            if (applyingDepth > 0) {
                return;
            }
            final String key = fromLauncherIcon(icon);
            if (key.equals(AyuConfig.getSettings().getAppIcon())) {
                changed = false;
            } else {
                AyuConfig.setAppIcon(key);
                changed = true;
            }
        }
        if (changed) {
            AndroidUtilities.runOnUIThread(() ->
                    NotificationCenter.getGlobalInstance().postNotificationName(
                            NotificationCenter.ayuAppearanceSettingsChanged
                    )
            );
        }
    }

    private static void setLauncherIconSafely(@NonNull LauncherIconController.LauncherIcon target) {
        if (ApplicationLoader.applicationContext == null) {
            return;
        }
        synchronized (ICON_LOCK) {
            try {
                if (LauncherIconController.isEnabled(target)) {
                    return;
                }
                applyingDepth++;
                try {
                    LauncherIconController.setIcon(target);
                } finally {
                    applyingDepth--;
                }
            } catch (Throwable t) {
                FileLog.e("AyuAppIconBridge: failed to apply launcher icon " + target, t);
            }
        }
    }
}
