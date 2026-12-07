package app.surubim.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Servidor HTTP local ultra-leve na Fire TV (Wi-Fi da casa):
 * - ZERO uso de Vercel, ZERO uso de Supabase, ZERO internet externa.
 * - Funciona no navegador de qualquer celular (Android ou iPhone) no mesmo Wi-Fi.
 * - Protegido por PIN aleatorio de 4 digitos gerado a cada sessao.
 */
public final class LocalRemoteServer {
    private static LocalRemoteServer instance;
    private static final int[] CANDIDATE_PORTS = new int[]{8765, 8766, 8767, 0};

    private final Context appCtx;
    private volatile ServerSocket serverSocket;
    private final java.util.concurrent.ConcurrentHashMap<String, long[]> PIN_FAIL_MAP = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile Thread acceptThread;
    private volatile ExecutorService pool;
    private volatile boolean running = false;
    private volatile int port = 8765;
    private volatile String pin = "";

    private LocalRemoteServer(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public static synchronized LocalRemoteServer get(Context ctx) {
        if (instance == null) instance = new LocalRemoteServer(ctx);
        return instance;
    }

    public synchronized String start() {
        if (running && serverSocket != null && !serverSocket.isClosed()) {
            return getUrl();
        }
        if (pin == null || pin.isEmpty()) {
        if (pin == null || pin.isEmpty()) {
            String saved = ApiClient.prefs(appCtx).getString("local_remote_pin", "").trim();
            if (saved.length() == 4) {
                pin = saved;
            } else {
                pin = generatePin();
                try { ApiClient.prefs(appCtx).edit().putString("local_remote_pin", pin).apply(); } catch (Exception ignored) {}
            }
        }
        }
        ServerSocket ss = null;
        for (int p : CANDIDATE_PORTS) {
            try {
                ss = new ServerSocket(p);
                ss.setReuseAddress(true);
                break;
            } catch (Exception ignored) {
                ss = null;
            }
        }
        if (ss == null) return null;

        this.serverSocket = ss;
        this.port = ss.getLocalPort();
        this.running = true;
        this.pool = Executors.newFixedThreadPool(4);
        final ServerSocket activeSocket = ss;
        Thread t = new Thread(() -> acceptLoop(activeSocket), "SurubimLocalRemote");
        t.setDaemon(true);
        t.start();
        this.acceptThread = t;
        return getUrl();
    }

    public synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        serverSocket = null;
        if (pool != null) {
            try { pool.shutdownNow(); } catch (Exception ignored) {}
            pool = null;
        }
        acceptThread = null;
    }

    public synchronized String regeneratePin() {
        pin = generatePin();
        try { ApiClient.prefs(appCtx).edit().putString("local_remote_pin", pin).apply(); } catch (Exception ignored) {}
        if (!running) return start();
        return getUrl();
    }

    public String getCurrentIp() {
        return getLocalIpAddress();
    }

    public boolean isRunning() {
        return running && serverSocket != null && !serverSocket.isClosed();
    }

    public String getPin() {
        return pin;
    }

    public String getUrl() {
        String ip = getLocalIpAddress();
        if (ip == null || ip.isEmpty()) return null;
        return "http://" + ip + ":" + port + "/?p=" + pin;
    }

    public String getShortAddress() {
        String ip = getLocalIpAddress();
        if (ip == null || ip.isEmpty()) return "";
        return "http://" + ip + ":" + port + "/?p=" + pin;
    }

    private static String generatePin() {
        SecureRandom r = new SecureRandom();
        int n = 1000 + r.nextInt(9000);
        return String.valueOf(n);
    }

