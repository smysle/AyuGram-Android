package one.ayugram.android;

import android.content.Context;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.PushListenerController;
import org.telegram.utils.twidget.WidgetEngineService;

import one.ayugram.AyuInfra;

public class AyuApplicationLoader extends ApplicationLoader {

    private static void applyAyuBuildVars() {
        if (BuildConfig.TG_API_ID > 0 && BuildConfig.TG_API_HASH != null && !BuildConfig.TG_API_HASH.isEmpty()) {
            BuildVars.APP_ID = BuildConfig.TG_API_ID;
            BuildVars.APP_HASH = BuildConfig.TG_API_HASH;
        } else if (!BuildConfig.DEBUG) {
            throw new IllegalStateException("Release build is missing TG_API_ID / TG_API_HASH");
        }
        BuildVars.IS_BILLING_UNAVAILABLE = true;
        BuildVars.SUPPORTS_PASSKEYS = false;
        BuildVars.SUPPORTS_FPNV = false;
        BuildVars.CHECK_UPDATES = false;
        if (BuildConfig.AYU_STRICT_FOSS) {
            BuildVars.SAFETYNET_KEY = "";
            BuildVars.GOOGLE_AUTH_CLIENT_ID = "";
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        applyAyuBuildVars();
        super.attachBaseContext(base);
    }

    @Override
    public void onCreate() {
        applyAyuBuildVars();
        super.onCreate();
        if (!WidgetEngineService.isEngineProcess()) {
            AyuInfra.init(this);
        }
    }

    @Override
    protected String onGetApplicationId() {
        return BuildConfig.APPLICATION_ID;
    }

    @Override
    protected boolean isStandalone() {
        return true;
    }

    @Override
    protected boolean isBeta() {
        return BuildConfig.DEBUG;
    }

    @Override
    protected PushListenerController.IPushListenerServiceProvider onCreatePushProvider() {
        if (BuildConfig.AYU_STRICT_FOSS) {
            return FossPushProvider.INSTANCE;
        }
        if (BuildConfig.AYU_HAS_GOOGLE_SERVICES
                && PushListenerController.GooglePushListenerServiceProvider.INSTANCE.hasServices()) {
            return PushListenerController.GooglePushListenerServiceProvider.INSTANCE;
        }
        return FossPushProvider.INSTANCE;
    }
}
