package app.surubim.tv;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.Map;
import java.util.zip.GZIPInputStream;

public class CatalogDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "surubim_tv.db";
    private static final int DB_VER = 5;
    private static CatalogDb instance;

    public static synchronized CatalogDb get(Context ctx) {
        if (instance == null) instance = new CatalogDb(ctx.getApplicationContext());
        return instance;
    }

    private volatile boolean seriesIndexReady = false;

    private CatalogDb(Context ctx) {
        super(ctx, DB_NAME, null, DB_VER);
        try { setWriteAheadLoggingEnabled(true); } catch (Exception ignored) {}
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE items (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "type INTEGER NOT NULL," +
                "name TEXT NOT NULL," +
                "url TEXT NOT NULL," +
                "logo TEXT," +
                "grp TEXT," +
                "series_name TEXT," +
                "season INTEGER DEFAULT 0," +
                "episode INTEGER DEFAULT 0)");
        db.execSQL("CREATE INDEX idx_type_grp ON items(type, grp)");
        db.execSQL("CREATE INDEX idx_type_series ON items(type, series_name)");
        db.execSQL("CREATE INDEX idx_name ON items(name)");

        db.execSQL("CREATE TABLE favorites (" +
                "item_key TEXT PRIMARY KEY," +
                "type INTEGER NOT NULL," +
                "name TEXT NOT NULL," +
                "url TEXT," +
                "logo TEXT," +
                "grp TEXT," +
                "added_at INTEGER)");

        db.execSQL("CREATE TABLE progress (" +
                "url TEXT PRIMARY KEY," +
                "pos_ms INTEGER DEFAULT 0," +
                "dur_ms INTEGER DEFAULT 0," +
                "updated_at INTEGER)");

        createSeriesIndexTable(db);
    }

    private void createSeriesIndexTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS series_index (" +
                "series_name TEXT PRIMARY KEY," +
                "grp TEXT," +
                "logo TEXT," +
                "sample_url TEXT)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sidx_grp ON series_index(grp)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sidx_name ON series_index(series_name COLLATE NOCASE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS live_recent (" +
                "url TEXT PRIMARY KEY," +
                "name TEXT NOT NULL," +
                "logo TEXT," +
                "grp TEXT," +
                "watched_at INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS tmdb_cache (" +
                "cache_key TEXT PRIMARY KEY," +
                "poster TEXT," +
                "backdrop TEXT," +
                "overview TEXT," +
                "year TEXT," +
                "rating TEXT," +
                "cast_text TEXT," +
                "runtime TEXT," +
                "updated_at INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        createSeriesIndexTable(db);
        try { db.execSQL("ALTER TABLE tmdb_cache ADD COLUMN cast_text TEXT"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        try { db.execSQL("ALTER TABLE tmdb_cache ADD COLUMN runtime TEXT"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
    }

    private void rebuildSeriesIndex(SQLiteDatabase db) {
        createSeriesIndexTable(db);
        db.execSQL("DELETE FROM series_index");
        db.execSQL("INSERT OR REPLACE INTO series_index(series_name, grp, logo, sample_url) " +
                "SELECT series_name, MIN(grp), MAX(logo), MIN(url) FROM items WHERE type=2 AND series_name<>'' GROUP BY series_name");
    }

    private void ensureSeriesIndex() {
        if (seriesIndexReady) return;
        synchronized (this) {
            if (seriesIndexReady) return;
            SQLiteDatabase db = getWritableDatabase();
            createSeriesIndexTable(db);
            try (Cursor c = db.rawQuery("SELECT 1 FROM series_index LIMIT 1", null)) {
                if (c.moveToFirst()) {
                    seriesIndexReady = true;
                    return;
                }
            }
            try (Cursor c = db.rawQuery("SELECT 1 FROM items WHERE type=2 LIMIT 1", null)) {
                if (c.moveToFirst()) {
                    rebuildSeriesIndex(db);
                    seriesIndexReady = true;
                }
            }
        }
    }

    public static class Item {
        public long id;
        public int type; // 0=channel, 1=movie, 2=series
        public String name;
        public String url;
        public String logo;
        public String grp;
        public String seriesName;
        public int season;
        public int episode;
    }

    public interface ImportProgress {
        void onProgress(int itemsImported, int percent);
    }

    /**
     * Carregamento sob demanda por aba: lê catalog.ndjson.gz em streaming
     * e grava no SQLite SOMENTE o tipo escolhido (0=Canais, 1=Filmes ou 2=Séries).
     * Economiza RAM, armazenamento e tempo na Fire TV / Android TV.
     */
    public int importOnlyType(String catalogUrl, int targetType, long expectedBytes, ImportProgress cb) throws Exception {
        SQLiteDatabase db = getWritableDatabase();
        try { db.execSQL("PRAGMA synchronous = OFF"); } catch (Exception ignored) {}
        try { db.execSQL("PRAGMA temp_store = MEMORY"); } catch (Exception ignored) {}
        db.delete("items", "type=?", new String[]{String.valueOf(targetType)});

        HttpURLConnection conn = (HttpURLConnection) new URL(catalogUrl).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        if (conn.getResponseCode() != 200) {
            conn.disconnect();
            throw new Exception("Erro ao baixar catálogo (HTTP " + conn.getResponseCode() + ")");
        }

        int count = 0;
        int scanned = 0;
        Map<String, Boolean> grpBlockedCache = new HashMap<>();
        long totalLen = expectedBytes > 0 ? expectedBytes : conn.getContentLengthLong();
        final long[] bytesRead = {0};
        final char targetChar = (char) ('0' + targetType);
        long lastProgressMs = 0;

        InputStream raw = new BufferedInputStream(conn.getInputStream(), 65536) {
            @Override
            public int read(byte[] b, int off, int len) throws java.io.IOException {
                int r = super.read(b, off, len);
                if (r > 0) bytesRead[0] += r;
                return r;
            }
        };

        SQLiteStatement stmt = db.compileStatement(
                "INSERT INTO items(type,name,url,logo,grp,series_name,season,episode) VALUES(?,?,?,?,?,?,?,?)");

        db.beginTransactionNonExclusive();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(raw, 65536), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                int len = line.length();
                if (len < 6 || line.charAt(0) != '[') continue;
                scanned++;
                if ((scanned & 4095) == 0 && cb != null) {
                    long now = System.currentTimeMillis();
                    if (now - lastProgressMs >= 160) {
                        lastProgressMs = now;
                        int pct = totalLen > 0 ? (int) Math.min(96, (bytesRead[0] * 100L) / totalLen) : 50;
                        cb.onProgress(count, pct);
                    }
                }
                // Pula instantaneamente linhas de outros tipos sem alocar JSONArray!
                if (line.charAt(1) != targetChar) continue;
                try {
                    JSONArray a = new JSONArray(line);
                    int type = a.optInt(0, 1);
                    if (type != targetType) continue;
                    String name = (type == 0) ? a.optString(1, "") : stripYear2000(a.optString(1, ""));
                    String url = a.optString(2, "");
                    if (name.isEmpty() || url.isEmpty()) continue;
                    String logo = a.optString(3, "");
                    String grp = a.optString(4, "Geral");
                    if (grp.isEmpty()) grp = "Geral";
                    String sName = a.optString(5, "");
                    if (type == 2 && sName.isEmpty()) sName = name;
                    Boolean gb = grpBlockedCache.get(grp);
                    if (gb == null) {
                        gb = ContentFilter.isGroupBlocked(grp);
                        grpBlockedCache.put(grp, gb);
                    }
                    if (gb || ContentFilter.isItemTextBlocked(name, sName)) continue;
                    int season = a.optInt(6, 0);
                    int episode = a.optInt(7, 0);

                    stmt.clearBindings();
                    stmt.bindLong(1, type);
                    stmt.bindString(2, name);
                    stmt.bindString(3, url);
                    stmt.bindString(4, logo);
                    stmt.bindString(5, grp);
                    stmt.bindString(6, sName);
                    stmt.bindLong(7, season);
                    stmt.bindLong(8, episode);
                    stmt.executeInsert();
                    count++;

                    if (count % 25000 == 0) {
                        db.setTransactionSuccessful();
            invalidateGroupsCache();
                        db.endTransaction();
                        db.beginTransactionNonExclusive();
                    }
                } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            stmt.close();
            conn.disconnect();
            try { db.execSQL("PRAGMA synchronous = NORMAL"); } catch (Exception ignored) {}
        }
        if (targetType == 2) {
            if (cb != null) cb.onProgress(count, 98);
            rebuildSeriesIndex(db);
        }
        if (cb != null) cb.onProgress(count, 100);
        return count;
    }


    public interface SinglePassProgress {
        void onProgress(int moviesCount, int seriesCount, int liveCount, int percent, String stage);
    }

    /**
     * Importação em PASSAGEM ÚNICA (3x mais rápida no 1º acesso):
     * Baixa e descompacta catalog.ndjson.gz UMA única vez gravando Filmes, Séries e Canais juntos.
     */
    public int[] importAllInSinglePass(String catalogUrl, long expectedBytes, SinglePassProgress cb) throws Exception {
        SQLiteDatabase db = getWritableDatabase();
        try { db.execSQL("PRAGMA synchronous = OFF"); } catch (Exception ignored) {}
        try { db.execSQL("PRAGMA temp_store = MEMORY"); } catch (Exception ignored) {}
        try { db.execSQL("PRAGMA cache_size = -16000"); } catch (Exception ignored) {}

        if (cb != null) cb.onProgress(0, 0, 0, 4, "Conectando ao servidor do catálogo...");

        HttpURLConnection conn = (HttpURLConnection) new URL(catalogUrl).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(90000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "SurubimTVPro/1.1.2");
        conn.setRequestProperty("Accept-Encoding", "identity");
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new Exception("Servidor respondeu HTTP " + code);
        }

        // Usa SEMPRE o Content-Length real do stream gzip (evita travar em 10% quando size é descomprimido!)
        long httpLen = conn.getContentLengthLong();
        long totalLen = httpLen > 0 ? httpLen : (expectedBytes > 0 ? expectedBytes : 0L);

        // Remove índices antes da carga em massa (5x mais rápido na memória flash da Fire TV!)
        try { db.execSQL("DROP INDEX IF EXISTS idx_type_grp"); } catch (Exception ignored) {}
        try { db.execSQL("DROP INDEX IF EXISTS idx_type_series"); } catch (Exception ignored) {}
        try { db.execSQL("DROP INDEX IF EXISTS idx_name"); } catch (Exception ignored) {}
        db.delete("items", null, null);

        int liveCnt = 0;
        int movieCnt = 0;
        int seriesCnt = 0;
        int totalCnt = 0;
        int scanned = 0;
        Map<String, Boolean> grpBlockedCache = new HashMap<>();
        final long[] bytesRead = {0};
        long lastProgressMs = 0;

        InputStream raw = new BufferedInputStream(conn.getInputStream(), 65536) {
            @Override
            public int read(byte[] b, int off, int len) throws java.io.IOException {
                int r = super.read(b, off, len);
                if (r > 0) bytesRead[0] += r;
                return r;
            }
        };

        SQLiteStatement stmt = db.compileStatement(
                "INSERT INTO items(type,name,url,logo,grp,series_name,season,episode) VALUES(?,?,?,?,?,?,?,?)");

        db.beginTransaction();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(raw, 65536), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                int len = line.length();
                if (len < 6 || line.charAt(0) != '[') continue;
                scanned++;
                if ((scanned & 1023) == 0 && cb != null) {
                    long now = System.currentTimeMillis();
                    if (now - lastProgressMs >= 140) {
                        lastProgressMs = now;
                        int pct;
                        if (totalLen > 0) {
                            pct = (int) Math.min(84, Math.max(6, (bytesRead[0] * 84L) / totalLen));
                        } else {
                            // Estimativa suave caso servidor use transfer-encoding chunked
                            pct = Math.min(82, 8 + (totalCnt / 1800));
                        }
                        String st = (pct < 28) ? "Baixando filmes e lançamentos..."
                                : (pct < 65) ? "Organizando filmes, séries e canais..."
                                : "Finalizando gravação do catálogo...";
                        cb.onProgress(movieCnt, seriesCnt, liveCnt, pct, st);
                    }
                }
                char tc = line.charAt(1);
                if (tc != '0' && tc != '1' && tc != '2') continue;
                try {
                    JSONArray a = new JSONArray(line);
                    int type = a.optInt(0, 1);
                    if (type < 0 || type > 2) continue;
                    String name = (type == 0) ? a.optString(1, "") : stripYear2000(a.optString(1, ""));
                    String url = a.optString(2, "");
                    if (name.isEmpty() || url.isEmpty()) continue;
                    String logo = a.optString(3, "");
                    String grp = a.optString(4, "Geral");
                    if (grp.isEmpty()) grp = "Geral";
                    String sName = a.optString(5, "");
                    if (type == 2 && sName.isEmpty()) sName = name;
                    Boolean gb = grpBlockedCache.get(grp);
                    if (gb == null) {
                        gb = ContentFilter.isGroupBlocked(grp);
                        grpBlockedCache.put(grp, gb);
                    }
                    if (gb || ContentFilter.isItemTextBlocked(name, sName)) continue;
                    int season = a.optInt(6, 0);
                    int episode = a.optInt(7, 0);

                    stmt.clearBindings();
                    stmt.bindLong(1, type);
                    stmt.bindString(2, name);
                    stmt.bindString(3, url);
                    stmt.bindString(4, logo);
                    stmt.bindString(5, grp);
                    stmt.bindString(6, sName);
                    stmt.bindLong(7, season);
                    stmt.bindLong(8, episode);
                    stmt.executeInsert();

                    if (type == 0) liveCnt++;
                    else if (type == 1) movieCnt++;
                    else seriesCnt++;
                    totalCnt++;

                    if (totalCnt % 10000 == 0) {
                        db.setTransactionSuccessful();
                        db.endTransaction();
                        db.beginTransaction();
                    }
                } catch (Exception ignored) {}
            }
            db.setTransactionSuccessful();
        } finally {
            if (db.inTransaction()) db.endTransaction();
            stmt.close();
            conn.disconnect();
            // Recria índices em bloco único (muito mais rápido e compacto!)
            if (cb != null) cb.onProgress(movieCnt, seriesCnt, liveCnt, 88, "Otimizando busca instantânea...");
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_type_grp ON items(type, grp)"); } catch (Exception ignored) {}
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_type_series ON items(type, series_name)"); } catch (Exception ignored) {}
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_name ON items(name)"); } catch (Exception ignored) {}
            try { db.execSQL("PRAGMA synchronous = NORMAL"); } catch (Exception ignored) {}
        }

        invalidateGroupsCache();
        if (cb != null) cb.onProgress(movieCnt, seriesCnt, liveCnt, 94, "Indexando temporadas e episódios das séries...");
        rebuildSeriesIndex(db);
        if (cb != null) cb.onProgress(movieCnt, seriesCnt, liveCnt, 100, "Biblioteca completa organizada!");
        return new int[]{ liveCnt, movieCnt, seriesCnt };
    }

    public int countByType(int type) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM items WHERE type=?", new String[]{String.valueOf(type)})) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public int totalItems() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM items", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    public void clearItemsOnly() {
        invalidateGroupsCache();
        SQLiteDatabase db = getWritableDatabase();
        db.execSQL("DELETE FROM items");
        createSeriesIndexTable(db);
        db.execSQL("DELETE FROM series_index");
    }

    private final Map<Integer, List<String>> groupsMemCache = new HashMap<>();

    public synchronized void invalidateGroupsCache() {
        groupsMemCache.clear();
        seriesIndexReady = false;
    }

    public void warmGroupsCacheAsync() {
        AppExecutors.io(() -> {
            try {
                getGroups(1);
                getGroups(2);
                getGroups(0);
            } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        });
    }

    public List<String> getGroups(int type) {
        synchronized (this) {
            List<String> cached = groupsMemCache.get(type);
            if (cached != null) return new ArrayList<>(cached);
        }
        List<String> out = new ArrayList<>();
        out.add("Todos");
        if (type == 2) {
            ensureSeriesIndex();
            try (Cursor c = getReadableDatabase().rawQuery("SELECT DISTINCT grp FROM series_index ORDER BY grp COLLATE NOCASE", null)) {
                while (c.moveToNext()) {
                    String g = c.getString(0);
                    if (g != null && !g.isEmpty()) out.add(g);
                }
            }
            synchronized (this) { groupsMemCache.put(type, new ArrayList<>(out)); }
            return out;
        }
        String sql = "SELECT DISTINCT grp FROM items WHERE type=? ORDER BY grp COLLATE NOCASE";
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(type)})) {
            while (c.moveToNext()) {
                String g = c.getString(0);
                if (g != null && !g.isEmpty()) out.add(g);
            }
        }
        synchronized (this) { groupsMemCache.put(type, new ArrayList<>(out)); }
        return out;
    }

    public List<Item> queryPage(int type, String group, int limit, int offset) {
        List<Item> out = new ArrayList<>();
        boolean all = (group == null || group.isEmpty() || "Todos".equals(group));
        String sql;
        String[] args;
        if (type == 2) {
            ensureSeriesIndex();
            if (all) {
                sql = "SELECT 0, 2, series_name, sample_url, logo, grp, series_name, 0, 0 " +
                      "FROM series_index ORDER BY series_name COLLATE NOCASE LIMIT ? OFFSET ?";
                args = new String[]{String.valueOf(limit), String.valueOf(offset)};
            } else {
                sql = "SELECT 0, 2, series_name, sample_url, logo, grp, series_name, 0, 0 " +
                      "FROM series_index WHERE grp=? ORDER BY series_name COLLATE NOCASE LIMIT ? OFFSET ?";
                args = new String[]{group, String.valueOf(limit), String.valueOf(offset)};
            }
        } else {
            if (all) {
                sql = "SELECT id, type, name, url, logo, grp, series_name, season, episode " +
                      "FROM items WHERE type=? ORDER BY id LIMIT ? OFFSET ?";
                args = new String[]{String.valueOf(type), String.valueOf(limit), String.valueOf(offset)};
            } else {
                sql = "SELECT id, type, name, url, logo, grp, series_name, season, episode " +
                      "FROM items WHERE type=? AND grp=? ORDER BY id LIMIT ? OFFSET ?";
                args = new String[]{String.valueOf(type), group, String.valueOf(limit), String.valueOf(offset)};
            }
        }
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(fromCursor(c));
        }
        return out;
    }

    public List<Item> searchByType(int type, String query, int limit) {
        List<Item> out = new ArrayList<>();
        String q = "%" + query.trim() + "%";
        String sql;
        String[] args;
        if (type == 2) {
            ensureSeriesIndex();
            sql = "SELECT 0, 2, series_name, sample_url, logo, grp, series_name, 0, 0 " +
                  "FROM series_index WHERE series_name LIKE ? ORDER BY series_name COLLATE NOCASE LIMIT ?";
            args = new String[]{q, String.valueOf(limit)};
        } else {
            sql = "SELECT id, type, name, url, logo, grp, series_name, season, episode " +
                  "FROM items WHERE type=? AND name LIKE ? ORDER BY name COLLATE NOCASE LIMIT ?";
            args = new String[]{String.valueOf(type), q, String.valueOf(limit)};
        }
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(fromCursor(c));
        }
        return out;
    }

    public List<Item> getContinueWatching(int limit) {
        List<Item> out = new ArrayList<>();
        // Consolida séries em 1 único card, mantendo SEMPRE o episódio mais avançado
        int fetchCap = Math.max(limit * 6, 48);
        String sql = "SELECT i.id, i.type, i.name, i.url, i.logo, i.grp, i.series_name, i.season, i.episode " +
                "FROM progress p INNER JOIN items i ON i.url = p.url " +
                "WHERE p.pos_ms >= 5000 AND (p.dur_ms = 0 OR p.pos_ms < p.dur_ms - 30000) " +
                "GROUP BY i.url ORDER BY p.updated_at DESC LIMIT ?";
        Map<String, Integer> seriesIdx = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{String.valueOf(fetchCap)})) {
            while (c.moveToNext()) {
                Item it = fromCursor(c);
                if (it.type == 2 && it.seriesName != null && !it.seriesName.trim().isEmpty()) {
                    String sKey = it.seriesName.trim().toLowerCase(Locale.ROOT);
                    Integer existingPos = seriesIdx.get(sKey);
                    if (existingPos == null) {
                        if (out.size() < limit) {
                            seriesIdx.put(sKey, out.size());
                            out.add(it);
                        }
                    } else {
                        Item cur = out.get(existingPos);
                        boolean moreAdvanced = (it.season > cur.season)
                                || (it.season == cur.season && it.episode > cur.episode);
                        if (moreAdvanced) {
                            out.set(existingPos, it);
                        }
                    }
                } else {
                    if (out.size() < limit) {
                        out.add(it);
                    }
                }
            }
        }
        return out;
    }

    public List<Item> getEpisodes(String seriesName) {
        List<Item> out = new ArrayList<>();
        String sql = "SELECT id, type, name, url, logo, grp, series_name, season, episode " +
                "FROM items WHERE type=2 AND series_name=? ORDER BY season, episode, id";
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{seriesName})) {
            while (c.moveToNext()) out.add(fromCursor(c));
        }
        return out;
    }

    public List<Item> getChannelsInGroup(String grp, int limit) {
        List<Item> out = new ArrayList<>();
        boolean all = (grp == null || grp.isEmpty() || "Todos".equals(grp));
        String sql = all
                ? "SELECT id, type, name, url, logo, grp, series_name, season, episode FROM items WHERE type=0 ORDER BY id LIMIT ?"
                : "SELECT id, type, name, url, logo, grp, series_name, season, episode FROM items WHERE type=0 AND grp=? ORDER BY id LIMIT ?";
        String[] args = all ? new String[]{String.valueOf(limit)} : new String[]{grp, String.valueOf(limit)};
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(fromCursor(c));
        }
        return out;
    }

    public boolean isFavorite(Item it) {
        String key = favKey(it);
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM favorites WHERE item_key=?", new String[]{key})) {
            return c.moveToFirst();
        }
    }

    public boolean toggleFavorite(Item it) {
        SQLiteDatabase db = getWritableDatabase();
        String key = favKey(it);
        if (isFavorite(it)) {
            db.delete("favorites", "item_key=?", new String[]{key});
            return false;
        }
        ContentValues cv = new ContentValues();
        cv.put("item_key", key);
        cv.put("type", it.type);
        cv.put("name", it.type == 2 ? it.seriesName : it.name);
        cv.put("url", it.url);
        cv.put("logo", it.logo);
        cv.put("grp", it.grp);
        cv.put("added_at", System.currentTimeMillis());
        db.insertWithOnConflict("favorites", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    public List<Item> getFavoritesByType(int type) {
        List<Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT type, name, url, logo, grp FROM favorites WHERE type=? ORDER BY added_at DESC",
                new String[]{String.valueOf(type)})) {
            while (c.moveToNext()) {
                Item it = new Item();
                it.type = c.getInt(0);
                it.name = c.getString(1);
                it.url = c.getString(2);
                it.logo = c.getString(3);
                it.grp = c.getString(4);
                it.seriesName = it.type == 2 ? it.name : "";
                out.add(it);
            }
        }
        return out;
    }

    public List<Item> getContinueByType(int type, int limit) {
        List<Item> out = new ArrayList<>();
        String sql;
        String[] args;
        if (type == 2) {
            // 1 único card por série (não listar episódios soltos em Continuar assistindo!)
            sql = "SELECT 0, 2, i.series_name, MIN(i.url), MAX(i.logo), MIN(i.grp), i.series_name, 0, 0 " +
                  "FROM progress p INNER JOIN items i ON i.url = p.url " +
                  "WHERE i.type=2 AND i.series_name<>'' AND p.pos_ms >= 5000 AND (p.dur_ms = 0 OR p.pos_ms < p.dur_ms - 30000) " +
                  "GROUP BY i.series_name ORDER BY MAX(p.updated_at) DESC LIMIT ?";
            args = new String[]{String.valueOf(limit)};
        } else {
            sql = "SELECT i.id, i.type, i.name, i.url, i.logo, i.grp, i.series_name, i.season, i.episode " +
                  "FROM progress p INNER JOIN items i ON i.url = p.url " +
                  "WHERE i.type=? AND p.pos_ms >= 5000 AND (p.dur_ms = 0 OR p.pos_ms < p.dur_ms - 30000) " +
                  "GROUP BY i.url ORDER BY p.updated_at DESC LIMIT ?";
            args = new String[]{String.valueOf(type), String.valueOf(limit)};
        }
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) out.add(fromCursor(c));
        }
        return out;
    }

    public String getLastWatchedEpisodeUrl(String seriesName) {
        if (seriesName == null || seriesName.isEmpty()) return "";
        try {
            String sql = "SELECT p.url FROM progress p INNER JOIN items i ON i.url = p.url " +
                    "WHERE i.type=2 AND i.series_name=? AND p.pos_ms >= 5000 " +
                    "ORDER BY p.updated_at DESC LIMIT 1";
            try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{seriesName})) {
                if (c.moveToFirst()) return c.getString(0);
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return "";
    }

    public List<Item> getFavorites() {
        List<Item> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT type, name, url, logo, grp FROM favorites ORDER BY added_at DESC", null)) {
            while (c.moveToNext()) {
                Item it = new Item();
                it.type = c.getInt(0);
                it.name = c.getString(1);
                it.url = c.getString(2);
                it.logo = c.getString(3);
                it.grp = c.getString(4);
                it.seriesName = it.type == 2 ? it.name : "";
                out.add(it);
            }
        }
        return out;
    }

    public void saveProgress(String url, long posMs, long durMs) {
        if (url == null || url.isEmpty()) return;
        // Limpeza inteligente: >= 92% concluído remove automaticamente do "Continuar assistindo"
        if (durMs > 60000L && posMs >= (durMs * 92L) / 100L) {
            clearProgress(url);
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("url", url);
        cv.put("pos_ms", posMs);
        cv.put("dur_ms", durMs);
        cv.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void clearProgressForSeries(String seriesName, String fallbackUrl) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            if (seriesName != null && !seriesName.trim().isEmpty()) {
                db.execSQL("DELETE FROM progress WHERE url IN (SELECT url FROM items WHERE type=2 AND series_name=?)",
                        new String[]{seriesName.trim()});
            }
            if (fallbackUrl != null && !fallbackUrl.isEmpty()) {
                db.delete("progress", "url=?", new String[]{fallbackUrl});
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
    }

    public void clearProgress(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            getWritableDatabase().delete("progress", "url=?", new String[]{url});
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
    }

    public long getProgress(String url) {
        if (url == null || url.isEmpty()) return 0;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT pos_ms, dur_ms FROM progress WHERE url=?", new String[]{url})) {
            if (c.moveToFirst()) {
                long pos = c.getLong(0), dur = c.getLong(1);
                if (dur > 0 && pos > dur - 30000) return 0;
                return pos;
            }
        }
        return 0;
    }

    public void clearAll() {
        invalidateGroupsCache();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("DELETE FROM items");
            try { db.execSQL("DELETE FROM series_index"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            try { db.execSQL("DELETE FROM favorites"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            try { db.execSQL("DELETE FROM live_recent"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            try { db.execSQL("DELETE FROM progress"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        try (Cursor c = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null)) {
            c.moveToFirst();
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
    }

    public void clearAllAsync(final Runnable onDone) {
        AppExecutors.io(() -> {
            try { clearAll(); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            if (onDone != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onDone);
            }
        });
    }

    private String favKey(Item it) {
        return it.type == 2 ? ("S:" + it.seriesName) : ("U:" + it.url);
    }


    private static final Pattern TAG_BRACKET_RE = Pattern.compile("(?i)\\s*\\[(?:cinema|4k|uhd|fhd|hd|sd|cam|ts|hdcam|dub|dublado|leg|legendado|dual|nacional|l)\\]\\s*");
    private static final Pattern YEAR_BRACKET_RE = Pattern.compile("\\s*[\\(\\[\\{\"'\u00ab]\\s*20[0-3]\\d\\s*[\\)\\]\\}\"'\u00bb]\\s*");
    private static final Pattern YEAR_SLASH_RE   = Pattern.compile("\\s*/\\s*20[0-3]\\d\\s*/?\\s*");
    private static final Pattern YEAR_TAIL_SEP   = Pattern.compile("\\s*[-\\u2013\\u2014|\\u2022\\u00b7]\\s*20[0-3]\\d\\s*$");
    private static final Pattern YEAR_TAIL_SP    = Pattern.compile("\\s+20[0-3]\\d\\s*$");
    private static final Pattern TRAIL_SEP_RE    = Pattern.compile("\\s*[-\\u2013\\u2014/|\\u2022\\u00b7]+\\s*$");
    private static final Pattern MULTI_SP_RE     = Pattern.compile("\\s{2,}");

    public static String stripYear2000(String raw) {
        if (raw == null) return "";
        String orig = raw.trim();
        if (orig.isEmpty()) return "";
        String s = TAG_BRACKET_RE.matcher(orig).replaceAll(" ");
        s = YEAR_BRACKET_RE.matcher(s).replaceAll(" ");
        s = YEAR_SLASH_RE.matcher(s).replaceAll(" ");
        s = YEAR_TAIL_SEP.matcher(s).replaceAll("");
        s = YEAR_TAIL_SP.matcher(s).replaceAll("");
        s = TRAIL_SEP_RE.matcher(s).replaceAll("");
        s = MULTI_SP_RE.matcher(s).replaceAll(" ").trim();
        return s.isEmpty() ? orig : s;
    }

    private Item fromCursor(Cursor c) {
        Item it = new Item();
        it.id = c.getLong(0);
        it.type = c.getInt(1);
        String _rawName = c.getString(2);
        it.name = (it.type == 0) ? _rawName : stripYear2000(_rawName);
        it.url = c.getString(3);
        it.logo = c.getString(4);
        it.grp = c.getString(5);
        it.seriesName = c.getString(6);
        it.season = c.getInt(7);
        it.episode = c.getInt(8);
        return it;
    }

    public void recordLiveRecent(String url, String name, String logo, String grp) {
        if (url == null || url.isEmpty() || name == null || name.isEmpty()) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            createSeriesIndexTable(db);
            ContentValues cv = new ContentValues();
            cv.put("url", url);
            cv.put("name", name);
            cv.put("logo", logo != null ? logo : "");
            cv.put("grp", grp != null ? grp : "Canais");
            cv.put("watched_at", System.currentTimeMillis());
            db.insertWithOnConflict("live_recent", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            db.execSQL("DELETE FROM live_recent WHERE url NOT IN (SELECT url FROM live_recent ORDER BY watched_at DESC LIMIT 20)");
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
    }

    public List<Item> getLiveRecent(int limit) {
        List<Item> out = new ArrayList<>();
        try {
            SQLiteDatabase db = getWritableDatabase();
            createSeriesIndexTable(db);
            try (Cursor c = db.rawQuery(
                    "SELECT 0, 0, name, url, logo, grp, '', 0, 0 FROM live_recent ORDER BY watched_at DESC LIMIT ?",
                    new String[]{String.valueOf(limit)})) {
                while (c.moveToNext()) out.add(fromCursor(c));
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return out;
    }


    public static class TmdbEntry {
        public String poster;
        public String backdrop;
        public String overview;
        public String year;
        public String rating;
        public String castText;
        public String runtime;
    }

    public TmdbEntry getTmdbCache(String cacheKey) {
        if (cacheKey == null || cacheKey.isEmpty()) return null;
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery(
                    "SELECT poster, backdrop, overview, year, rating, cast_text, runtime FROM tmdb_cache WHERE cache_key=?",
                    new String[]{cacheKey})) {
                if (c.moveToFirst()) {
                    TmdbEntry e = new TmdbEntry();
                    e.poster = c.getString(0);
                    e.backdrop = c.getString(1);
                    e.overview = c.getString(2);
                    e.year = c.getString(3);
                    e.rating = c.getString(4);
                    e.castText = c.getString(5);
                    e.runtime = c.getString(6);
                    return e;
                }
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return null;
    }

    public void saveTmdbCache(String cacheKey, TmdbEntry e) {
        if (cacheKey == null || cacheKey.isEmpty() || e == null) return;
        try {
            SQLiteDatabase db = getWritableDatabase();
            createSeriesIndexTable(db);
            ContentValues cv = new ContentValues();
            cv.put("cache_key", cacheKey);
            cv.put("poster", e.poster != null ? e.poster : "");
            cv.put("backdrop", e.backdrop != null ? e.backdrop : "");
            cv.put("overview", e.overview != null ? e.overview : "");
            cv.put("year", e.year != null ? e.year : "");
            cv.put("rating", e.rating != null ? e.rating : "");
            cv.put("cast_text", e.castText != null ? e.castText : "");
            cv.put("runtime", e.runtime != null ? e.runtime : "");
            cv.put("updated_at", System.currentTimeMillis());
            db.insertWithOnConflict("tmdb_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
    }

    public Map<String, Long> getProgressMapForSeries(String seriesName) {
        Map<String, Long> map = new HashMap<>();
        if (seriesName == null || seriesName.isEmpty()) return map;
        try {
            String sql = "SELECT p.url, p.pos_ms FROM progress p INNER JOIN items i ON i.url = p.url WHERE i.type=2 AND i.series_name=?";
            try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{seriesName})) {
                while (c.moveToNext()) {
                    map.put(c.getString(0), c.getLong(1));
                }
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return map;
    }


    public JSONObject exportSyncJson() {
        JSONObject out = new JSONObject();
        JSONArray favs = new JSONArray();
        JSONArray progs = new JSONArray();
        try {
            SQLiteDatabase db = getReadableDatabase();
            try (Cursor c = db.rawQuery("SELECT item_key,type,name,url,logo,grp,added_at FROM favorites ORDER BY added_at DESC LIMIT 60", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("k", c.getString(0));
                    o.put("t", c.getInt(1));
                    o.put("n", c.getString(2));
                    o.put("u", c.getString(3));
                    o.put("l", c.getString(4));
                    o.put("g", c.getString(5));
                    o.put("at", c.getLong(6));
                    favs.put(o);
                }
            }
            try (Cursor c = db.rawQuery("SELECT url,pos_ms,dur_ms,updated_at FROM progress WHERE pos_ms>=5000 ORDER BY updated_at DESC LIMIT 30", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("u", c.getString(0));
                    o.put("pos", c.getLong(1));
                    o.put("dur", c.getLong(2));
                    o.put("at", c.getLong(3));
                    progs.put(o);
                }
            }
            out.put("favorites", favs);
            out.put("progress", progs);
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return out;
    }

    public JSONArray exportLiveRecentJson() {
        JSONArray arr = new JSONArray();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT url, name, logo, grp, watched_at FROM live_recent ORDER BY watched_at DESC LIMIT 20", null)) {
            while (c.moveToNext()) {
                JSONObject o = new JSONObject();
                o.put("u", c.getString(0));
                o.put("n", c.getString(1));
                o.put("l", c.getString(2));
                o.put("g", c.getString(3));
                o.put("at", c.getLong(4));
                arr.put(o);
            }
        } catch (Exception ignored) {}
        return arr;
    }

    public void replaceLiveRecentJson(JSONArray arr) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("live_recent", null, null);
            if (arr != null) {
                for (int i = 0; i < arr.length() && i < 20; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String u = o.optString("u", "");
                    if (u.isEmpty()) continue;
                    ContentValues cv = new ContentValues();
                    cv.put("url", u);
                    cv.put("name", o.optString("n", ""));
                    cv.put("logo", o.optString("l", ""));
                    cv.put("grp", o.optString("g", ""));
                    cv.put("watched_at", o.optLong("at", System.currentTimeMillis()));
                    db.insertWithOnConflict("live_recent", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void replaceSyncJson(JSONObject st) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete("favorites", null, null);
            db.delete("progress", null, null);
            db.delete("live_recent", null, null);
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        if (st != null) importSyncJson(st);
    }

    public boolean importSyncJson(JSONObject state) {
        if (state == null) return false;
        boolean changed = false;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            JSONArray favs = state.optJSONArray("favorites");
            if (favs != null && favs.length() > 0) {
                for (int i = 0; i < favs.length(); i++) {
                    JSONObject o = favs.optJSONObject(i);
                    if (o == null) continue;
                    String k = o.optString("k", "");
                    String n = o.optString("n", "");
                    if (k.isEmpty() || n.isEmpty()) continue;
                    ContentValues cv = new ContentValues();
                    cv.put("item_key", k);
                    cv.put("type", o.optInt("t", 1));
                    cv.put("name", n);
                    cv.put("url", o.optString("u", ""));
                    cv.put("logo", o.optString("l", ""));
                    cv.put("grp", o.optString("g", ""));
                    cv.put("added_at", o.optLong("at", System.currentTimeMillis()));
                    db.insertWithOnConflict("favorites", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                    changed = true;
                }
            }
            JSONArray progs = state.optJSONArray("progress");
            long cloudTs = state.optLong("ts", 0);
            if (progs != null) {
                java.util.HashSet<String> remoteUrls = new java.util.HashSet<>();
                for (int i = 0; i < progs.length(); i++) {
                    JSONObject o = progs.optJSONObject(i);
                    if (o == null) continue;
                    String u = o.optString("u", "");
                    long pos = o.optLong("pos", 0);
                    long dur = o.optLong("dur", 0);
                    long at = o.optLong("at", 0);
                    if (u.isEmpty() || pos < 5000) continue;
                    if (dur > 0 && pos >= (long) (dur * 0.92)) continue;
                    remoteUrls.add(u);
                    long localAt = 0;
                    try (Cursor c = db.rawQuery("SELECT updated_at FROM progress WHERE url=? LIMIT 1", new String[]{u})) {
                        if (c.moveToFirst()) localAt = c.getLong(0);
                    }
                    if (at > localAt) {
                        ContentValues cv = new ContentValues();
                        cv.put("url", u);
                        cv.put("pos_ms", pos);
                        cv.put("dur_ms", dur);
                        cv.put("updated_at", at);
                        db.insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                        changed = true;
                    }
                }
                if (cloudTs > 0) {
                    java.util.ArrayList<String> stale = new java.util.ArrayList<>();
                    try (Cursor c = db.rawQuery("SELECT url, updated_at FROM progress", null)) {
                        while (c.moveToNext()) {
                            String lu = c.getString(0);
                            long lat = c.getLong(1);
                            if (!remoteUrls.contains(lu) && lat < cloudTs && (System.currentTimeMillis() - lat) > 300_000L) stale.add(lu);
                        }
                    }
                    for (String su : stale) {
                        db.delete("progress", "url=?", new String[]{su});
                        changed = true;
                    }
                }
            }
            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            db.endTransaction();
        }
        return changed;
    }

    /**
     * Limpeza silenciosa única para bancos já importados antes da atualização,
     * removendo legendados e adultos sem exigir novo download do catálogo.
     */
    public boolean purgeBlockedContentOnce(Context ctx) {
        if (ctx == null) return false;
        if (ApiClient.prefs(ctx).getInt("catalog_clean_ver", 0) >= 2) return false;
        SQLiteDatabase db = getWritableDatabase();
        Map<String, Boolean> grpCache = new HashMap<>();
        List<Long> toDelete = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT id, name, grp, series_name FROM items", null)) {
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String name = c.getString(1);
                String grp = c.getString(2);
                String sName = c.getString(3);
                Boolean gb = grpCache.get(grp);
                if (gb == null) {
                    gb = ContentFilter.isGroupBlocked(grp);
                    grpCache.put(grp, gb);
                }
                if (gb || ContentFilter.isItemTextBlocked(name, sName)) {
                    toDelete.add(id);
                }
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }

        if (!toDelete.isEmpty()) {
            db.beginTransactionNonExclusive();
            try {
                SQLiteStatement del = db.compileStatement("DELETE FROM items WHERE id=?");
                for (long id : toDelete) {
                    del.bindLong(1, id);
                    del.executeUpdateDelete();
                }
                del.close();
                db.setTransactionSuccessful();
            } catch (Exception ignored) {
            } finally {
                db.endTransaction();
            }
            try { rebuildSeriesIndex(db); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        }
        ApiClient.prefs(ctx).edit().putInt("catalog_clean_ver", 2).apply();
        return !toDelete.isEmpty();
    }

    // ==================== BUSCA INTELIGENTE (AUXILIARES LEVES) ====================
    public List<Object[]> loadSearchIndexRows(int type) {
        List<Object[]> out = new ArrayList<>();
        String sql;
        String[] args;
        if (type == 2) {
            ensureSeriesIndex();
            sql = "SELECT 0, series_name FROM series_index";
            args = null;
        } else {
            sql = "SELECT id, name FROM items WHERE type=? LIMIT 25000";
            args = new String[]{String.valueOf(type)};
        }
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                String n = c.getString(1);
                if (n != null && !n.isEmpty()) {
                    out.add(new Object[]{c.getLong(0), n});
                }
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return out;
    }

    public List<Item> fetchItemsByIds(int type, List<Long> ids) {
        List<Item> out = new ArrayList<>();
        if (ids == null || ids.isEmpty()) return out;
        StringBuilder sb = new StringBuilder();
        String[] args = new String[ids.size() + 1];
        args[0] = String.valueOf(type);
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('?');
            args[i + 1] = String.valueOf(ids.get(i));
        }
        String sql = "SELECT id, type, name, url, logo, grp, series_name, season, episode " +
                "FROM items WHERE type=? AND id IN (" + sb + ")";
        java.util.Map<Long, Item> byId = new java.util.HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                Item it = fromCursor(c);
                byId.put(it.id, it);
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        for (Long id : ids) {
            Item it = byId.get(id);
            if (it != null) out.add(it);
        }
        return out;
    }

    public List<Item> fetchSeriesByNames(List<String> names) {
        List<Item> out = new ArrayList<>();
        if (names == null || names.isEmpty()) return out;
        ensureSeriesIndex();
        StringBuilder sb = new StringBuilder();
        String[] args = new String[names.size()];
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('?');
            args[i] = names.get(i);
        }
        String sql = "SELECT 0, 2, series_name, sample_url, logo, grp, series_name, 0, 0 " +
                "FROM series_index WHERE series_name IN (" + sb + ")";
        java.util.Map<String, Item> byName = new java.util.HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                Item it = fromCursor(c);
                byName.put(it.seriesName != null ? it.seriesName : it.name, it);
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        for (String n : names) {
            Item it = byName.get(n);
            if (it != null) out.add(it);
        }
        return out;
    }

}
