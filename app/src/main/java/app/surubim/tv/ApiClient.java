package app.surubim.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class ApiClient {
    public static final String SITE = "https://surubim-online.vercel.app";
    private static final String PREFS = "surubim_tv_prefs";

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String deviceId(Context ctx) {
        try {
            String aid = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (aid == null) aid = "tv";
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("surubim-tv|" + aid).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) sb.append(String.format("%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return "tv_fallback";
        }
    }

    public static String deviceName() {
        String m = (Build.MANUFACTURER + " " + Build.MODEL).trim();
        if (m.isEmpty()) m = "Android TV";
        if (m.length() > 36) m = m.substring(0, 36);
        return m + " (TV)";
    }

    public static class ApiResult {
        public final int code;
        public final JSONObject json;
        public final String error;

        public ApiResult(int code, JSONObject json, String error) {
            this.code = code;
            this.json = json;
            this.error = error;
        }
    }

    public static ApiResult login(Context ctx, String user, String pass) {
        try {
            JSONObject body = new JSONObject();
            body.put("username", user.trim().toLowerCase());
            body.put("password", pass);
            body.put("device_id", deviceId(ctx));
            body.put("device_name", deviceName());
            return request("POST", SITE + "/api/login", null, body.toString(), ctx);
        } catch (Exception e) {
            return new ApiResult(0, null, "Erro ao conectar: " + e.getMessage());
        }
    }

    public static ApiResult checkVersion(Context ctx, String token) {
        return request("GET", SITE + "/api/version", token, null, ctx);
    }

    public static ApiResult getSignedUrls(Context ctx, String token) {
        return request("GET", SITE + "/api/version?urls=1", token, null, ctx);
    }

    public static ApiResult qrCreate(Context ctx) {
        return request("POST", SITE + "/api/qr", null, "{\"action\":\"create\"}", ctx);
    }

    public static ApiResult qrPoll(Context ctx, String code, String secret) {
        try {
            JSONObject body = new JSONObject();
            body.put("action", "poll");
            body.put("code", code);
            body.put("secret", secret);
            body.put("device_id", deviceId(ctx));
            body.put("device_name", deviceName());
            return request("POST", SITE + "/api/qr", null, body.toString(), ctx);
        } catch (Exception e) {
            return new ApiResult(0, null, "Erro ao verificar código.");
        }
    }

    public static ApiResult refresh(Context ctx, String token) {
        return request("POST", SITE + "/api/refresh", token, "{}", ctx);
    }

    private static ApiResult request(String method, String urlStr, String token, String jsonBody, Context ctx) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("x-device-id", deviceId(ctx));
            conn.setRequestProperty("x-device-name", deviceName());
            if (token != null && !token.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (jsonBody != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
            }
            JSONObject obj = null;
            try {
                if (sb.length() > 0) obj = new JSONObject(sb.toString());
            } catch (Exception ignored) {}
            String err = null;
            if (code < 200 || code >= 300) {
                err = obj != null ? obj.optString("error", "Erro HTTP " + code) : ("Erro HTTP " + code);
            }
            return new ApiResult(code, obj, err);
        } catch (Exception e) {
            return new ApiResult(0, null, "Sem conexão com o servidor.");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