    public static String getLocalIpAddress() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            if (nis == null) return null;
            for (NetworkInterface ni : Collections.list(nis)) {
                try {
                    if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                    String iface = ni.getName() != null ? ni.getName().toLowerCase() : "";
                    Enumeration<InetAddress> addrs = ni.getInetAddresses();
                    while (addrs.hasMoreElements()) {
                        InetAddress addr = addrs.nextElement();
                        if (addr.isLoopbackAddress() || !(addr instanceof Inet4Address)) continue;
                        String ip = addr.getHostAddress();
                        if (ip == null || ip.isEmpty()) continue;
                        if (addr.isSiteLocalAddress()) {
                            if (iface.startsWith("wlan") || iface.startsWith("eth") || iface.startsWith("en")) {
                                return ip;
                            }
                            if (fallback == null) fallback = ip;
                        }
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private void acceptLoop(ServerSocket ss) {
        while (running && !ss.isClosed()) {
            try {
                final Socket client = ss.accept();
                ExecutorService ex = this.pool;
                if (ex != null && !ex.isShutdown()) {
                    ex.submit(() -> handleClient(client));
                } else {
                    try { client.close(); } catch (Exception ignored) {}
                }
            } catch (Exception e) {
                if (!running || ss.isClosed()) break;
            }
        }
    }

    private void handleClient(Socket sock) {
        try {
            sock.setSoTimeout(5000);
            BufferedInputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.trim().isEmpty()) return;
            String[] parts = reqLine.trim().split("\\s+");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase();
            String rawTarget = parts[1];

            int contentLength = 0;
            String hLine;
            while ((hLine = readLine(in)) != null && !hLine.isEmpty()) {
                int colon = hLine.indexOf(':');
                if (colon > 0) {
                    String k = hLine.substring(0, colon).trim().toLowerCase();
                    if ("content-length".equals(k)) {
                        try {
                            contentLength = Integer.parseInt(hLine.substring(colon + 1).trim());
                        } catch (Exception ignored) {}
                    }
                }
            }

            if ("OPTIONS".equals(method)) {
                sendResponse(out, 204, "text/plain; charset=utf-8", new byte[0]);
                return;
            }

            String path = rawTarget;
            String queryStr = "";
            int qIdx = rawTarget.indexOf('?');
            if (qIdx >= 0) {
                path = rawTarget.substring(0, qIdx);
                queryStr = rawTarget.substring(qIdx + 1);
            }
            Map<String, String> query = parseQuery(queryStr);

            String reqPin = query.get("p");
            String clientKey = (sock.getInetAddress() != null) ? sock.getInetAddress().getHostAddress() : "local";
            long nowMs = System.currentTimeMillis();
            long[] st = PIN_FAIL_MAP.get(clientKey);
            if (st != null && st[1] > nowMs) {
                sendJson(out, 429, "{\"ok\":false,\"error\":\"Muitas tentativas. Aguarde 60 segundos.\"}");
                return;
            }
            if (reqPin == null || !reqPin.equals(this.pin)) {
                long fails = (st != null) ? (st[0] + 1L) : 1L;
                long lockUntil = (fails >= 5L) ? (nowMs + 60000L) : 0L;
                PIN_FAIL_MAP.put(clientKey, new long[]{ fails >= 5L ? 0L : fails, lockUntil });
                if ("/".equals(path)) {
                    sendResponse(out, 403, "text/html; charset=utf-8",
                            ("<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Surubim TV Pro</title>" +
                             "<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#05070C;color:#F4F6FA;font-family:-apple-system,BlinkMacSystemFont,Roboto,sans-serif;padding:24px;text-align:center}" +
                             ".box{max-width:340px;background:#0C1220;border:1px solid #2A354B;border-radius:16px;padding:24px}h1{font-size:18px;color:#E8BC66;margin:0 0 8px}p{font-size:14px;color:#9BA5B8;margin:0;line-height:1.5}</style></head>" +
                             "<body><div class=\"box\"><h1>Sessão expirada</h1><p>Escaneie novamente o QR Code em <b>Conectar Celular</b> na sua Fire TV.</p></div></body></html>").getBytes(StandardCharsets.UTF_8));
                } else {
                    sendJson(out, 403, "{\"ok\":false,\"error\":\"PIN invalido\"}");
                }
                return;
            }
            PIN_FAIL_MAP.remove(clientKey);

            String body = "";
            if ("POST".equals(method) && contentLength > 0) {
                int cap = Math.min(contentLength, 16384);
                byte[] buf = new byte[cap];
                int read = 0;
                while (read < cap) {
                    int n = in.read(buf, read, cap - read);
                    if (n < 0) break;
                    read += n;
                }
                body = new String(buf, 0, read, StandardCharsets.UTF_8);
            }

            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                sendResponse(out, 200, "text/html; charset=utf-8", buildMobileHtml(this.pin).getBytes(StandardCharsets.UTF_8));
                return;
            }

            if ("GET".equals(method) && "/api/quick".equals(path)) {
                String tab = query.get("tab");
                if (tab == null) tab = "recent";
                sendJson(out, 200, handleQuick(tab));
                return;
            }

            if ("GET".equals(method) && "/api/search".equals(path)) {
                String q = query.get("q");
                if (q == null) q = "";
                sendJson(out, 200, handleSearch(q));
                return;
            }

            if ("GET".equals(method) && "/api/episodes".equals(path)) {
                String name = query.get("name");
                if (name == null) name = "";
                sendJson(out, 200, handleEpisodes(name));
                return;
            }

            if ("POST".equals(method) && "/api/play".equals(path)) {
                JSONObject json = new JSONObject(body);
                boolean ok = SurubimTvApp.openFromLocalRemote(json);
                sendJson(out, ok ? 200 : 409, ok ? "{\"ok\":true}" : "{\"ok\":false,\"error\":\"Abra o app Surubim na Fire TV\"}");
                return;
            }

            if ("POST".equals(method) && "/api/cmd".equals(path)) {
                JSONObject json = new JSONObject(body);
                String op = json.optString("op", "");
                long posMs = json.optLong("pos_ms", 0L);
                long deltaMs = json.optLong("delta_ms", 0L);
                boolean ok = SurubimTvApp.sendLocalControl(op, posMs, deltaMs);
                sendJson(out, 200, ok ? "{\"ok\":true}" : "{\"ok\":false,\"error\":\"Nenhum video em reproducao\"}");
                return;
            }

            sendJson(out, 404, "{\"ok\":false,\"error\":\"Rota nao encontrada\"}");
        } catch (Exception ignored) {
        } finally {
            try { sock.close(); } catch (Exception ignored) {}
        }
    }

    private String handleQuick(String tab) throws Exception {
        CatalogDb db = CatalogDb.get(appCtx);
        boolean kids = ProfileManager.isKidsMode(appCtx);
        JSONArray arr = new JSONArray();
        if ("live".equals(tab)) {
            if (!kids) appendItems(arr, filterRemoteItems(db.queryPage(0, null, 45, 0)));
        } else if ("movies".equals(tab)) {
            appendItems(arr, filterRemoteItems(db.queryPage(1, null, kids ? 120 : 40, 0)));
        } else if ("series".equals(tab)) {
            appendItems(arr, filterRemoteItems(db.queryPage(2, null, kids ? 120 : 40, 0)));
        } else if ("fav".equals(tab)) {
            appendItems(arr, filterRemoteItems(db.getFavorites()));
        } else {
            appendItems(arr, filterRemoteItems(db.getContinueWatching(16)));
            if (!kids) appendItems(arr, filterRemoteItems(db.getLiveRecent(16)));
            if (arr.length() == 0 && !kids) {
                appendItems(arr, filterRemoteItems(db.queryPage(0, null, 20, 0)));
            }
        }
        JSONObject out = new JSONObject();
        out.put("ok", true);
        out.put("items", arr);
        return out.toString();
    }

    private List<CatalogDb.Item> filterRemoteItems(List<CatalogDb.Item> src) {
        if (src == null || src.isEmpty()) return src;
        List<CatalogDb.Item> res = KidsContentFilter.filterList(appCtx, src);
        return AdultContentFilter.filterList(appCtx, res);
    }

    private String handleSearch(String q) throws Exception {
        JSONObject out = new JSONObject();
        out.put("ok", true);
        JSONArray arr = new JSONArray();
        String trimmed = q != null ? q.trim() : "";
        if (trimmed.length() >= 2) {
            CatalogDb db = CatalogDb.get(appCtx);
            java.util.List<CatalogDb.Item> mHits = SmartSearchHelper.searchByType(db, 1, trimmed, 18);
            java.util.List<CatalogDb.Item> sHits = SmartSearchHelper.searchByType(db, 2, trimmed, 18);
            if (trimmed.length() >= 3 && (mHits.size() + sHits.size()) < 3) {
                java.util.List<String> aliases = SmartSearchHelper.fetchTmdbAliasesSync(appCtx, trimmed);
                if (aliases != null && !aliases.isEmpty()) {
                    java.util.List<String> allQ = new java.util.ArrayList<>();
                    allQ.add(trimmed);
                    allQ.addAll(aliases);
                    mHits = SmartSearchHelper.searchByType(db, 1, allQ, 18);
                    sHits = SmartSearchHelper.searchByType(db, 2, allQ, 18);
                }
            }
            appendItems(arr, filterRemoteItems(mHits));
            appendItems(arr, filterRemoteItems(sHits));
            if (!ProfileManager.isKidsMode(appCtx)) {
                appendItems(arr, filterRemoteItems(SmartSearchHelper.searchByType(db, 0, trimmed, 24)));
            }
        }
        out.put("items", arr);
        return out.toString();
    }

    private String handleEpisodes(String seriesName) throws Exception {
        JSONObject out = new JSONObject();
        out.put("ok", true);
        JSONArray arr = new JSONArray();
        if (seriesName != null && !seriesName.trim().isEmpty()) {
            List<CatalogDb.Item> eps = CatalogDb.get(appCtx).getEpisodes(seriesName.trim());
            if (eps != null) {
                for (CatalogDb.Item ep : eps) {
                    if (ep == null || ep.url == null || ep.url.isEmpty()) continue;
                    JSONObject o = new JSONObject();
                    o.put("t", 2);
                    o.put("n", ep.name != null ? ep.name : "");
                    o.put("u", ep.url);
                    o.put("l", ep.logo != null ? ep.logo : "");
                    o.put("g", ep.grp != null ? ep.grp : "");
                    o.put("sn", ep.seriesName != null ? ep.seriesName : seriesName);
                    o.put("s", ep.season);
                    o.put("e", ep.episode);
                    arr.put(o);
                }
            }
        }
        out.put("episodes", arr);
        return out.toString();
    }

    private static void appendItems(JSONArray arr, List<CatalogDb.Item> items) throws Exception {
        if (items == null) return;
        for (CatalogDb.Item it : items) {
            if (it == null) continue;
            JSONObject o = new JSONObject();
            o.put("t", it.type);
            o.put("n", it.name != null ? it.name : "");
            o.put("u", it.url != null ? it.url : "");
            o.put("l", it.logo != null ? it.logo : "");
            o.put("g", it.grp != null ? it.grp : "");
            o.put("sn", it.seriesName != null ? it.seriesName : "");
            arr.put(o);
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int prev = -1;
        int b;
        int count = 0;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                byte[] data = baos.toByteArray();
                int len = data.length;
                if (len > 0 && data[len - 1] == '\r') len--;
                return new String(data, 0, len, StandardCharsets.UTF_8);
            }
            baos.write(b);
            if (++count > 8192) break;
            prev = b;
        }
        if (baos.size() == 0 && prev == -1) return null;
        return baos.toString("UTF-8");
    }

