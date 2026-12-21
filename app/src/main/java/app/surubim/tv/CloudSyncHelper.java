package app.surubim.tv;

import java.net.URLEncoder;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CloudSyncHelper {
    public interface RemoteCastListener {
        void onRemoteCast(JSONObject cmd);
    }

    private static final int MAX_RESP_BYTES = 2 * 1024 * 1024;
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "surubim-cloud-sync");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile long lastPushMs = 0L;
    private static volatile long lastPullMs = 0L;
    private static volatile boolean hasPulledOnce = false;

    private static String readBounded(java.io.InputStream is) throws Exception {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream(4096);
        byte[] buf = new byte[4096];
        int n, total = 0;
        while ((n = is.read(buf)) > 0) {
            if (total + n > MAX_RESP_BYTES) throw new java.io.IOException("Resposta acima do limite");
            baos.write(buf, 0, n);
            total += n;
        }
        return baos.toString("UTF-8");
    }

    private static String encPid(String pid) {
        if (pid == null || pid.isEmpty()) return "";
        try { return URLEncoder.encode(pid, "UTF-8"); } catch (Exception e) { return pid; }
    }

    public static void pullAsync(final Context ctx) {
        pullAsync(ctx, null);
    }

    public static void forcePullAsync(final Context ctx, final Runnable onUpdated) {
        lastPullMs = 0L;
        pullAsync(ctx, onUpdated);
    }

    public static void pullAsync(final Context ctx, final Runnable onUpdated) {
        final long now = System.currentTimeMillis();
        if (hasPulledOnce && now - lastPullMs < 20000L) return;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        final String pid = ProfileManager.getActiveProfileId(app);
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String urlStr = ApiClient.SITE + "/api/sync" + (pid.isEmpty() ? "" : ("?profile_id=" + encPid(pid)));
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                if (c.getResponseCode() != 200) return;
                String raw;
                try (java.io.InputStream is = c.getInputStream()) { raw = readBounded(is); }
                lastPullMs = System.currentTimeMillis();
                JSONObject j = new JSONObject(raw);
                JSONArray profs = j.optJSONArray("profiles");
                boolean hadDual = ProfileManager.hasDualProfiles(app);
                if (j.has("profiles")) {
                    ProfileManager.saveProfilesFromJson(app, profs);
                }
                JSONObject spObj = j.optJSONObject("single_profile");
                if (spObj != null) {
                    ProfileManager.applySingleProfileFromJson(app, spObj);
                }
                JSONObject st = j.optJSONObject("state");
                String curPid = ProfileManager.getActiveProfileId(app);
                if (!pid.isEmpty() && !pid.equals(curPid)) return;
                hasPulledOnce = true;
                boolean changed = (st != null && CatalogDb.get(app).importSyncJson(st));
                if ((changed || (!hadDual && ProfileManager.hasDualProfiles(app))) && onUpdated != null) {
                    MAIN.post(onUpdated);
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

    public static void pushAsync(final Context ctx) {
        pushInternal(ctx, false);
    }

    public static void pushNowAsync(final Context ctx) {
        pushInternal(ctx, true);
    }

    private static void pushInternal(final Context ctx, final boolean force) {
        final long now = System.currentTimeMillis();
        if (!force && now - lastPushMs < 6000L) return;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String pidBefore = ProfileManager.getActiveProfileId(app);
                JSONObject payload = CatalogDb.get(app).exportSyncJson();
                String pidAfter = ProfileManager.getActiveProfileId(app);
                if (!pidBefore.equals(pidAfter)) return;
                payload.put("sync_replace", hasPulledOnce);
                if (!pidBefore.isEmpty()) payload.put("profile_id", pidBefore);
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
                int code = c.getResponseCode();
                if (code >= 200 && code < 300) lastPushMs = System.currentTimeMillis();
            } catch (Exception ignored) {
            } finally { if (c != null) try { c.disconnect(); } catch (Exception ignored) {} }
        });
    }


    public interface TvCodeCallback {
        void onCode(String code);
    }


    private static volatile long lastStatusMs = 0L;
    public static void reportTvStatusAsync(final Context ctx, final boolean playing, final boolean paused,
                                           final String title, final long posMs, final long durMs, final int type, final boolean force) {
        long now = System.currentTimeMillis();
        if (!force && (now - lastStatusMs) < 60000L) return;
        lastStatusMs = now;
        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String tok = ApiClient.prefs(app).getString("token", "");
                if (tok.isEmpty()) return;
                JSONObject body = new JSONObject();
                body.put("action", "tv_status");
                body.put("playing", playing);
                body.put("paused", paused);
                body.put("title", title != null ? title : "");
                body.put("pos_ms", Math.max(0L, posMs));
                body.put("dur_ms", Math.max(0L, durMs));
                body.put("type", type);
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setDoOutput(true);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                c.getResponseCode();
            } catch (Exception ignored) {
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        });
    }

    public static void fetchTvCodeAsync(final Context ctx, final boolean renew, final TvCodeCallback cb) {
        if (ctx == null) { if (cb != null) MAIN.post(() -> cb.onCode("")); return; }
        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String tok = ApiClient.prefs(app).getString("token", "");
                if (tok == null || tok.isEmpty()) {
                    if (cb != null) MAIN.post(() -> cb.onCode(""));
                    return;
                }
                if (renew) {
                    c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                } else {
                    c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync?action=tv_code").openConnection();
                    c.setRequestMethod("GET");
                }
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                if (renew) {
                    JSONObject body = new JSONObject();
                    body.put("action", "tv_code_renew");
                    try (OutputStream os = c.getOutputStream()) {
                        os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                    }
                }
                int codeHttp = c.getResponseCode();
                if (codeHttp >= 200 && codeHttp < 300) {
                    String raw;
                    try (java.io.InputStream is = c.getInputStream()) { raw = readBounded(is); }
                    JSONObject j = new JSONObject(raw);
                    final String tvCode = j.optString("tv_code", "");
                    if (cb != null) MAIN.post(() -> cb.onCode(tvCode));
                } else {
                    if (cb != null) MAIN.post(() -> cb.onCode(""));
                }
            } catch (Exception e) {
                if (cb != null) MAIN.post(() -> cb.onCode(""));
            } finally {
                if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
            }
        });
    }

    public static void pollCastAsync(final Context ctx, final RemoteCastListener listener) {
        if (listener == null) return;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync?action=poll").openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                if (c.getResponseCode() != 200) return;
                String raw;
                try (java.io.InputStream is = c.getInputStream()) { raw = readBounded(is); }
                JSONObject j = new JSONObject(raw);
                JSONObject cmd = j.optJSONObject("remote_cmd");
                if (cmd != null) {
                    String id = cmd.optString("id", "");
                    String lastId = ApiClient.prefs(app).getString("last_remote_cmd_id", "");
                    if (!id.isEmpty() && !id.equals(lastId)) {
                        ApiClient.prefs(app).edit().putString("last_remote_cmd_id", id).apply();
                        MAIN.post(() -> listener.onRemoteCast(cmd));
                    }
                }
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

    public interface ProfileSyncCallback {
        void onDone(boolean synced);
    }

    public static void updateProfileRemoteAsync(final Context ctx, final String profileId, final String name, final String color) {
        updateProfileRemoteAsync(ctx, profileId, name, color, null, null);
    }

    public static void updateProfileRemoteAsync(final Context ctx, final String profileId, final String name, final String color, final String avatar, final ProfileSyncCallback cb) {
        if (ctx == null) {
            if (cb != null) MAIN.post(() -> cb.onDone(false));
            return;
        }
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) {
            if (cb != null) MAIN.post(() -> cb.onDone(false));
            return;
        }
        EXEC.execute(() -> {
            boolean ok = false;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync?action=update_profile").openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setDoOutput(true);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                JSONObject body = new JSONObject();
                body.put("action", "update_profile");
                if (profileId != null && !profileId.isEmpty()) body.put("profile_id", profileId);
                if (name != null) body.put("name", name);
                if (color != null) body.put("color", color);
                if (avatar != null) body.put("avatar", avatar);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString().getBytes("UTF-8"));
                }
                int code = c.getResponseCode();
                ok = (code >= 200 && code < 300);
            } catch (Exception ignored) {}
            finally { if (c != null) try { c.disconnect(); } catch (Exception ignored) {} }
            final boolean finalOk = ok;
            if (cb != null) {
                MAIN.post(() -> cb.onDone(finalOk));
            }
        });
    }


    public static void pushExplicitAsync(final Context ctx, final String explicitPid, final JSONObject payload) {
        if (payload == null) return;
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject copy = new JSONObject(payload.toString());
                copy.put("sync_replace", true);
                if (explicitPid != null && !explicitPid.isEmpty()) copy.put("profile_id", explicitPid);
                byte[] bytes = copy.toString().getBytes(StandardCharsets.UTF_8);
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/sync").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
                c.getResponseCode();
            } catch (Exception ignored) {
            } finally { if (c != null) try { c.disconnect(); } catch (Exception ignored) {} }
        });
    }

    public static void forcePullProfileAsync(final Context ctx, final String targetPid, final Runnable onUpdated) {
        final Context app = ctx.getApplicationContext();
        final String tok = ApiClient.prefs(app).getString("token", "");
        if (tok.isEmpty()) return;
        EXEC.execute(() -> {
            HttpURLConnection c = null;
            try {
                String urlStr = ApiClient.SITE + "/api/sync" + (targetPid != null && !targetPid.isEmpty() ? ("?profile_id=" + encPid(targetPid)) : "");
                c = (HttpURLConnection) new URL(urlStr).openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(7000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                if (c.getResponseCode() != 200) return;
                String raw;
                try (java.io.InputStream is = c.getInputStream()) { raw = readBounded(is); }
                lastPullMs = System.currentTimeMillis();
                JSONObject j = new JSONObject(raw);
                JSONArray profs = j.optJSONArray("profiles");
                if (profs != null && profs.length() >= 2) {
                    ProfileManager.saveProfilesFromJson(app, profs);
                }
                // Só aplica se o usuário ainda estiver neste perfil!
                if (targetPid != null && !targetPid.isEmpty() && !targetPid.equals(ProfileManager.getActiveProfileId(app))) {
                    return;
                }
                JSONObject st = j.optJSONObject("state");
                hasPulledOnce = true;
                CatalogDb.get(app).replaceSyncJson(st, true);
                if (st != null && targetPid != null && !targetPid.isEmpty()) {
                    ApiClient.prefs(app).edit().putString("prof_snap_" + targetPid, st.toString()).apply();
                }
                if (onUpdated != null) MAIN.post(onUpdated);
            } catch (Exception ignored) {
            } finally { if (c != null) c.disconnect(); }
        });
    }

}
