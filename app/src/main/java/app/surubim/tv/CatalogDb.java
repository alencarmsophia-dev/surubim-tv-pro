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
    private static final int DB_VER = 6;
    private static CatalogDb instance;

    public static class PlaybackPauseException extends RuntimeException {
        public PlaybackPauseException() { super("Playback active"); }
    }

    private static volatile boolean playbackActive = false;
    public static boolean isPlaybackActive() { return playbackActive; }
    public static void setPlaybackActive(boolean active) { playbackActive = active; }

    public static synchronized CatalogDb get(Context ctx) {
        if (instance == null) instance = new CatalogDb(ctx.getApplicationContext());
        return instance;
    }

    private final Context appCtx;
    private volatile boolean seriesIndexReady = false;
    private final java.util.concurrent.atomic.AtomicBoolean episodesImporting = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final Object stageFileLock = new Object();

    private CatalogDb(Context ctx) {
        super(ctx, DB_NAME, null, DB_VER);
        this.appCtx = ctx.getApplicationContext();
        try { setWriteAheadLoggingEnabled(true); } catch (Exception ignored) {}
    }

    private java.io.File getEpisodesStageFile() {
        return new java.io.File(appCtx.getCacheDir(), "catalog_episodes_stage.ndjson.gz");
    }

    private static long fnv64(String s) {
        long h = 0xcbf29ce484222325L;
        if (s == null) return h;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    private static long episodeDedupKey(String sName, int season, int episode, String url) {
        if (sName != null && !sName.isEmpty() && season > 0 && episode > 0) {
            long h = fnv64(sName.toLowerCase(Locale.ROOT));
            h ^= ((long) season * 0x9e3779b97f4a7c15L);
            h ^= ((long) episode * 0xbf58476d1ce4e5b9L);
            return h;
        }
        return fnv64(url);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        try { db.enableWriteAheadLogging(); } catch (Throwable ignored) {}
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
        db.execSQL("CREATE INDEX idx_type_grp ON items(type, grp) WHERE type IN (0, 1)");
        db.execSQL("CREATE INDEX idx_type_series ON items(series_name) WHERE type = 2");
        db.execSQL("CREATE INDEX idx_name ON items(name) WHERE type IN (0, 1)");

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
                "updated_at INTEGER," +
                "completed INTEGER DEFAULT 0," +
                "item_type INTEGER DEFAULT 0," +
                "title TEXT," +
                "series_name TEXT," +
                "season INTEGER DEFAULT 0," +
                "episode INTEGER DEFAULT 0," +
                "logo TEXT," +
                "grp TEXT)");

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

    private void ensureProgressMetaColumns(SQLiteDatabase db) {
        String[] cols = new String[]{
                "ALTER TABLE progress ADD COLUMN completed INTEGER DEFAULT 0",
                "ALTER TABLE progress ADD COLUMN item_type INTEGER DEFAULT 0",
                "ALTER TABLE progress ADD COLUMN title TEXT",
                "ALTER TABLE progress ADD COLUMN series_name TEXT",
                "ALTER TABLE progress ADD COLUMN season INTEGER DEFAULT 0",
                "ALTER TABLE progress ADD COLUMN episode INTEGER DEFAULT 0",
                "ALTER TABLE progress ADD COLUMN logo TEXT",
                "ALTER TABLE progress ADD COLUMN grp TEXT"
        };
        for (String sql : cols) {
            try { db.execSQL(sql); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        createSeriesIndexTable(db);
        try { db.execSQL("ALTER TABLE tmdb_cache ADD COLUMN cast_text TEXT"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        try { db.execSQL("ALTER TABLE tmdb_cache ADD COLUMN runtime TEXT"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        ensureProgressMetaColumns(db);
    }

    public static class ProgressEntry {
        public String url = "";
        public long posMs = 0L;
        public long durMs = 0L;
        public boolean completed = false;
        public long updatedAt = 0L;
        public int season = 0;
        public int episode = 0;
    }

    /** Regra unificada de conclusão: filmes (>=60m) últimos 3 min ou >=97%; episódios (<60m) últimos 90s ou >=93%. */
    public static boolean isCompletedProgress(long posMs, long durMs) {
        if (durMs <= 60000L || posMs <= 0L) return false;
        if (durMs >= 3600_000L) {
            return posMs >= (durMs - 180_000L) || posMs >= (durMs * 97L) / 100L;
        }
        return posMs >= (durMs - 90_000L) || posMs >= (durMs * 93L) / 100L;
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
        try { db.execSQL(AppExecutors.isLowMemoryDevice() ? "PRAGMA temp_store = DEFAULT" : "PRAGMA temp_store = MEMORY"); } catch (Exception ignored) {}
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
            try { db.execSQL("PRAGMA synchronous = NORMAL"); try { db.execSQL("PRAGMA cache_size = -2000"); db.execSQL("PRAGMA shrink_memory"); } catch (Exception ignored2) {} } catch (Exception ignored) {}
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
    /**
     * Parser ultraleve sem alocação de JSONArray para linhas [type,"name","url","logo","grp","series_name",season,episode].
     * Reduz drasticamente o GC e acelera em 2x a 4x a carga de 150.000+ episódios na Fire TV.
     */
    private static boolean parseCatalogLineFast(String line, String[] outStr, int[] outInt) {
        int len = line.length();
        int i = 0;
        while (i < len && line.charAt(i) != '[') i++;
        if (i >= len) return false;
        i++; // pula '['

        // Campo 0: type (int)
        int[] next = { i };
        int type = readJsonInt(line, next, -1);
        if (type < 0 || type > 2) return false;
        outInt[0] = type;

        // Campos 1..5: name, url, logo, grp, series_name (strings)
        StringBuilder sb = new StringBuilder(64);
        for (int f = 0; f < 5; f++) {
            String s = readJsonString(line, next, sb);
            if (s == null) return false;
            outStr[f] = s;
        }

        // Campos 6..7: season, episode (ints opcionais)
        outInt[1] = readJsonInt(line, next, 0);
        outInt[2] = readJsonInt(line, next, 0);
        return true;
    }

    private static int readJsonInt(String s, int[] pos, int defVal) {
        int len = s.length();
        int i = pos[0];
        while (i < len) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == '\t') { i++; continue; }
            break;
        }
        if (i >= len || s.charAt(i) == ']') { pos[0] = i; return defVal; }
        boolean neg = false;
        if (s.charAt(i) == '-') { neg = true; i++; }
        int val = 0;
        boolean any = false;
        while (i < len) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                val = val * 10 + (c - '0');
                any = true;
                i++;
            } else {
                break;
            }
        }
        pos[0] = i;
        return any ? (neg ? -val : val) : defVal;
    }

    private static String readJsonString(String s, int[] pos, StringBuilder sb) {
        int len = s.length();
        int i = pos[0];
        while (i < len) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == '\t') { i++; continue; }
            break;
        }
        if (i >= len) return null;
        if (s.charAt(i) == 'n' && i + 3 < len && s.startsWith("null", i)) {
            pos[0] = i + 4;
            return "";
        }
        if (s.charAt(i) != '"') return null;
        i++; // pula '"'
        sb.setLength(0);
        while (i < len) {
            char c = s.charAt(i++);
            if (c == '"') {
                pos[0] = i;
                return sb.toString();
            }
            if (c == '\\' && i < len) {
                char e = s.charAt(i++);
                if (e == '"' || e == '\\' || e == '/') sb.append(e);
                else if (e == 'n') sb.append('\n');
                else if (e == 'r') sb.append('\r');
                else if (e == 't') sb.append('\t');
                else if (e == 'u' && i + 3 < len) {
                    try {
                        int code = Integer.parseInt(s.substring(i, i + 4), 16);
                        sb.append((char) code);
                        i += 4;
                    } catch (Exception ignored) {}
                } else {
                    sb.append(e);
                }
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    /**
     * Importação TURBO em PASSAGEM ÚNICA (1º acesso — 2x a 4x mais rápida na Fire TV):
     * - Parser zero-GC + transação contínua + series_index montado em memória durante a leitura (sem GROUP BY lento!)
     */
    public int[] importAllInSinglePass(String catalogUrl, long expectedBytes, SinglePassProgress cb) throws Exception {
        return importStreamIntoTables(catalogUrl, expectedBytes, false, cb);
    }

    /**
     * Atualização 100% INVISÍVEL em segundo plano (shadow tables items_next + series_index_next):
     * - O usuário continua assistindo normalmente sem tela de espera e sem lock de leitura!
     * - Ao concluir, faz troca atômica em <50ms. Se falhar, o catálogo atual permanece 100% intacto.
     */
    public int[] importAllInBackgroundShadow(String catalogUrl, long expectedBytes, SinglePassProgress cb) throws Exception {
        return importStreamIntoTables(catalogUrl, expectedBytes, true, cb);
    }

    private int[] importStreamIntoTables(String catalogUrl, long expectedBytes, boolean shadowMode, SinglePassProgress cb) throws Exception {
        if (!shadowMode) {
            return importFirstLoginTwoPhase(catalogUrl, expectedBytes, cb);
        }
        return importShadowDeduplicated(catalogUrl, expectedBytes, cb);
    }

    /**
     * ESTRATÉGIA 2 FASES (1º ACESSO EM ~5-8 SEGUNDOS):
     * - Fase 1 (imediata): baixa o .gz local, grava Canais + Filmes (deduplicados) e monta a tabela
     *   series_index (~8 mil séries únicas) SEM travar a tela gravando 360 mil episódios!
     * - Fase 2 (invisível em background): importa episódios deduplicados do arquivo local em lotes suaves
     *   e cria o índice parcial só de séries. Se o usuário abrir uma série antes da Fase 2 acabar,
     *   getEpisodes() lê os episódios daquela série direto do arquivo local instantaneamente!
     */
    private int[] importFirstLoginTwoPhase(String catalogUrl, long expectedBytes, SinglePassProgress cb) throws Exception {
        SQLiteDatabase db = getWritableDatabase();
        if (cb != null) cb.onProgress(0, 0, 0, 4, "Conectando ao servidor do catálogo...");

        java.io.File stageFile = getEpisodesStageFile();
        java.io.File tmpFile = new java.io.File(appCtx.getCacheDir(), "catalog_episodes_stage.tmp");

        HttpURLConnection conn = (HttpURLConnection) new URL(catalogUrl).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(90000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "SurubimTVPro/1.5.1");
        conn.setRequestProperty("Accept-Encoding", "identity");
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new Exception("Servidor respondeu HTTP " + code);
        }

        long httpLen = conn.getContentLengthLong();
        long totalLen = httpLen > 0 ? httpLen : (expectedBytes > 0 ? expectedBytes : 0L);
        long downloaded = 0L;
        long lastProgressMs = 0L;

        // FASE 1A: Baixa o arquivo compactado uma única vez para o cache local (5% -> 42%)
        try (InputStream is = new BufferedInputStream(conn.getInputStream(), 65536);
             java.io.FileOutputStream fos = new java.io.FileOutputStream(tmpFile)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) > 0) {
                fos.write(buf, 0, n);
                downloaded += n;
                long now = System.currentTimeMillis();
                if (cb != null && now - lastProgressMs >= 160) {
                    lastProgressMs = now;
                    int pct = totalLen > 0
                            ? (int) Math.min(42, Math.max(6, 5 + (downloaded * 37L) / totalLen))
                            : (int) Math.min(40, 8 + (downloaded / (512L * 1024L)));
                    cb.onProgress(0, 0, 0, pct, "Baixando catálogo compactado...");
                }
            }
            fos.flush();
        } finally {
            conn.disconnect();
        }

        synchronized (stageFileLock) {
            if (stageFile.exists()) stageFile.delete();
            if (!tmpFile.renameTo(stageFile)) {
                throw new Exception("Falha ao preparar arquivo local do catálogo");
            }
        }

        if (cb != null) cb.onProgress(0, 0, 0, 44, "Organizando filmes, canais e séries...");

        try { db.execSQL("PRAGMA synchronous = OFF"); } catch (Exception ignored) {}
        try { db.execSQL(AppExecutors.isLowMemoryDevice() ? "PRAGMA temp_store = DEFAULT" : "PRAGMA temp_store = MEMORY"); } catch (Exception ignored) {}
        try { AppExecutors.trimAllMemoryCaches(); db.execSQL(AppExecutors.isLowMemoryDevice() ? "PRAGMA cache_size = -6000" : "PRAGMA cache_size = -24000"); } catch (Exception ignored) {}
        try { db.execSQL("DROP INDEX IF EXISTS idx_type_grp"); } catch (Exception ignored) {}
        try { db.execSQL("DROP INDEX IF EXISTS idx_type_series"); } catch (Exception ignored) {}
        try { db.execSQL("DROP INDEX IF EXISTS idx_name"); } catch (Exception ignored) {}
        db.delete("items", null, null);

        int liveCnt = 0;
        int movieCnt = 0;
        int scanned = 0;
        Map<String, Boolean> grpBlockedCache = new HashMap<>(256);
        Map<String, String[]> seriesIndexMem = new HashMap<>(8192);
        java.util.HashSet<Long> seenVodUrls = new java.util.HashSet<>(32768);
        final long fileTotal = Math.max(1L, stageFile.length());
        final long[] bytesRead = {0L};

        SQLiteStatement stmt = db.compileStatement(
                "INSERT INTO items(type,name,url,logo,grp,series_name,season,episode) VALUES(?,?,?,?,?,?,?,?)");
        String[] pStr = new String[5];
        int[] pInt = new int[3];
        boolean completed = false;

        InputStream raw = new BufferedInputStream(new java.io.FileInputStream(stageFile), 65536) {
            @Override
            public int read(byte[] b, int off, int len) throws java.io.IOException {
                int r = super.read(b, off, len);
                if (r > 0) bytesRead[0] += r;
                return r;
            }
        };

        db.beginTransaction();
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
                        int pct = (int) Math.min(88, 44 + (bytesRead[0] * 44L) / fileTotal);
                        cb.onProgress(movieCnt, seriesIndexMem.size(), liveCnt, pct, "Preparando filmes, canais e índice de séries...");
                    }
                }
                char tc = line.charAt(1);
                if (tc != '0' && tc != '1' && tc != '2') continue;

                int type;
                String rawName, url, logo, grp, sName;
                if (parseCatalogLineFast(line, pStr, pInt)) {
                    type = pInt[0];
                    rawName = pStr[0];
                    url = pStr[1];
                    logo = pStr[2];
                    grp = pStr[3];
                    sName = pStr[4];
                } else {
                    try {
                        JSONArray a = new JSONArray(line);
                        type = a.optInt(0, 1);
                        if (type < 0 || type > 2) continue;
                        rawName = a.optString(1, "");
                        url = a.optString(2, "");
                        logo = a.optString(3, "");
                        grp = a.optString(4, "Geral");
                        sName = a.optString(5, "");
                    } catch (Exception ignored) {
                        continue;
                    }
                }

                if (url == null || url.isEmpty()) continue;
                if (grp == null || grp.isEmpty()) grp = "Geral";

                Boolean gb = grpBlockedCache.get(grp);
                if (gb == null) {
                    gb = ContentFilter.isGroupBlocked(grp);
                    grpBlockedCache.put(grp, gb);
                }
                if (gb) continue;

                if (type == 2) {
                    // FASE 1: Só cataloga a série única em RAM (zero escrita dos 360k episódios agora!)
                    String sn = (sName != null && !sName.isEmpty()) ? sName : stripYear2000(rawName);
                    if (sn.isEmpty()) continue;
                    String[] ex = seriesIndexMem.get(sn);
                    if (ex == null) {
                        if (ContentFilter.isItemTextBlocked(sn, sn)) continue;
                        seriesIndexMem.put(sn, new String[]{ grp, logo != null ? logo : "", url });
                    } else if ((ex[1] == null || ex[1].isEmpty()) && logo != null && !logo.isEmpty()) {
                        ex[1] = logo;
                    }
                    continue;
                }

                String name = (type == 0) ? rawName : stripYear2000(rawName);
                if (name.isEmpty()) continue;
                if (ContentFilter.isItemTextBlocked(name, sName)) continue;
                if (!seenVodUrls.add(fnv64(url))) continue; // Deduplica filmes/canais repetidos

                stmt.clearBindings();
                stmt.bindLong(1, type);
                stmt.bindString(2, name);
                stmt.bindString(3, url);
                stmt.bindString(4, logo != null ? logo : "");
                stmt.bindString(5, grp);
                stmt.bindString(6, "");
                stmt.bindLong(7, 0);
                stmt.bindLong(8, 0);
                stmt.executeInsert();

                if (type == 0) liveCnt++;
                else movieCnt++;
            }
            db.setTransactionSuccessful();
            completed = true;
        } finally {
            if (db.inTransaction()) db.endTransaction();
            stmt.close();
            try { db.execSQL("PRAGMA synchronous = NORMAL"); try { db.execSQL("PRAGMA cache_size = -2000"); db.execSQL("PRAGMA shrink_memory"); } catch (Exception ignored2) {} } catch (Exception ignored) {}
        }

        if (!completed) throw new Exception("Leitura do catálogo interrompida");

        // Grava series_index direto da RAM (~40ms para ~8.000 séries únicas!)
        if (cb != null) cb.onProgress(movieCnt, seriesIndexMem.size(), liveCnt, 92, "Finalizando catálogo de séries...");
        createSeriesIndexTable(db);
        SQLiteStatement sStmt = db.compileStatement(
                "INSERT OR REPLACE INTO series_index(series_name,grp,logo,sample_url) VALUES(?,?,?,?)");
        db.beginTransaction();
        try {
            db.delete("series_index", null, null);
            for (Map.Entry<String, String[]> me : seriesIndexMem.entrySet()) {
                String[] v = me.getValue();
                sStmt.clearBindings();
                sStmt.bindString(1, me.getKey());
                sStmt.bindString(2, v[0]);
                sStmt.bindString(3, v[1]);
                sStmt.bindString(4, v[2]);
                sStmt.executeInsert();
            }
            db.setTransactionSuccessful();
        } finally {
            if (db.inTransaction()) db.endTransaction();
            sStmt.close();
        }

        // Índices parciais ultraleves apenas para canais/filmes (~0.3s!)
        if (cb != null) cb.onProgress(movieCnt, seriesIndexMem.size(), liveCnt, 97, "Otimizando busca instantânea...");
        try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_type_grp ON items(type, grp) WHERE type IN (0, 1)"); } catch (Exception ignored) {}
        try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_name ON items(name) WHERE type IN (0, 1)"); } catch (Exception ignored) {}

        seriesIndexReady = true;
        invalidateGroupsCache();

        // FASE 2: Dispara gravação silenciosa dos episódios deduplicados em segundo plano (zero bloqueio!)
        startBackgroundEpisodesImportAsync();

        if (cb != null) cb.onProgress(movieCnt, seriesIndexMem.size(), liveCnt, 100, "Biblioteca pronta!");
        return new int[]{ liveCnt, movieCnt, seriesIndexMem.size() };
    }

    /**
     * FASE 2 INVISÍVEL: Lê o arquivo .gz já baixado no cache, deduplica episódios repetidos
     * (mesma série + temporada + episódio) e grava em lotes suaves sem travar a TV.
     */
    public void startBackgroundEpisodesImportAsync() {
        final java.io.File stageFile = getEpisodesStageFile();
        if (!stageFile.exists() || stageFile.length() < 32) return;
        if (!episodesImporting.compareAndSet(false, true)) return;

        Thread t = new Thread(() -> {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); } catch (Throwable ignored) {}
            try {
                importEpisodesFromStageSync(stageFile);
            } catch (Exception e) {
                android.util.Log.w("SurubimTV", "BgEpisodes err: " + e.getMessage());
            } finally {
                episodesImporting.set(false);
            }
        }, "SurubimBgEpisodes");
        t.setDaemon(true);
        t.start();
    }

    private void importEpisodesFromStageSync(java.io.File stageFile) throws Exception {
        if (!stageFile.exists()) return;
        SQLiteDatabase db = getWritableDatabase();
        try { db.execSQL("DROP INDEX IF EXISTS idx_type_series"); } catch (Exception ignored) {}
        db.delete("items", "type=2", null);

        Map<String, Boolean> grpBlockedCache = new HashMap<>(256);
        java.util.HashSet<Long> seenEpKeys = new java.util.HashSet<>(65536);
        String[] pStr = new String[5];
        int[] pInt = new int[3];
        int inserted = 0;

        SQLiteStatement stmt = db.compileStatement(
                "INSERT INTO items(type,name,url,logo,grp,series_name,season,episode) VALUES(?,?,?,?,?,?,?,?)");
        boolean ok = false;
        db.beginTransactionNonExclusive();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(new BufferedInputStream(new java.io.FileInputStream(stageFile), 65536), 65536), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.length() < 6 || line.charAt(0) != '[' || line.charAt(1) != '2') continue;
                String rawName, url, logo, grp, sName;
                int season, episode;
                if (parseCatalogLineFast(line, pStr, pInt)) {
                    if (pInt[0] != 2) continue;
                    rawName = pStr[0];
                    url = pStr[1];
                    logo = pStr[2];
                    grp = pStr[3];
                    sName = pStr[4];
                    season = pInt[1];
                    episode = pInt[2];
                } else {
                    try {
                        JSONArray a = new JSONArray(line);
                        if (a.optInt(0, -1) != 2) continue;
                        rawName = a.optString(1, "");
                        url = a.optString(2, "");
                        logo = a.optString(3, "");
                        grp = a.optString(4, "Geral");
                        sName = a.optString(5, "");
                        season = a.optInt(6, 0);
                        episode = a.optInt(7, 0);
                    } catch (Exception ignored) {
                        continue;
                    }
                }
                if (url == null || url.isEmpty()) continue;
                String name = stripYear2000(rawName);
                if (name.isEmpty()) continue;
                if (grp == null || grp.isEmpty()) grp = "Geral";
                if (sName == null || sName.isEmpty()) sName = name;

                Boolean gb = grpBlockedCache.get(grp);
                if (gb == null) {
                    gb = ContentFilter.isGroupBlocked(grp);
                    grpBlockedCache.put(grp, gb);
                }
                if (gb || ContentFilter.isItemTextBlocked(name, sName)) continue;

                // Deduplica episódios repetidos (mesma série + T + E ou mesma URL)
                long dedupKey = episodeDedupKey(sName, season, episode, url);
                if (!seenEpKeys.add(dedupKey)) continue;

                stmt.clearBindings();
                stmt.bindLong(1, 2);
                stmt.bindString(2, name);
                stmt.bindString(3, url);
                stmt.bindString(4, logo != null ? logo : "");
                stmt.bindString(5, grp);
                stmt.bindString(6, sName);
                stmt.bindLong(7, season);
                stmt.bindLong(8, episode);
                stmt.executeInsert();
                inserted++;

                if (inserted % 3000 == 0) {
                    db.setTransactionSuccessful();
                    db.endTransaction();
                    try { Thread.sleep(10L); } catch (InterruptedException ignored) {}
                    db.beginTransactionNonExclusive();
                }
            }
            db.setTransactionSuccessful();
            ok = true;
        } finally {
            if (db.inTransaction()) db.endTransaction();
            stmt.close();
        }

        if (ok) {
            try { db.execSQL("CREATE INDEX IF NOT EXISTS idx_type_series ON items(series_name) WHERE type = 2"); } catch (Exception ignored) {}
            synchronized (stageFileLock) {
                try { if (stageFile.exists()) stageFile.delete(); } catch (Exception ignored) {}
            }
            android.util.Log.i("SurubimTV", "BgEpisodes concluído: " + inserted + " episódios únicos indexados");
        }
    }

    /**
     * Fallback instantâneo: se o usuário abrir uma série antes da Fase 2 terminar de gravar os episódios
     * no SQLite, lê os episódios daquela série direto do arquivo .gz local em ~1-2s!
     */
    private List<Item> scanEpisodesForSeriesFromStage(String targetSeriesName) {
        List<Item> out = new ArrayList<>();
        java.io.File stageFile = getEpisodesStageFile();
        if (targetSeriesName == null || targetSeriesName.isEmpty() || !stageFile.exists()) return out;
        java.util.HashSet<Long> seen = new java.util.HashSet<>(128);
        String[] pStr = new String[5];
        int[] pInt = new int[3];
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(new BufferedInputStream(new java.io.FileInputStream(stageFile), 65536), 65536), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.length() < 6 || line.charAt(0) != '[' || line.charAt(1) != '2') continue;
                if (!line.contains(targetSeriesName)) continue;
                String rawName, url, logo, grp, sName;
                int season, episode;
                if (parseCatalogLineFast(line, pStr, pInt)) {
                    if (pInt[0] != 2) continue;
                    rawName = pStr[0]; url = pStr[1]; logo = pStr[2]; grp = pStr[3]; sName = pStr[4];
                    season = pInt[1]; episode = pInt[2];
                } else {
                    try {
                        JSONArray a = new JSONArray(line);
                        if (a.optInt(0, -1) != 2) continue;
                        rawName = a.optString(1, ""); url = a.optString(2, ""); logo = a.optString(3, "");
                        grp = a.optString(4, "Geral"); sName = a.optString(5, "");
                        season = a.optInt(6, 0); episode = a.optInt(7, 0);
                    } catch (Exception ignored) { continue; }
                }
                String name = stripYear2000(rawName);
                if (sName == null || sName.isEmpty()) sName = name;
                if (!targetSeriesName.equals(sName)) continue;
                if (!seen.add(episodeDedupKey(sName, season, episode, url))) continue;
                Item it = new Item();
                it.type = 2;
                it.name = name;
                it.url = url;
                it.logo = logo != null ? logo : "";
                it.grp = (grp != null && !grp.isEmpty()) ? grp : "Geral";
                it.seriesName = sName;
                it.season = season;
                it.episode = episode;
                out.add(it);
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, (a, b) -> {
            if (a.season != b.season) return Integer.compare(a.season, b.season);
            return Integer.compare(a.episode, b.episode);
        });
        return out;
    }

    /**
     * Atualização silenciosa em tabelas sombra (shadowMode) com deduplicação e índices parciais.
     */
    private int[] importShadowDeduplicated(String catalogUrl, long expectedBytes, SinglePassProgress cb) throws Exception {
        SQLiteDatabase db = getWritableDatabase();
        if (cb != null) cb.onProgress(0, 0, 0, 4, "Conectando ao servidor do catálogo...");

        HttpURLConnection conn = (HttpURLConnection) new URL(catalogUrl).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(90000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "SurubimTVPro/1.5.1");
        conn.setRequestProperty("Accept-Encoding", "identity");
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            throw new Exception("Servidor respondeu HTTP " + code);
        }

        long httpLen = conn.getContentLengthLong();
        long totalLen = httpLen > 0 ? httpLen : (expectedBytes > 0 ? expectedBytes : 0L);

        db.execSQL("DROP TABLE IF EXISTS items_next");
        db.execSQL("DROP TABLE IF EXISTS series_index_next");
        db.execSQL("CREATE TABLE items_next (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "type INTEGER NOT NULL," +
                "name TEXT NOT NULL," +
                "url TEXT NOT NULL," +
                "logo TEXT," +
                "grp TEXT," +
                "series_name TEXT," +
                "season INTEGER DEFAULT 0," +
                "episode INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE series_index_next (" +
                "series_name TEXT PRIMARY KEY," +
                "grp TEXT," +
                "logo TEXT," +
                "sample_url TEXT)");

        int liveCnt = 0;
        int movieCnt = 0;
        int totalCnt = 0;
        int scanned = 0;
        Map<String, Boolean> grpBlockedCache = new HashMap<>(256);
        Map<String, String[]> seriesIndexMem = new HashMap<>(8192);
        java.util.HashSet<Long> seenKeys = new java.util.HashSet<>(65536);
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
                "INSERT INTO items_next(type,name,url,logo,grp,series_name,season,episode) VALUES(?,?,?,?,?,?,?,?)");
        String[] pStr = new String[5];
        int[] pInt = new int[3];
        boolean completed = false;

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
                    if (now - lastProgressMs >= 200) {
                        lastProgressMs = now;
                        int pct = totalLen > 0
                                ? (int) Math.min(86, Math.max(6, (bytesRead[0] * 86L) / totalLen))
                                : Math.min(84, 8 + (totalCnt / 2500));
                        cb.onProgress(movieCnt, seriesIndexMem.size(), liveCnt, pct, "Atualizando catálogo em segundo plano...");
                    }
                }
                char tc = line.charAt(1);
                if (tc != '0' && tc != '1' && tc != '2') continue;

                int type;
                String rawName, url, logo, grp, sName;
                int season, episode;
                if (parseCatalogLineFast(line, pStr, pInt)) {
                    type = pInt[0]; rawName = pStr[0]; url = pStr[1]; logo = pStr[2]; grp = pStr[3]; sName = pStr[4];
                    season = pInt[1]; episode = pInt[2];
                } else {
                    try {
                        JSONArray a = new JSONArray(line);
                        type = a.optInt(0, 1);
                        if (type < 0 || type > 2) continue;
                        rawName = a.optString(1, ""); url = a.optString(2, ""); logo = a.optString(3, "");
                        grp = a.optString(4, "Geral"); sName = a.optString(5, "");
                        season = a.optInt(6, 0); episode = a.optInt(7, 0);
                    } catch (Exception ignored) { continue; }
                }

                String name = (type == 0) ? rawName : stripYear2000(rawName);
                if (name.isEmpty() || url.isEmpty()) continue;
                if (grp == null || grp.isEmpty()) grp = "Geral";
                if (type == 2 && (sName == null || sName.isEmpty())) sName = name;

                Boolean gb = grpBlockedCache.get(grp);
                if (gb == null) {
                    gb = ContentFilter.isGroupBlocked(grp);
                    grpBlockedCache.put(grp, gb);
                }
                if (gb || ContentFilter.isItemTextBlocked(name, sName)) continue;

                long dk = (type == 2) ? episodeDedupKey(sName, season, episode, url) : fnv64(url);
                if (!seenKeys.add(dk)) continue;

                stmt.clearBindings();
                stmt.bindLong(1, type);
                stmt.bindString(2, name);
                stmt.bindString(3, url);
                stmt.bindString(4, logo != null ? logo : "");
                stmt.bindString(5, grp);
                stmt.bindString(6, sName != null ? sName : "");
                stmt.bindLong(7, season);
                stmt.bindLong(8, episode);
                stmt.executeInsert();

                if (type == 0) liveCnt++;
                else if (type == 1) movieCnt++;
                else if (sName != null && !sName.isEmpty()) {
                    String[] ex = seriesIndexMem.get(sName);
                    if (ex == null) seriesIndexMem.put(sName, new String[]{ grp, logo != null ? logo : "", url });
                    else if ((ex[1] == null || ex[1].isEmpty()) && logo != null && !logo.isEmpty()) ex[1] = logo;
                }
                totalCnt++;

                if (totalCnt % 6000 == 0) {
                    db.setTransactionSuccessful();
                    db.endTransaction();
                    try { Thread.sleep(15L); } catch (InterruptedException ignored) {}
                    db.beginTransactionNonExclusive();
                }
            }
            db.setTransactionSuccessful();
            completed = true;
        } finally {
            if (db.inTransaction()) db.endTransaction();
            stmt.close();
            conn.disconnect();
        }

        if (!completed) {
            try { db.execSQL("DROP TABLE IF EXISTS items_next"); } catch (Exception ignored) {}
            try { db.execSQL("DROP TABLE IF EXISTS series_index_next"); } catch (Exception ignored) {}
            throw new Exception("Download interrompido antes de concluir");
        }

        SQLiteStatement sStmt = db.compileStatement(
                "INSERT OR REPLACE INTO series_index_next(series_name,grp,logo,sample_url) VALUES(?,?,?,?)");
        db.beginTransaction();
        try {
            for (Map.Entry<String, String[]> me : seriesIndexMem.entrySet()) {
                String[] v = me.getValue();
                sStmt.clearBindings();
                sStmt.bindString(1, me.getKey());
                sStmt.bindString(2, v[0]);
                sStmt.bindString(3, v[1]);
                sStmt.bindString(4, v[2]);
                sStmt.executeInsert();
            }
            db.setTransactionSuccessful();
        } finally {
            if (db.inTransaction()) db.endTransaction();
            sStmt.close();
        }

        db.execSQL("CREATE INDEX IF NOT EXISTS idx_next_type_grp ON items_next(type, grp) WHERE type IN (0, 1)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_next_type_series ON items_next(series_name) WHERE type = 2");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_next_name ON items_next(name) WHERE type IN (0, 1)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_next_sidx_grp ON series_index_next(grp)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_next_sidx_name ON series_index_next(series_name COLLATE NOCASE)");

        db.beginTransaction();
        try {
            db.execSQL("DROP TABLE IF EXISTS items_old");
            db.execSQL("DROP TABLE IF EXISTS series_index_old");
            db.execSQL("ALTER TABLE items RENAME TO items_old");
            db.execSQL("ALTER TABLE items_next RENAME TO items");
            db.execSQL("ALTER TABLE series_index RENAME TO series_index_old");
            db.execSQL("ALTER TABLE series_index_next RENAME TO series_index");
            db.execSQL("DROP TABLE IF EXISTS items_old");
            db.execSQL("DROP TABLE IF EXISTS series_index_old");
            db.setTransactionSuccessful();
        } finally {
            if (db.inTransaction()) db.endTransaction();
        }

        synchronized (stageFileLock) {
            try {
                java.io.File sf = getEpisodesStageFile();
                if (sf.exists()) sf.delete();
            } catch (Exception ignored) {}
        }

        seriesIndexReady = true;
        invalidateGroupsCache();
        if (cb != null) cb.onProgress(movieCnt, seriesIndexMem.size(), liveCnt, 100, "Biblioteca completa pronta!");
        return new int[]{ liveCnt, movieCnt, seriesIndexMem.size() };
    }

    public int countByType(int type) {
        if (type == 2) {
            try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM series_index", null)) {
                if (c.moveToFirst() && c.getInt(0) > 0) return c.getInt(0);
            } catch (Exception ignored) {}
        }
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
        startBackgroundEpisodesImportAsync();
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
        return queryContinueUnified(-1, limit);
    }

    private Item findMovieByTitleFallback(SQLiteDatabase db, String title) {
        if (title == null || title.trim().isEmpty()) return null;
        String clean = stripYear2000(title).trim();
        try (Cursor c = db.rawQuery(
                "SELECT id, type, name, url, logo, grp, series_name, season, episode FROM items WHERE type=1 AND (name=? COLLATE NOCASE OR name LIKE ? COLLATE NOCASE) LIMIT 1",
                new String[]{title.trim(), clean + "%"})) {
            if (c.moveToFirst()) return fromCursor(c);
        } catch (Exception ignored) {}
        return null;
    }

    private Item findEpisodeMatch(List<Item> eps, String url, int season, int episode) {
        if (eps == null || eps.isEmpty()) return null;
        if (url != null && !url.isEmpty()) {
            for (Item e : eps) {
                if (url.equals(e.url)) return e;
            }
        }
        if (season > 0 && episode > 0) {
            for (Item e : eps) {
                if (e.season == season && e.episode == episode) return e;
            }
        }
        return null;
    }

    private Item findNextEpisode(List<Item> eps, String curUrl, int curSeason, int curEpisode) {
        if (eps == null || eps.isEmpty()) return null;
        int idx = -1;
        for (int i = 0; i < eps.size(); i++) {
            Item e = eps.get(i);
            if (curUrl != null && !curUrl.isEmpty() && curUrl.equals(e.url)) { idx = i; break; }
            if (curSeason > 0 && curEpisode > 0 && e.season == curSeason && e.episode == curEpisode) { idx = i; break; }
        }
        if (idx >= 0 && idx + 1 < eps.size()) {
            return eps.get(idx + 1);
        }
        if (curSeason > 0 && curEpisode > 0) {
            for (Item e : eps) {
                if (e.season > curSeason || (e.season == curSeason && e.episode > curEpisode)) {
                    return e;
                }
            }
        }
        return null;
    }

    /**
     * Motor único de "Continuar Assistindo" (Home Início + Aba Filmes + Aba Séries):
     * - Respeita ordem real de uso (updated_at DESC)
     * - Funciona mesmo antes da Fase 2 terminar (LEFT JOIN + metadados salvos + stageFile)
     * - Ao concluir um episódio, avança automaticamente para o próximo episódio/temporada
     * - Ao trocar de servidor/lista (URL mudou), reconecta por série+T+E ou título do filme
     */
    private List<Item> queryContinueUnified(int filterType, int limit) {
        List<Item> out = new ArrayList<>();
        int fetchCap = Math.max(limit * 8, 80);
        SQLiteDatabase db = getReadableDatabase();
        String sql = "SELECT p.url, p.pos_ms, p.dur_ms, p.updated_at, " +
                "COALESCE(p.completed, 0), COALESCE(p.item_type, 0), COALESCE(p.title, ''), " +
                "COALESCE(p.series_name, ''), COALESCE(p.season, 0), COALESCE(p.episode, 0), " +
                "COALESCE(p.logo, ''), COALESCE(p.grp, ''), " +
                "i.id, i.type, i.name, i.url, i.logo, i.grp, i.series_name, i.season, i.episode " +
                "FROM progress p LEFT JOIN items i ON i.url = p.url " +
                "WHERE (COALESCE(p.completed, 0) = 1 OR p.pos_ms >= 5000) " +
                "ORDER BY p.updated_at DESC LIMIT ?";

        java.util.HashSet<String> seenSeries = new java.util.HashSet<>();
        java.util.HashSet<String> seenUrls = new java.util.HashSet<>();
        try (Cursor c = db.rawQuery(sql, new String[]{String.valueOf(fetchCap)})) {
            while (c.moveToNext() && out.size() < limit) {
                String pUrl = c.getString(0);
                long posMs = c.getLong(1);
                long durMs = c.getLong(2);
                boolean comp = c.getInt(4) == 1 || isCompletedProgress(posMs, durMs);
                int pType = c.getInt(5);
                String pTitle = c.getString(6);
                String pSeries = c.getString(7);
                int pSeason = c.getInt(8);
                int pEp = c.getInt(9);
                String pLogo = c.getString(10);
                String pGrp = c.getString(11);

                boolean hasJoined = !c.isNull(12);
                int type = hasJoined ? c.getInt(13) : pType;
                String name = hasJoined ? c.getString(14) : pTitle;
                String url = hasJoined ? c.getString(15) : pUrl;
                String logo = (hasJoined && c.getString(16) != null && !c.getString(16).isEmpty()) ? c.getString(16) : pLogo;
                String grp = (hasJoined && c.getString(17) != null && !c.getString(17).isEmpty()) ? c.getString(17) : pGrp;
                String sName = (hasJoined && c.getString(18) != null && !c.getString(18).isEmpty()) ? c.getString(18) : pSeries;
                int season = (hasJoined && c.getInt(19) > 0) ? c.getInt(19) : pSeason;
                int epNum = (hasJoined && c.getInt(20) > 0) ? c.getInt(20) : pEp;

                if (type == 0) continue; // Nunca listar canais ao vivo
                if (filterType >= 0 && type != filterType) continue;

                if (type == 2 && sName != null && !sName.trim().isEmpty()) {
                    String sKey = sName.trim().toLowerCase(Locale.ROOT);
                    if (!seenSeries.add(sKey)) continue; // Já resolvemos o estado mais recente desta série!

                    List<Item> eps = getEpisodes(sName.trim());
                    Item resolved = null;
                    if (comp) {
                        // Episódio concluído -> avança automaticamente para o próximo episódio (ou próxima temporada!)
                        resolved = findNextEpisode(eps, url, season, epNum);
                        if (resolved == null) continue; // Último episódio da última temporada: série finalizada!
                    } else {
                        // Episódio em andamento -> usa o item atual (ou reconecta após troca de servidor/lista)
                        resolved = findEpisodeMatch(eps, url, season, epNum);
                        if (resolved == null) {
                            if (!hasJoined && eps != null && !eps.isEmpty()) continue;
                            Item fallback = new Item();
                            fallback.type = 2;
                            fallback.name = (name != null && !name.isEmpty()) ? name : sName;
                            fallback.url = url;
                            fallback.logo = logo != null ? logo : "";
                            fallback.grp = grp != null ? grp : "";
                            fallback.seriesName = sName.trim();
                            fallback.season = season;
                            fallback.episode = epNum;
                            resolved = fallback;
                        }
                    }
                    if (resolved != null && resolved.url != null && seenUrls.add(resolved.url)) {
                        out.add(resolved);
                    }
                } else if (type == 1) {
                    if (comp) continue; // Filme concluído não aparece em Continuar
                    Item resolved = null;
                    if (hasJoined) {
                        resolved = new Item();
                        resolved.id = c.getLong(12);
                        resolved.type = 1;
                        resolved.name = name;
                        resolved.url = url;
                        resolved.logo = logo != null ? logo : "";
                        resolved.grp = grp != null ? grp : "";
                        resolved.seriesName = "";
                    } else if (pTitle != null && !pTitle.isEmpty()) {
                        // Reconecta filme após troca de servidor/lista!
                        resolved = findMovieByTitleFallback(db, pTitle);
                    }
                    if (resolved != null && resolved.url != null && seenUrls.add(resolved.url)) {
                        out.add(resolved);
                    }
                }
            }
        } catch (Exception ignored) {
            android.util.Log.w("SurubimTV", "queryContinueUnified err: " + ignored.getMessage());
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
        if (out.isEmpty() && getEpisodesStageFile().exists()) {
            out = scanEpisodesForSeriesFromStage(seriesName);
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
        return queryContinueUnified(type, limit);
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
        saveProgressMeta(url, posMs, durMs, 0, null, null, 0, 0, null, null);
    }

    public void saveProgressMeta(String url, long posMs, long durMs, int type,
                                 String title, String seriesName, int season, int episode,
                                 String logo, String grp) {
        if (url == null || url.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        // Auto-preenche metadados via tabela items se não vieram preenchidos
        if (type == 0 || (type == 2 && (seriesName == null || seriesName.isEmpty()))) {
            try (Cursor c = db.rawQuery("SELECT type, name, series_name, season, episode, logo, grp FROM items WHERE url=? LIMIT 1", new String[]{url})) {
                if (c.moveToFirst()) {
                    if (type == 0) type = c.getInt(0);
                    if (title == null || title.isEmpty()) title = c.getString(1);
                    if (seriesName == null || seriesName.isEmpty()) seriesName = c.getString(2);
                    if (season <= 0) season = c.getInt(3);
                    if (episode <= 0) episode = c.getInt(4);
                    if (logo == null || logo.isEmpty()) logo = c.getString(5);
                    if (grp == null || grp.isEmpty()) grp = c.getString(6);
                }
            } catch (Exception ignored) {}
        }

        boolean completed = isCompletedProgress(posMs, durMs);
        if (completed && type != 2) {
            // Filme concluído: remove de Continuar Assistindo
            clearProgress(url);
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("url", url);
        cv.put("pos_ms", completed ? Math.max(posMs, durMs) : posMs);
        cv.put("dur_ms", durMs);
        cv.put("updated_at", System.currentTimeMillis());
        cv.put("completed", completed ? 1 : 0);
        cv.put("item_type", type);
        cv.put("title", title != null ? title : "");
        cv.put("series_name", seriesName != null ? seriesName.trim() : "");
        cv.put("season", Math.max(0, season));
        cv.put("episode", Math.max(0, episode));
        cv.put("logo", logo != null ? logo : "");
        cv.put("grp", grp != null ? grp : "");
        db.insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public void markEpisodeCompleted(String url, long durMs, String title, String seriesName,
                                     int season, int episode, String logo, String grp) {
        if (url == null || url.isEmpty()) return;
        long d = durMs > 0L ? durMs : 2700_000L;
        saveProgressMeta(url, d, d, 2, title, seriesName, season, episode, logo, grp);
    }

    public void clearProgressForSeries(String seriesName, String fallbackUrl) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            if (seriesName != null && !seriesName.trim().isEmpty()) {
                String sn = seriesName.trim();
                db.execSQL("DELETE FROM progress WHERE series_name=? COLLATE NOCASE OR url IN (SELECT url FROM items WHERE type=2 AND series_name=? COLLATE NOCASE)",
                        new String[]{sn, sn});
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

    public ProgressEntry getProgressEntry(String url) {
        if (url == null || url.isEmpty()) return null;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT pos_ms, dur_ms, COALESCE(completed, 0), updated_at, COALESCE(season, 0), COALESCE(episode, 0) FROM progress WHERE url=? LIMIT 1",
                new String[]{url})) {
            if (c.moveToFirst()) {
                ProgressEntry pe = new ProgressEntry();
                pe.url = url;
                pe.posMs = c.getLong(0);
                pe.durMs = c.getLong(1);
                pe.completed = c.getInt(2) == 1 || isCompletedProgress(pe.posMs, pe.durMs);
                pe.updatedAt = c.getLong(3);
                pe.season = c.getInt(4);
                pe.episode = c.getInt(5);
                return pe;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public long getProgress(String url) {
        ProgressEntry pe = getProgressEntry(url);
        if (pe == null || pe.completed) return 0L;
        return pe.posMs >= 5000L ? pe.posMs : 0L;
    }

    public ProgressEntry getProgressEntryForItem(Item it) {
        if (it == null) return null;
        ProgressEntry pe = getProgressEntry(it.url);
        if (pe != null) return pe;
        SQLiteDatabase db = getReadableDatabase();
        if (it.type == 2 && it.seriesName != null && !it.seriesName.trim().isEmpty() && it.season > 0 && it.episode > 0) {
            try (Cursor c = db.rawQuery(
                    "SELECT url, pos_ms, dur_ms, COALESCE(completed, 0), updated_at, season, episode FROM progress " +
                    "WHERE series_name=? COLLATE NOCASE AND season=? AND episode=? ORDER BY updated_at DESC LIMIT 1",
                    new String[]{it.seriesName.trim(), String.valueOf(it.season), String.valueOf(it.episode)})) {
                if (c.moveToFirst()) {
                    ProgressEntry res = new ProgressEntry();
                    res.url = c.getString(0);
                    res.posMs = c.getLong(1);
                    res.durMs = c.getLong(2);
                    res.completed = c.getInt(3) == 1 || isCompletedProgress(res.posMs, res.durMs);
                    res.updatedAt = c.getLong(4);
                    res.season = c.getInt(5);
                    res.episode = c.getInt(6);
                    return res;
                }
            } catch (Exception ignored) {}
        } else if (it.type == 1 && it.name != null && !it.name.trim().isEmpty()) {
            return getMovieProgressEntryByTitle(it.name);
        }
        return null;
    }

    private ProgressEntry getMovieProgressEntryByTitle(String title) {
        if (title == null || title.trim().isEmpty()) return null;
        String clean = stripYear2000(title).trim();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT url, pos_ms, dur_ms, COALESCE(completed, 0), updated_at FROM progress " +
                "WHERE item_type=1 AND (title=? COLLATE NOCASE OR title LIKE ? COLLATE NOCASE) ORDER BY updated_at DESC LIMIT 1",
                new String[]{title.trim(), clean + "%"})) {
            if (c.moveToFirst()) {
                ProgressEntry res = new ProgressEntry();
                res.url = c.getString(0);
                res.posMs = c.getLong(1);
                res.durMs = c.getLong(2);
                res.completed = c.getInt(3) == 1 || isCompletedProgress(res.posMs, res.durMs);
                res.updatedAt = c.getLong(4);
                return res;
            }
        } catch (Exception ignored) {}
        return null;
    }

    public long getProgressByUrlOrTitle(String url, String title) {
        long p = getProgress(url);
        if (p >= 5000L) return p;
        ProgressEntry pe = getMovieProgressEntryByTitle(title);
        if (pe == null || pe.completed) return 0L;
        return pe.posMs >= 5000L ? pe.posMs : 0L;
    }

    public void clearProgressByUrlOrTitle(String url, String title) {
        clearProgress(url);
        if (title == null || title.trim().isEmpty()) return;
        try {
            String clean = stripYear2000(title).trim();
            getWritableDatabase().delete("progress",
                    "item_type=1 AND (title=? COLLATE NOCASE OR title LIKE ? COLLATE NOCASE)",
                    new String[]{title.trim(), clean + "%"});
        } catch (Exception ignored) {}
    }

    public void clearAll() { AppExecutors.trimAllMemoryCaches();
        invalidateGroupsCache();
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.execSQL("DELETE FROM items");
            synchronized (stageFileLock) { try { java.io.File sf = getEpisodesStageFile(); if (sf.exists()) sf.delete(); } catch (Exception ignored) {} }
            try { db.execSQL("DELETE FROM series_index"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            try { db.execSQL("DELETE FROM favorites"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            try { db.execSQL("DELETE FROM live_recent"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            try { db.execSQL("DELETE FROM progress"); } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        try (Cursor c = db.rawQuery("PRAGMA wal_checkpoint(" + (AppExecutors.isLowMemoryDevice() ? "PASSIVE" : "TRUNCATE") + ")", null)) {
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

    public Map<String, ProgressEntry> getProgressInfoMapForSeries(String seriesName) {
        Map<String, ProgressEntry> map = new HashMap<>();
        if (seriesName == null || seriesName.trim().isEmpty()) return map;
        String sn = seriesName.trim();
        try {
            String sql = "SELECT p.url, p.pos_ms, p.dur_ms, COALESCE(p.completed, 0), p.updated_at, " +
                    "COALESCE(NULLIF(p.season, 0), i.season, 0), COALESCE(NULLIF(p.episode, 0), i.episode, 0) " +
                    "FROM progress p LEFT JOIN items i ON i.url = p.url " +
                    "WHERE p.series_name=? COLLATE NOCASE OR (i.type=2 AND i.series_name=? COLLATE NOCASE) " +
                    "ORDER BY p.updated_at DESC";
            try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{sn, sn})) {
                while (c.moveToNext()) {
                    ProgressEntry pe = new ProgressEntry();
                    pe.url = c.getString(0);
                    pe.posMs = c.getLong(1);
                    pe.durMs = c.getLong(2);
                    pe.completed = c.getInt(3) == 1 || isCompletedProgress(pe.posMs, pe.durMs);
                    pe.updatedAt = c.getLong(4);
                    pe.season = c.getInt(5);
                    pe.episode = c.getInt(6);
                    if (pe.url != null && !pe.url.isEmpty() && !map.containsKey(pe.url)) {
                        map.put(pe.url, pe);
                    }
                    if (pe.season > 0 && pe.episode > 0) {
                        String seKey = "S" + pe.season + "E" + pe.episode;
                        if (!map.containsKey(seKey)) map.put(seKey, pe);
                    }
                }
            }
        } catch (Exception ignored) { android.util.Log.w("SurubimTV", "SurubimTV err: " + ignored.getMessage()); }
        return map;
    }

    public Item resolveSeriesResumeEpisode(String seriesName, List<Item> episodes, Map<String, ProgressEntry> infoMap) {
        if (episodes == null || episodes.isEmpty()) return null;
        if (infoMap == null || infoMap.isEmpty()) return episodes.get(0);
        // Encontra o registro mais recentemente atualizado (updatedAt DESC) desta série
        ProgressEntry latest = null;
        for (ProgressEntry pe : infoMap.values()) {
            if (pe == null) continue;
            if (!pe.completed && pe.posMs < 5000L) continue;
            if (latest == null || pe.updatedAt > latest.updatedAt) {
                latest = pe;
            }
        }
        if (latest == null) return episodes.get(0);
        if (latest.completed) {
            Item next = findNextEpisode(episodes, latest.url, latest.season, latest.episode);
            return next != null ? next : episodes.get(0);
        }
        Item match = findEpisodeMatch(episodes, latest.url, latest.season, latest.episode);
        return match != null ? match : episodes.get(0);
    }

    public Map<String, Long> getProgressMapForSeries(String seriesName) {
        Map<String, Long> map = new HashMap<>();
        Map<String, ProgressEntry> info = getProgressInfoMapForSeries(seriesName);
        for (Map.Entry<String, ProgressEntry> e : info.entrySet()) {
            if (e.getValue() != null) map.put(e.getKey(), e.getValue().posMs);
        }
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
            try (Cursor c = db.rawQuery("SELECT url,pos_ms,dur_ms,updated_at,COALESCE(completed,0),COALESCE(item_type,0),COALESCE(title,''),COALESCE(series_name,''),COALESCE(season,0),COALESCE(episode,0) FROM progress WHERE pos_ms>=5000 OR COALESCE(completed,0)=1 ORDER BY updated_at DESC LIMIT 40", null)) {
                while (c.moveToNext()) {
                    JSONObject o = new JSONObject();
                    o.put("u", c.getString(0));
                    o.put("pos", c.getLong(1));
                    o.put("dur", c.getLong(2));
                    o.put("at", c.getLong(3));
                    if (c.getInt(4) == 1) o.put("comp", 1);
                    if (c.getInt(5) > 0) o.put("t", c.getInt(5));
                    String tn = c.getString(6);
                    if (tn != null && !tn.isEmpty()) o.put("n", tn);
                    String sn = c.getString(7);
                    if (sn != null && !sn.isEmpty()) o.put("sn", sn);
                    if (c.getInt(8) > 0) o.put("s", c.getInt(8));
                    if (c.getInt(9) > 0) o.put("e", c.getInt(9));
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
        replaceSyncJson(st, false);
    }

    public synchronized void replaceSyncJson(JSONObject st, boolean preserveLiveRecent) {
        try {
            SQLiteDatabase db = getWritableDatabase();
            db.delete("favorites", null, null);
            db.delete("progress", null, null);
            if (!preserveLiveRecent) db.delete("live_recent", null, null);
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
                    int comp = o.optInt("comp", 0);
                    int itemType = o.optInt("t", 0);
                    if (u.isEmpty() || (comp == 0 && pos < 5000)) continue;
                    if (itemType != 2 && comp == 0 && isCompletedProgress(pos, dur)) continue;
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
                        cv.put("completed", comp);
                        cv.put("item_type", itemType);
                        cv.put("title", o.optString("n", ""));
                        cv.put("series_name", o.optString("sn", ""));
                        cv.put("season", o.optInt("s", 0));
                        cv.put("episode", o.optInt("e", 0));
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
