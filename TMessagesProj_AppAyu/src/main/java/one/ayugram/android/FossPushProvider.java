package one.ayugram.android;

import org.telegram.messenger.PushListenerController;

/**
 * Push provider used in Strict FOSS builds, or when google-services.json or Google Play Services
 * is unavailable. Returning {@code false} from {@link #hasServices()} causes
 * {@code ApplicationLoader} to skip Firebase registration and rely on Telegram's built-in
 * {@code NotificationsService}.
 */
public final class FossPushProvider implements PushListenerController.IPushListenerServiceProvider {
    public static final FossPushProvider INSTANCE = new FossPushProvider();

    private FossPushProvider() {
    }

    @Override
    public boolean hasServices() {
        return false;
    }

    @Override
    public String getLogTitle() {
        return "FOSS NotificationsService";
    }

    @Override
    public void onRequestPushToken() {
        // No-op: NotificationsService maintains direct MTProto push connection.
    }

    @Override
    public int getPushType() {
        return PushListenerController.PUSH_TYPE_FIREBASE;
    }
}
