package one.ayugram;

import android.content.Context;

import androidx.annotation.NonNull;

import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;

/**
 * Bootstrap entry point for AyuGram Android infrastructure inside {@code :TMessagesProj}.
 * Initialized once from {@code AyuApplicationLoader#onCreate()}.
 */
public final class AyuInfra {
    private static volatile boolean initialized = false;

    private AyuInfra() {
    }

    public static synchronized void init(@NonNull Context context) {
        if (initialized) {
            return;
        }
        Context appContext = context.getApplicationContext();
        AyuSecrets.init(appContext);
        AyuConfig.init(appContext);
        initialized = true;
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("AyuInfra initialized for package=" + appContext.getPackageName());
        }
    }

    public static boolean isInitialized() {
        return initialized;
    }
}
