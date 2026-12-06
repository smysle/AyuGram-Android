package one.ayugram.polish;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;

import one.ayugram.AyuConfig;

/**
 * Streamer Mode controller managing state persistence, global UI notifications,
 * and live notification tray redaction refresh across active accounts.
 */
public final class AyuStreamerController {
    private AyuStreamerController() {
    }

    public static boolean isStreamerModeActive() {
        return AyuConfig.getSettings().getStreamerMode();
    }

    public static void setStreamerMode(boolean enabled) {
        synchronized (AyuStreamerController.class) {
            if (AyuConfig.getSettings().getStreamerMode() == enabled) {
                return;
            }
            AyuConfig.setStreamerMode(enabled);
        }
        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter.getGlobalInstance().postNotificationName(
                    NotificationCenter.ayuStreamerModeChanged
            );
            refreshActiveAccountNotifications();
        });
    }

    public static void toggleStreamerMode() {
        final boolean next;
        synchronized (AyuStreamerController.class) {
            next = !AyuConfig.getSettings().getStreamerMode();
        }
        setStreamerMode(next);
    }

    private static void refreshActiveAccountNotifications() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            try {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    NotificationsController.getInstance(a).showNotifications();
                }
            } catch (Throwable t) {
                FileLog.e("AyuStreamerController: failed to refresh notifications for account " + a, t);
            }
        }
    }
}
