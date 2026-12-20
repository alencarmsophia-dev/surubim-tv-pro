package app.surubim.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProfileManager {

    public static class Profile {
        public String id;
        public String name;
        public String color;
        public String user;
        public String pass;
        public boolean isBase;
        public boolean isKids;
        public String avatar;
    }

    public static final String[] COLORS = { "gold", "sapphire", "emerald", "ruby", "amethyst", "kids" };
    public static final String[] AVATARS = { "orig:surubim", "orig:leao", "orig:astro", "orig:raposa", "orig:panda", "orig:coruja", "mono" };

    private static final Pattern PATH_CREDS = Pattern.compile(
            "^(https?://[^/?#\\s]+/(?:(?:live|movie|series|timeshift)/)?)([^/?#]+)/([^/?#]+)(/.*)$",
            Pattern.CASE_INSENSITIVE
    );

    public static int primaryColor(String key) {
        if ("kids".equals(key)) return Color.parseColor("#38BDF8");
        if ("sapphire".equals(key)) return Color.parseColor("#3B82F6");
        if ("emerald".equals(key)) return Color.parseColor("#10B981");
        if ("ruby".equals(key)) return Color.parseColor("#E11D48");
        if ("amethyst".equals(key)) return Color.parseColor("#8B5CF6");
        return Color.parseColor("#D9A441");
    }

    public static int accentLightColor(String key) {
        if ("kids".equals(key)) return Color.parseColor("#7DD3FC");
        if ("sapphire".equals(key)) return Color.parseColor("#93C5FD");
        if ("emerald".equals(key)) return Color.parseColor("#6EE7B7");
        if ("ruby".equals(key)) return Color.parseColor("#FDA4AF");
        if ("amethyst".equals(key)) return Color.parseColor("#D8B4FE");
        return Color.parseColor("#F5D487");
    }

    public static int darkSurfaceColor(String key) {
        if ("kids".equals(key)) return Color.parseColor("#071E33");
        if ("sapphire".equals(key)) return Color.parseColor("#0D182B");
        if ("emerald".equals(key)) return Color.parseColor("#0A1D16");
        if ("ruby".equals(key)) return Color.parseColor("#210C12");
        if ("amethyst".equals(key)) return Color.parseColor("#180E26");
        return Color.parseColor("#1A150B");
    }

    public static void saveProfilesFromJson(Context ctx, JSONArray arr) {
        SharedPreferences sp = ApiClient.prefs(ctx);
        if (arr == null || arr.length() < 2) {
            sp.edit().remove("dual_profiles_json").remove("active_profile_id")
                    .remove("prof_avatar_p2").remove("prof_snap_p2").remove("prof_live_p2").apply();
            synchronized (CACHE_LOCK) {
                cachedProfilesRaw = null;
                cachedProfilesBase = null;
            }
            return;
        }
        SharedPreferences.Editor ed = sp.edit().putString("dual_profiles_json", arr.toString());
        for (int i = 0; i < arr.length() && i < 2; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String pid = o.optString("id", i == 0 ? "p1" : "p2");
            String av = o.optString("avatar", "").trim();
            if (!av.isEmpty()) {
                ed.putString("prof_avatar_" + pid, av);
            }
        }
        if (sp.getString("active_profile_id", "").isEmpty()) {
            ed.putString("active_profile_id", "p1");
        }
        ed.apply();
    }

    public static void applySingleProfileFromJson(Context ctx, JSONObject spObj) {
        if (ctx == null || spObj == null) return;
        SharedPreferences.Editor ed = ApiClient.prefs(ctx).edit();
        String nm = spObj.optString("name", "").trim();
        String col = spObj.optString("color", "").trim();
        String av = spObj.optString("avatar", "").trim();
        if (!nm.isEmpty()) ed.putString("single_profile_name", nm);
        if (!col.isEmpty()) ed.putString("single_profile_color", col);
        if (!av.isEmpty()) ed.putString("prof_avatar_p1", av);
        ed.apply();
    }

    private static final Object CACHE_LOCK = new Object();
    private static String cachedProfilesRaw = null;
    private static List<Profile> cachedProfilesBase = null;

    public static List<Profile> getProfiles(Context ctx) {
        List<Profile> out = new ArrayList<>();
        try {
            String raw = ApiClient.prefs(ctx).getString("dual_profiles_json", "");
            if (raw == null || !raw.startsWith("[")) return out;
            List<Profile> base;
            synchronized (CACHE_LOCK) {
                base = (raw.equals(cachedProfilesRaw)) ? cachedProfilesBase : null;
            }
            if (base == null) {
                List<Profile> parsed = new ArrayList<>(2);
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length() && i < 2; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Profile p = new Profile();
                    p.id = o.optString("id", i == 0 ? "p1" : "p2");
                    p.name = o.optString("name", "Perfil " + (i + 1));
                    p.color = o.optString("color", i == 0 ? "gold" : "sapphire");
                    p.user = o.optString("u", "");
                    p.pass = o.optString("p", "");
                    p.isBase = o.optBoolean("is_base", i == 0);
                    p.isKids = o.optBoolean("is_kids", false);
                    if (p.isKids) p.color = "kids";
                    if (!p.user.isEmpty() && !p.pass.isEmpty()) parsed.add(p);
                }
                synchronized (CACHE_LOCK) {
                    cachedProfilesRaw = raw;
                    cachedProfilesBase = parsed;
                }
                base = parsed;
            }
            for (Profile src : base) {
                Profile copy = new Profile();
                copy.id = src.id;
                copy.name = src.name;
                copy.color = src.color;
                copy.user = src.user;
                copy.pass = src.pass;
                copy.isBase = src.isBase;
                copy.isKids = src.isKids;
                copy.avatar = getAvatarId(ctx, src.id);
                out.add(copy);
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return out;
    }

    public static boolean hasDualProfiles(Context ctx) {
        return getProfiles(ctx).size() >= 2;
    }

    public static String getActiveProfileId(Context ctx) {
        if (!hasDualProfiles(ctx)) return "";
        String id = ApiClient.prefs(ctx).getString("active_profile_id", "p1");
        return ("p2".equals(id)) ? "p2" : "p1";
    }

    public static Profile getActiveProfile(Context ctx) {
        List<Profile> list = getProfiles(ctx);
        if (list.size() < 2) return null;
        String id = getActiveProfileId(ctx);
        for (Profile p : list) if (id.equals(p.id)) return p;
        return list.get(0);
    }

    public static boolean isKidsMode(Context ctx) {
        if (ctx == null) return false;
        Profile p = getActiveProfile(ctx);
        return p != null && p.isKids;
    }

    /**
     * Lista de perfis exibida no Seletor de Perfil (tanto conta dupla quanto conta individual).
     */
    public static List<Profile> getDisplayProfiles(Context ctx) {
        List<Profile> dual = getProfiles(ctx);
        if (dual.size() >= 2) return dual;
        List<Profile> single = new ArrayList<>();
        if (ctx == null) return single;
        SharedPreferences sp = ApiClient.prefs(ctx);
        String token = sp.getString("token", "");
        String uname = sp.getString("username", "");
        if ((token == null || token.trim().isEmpty()) && (uname == null || uname.trim().isEmpty())) {
            return single;
        }
        Profile p = new Profile();
        p.id = "p1";
        String savedName = sp.getString("single_profile_name", "");
        if (savedName != null && !savedName.trim().isEmpty()) {
            p.name = savedName.trim();
        } else if (uname != null && !uname.trim().isEmpty()) {
            String u = uname.trim();
            p.name = u.substring(0, 1).toUpperCase() + (u.length() > 1 ? u.substring(1) : "");
        } else {
            p.name = "Principal";
        }
        String savedColor = sp.getString("single_profile_color", "gold");
        p.color = (savedColor != null && !savedColor.trim().isEmpty()) ? savedColor.trim() : "gold";
        p.user = uname != null ? uname : "";
        p.pass = "";
        p.isBase = true;
        p.avatar = getAvatarId(ctx, "p1");
        single.add(p);
        return single;
    }

    public static Profile getActiveDisplayProfile(Context ctx) {
        Profile dual = getActiveProfile(ctx);
        if (dual != null) return dual;
        List<Profile> disp = getDisplayProfiles(ctx);
        return disp.isEmpty() ? null : disp.get(0);
    }

    public static void updateProfileLocal(Context ctx, String profileId, String newName, String newColor) {
        updateProfileLocal(ctx, profileId, newName, newColor, null);
    }

    public static void updateProfileLocal(Context ctx, String profileId, String newName, String newColor, String newAvatar) {
        List<Profile> list = getProfiles(ctx);
        boolean targetIsKids = false;
        for (Profile pr : list) {
            if (pr.id != null && pr.id.equals(profileId)) { targetIsKids = pr.isKids; break; }
        }
        if (newAvatar != null && !newAvatar.trim().isEmpty()) {
            String avClean = newAvatar.trim();
            if (!targetIsKids || AvatarCatalog.isKidsSafe(avClean)) {
                setAvatarId(ctx, profileId, avClean);
            }
        }
        if (list.size() < 2) {
            SharedPreferences.Editor ed = ApiClient.prefs(ctx).edit();
            if (newName != null && !newName.trim().isEmpty()) ed.putString("single_profile_name", newName.trim());
            if (newColor != null && !newColor.trim().isEmpty()) ed.putString("single_profile_color", newColor.trim());
            ed.apply();
            return;
        }
        JSONArray arr = new JSONArray();
        for (Profile p : list) {
            if (p.id.equals(profileId)) {
                if (newName != null && !newName.trim().isEmpty()) p.name = newName.trim();
                if (!p.isKids && newColor != null && !newColor.trim().isEmpty()) p.color = newColor.trim();
                if (newAvatar != null && !newAvatar.trim().isEmpty()) {
                    String avClean = newAvatar.trim();
                    if (!p.isKids || AvatarCatalog.isKidsSafe(avClean)) p.avatar = avClean;
                }
            }
            try {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("color", p.isKids ? "kids" : p.color);
                o.put("u", p.user);
                o.put("p", p.pass);
                o.put("is_base", p.isBase);
                o.put("is_kids", p.isKids);
                o.put("avatar", p.avatar != null ? p.avatar : "");
                arr.put(o);
            } catch (Exception ignored) {}
        }
        ApiClient.prefs(ctx).edit().putString("dual_profiles_json", arr.toString()).apply();
    }

    /**
     * Troca de perfil instantânea (0ms de catálogo — troca apenas o histórico/favoritos isolados e a credencial ativa!).
     */
    public static void switchToProfile(Context ctx, String newPid, Runnable onSwitched) {
        if (!hasDualProfiles(ctx)) {
            if (onSwitched != null) onSwitched.run();
            return;
        }
        final String targetPid = "p2".equals(newPid) ? "p2" : "p1";
        final SharedPreferences sp = ApiClient.prefs(ctx);
        final String prevPid = sp.getString("active_profile_id", "");

        if (!prevPid.isEmpty() && !prevPid.equals(targetPid)) {
            // 1. Captura o snapshot do perfil anterior ANTES de trocar active_profile_id (evita vazar dados do p1 pro p2!)
            JSONObject prevSnap = null;
            try {
                prevSnap = CatalogDb.get(ctx).exportSyncJson();
                sp.edit().putString("prof_snap_" + prevPid, prevSnap.toString())
                        .putString("prof_live_" + prevPid, CatalogDb.get(ctx).exportLiveRecentJson().toString())
                        .apply();
            } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            if (prevSnap != null) {
                CloudSyncHelper.pushExplicitAsync(ctx, prevPid, prevSnap);
            }
        }

        // 2. Troca o perfil ativo e substitui imediatamente Favoritos/Continuar assistindo locais pelo snapshot isolado do novo perfil
        sp.edit().putString("active_profile_id", targetPid).apply();
        if (!prevPid.equals(targetPid)) {
            try {
                String saved = sp.getString("prof_snap_" + targetPid, "");
                JSONObject targetSnap = (!saved.isEmpty() && saved.startsWith("{")) ? new JSONObject(saved) : null;
                CatalogDb.get(ctx).replaceSyncJson(targetSnap);
                String savedLive = sp.getString("prof_live_" + targetPid, "");
                if (!savedLive.isEmpty() && savedLive.startsWith("[")) {
                    CatalogDb.get(ctx).replaceLiveRecentJson(new JSONArray(savedLive));
                } else {
                    CatalogDb.get(ctx).replaceLiveRecentJson(new JSONArray());
                }
            } catch (Exception ignored) {
                try { CatalogDb.get(ctx).replaceSyncJson(null); } catch (Exception ignored2) {}
                try { CatalogDb.get(ctx).replaceLiveRecentJson(new JSONArray()); } catch (Exception ignored2) {}
            }
        }

        // 3. Atualiza a tela IMEDIATAMENTE (0ms) mesmo se o perfil novo estiver vazio, e depois sincroniza a nuvem do targetPid
        if (onSwitched != null) onSwitched.run();
        CloudSyncHelper.forcePullProfileAsync(ctx, targetPid, onSwitched);
    }

    /**
     * Substituição instantânea (0,001ms) de /user1/pass1/ -> /activeUser/activePass/ na hora de dar Play!
     */
    public static String rewriteUrl(Context ctx, String url) {
        if (url == null || url.isEmpty()) return url;
        List<Profile> list = getProfiles(ctx);
        if (list.size() < 2) return url;
        Profile base = list.get(0);
        Profile active = getActiveProfile(ctx);
        if (active == null || base == null) return url;
        if (active.user.equals(base.user) && active.pass.equals(base.pass)) return url;

        String out = url;
        if (out.contains("/" + base.user + "/" + base.pass + "/")) {
            return out.replace("/" + base.user + "/" + base.pass + "/", "/" + active.user + "/" + active.pass + "/");
        }
        if (out.contains("username=" + base.user) && out.contains("password=" + base.pass)) {
            return out.replace("username=" + base.user, "username=" + active.user)
                      .replace("password=" + base.pass, "password=" + active.pass);
        }
        Matcher m = PATH_CREDS.matcher(out);
        if (m.matches() && base.user.equals(m.group(2)) && base.pass.equals(m.group(3))) {
            return m.group(1) + active.user + "/" + active.pass + m.group(4);
        }
        return out;
    }

    public static String defaultAvatarFor(String profileId) {
        return "p2".equals(profileId) ? "orig:astro" : "orig:surubim";
    }

    public static String getAvatarId(Context ctx, String profileId) {
        String def = defaultAvatarFor(profileId);
        if (ctx == null || profileId == null || profileId.isEmpty()) return def;
        try {
            String saved = ApiClient.prefs(ctx).getString("prof_avatar_" + profileId, "");
            return (saved == null || saved.isEmpty()) ? def : saved;
        } catch (Exception e) {
            return def;
        }
    }

    public static void setAvatarId(Context ctx, String profileId, String avatarId) {
        if (ctx == null || profileId == null || profileId.isEmpty()) return;
        try {
            String clean = avatarId != null ? avatarId.trim() : "";
            ApiClient.prefs(ctx).edit().putString("prof_avatar_" + profileId, clean).apply();
        } catch (Exception ignored) {}
        try { AvatarCatalog.recordHistory(ctx, profileId, avatarId); } catch (Throwable ignored) {}
    }
}