    private static Map<String, String> parseQuery(String qs) {
        Map<String, String> map = new HashMap<>();
        if (qs == null || qs.isEmpty()) return map;
        String[] pairs = qs.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            try {
                if (eq > 0) {
                    String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    map.put(k, v);
                } else if (!pair.isEmpty()) {
                    map.put(URLDecoder.decode(pair, "UTF-8"), "");
                }
            } catch (Exception ignored) {}
        }
        return map;
    }

    private static void sendJson(OutputStream out, int code, String json) throws Exception {
        sendResponse(out, code, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendResponse(OutputStream out, int code, String contentType, byte[] body) throws Exception {
        String status = code == 200 ? "OK" : (code == 204 ? "No Content" : (code == 403 ? "Forbidden" : (code == 409 ? "Conflict" : "Not Found")));
        String header = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    private static String buildMobileHtml(String activePin) {
        return "<!DOCTYPE html><html lang=\"pt-BR\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1\">"
            + "<title>Surubim · Controle Local</title>"
            + "<style>"
            + "*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}"
            + "body{margin:0;background:#05070C;color:#F4F6FA;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;padding-bottom:28px}"
            + ".top{position:sticky;top:0;z-index:10;background:#080C15;border-bottom:1px solid #1C2538;padding:12px 14px}"
            + ".brand{display:flex;align-items:center;justify-content:space-between;margin-bottom:10px}"
            + ".brand b{font-size:16px;color:#E8BC66;letter-spacing:.3px}"
            + ".badge{font-size:11px;font-weight:700;color:#4ADE80;background:rgba(74,222,128,.12);border:1px solid rgba(74,222,128,.35);padding:3px 9px;border-radius:99px}"
            + ".ctrl{display:grid;grid-template-columns:repeat(4,1fr);gap:8px;margin-bottom:10px}"
            + ".cbtn{background:#121A2B;border:1px solid #26324A;color:#F4F6FA;border-radius:10px;padding:10px 6px;font-size:12px;font-weight:700;cursor:pointer}"
            + ".cbtn.gold{background:#D9A441;color:#120E08;border-color:#D9A441}"
            + ".cbtn:active{transform:scale(.96)}"
            + ".srow{display:flex;gap:8px}"
            + ".srow input{flex:1;background:#0D1322;border:1px solid #2A354B;border-radius:10px;padding:11px 12px;color:#F4F6FA;font-size:14px;outline:none}"
            + ".srow input:focus{border-color:#D9A441}"
            + ".srow button{background:#D9A441;color:#120E08;border:0;border-radius:10px;padding:0 16px;font-weight:800;font-size:13px;cursor:pointer}"
            + ".tabs{display:flex;gap:6px;overflow-x:auto;padding:10px 14px 4px}"
            + ".tab{flex:0 0 auto;background:#101727;border:1px solid #222D42;color:#9BA5B8;border-radius:99px;padding:7px 13px;font-size:12px;font-weight:700;cursor:pointer}"
            + ".tab.on{background:#D9A441;color:#120E08;border-color:#D9A441}"
            + ".list{padding:8px 14px;display:flex;flex-direction:column;gap:8px}"
            + ".row{display:flex;align-items:center;justify-content:space-between;gap:10px;background:#0C1220;border:1px solid #1C2538;border-radius:12px;padding:12px 13px;cursor:pointer}"
            + ".row:active{border-color:#D9A441;background:#141C2E}"
            + ".rinfo{min-width:0;flex:1}"
            + ".rtitle{font-size:14px;font-weight:700;color:#F4F6FA;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
            + ".rsub{font-size:12px;color:#8D99AE;margin-top:3px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}"
            + ".rgo{flex:0 0 auto;background:#182238;color:#E8BC66;border:1px solid #35425E;border-radius:8px;padding:6px 10px;font-size:11px;font-weight:800}"
            + ".empty{text-align:center;color:#8D99AE;padding:28px 16px;font-size:13px}"
            + ".toast{position:fixed;bottom:16px;left:50%;transform:translateX(-50%);background:#141C2E;border:1px solid #D9A441;color:#F4F6FA;padding:10px 16px;border-radius:10px;font-size:13px;font-weight:600;display:none;z-index:30;max-width:90%}"
            + ".modal{position:fixed;inset:0;background:rgba(5,7,12,.92);display:none;flex-direction:column;z-index:25}"
            + ".mhd{display:flex;align-items:center;justify-content:space-between;padding:14px;background:#0B101B;border-bottom:1px solid #1E283D}"
            + ".mhd b{font-size:15px;color:#E8BC66;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-right:10px}"
            + ".mhd button{background:#182238;color:#F4F6FA;border:1px solid #2F3C56;border-radius:8px;padding:7px 12px;font-weight:700}"
            + ".mbody{flex:1;overflow:auto;padding:12px 14px;display:flex;flex-direction:column;gap:8px}"
            + "</style></head><body>"
            + "<div class=\"top\">"
            + "<div class=\"brand\"><b>SURUBIM · CONTROLE TV</b><span class=\"badge\">Wi-Fi Local</span></div>"
            + "<div class=\"ctrl\">"
            + "<button class=\"cbtn gold\" onclick=\"cmd('toggle_pause',0)\">Play / Pausa</button>"
            + "<button class=\"cbtn\" onclick=\"cmd('seek_rel',-15000)\">-15s</button>"
            + "<button class=\"cbtn\" onclick=\"cmd('seek_rel',15000)\">+15s</button>"
            + "<button class=\"cbtn\" onclick=\"cmd('stop',0)\">Fechar</button>"
            + "</div>"
            + "<div class=\"srow\"><input id=\"q\" type=\"search\" placeholder=\"Buscar canal, filme ou serie na TV...\" onkeydown=\"if(event.key==='Enter')doSearch()\"><button onclick=\"doSearch()\">Buscar</button></div>"
            + "</div>"
            + "<div class=\"tabs\" id=\"tabs\">"
            + "<button class=\"tab on\" onclick=\"loadTab('recent',this)\">Recentes</button>"
            + "<button class=\"tab\" onclick=\"loadTab('live',this)\">Ao Vivo</button>"
            + "<button class=\"tab\" onclick=\"loadTab('movies',this)\">Filmes</button>"
            + "<button class=\"tab\" onclick=\"loadTab('series',this)\">Series</button>"
            + "<button class=\"tab\" onclick=\"loadTab('fav',this)\">Favoritos</button>"
            + "</div>"
            + "<div class=\"list\" id=\"list\"><div class=\"empty\">Carregando catalogo da TV...</div></div>"
            + "<div class=\"modal\" id=\"epModal\"><div class=\"mhd\"><b id=\"epTitle\">Episodios</b><button onclick=\"closeModal()\">Voltar</button></div><div class=\"mbody\" id=\"epBody\"></div></div>"
            + "<div class=\"toast\" id=\"toast\"></div>"
            + "<script>"
            + "var PIN='" + activePin + "';"
            + "var tTimer=null;"
            + "function toast(m){var el=document.getElementById('toast');el.textContent=m;el.style.display='block';clearTimeout(tTimer);tTimer=setTimeout(function(){el.style.display='none';},2500);}"
            + "function typeLabel(t){return t===0?'Ao Vivo':(t===1?'Filme':'Serie');}"
            + "function esc(s){return String(s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/\"/g,'&quot;');}"
            + "function renderItems(items){"
            + "var box=document.getElementById('list');box.innerHTML='';"
            + "if(!items||!items.length){box.innerHTML='<div class=\"empty\">Nenhum item encontrado.</div>';return;}"
            + "items.forEach(function(it){"
            + "var d=document.createElement('div');d.className='row';"
            + "d.innerHTML='<div class=\"rinfo\"><div class=\"rtitle\">'+esc(it.n)+'</div><div class=\"rsub\">'+typeLabel(it.t)+(it.g?' · '+esc(it.g):'')+'</div></div><div class=\"rgo\">'+(it.t===2?'Episodios':'Abrir na TV')+'</div>';"
            + "d.onclick=function(){if(it.t===2){openSeries(it.sn||it.n);}else{playItem(it);}};"
            + "box.appendChild(d);"
            + "});"
            + "}"
            + "function loadTab(tab,btn){"
            + "document.querySelectorAll('.tab').forEach(function(b){b.classList.remove('on');});"
            + "if(btn)btn.classList.add('on');"
            + "document.getElementById('list').innerHTML='<div class=\"empty\">Carregando...</div>';"
            + "fetch('/api/quick?p='+PIN+'&tab='+encodeURIComponent(tab)).then(function(r){return r.json();}).then(function(j){renderItems(j.items||[]);}).catch(function(){toast('Sem conexao com a TV');});"
            + "}"
            + "function doSearch(){"
            + "var v=document.getElementById('q').value.trim();"
            + "if(v.length<2){toast('Digite ao menos 2 letras');return;}"
            + "document.querySelectorAll('.tab').forEach(function(b){b.classList.remove('on');});"
            + "document.getElementById('list').innerHTML='<div class=\"empty\">Buscando na TV...</div>';"
            + "fetch('/api/search?p='+PIN+'&q='+encodeURIComponent(v)).then(function(r){return r.json();}).then(function(j){renderItems(j.items||[]);}).catch(function(){toast('Erro ao buscar na TV');});"
            + "}"
            + "function openSeries(name){"
            + "document.getElementById('epTitle').textContent=name;"
            + "var b=document.getElementById('epBody');b.innerHTML='<div class=\"empty\">Carregando episodios...</div>';"
            + "document.getElementById('epModal').style.display='flex';"
            + "fetch('/api/episodes?p='+PIN+'&name='+encodeURIComponent(name)).then(function(r){return r.json();}).then(function(j){"
            + "var eps=j.episodes||[];b.innerHTML='';"
            + "if(!eps.length){b.innerHTML='<div class=\"empty\">Nenhum episodio encontrado.</div>';return;}"
            + "eps.forEach(function(ep){"
            + "var d=document.createElement('div');d.className='row';"
            + "var tag='T'+(ep.s||1)+' · E'+(ep.e||1);"
            + "d.innerHTML='<div class=\"rinfo\"><div class=\"rtitle\">'+tag+' — '+esc(ep.n)+'</div><div class=\"rsub\">'+esc(ep.sn||name)+'</div></div><div class=\"rgo\">Assistir</div>';"
            + "d.onclick=function(){closeModal();playItem(ep);};"
            + "b.appendChild(d);"
            + "});"
            + "}).catch(function(){b.innerHTML='<div class=\"empty\">Erro ao carregar episodios.</div>';});"
            + "}"
            + "function closeModal(){document.getElementById('epModal').style.display='none';}"
            + "function playItem(it){"
            + "fetch('/api/play?p='+PIN,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({title:it.n,url:it.u,type:it.t,group:it.g||'',logo:it.l||'',series_name:it.sn||''})})"
            + ".then(function(r){return r.json();}).then(function(j){toast(j.ok?('Abrindo na TV: '+it.n):(j.error||'Nao foi possivel abrir'));}).catch(function(){toast('Erro ao enviar para a TV');});"
            + "}"
            + "function cmd(op,delta){"
            + "fetch('/api/cmd?p='+PIN,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({op:op,delta_ms:delta||0})})"
            + ".then(function(r){return r.json();}).then(function(j){toast(j.ok?'Comando enviado':'Nenhum video tocando');}).catch(function(){toast('Sem conexao com a TV');});"
            + "}"
            + "loadTab('recent',document.querySelector('.tab'));"
            + "</script></body></html>";
    }
}
