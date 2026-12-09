package app.surubim.tv;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

/**
 * Gerenciador global do Surubim TV (v3.31):
 * - Polling antigo na nuvem REMOVIDO (zero chamadas no Vercel/Supabase).
 * - Recebe comandos instantaneos do LocalRemoteServer (mesmo Wi-Fi) em qualquer tela.
 * - Encerra o servidor local automaticamente 60s apos sair do aplicativo.
 */
public class SurubimTvApp extends Application implements Application.ActivityLifecycleCallbacks {
    private static volatile SurubimTvApp instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile Activity currentActivity = null;
    private final Runnable delayedServerStop = () -> {
        if (currentActivity == null) {
            LocalRemoteServer.get(SurubimTvApp.this).stop();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        registerActivityLifecycleCallbacks(this);
    }

    public static boolean isActivityInForeground(Activity act) {
        final SurubimTvApp app = instance;
        return app != null && act != null && app.currentActivity == act
                && !act.isFinishing() && !act.isDestroyed();
    }

    public static boolean openFromLocalRemote(final JSONObject cmd) {
        final SurubimTvApp app = instance;
        if (app == null || cmd == null) return false;
        final Activity act = app.currentActivity;
        if (act == null || act.isFinishing() || act.isDestroyed() || (act instanceof LoginActivity)) {
            return false;
        }
        final String url = cmd.optString("url", "");
        if (url.isEmpty()) return false;
        app.handler.post(() -> app.openRemoteOnActiveScreen(cmd));
        return true;
    }

    public static boolean sendLocalControl(final String op, final long posMs, final long deltaMs) {
        if (op == null || op.isEmpty()) return false;
        return PlayerActivity.handleRemoteControl(op, posMs, deltaMs);
    }

    private void openRemoteOnActiveScreen(JSONObject cmd) {
        Activity act = currentActivity;
        if (act == null || act.isFinishing() || act.isDestroyed() || cmd == null) return;
        String url = cmd.optString("url", "");
        if (url.isEmpty()) return;
        String title = cmd.optString("title", "Vídeo");
        int type = cmd.optInt("type", 1);
        String grp = cmd.optString("group", "");
        String logo = cmd.optString("logo", "");
        String sName = cmd.optString("series_name", "");

        CatalogDb.Item probe = new CatalogDb.Item();
        probe.type = type;
        probe.name = title;
        probe.url = url;
        probe.grp = grp;
        probe.seriesName = sName;
        if (ProfileManager.isKidsMode(act) && !KidsContentFilter.isAllowed(probe)) {
            Toast.makeText(act, "Conteúdo bloqueado no Perfil Kids.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (AdultContentFilter.isEnabled(act) && AdultContentFilter.isAdultItem(probe)) {
            Toast.makeText(act, "Conteúdo bloqueado pelo Controle Parental.", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(act, "Enviado pelo celular: " + title, Toast.LENGTH_LONG).show();
        Intent i = new Intent(act, PlayerActivity.class);
        i.putExtra("title", title);
        long startMs = cmd.optLong("start_ms", 0L);
        if (startMs > 0L) i.putExtra("start_ms", startMs);
        i.putExtra("url", url);
        i.putExtra("type", type);
        i.putExtra("group", grp);
        i.putExtra("logo", logo);
        if (!sName.isEmpty()) i.putExtra("series_name", sName);

        boolean wasPlayer = (act instanceof PlayerActivity);
        act.startActivity(i);
        if (wasPlayer) {
            act.finish();
        }
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        currentActivity = activity;
        handler.removeCallbacks(delayedServerStop);
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        if (currentActivity == activity) {
            currentActivity = null;
            handler.removeCallbacks(delayedServerStop);
            handler.postDelayed(delayedServerStop, 60000L);
        }
    }

    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}
    @Override public void onActivityStarted(@NonNull Activity activity) {}
    @Override public void onActivityStopped(@NonNull Activity activity) {}
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
    @Override public void onActivityDestroyed(@NonNull Activity activity) {}
}
