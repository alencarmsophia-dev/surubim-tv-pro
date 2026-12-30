package app.surubim.tv;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Gerenciador global do Surubim TV Pro.
 * - Inicializa deteccao real de RAM fisica (AppExecutors.init) antes de qualquer Activity ou cache.
 * - Monitora Activity em primeiro plano (isActivityInForeground) para evitar popups/atualizacoes em background.
 * - Libera todos os caches de imagem no onTrimMemory / onLowMemory global.
 */
public class SurubimTvApp extends Application implements Application.ActivityLifecycleCallbacks {
    private static volatile SurubimTvApp instance;
    private volatile Activity currentActivity = null;

    @Override
    public void onCreate() {
        super.onCreate();
        AppExecutors.init(this);
        instance = this;
        registerActivityLifecycleCallbacks(this);
    }

    public static boolean isActivityInForeground(Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return false;
        SurubimTvApp app = instance;
        return app != null && app.currentActivity == act;
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        int threshold = AppExecutors.isLowMemoryDevice()
                ? TRIM_MEMORY_RUNNING_MODERATE
                : TRIM_MEMORY_RUNNING_LOW;
        if (level >= threshold || level == TRIM_MEMORY_UI_HIDDEN) {
            AppExecutors.trimAllMemoryCaches();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        AppExecutors.trimAllMemoryCaches();
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        currentActivity = activity;
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        if (currentActivity == activity) {
            currentActivity = null;
        }
    }

    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}
    @Override public void onActivityStarted(@NonNull Activity activity) {}
    @Override public void onActivityStopped(@NonNull Activity activity) {}
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
    @Override public void onActivityDestroyed(@NonNull Activity activity) {}
}
