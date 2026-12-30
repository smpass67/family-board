package com.simon.familyboard;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny LAN-only HTTP server (port 8765) serving a mobile-friendly dark-mode page
 * for managing Family To-Dos, Meals/Bins/Sticky Note, Google Calendar .ics URLs, and Weather.
 */
public final class LocalWebServer {
    public static final int PORT = 8765;

    private static volatile LocalWebServer running;
    private final Store store;
    private ServerSocket serverSocket;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile boolean active;

    private LocalWebServer(Context ctx) {
        this.store = Store.get(ctx);
    }

    public static synchronized void ensureStarted(Context ctx) {
        if (running != null && running.active) return;
        LocalWebServer s = new LocalWebServer(ctx);
        if (s.start()) {
            running = s;
        }
    }

    public static String getUrl() {
        return "http://" + getLanIp() + ":" + PORT;
    }

    public static String getLanIp() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return "<tv-ip>";
    }

    private boolean start() {
        try {
            serverSocket = new ServerSocket(PORT);
            active = true;
            Thread acceptThread = new Thread(() -> {
                while (active) {
                    try {
                        Socket sock = serverSocket.accept();
                        pool.execute(() -> handle(sock));
                    } catch (IOException ignored) {
                        if (!active) break;
                    }
                }
            }, "FamilyBoard-HTTP");
            acceptThread.setDaemon(true);
            acceptThread.start();
            return true;
        } catch (IOException e) {
            active = false;
            return false;
        }
    }

    private void handle(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;

            String[] parts = reqLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String fullPath = parts.length > 1 ? parts[1] : "/";
            int qIdx = fullPath.indexOf('?');
            String path = qIdx >= 0 ? fullPath.substring(0, qIdx) : fullPath;
            String query = qIdx >= 0 ? fullPath.substring(qIdx + 1) : "";

            int contentLength = 0;
            String header;
            while ((header = readLine(in)) != null && !header.isEmpty()) {
                int colon = header.indexOf(':');
                if (colon > 0) {
                    String k = header.substring(0, colon).trim().toLowerCase();
                    if ("content-length".equals(k)) {
                        try { contentLength = Integer.parseInt(header.substring(colon + 1).trim()); } catch (Exception ignored) {}
                    }
                }
            }

            String body = "";
            if (contentLength > 0 && contentLength < 256_000) {
                byte[] buf = new byte[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int n = in.read(buf, read, contentLength - read);
                    if (n < 0) break;
                    read += n;
                }
                body = new String(buf, 0, read, StandardCharsets.UTF_8);
            }

            OutputStream out = s.getOutputStream();
            if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
                send(out, 200, "text/html; charset=utf-8", WEB_UI_HTML);
            } else if ("GET".equals(method) && "/api/state".equals(path)) {
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("GET".equals(method) && "/api/geocode".equals(path)) {
                String q = extractQueryParam(query, "q");
                if (q.isEmpty()) {
                    send(out, 200, "application/json; charset=utf-8", "{\"results\":[]}");
                } else {
                    try {
                        send(out, 200, "application/json; charset=utf-8", WeatherClient.searchCityRaw(q));
                    } catch (Exception ex) {
                        send(out, 502, "application/json; charset=utf-8", "{\"error\":\"Search failed\"}");
                    }
                }
            } else if ("POST".equals(method) && "/api/todos".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.addTodo(j.optString("text", ""), j.optString("tag", ""),
                        j.optString("color", "#38BDF8"), j.optString("recur", "none"));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/todos/toggle".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.toggleTodo(j.optString("id", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/todos/delete".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.deleteTodo(j.optString("id", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/todos/clear-done".equals(path)) {
                store.clearDoneTodos();
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/bins".equals(path)) {
                JSONObject j = new JSONObject(body);
                String binType = Store.normalizeBinType(j.optString("label", "Green"));
                String binColor = j.optString("color", "");
                if (binColor.isEmpty()) binColor = Store.defaultBinColor(binType);
                store.addBin(binType, binColor,
                        j.optInt("everyWeeks", 1), j.optString("anchorDate", LocalDate.now().toString()));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/bins/delete".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.deleteBin(j.optString("id", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/countdowns".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.addCountdown(j.optString("label", ""), j.optString("targetDate", ""), j.optString("color", "#A78BFA"));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/countdowns/delete".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.deleteCountdown(j.optString("id", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/schedule".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.setActiveHours(j.optString("activeStart", Store.DEFAULT_ACTIVE_START),
                        j.optString("activeEnd", Store.DEFAULT_ACTIVE_END));
                if (j.has("autoStart")) store.setAutoStartEnabled(j.optBoolean("autoStart", true));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/clock-preview".equals(path)) {
                JSONObject j = new JSONObject(body);
                DashboardView.requestClockPreview(j.optBoolean("on", false));
                send(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equals(method) && "/api/meals".equals(path)) {
                JSONObject j = new JSONObject(body);
                Map<String, String> updates = new HashMap<>();
                Iterator<String> keys = j.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    updates.put(k, j.optString(k, ""));
                }
                store.setMeals(updates);
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/note".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.setStickyNote(j.optString("note", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/calendars".equals(path)) {
                JSONObject j = new JSONObject(body);
                String name = j.optString("name", "Family");
                String url = j.optString("url", "").trim();
                if (url.startsWith("webcal://")) url = "https://" + url.substring("webcal://".length());
                String color = j.optString("color", "#38BDF8");
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    send(out, 400, "application/json; charset=utf-8",
                            "{\"error\":\"Please paste a valid https://...basic.ics URL from Google Calendar Settings.\"}");
                    return;
                }
                Store.CalendarSource added = store.addCalendar(name, url, color);
                List<Store.CalendarSource> single = new ArrayList<>();
                single.add(added);
                IcalParser.FetchResult check = IcalParser.fetchAll(single, LocalDate.now(), 5);
                JSONObject resp = store.exportStateJson();
                resp.put("syncedEvents", check.events.size());
                if (!check.errorSummary.isEmpty()) resp.put("syncWarning", check.errorSummary);
                send(out, 200, "application/json; charset=utf-8", resp.toString());
            } else if ("POST".equals(method) && "/api/calendars/delete".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.deleteCalendar(j.optString("id", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/calendars/toggle".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.toggleCalendar(j.optString("id", ""));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/weather".equals(path)) {
                JSONObject j = new JSONObject(body);
                store.setWeatherConfig(j.optString("city", Store.DEFAULT_CITY),
                        j.optDouble("lat", Store.DEFAULT_LAT), j.optDouble("lon", Store.DEFAULT_LON));
                send(out, 200, "application/json; charset=utf-8", store.exportStateJson().toString());
            } else if ("POST".equals(method) && "/api/refresh".equals(path)) {
                Store.notifyListeners(true);
                send(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else {
                send(out, 404, "text/plain; charset=utf-8", "Not found");
            }
        } catch (Exception ignored) {}
    }

    private static String extractQueryParam(String query, String key) {
        if (query == null || query.isEmpty()) return "";
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                try { return URLDecoder.decode(pair.substring(eq + 1), "UTF-8"); } catch (Exception ignored) {}
            }
        }
        return "";
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') baos.write(b);
        }
        if (b == -1 && baos.size() == 0) return null;
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void send(OutputStream out, int code, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String status = code == 200 ? "OK" : (code == 404 ? "Not Found" : "Error");
        String head = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static final String WEB_UI_HTML =
            "<!doctype html><html lang='en'><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>Family Board</title>"
            + "<style>"
            + ":root{--bg:#0b0f17;--card:#131a26;--bdr:#223047;--txt:#f1f5f9;--mut:#94a3b8;--acc:#38bdf8}"
            + "*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--txt);font:15px/1.45 -apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif;padding:14px;max-width:660px;margin:auto}"
            + "h1{font-size:21px;margin:0 0 2px}h2{font-size:15px;margin:0 0 10px;color:#e2e8f0}p.sub{color:var(--mut);margin:0 0 14px;font-size:13px}"
            + ".tabs{display:flex;gap:6px;margin-bottom:14px}"
            + ".tab{flex:1;padding:9px 4px;border:1px solid var(--bdr);background:var(--card);color:var(--mut);border-radius:10px;font-weight:600;font-size:13.5px;cursor:pointer;text-align:center}"
            + ".tab.on{background:#1d2b40;color:#fff;border-color:var(--acc)}"
            + ".card{background:var(--card);border:1px solid var(--bdr);border-radius:14px;padding:14px;margin-bottom:14px}"
            + "input,select{width:100%;padding:10px 12px;border-radius:10px;border:1px solid var(--bdr);background:#0c121e;color:#fff;font-size:15px;margin-bottom:10px}"
            + "button.btn{padding:10px 15px;border-radius:10px;border:0;background:var(--acc);color:#04101f;font-weight:700;font-size:14px;cursor:pointer}"
            + "button.ghost{background:#1e293b;color:#e2e8f0;padding:7px 11px;border-radius:8px;border:0;font-size:13px;cursor:pointer}"
            + "button.del{background:#3b1620;color:#fda4af;padding:7px 11px;border-radius:8px;border:0;font-size:13px;cursor:pointer}"
            + ".row{display:flex;align-items:center;gap:10px;padding:9px 0;border-bottom:1px solid #1b2537}"
            + ".row:last-child{border-bottom:0}"
            + ".dot{width:12px;height:12px;border-radius:50%;flex:none}"
            + ".txt{flex:1;min-width:0;word-break:break-word}.done{text-decoration:line-through;color:var(--mut)}"
            + ".swatches{display:flex;gap:8px;margin-bottom:10px}"
            + ".sw{width:26px;height:26px;border-radius:50%;cursor:pointer;border:2px solid transparent}"
            + ".sw.on{border-color:#fff;transform:scale(1.12)}"
            + ".tip{font-size:13px;color:var(--mut);background:#0f172a;padding:10px 12px;border-radius:10px;border:1px solid #1e293b;margin-top:10px}"
            + "a.ext{display:inline-block;color:#38bdf8;font-weight:600;text-decoration:underline;margin:4px 0}"
            + ".msg{font-size:13px;padding:9px 12px;border-radius:9px;margin-top:10px;display:none}"
            + ".msg.ok{display:block;background:#0d2e24;color:#6ee7b7;border:1px solid #10b981}"
            + ".msg.err{display:block;background:#3b1620;color:#fda4af;border:1px solid #f43f5e}"
            + ".flex{display:flex;gap:8px;align-items:center}"
            + ".hide{display:none}"
            + "</style></head><body>"
            + "<div style='display:flex;justify-content:space-between;align-items:center'><div><h1>Family Board</h1><p class='sub'>Updates your Fire TV live</p></div>"
            + "<button type='button' class='ghost' onclick='refreshTv()'>Refresh TV</button></div>"
            + "<div class='tabs'>"
            + "<button type='button' id='t-todo' class='tab on' onclick='tab(\"todo\")'>To-Do</button>"
            + "<button type='button' id='t-home' class='tab' onclick='tab(\"home\")'>Household</button>"
            + "<button type='button' id='t-cal' class='tab' onclick='tab(\"cal\")'>Calendars</button>"
            + "<button type='button' id='t-wx' class='tab' onclick='tab(\"wx\")'>Weather</button>"
            + "</div>"

            // ---- TO-DO TAB ----
            + "<div id='p-todo'>"
            + "<div class='card'>"
            + "<input id='todoText' placeholder='Add a task (e.g. Buy milk, Put bins out)...' onkeydown='if(event.key===\"Enter\")addTodo()'>"
            + "<div class='flex'>"
            + "<input id='todoTag' style='flex:1' placeholder='Tag (e.g. Simon, Kids)'>"
            + "<select id='todoRecur' style='width:140px'><option value='none'>One-off</option><option value='daily'>Daily chore</option><option value='weekly'>Weekly chore</option></select>"
            + "</div>"
            + "<div class='swatches' id='todoSw'></div>"
            + "<div class='flex'><button type='button' class='btn' style='flex:1' onclick='addTodo()'>Add Task</button>"
            + "<button type='button' class='ghost' onclick='clearDone()'>Clear Done</button></div>"
            + "</div>"
            + "<div class='card' id='todoList'></div>"
            + "</div>"

            // ---- HOUSEHOLD TAB (Sticky Note, 5-Day Meals, Bin Days) ----
            + "<div id='p-home' class='hide'>"
            + "<div class='card'>"
            + "<h2>Family Sticky Note</h2>"
            + "<input id='noteInput' placeholder='e.g. Parcel due 2-4pm or Back home at 7:30...'>"
            + "<div class='flex'><button type='button' class='btn' style='flex:1' onclick='saveNote()'>Post Note</button>"
            + "<button type='button' class='ghost' onclick='clearNote()'>Clear</button></div>"
            + "<div id='noteMsg' class='msg'></div>"
            + "</div>"
            + "<div class='card'>"
            + "<h2>5-Day Dinner Plan</h2>"
            + "<div id='mealInputs'></div>"
            + "<button type='button' class='btn' style='width:100%' onclick='saveMeals()'>Save Dinners</button>"
            + "<div id='mealMsg' class='msg'></div>"
            + "</div>"
            + "<div class='card'>"
            + "<h2>Bin &amp; Recycling Days</h2>"
            + "<div class='flex'>"
            + "<select id='binLabel' style='flex:1'>"
            + "<option value='Food'>Food (Amber)</option>"
            + "<option value='Green'>Green Bin</option>"
            + "<option value='Blue'>Blue Bin</option>"
            + "<option value='All'>All Bins</option>"
            + "</select>"
            + "<select id='binFreq' style='width:155px'><option value='1'>Every week</option><option value='2'>Every 2 weeks</option><option value='3'>Every 3 weeks</option></select>"
            + "</div>"
            + "<div style='font-size:12px;color:#94a3b8;margin-bottom:4px'>Next collection date:</div>"
            + "<input id='binDate' type='date'>"
            + "<button type='button' class='btn' style='width:100%' onclick='addBin()'>Add Bin Day</button>"
            + "<div id='binList' style='margin-top:10px'></div>"
            + "</div>"
            + "<div class='card'>"
            + "<h2>Milestone Countdowns</h2>"
            + "<input id='cdLabel' placeholder='Milestone (e.g. Half term, Holiday, Birthday)'>"
            + "<input id='cdDate' type='date'>"
            + "<div class='swatches' id='cdSw'></div>"
            + "<button type='button' class='btn' style='width:100%' onclick='addCd()'>Add Countdown</button>"
            + "<div id='cdList' style='margin-top:10px'></div>"
            + "</div>"
            + "<div class='card'>"
            + "<h2>Display Schedule (Screen Saver)</h2>"
            + "<div style='font-size:12.5px;color:#94a3b8;margin-bottom:8px'>Full Family Board stays awake during Active Hours; outside those hours it switches to a pure-black dimmed floating clock.</div>"
            + "<div class='flex'>"
            + "<div style='flex:1'><div style='font-size:12px;color:#94a3b8;margin-bottom:3px'>Active from</div><input id='actStart' type='time' value='06:00'></div>"
            + "<div style='flex:1'><div style='font-size:12px;color:#94a3b8;margin-bottom:3px'>Night clock at</div><input id='actEnd' type='time' value='23:00'></div>"
            + "</div>"
            + "<label class='flex' style='margin-bottom:10px;cursor:pointer'><input id='autoStart' type='checkbox' style='width:20px;height:20px;margin:0'><span>Auto-open Family Board when TV turns on</span></label>"
            + "<div class='flex'>"
            + "<button type='button' class='btn' style='flex:1' onclick='saveSched()'>Save Hours</button>"
            + "<button type='button' class='ghost' onclick='previewClock(true)'>Preview Night Clock</button>"
            + "<button type='button' class='ghost' onclick='previewClock(false)'>Show Board</button>"
            + "</div>"
            + "<div id='schedMsg' class='msg'></div>"
            + "</div>"
            + "</div>"

            // ---- CALENDARS TAB ----
            + "<div id='p-cal' class='hide'>"
            + "<div class='card'>"
            + "<input id='calName' placeholder='Calendar label (e.g. Family, Simon, Kids)'>"
            + "<input id='calUrl' type='url' placeholder='Paste Google Calendar Secret .ics URL here'>"
            + "<div class='swatches' id='calSw'></div>"
            + "<button type='button' id='addCalBtn' class='btn' style='width:100%' onclick='addCal()'>Save &amp; Sync Calendar</button>"
            + "<div id='calMsg' class='msg'></div>"
            + "<div class='tip'><b>How to get your Secret iCal URL:</b><br>"
            + "1. <a class='ext' href='https://calendar.google.com/calendar/u/0/r/settings' target='_blank' rel='noopener'>Open Google Calendar Settings â†—</a><br>"
            + "2. Pick a calendar under <b>Settings for my calendars</b> on the left.<br>"
            + "3. Scroll to <b>Integrate calendar</b> â†’ copy <b>Secret address in iCal format</b> (ends in <code>basic.ics</code>) and paste it above.<br>"
            + "<span style='font-size:12px;opacity:.85'>Tip: On a phone, Google may open the Calendar appâ€”if so, use Desktop site mode or open this page on your PC browser to paste it easily.</span></div>"
            + "</div>"
            + "<div class='card' id='calList'></div>"
            + "</div>"

            // ---- WEATHER TAB ----
            + "<div id='p-wx' class='hide'>"
            + "<div class='card'>"
            + "<div style='margin-bottom:10px'>Current location: <b id='curCity'>-</b></div>"
            + "<div class='flex'><input id='cityQ' style='margin:0;flex:1' placeholder='Search town or city...' onkeydown='if(event.key===\"Enter\")searchCity()'>"
            + "<button type='button' class='btn' onclick='searchCity()'>Search</button></div>"
            + "<div id='cityRes' style='margin-top:10px'></div>"
            + "</div>"
            + "</div>"

            + "<script>"
            + "const COLORS=['#38BDF8','#34D399','#FBBF24','#F472B6','#A78BFA','#FB7185'];"
            + "const BIN_MAP={Food:'#F59E0B',Green:'#22C55E',Blue:'#3B82F6',All:'#A855F7'};"
            + "let todoCol=COLORS[0], calCol=COLORS[0], cdCol=COLORS[4], state={todos:[],calendars:[],bins:[],countdowns:[],meals:{},stickyNote:'',weather:{}};"
            + "function drawSw(id,cols,sel,fn){document.getElementById(id).innerHTML=cols.map(c=>`<div class='sw ${c===sel?'on':''}' style='background:${c}' onclick='${fn}(\"${c}\")'></div>`).join('');}"
            + "function pickTodoCol(c){todoCol=c;drawSw('todoSw',COLORS,todoCol,'pickTodoCol');}"
            + "function pickCalCol(c){calCol=c;drawSw('calSw',COLORS,calCol,'pickCalCol');}"
            + "function pickCdCol(c){cdCol=c;drawSw('cdSw',COLORS,cdCol,'pickCdCol');}"
            + "function tab(t){['todo','home','cal','wx'].forEach(k=>{document.getElementById('p-'+k).classList.toggle('hide',k!==t);document.getElementById('t-'+k).classList.toggle('on',k===t);});}"
            + "async function api(p,b){const r=await fetch(p,b?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(b)}:{});return r.json();}"
            + "function esc(s){return (s||'').replace(/[&<>\"']/g,m=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;',\"'\":'&#39;'}[m]));}"
            + "function isoDay(off){const d=new Date();d.setDate(d.getDate()+off);const y=d.getFullYear(),m=String(d.getMonth()+1).padStart(2,'0'),dd=String(d.getDate()).padStart(2,'0');return y+'-'+m+'-'+dd;}"
            + "function dayLabel(off){const d=new Date();d.setDate(d.getDate()+off);return (off===0?'Today Â· ':'')+d.toLocaleDateString(undefined,{weekday:'short',day:'numeric',month:'short'});}"
            + "function showMsg(id,txt,ok){const m=document.getElementById(id);m.textContent=txt;m.className='msg '+(ok?'ok':'err');}"
            + "function render(){document.getElementById('curCity').textContent=state.weather.city||'London, United Kingdom';"
            + "document.getElementById('noteInput').value=state.stickyNote||'';"
            + "document.getElementById('actStart').value=state.activeStart||'06:00';"
            + "document.getElementById('actEnd').value=state.activeEnd||'23:00';"
            + "document.getElementById('autoStart').checked=(state.autoStart!==false);"
            + "const tl=document.getElementById('todoList');"
            + "tl.innerHTML=state.todos.length?state.todos.map(t=>`<div class='row'><input type='checkbox' ${t.done?'checked':''} style='width:22px;height:22px;margin:0' onchange='toggleTodo(\"${t.id}\")'><span class='dot' style='background:${t.color}'></span><div class='txt ${t.done?'done':''}'>${esc(t.text)}${t.tag?` <span style='color:#94a3b8;font-size:12px'>Â· ${esc(t.tag)}</span>`:''}${t.recur&&t.recur!=='none'?` <span style='color:#38bdf8;font-size:11px'>â†» ${t.recur}</span>`:''}</div><button type='button' class='del' onclick='delTodo(\"${t.id}\")'>âœ•</button></div>`).join(''):'<div style=\"color:#94a3b8\">No tasks yet.</div>';"
            + "let mh='';for(let i=0;i<5;i++){const k=isoDay(i),v=(state.meals||{})[k]||'';mh+=`<div style='margin-bottom:8px'><div style='font-size:12px;color:#94a3b8;margin-bottom:3px'>${dayLabel(i)}</div><input class='mealIn' data-day='${k}' value='${esc(v)}' style='margin:0' placeholder='Dinner idea...'></div>`;}"
            + "document.getElementById('mealInputs').innerHTML=mh;"
            + "const bl=document.getElementById('binList');"
            + "bl.innerHTML=(state.bins||[]).length?state.bins.map(b=>`<div class='row'><span class='dot' style='background:${b.color}'></span><div class='txt'><b>${esc(b.label)}</b><div style='color:#94a3b8;font-size:12px'>Every ${b.everyWeeks===1?'week':b.everyWeeks+' weeks'} from ${esc(b.anchorDate)}</div></div><button type='button' class='del' onclick='delBin(\"${b.id}\")'>âœ•</button></div>`).join(''):'<div style=\"color:#94a3b8;font-size:13px\">No bin schedules added yet.</div>';"
            + "const cdl=document.getElementById('cdList');"
            + "cdl.innerHTML=(state.countdowns||[]).length?state.countdowns.map(c=>`<div class='row'><span class='dot' style='background:${c.color}'></span><div class='txt'><b>${esc(c.label)}</b><div style='color:#94a3b8;font-size:12px'>Target: ${esc(c.targetDate)}</div></div><button type='button' class='del' onclick='delCd(\"${c.id}\")'>âœ•</button></div>`).join(''):'<div style=\"color:#94a3b8;font-size:13px\">No countdowns yet.</div>';"
            + "const cl=document.getElementById('calList');"
            + "cl.innerHTML=state.calendars.length?state.calendars.map(c=>`<div class='row'><span class='dot' style='background:${c.color}'></span><div class='txt'><b>${esc(c.name)}</b><div style='color:#94a3b8;font-size:12px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap'>${esc(c.url)}</div></div><button type='button' class='ghost' onclick='toggleCal(\"${c.id}\")'>${c.enabled?'On':'Off'}</button><button type='button' class='del' onclick='delCal(\"${c.id}\")'>âœ•</button></div>`).join(''):'<div style=\"color:#94a3b8\">No Google Calendars added yet.</div>';}"
            + "async function load(){document.getElementById('binDate').value=isoDay(0);document.getElementById('cdDate').value=isoDay(14);state=await api('/api/state');render();}"
            + "async function addTodo(){const el=document.getElementById('todoText'),tg=document.getElementById('todoTag'),rc=document.getElementById('todoRecur');if(!el.value.trim())return;state=await api('/api/todos',{text:el.value,tag:tg.value,color:todoCol,recur:rc.value});el.value='';render();}"
            + "async function toggleTodo(id){state=await api('/api/todos/toggle',{id});render();}"
            + "async function delTodo(id){state=await api('/api/todos/delete',{id});render();}"
            + "async function clearDone(){state=await api('/api/todos/clear-done',{});render();}"
            + "async function saveNote(){state=await api('/api/note',{note:document.getElementById('noteInput').value});render();showMsg('noteMsg','Updated note on TV!',true);}"
            + "async function clearNote(){state=await api('/api/note',{note:''});render();showMsg('noteMsg','Note cleared.',true);}"
            + "async function saveMeals(){const body={};document.querySelectorAll('.mealIn').forEach(el=>{body[el.dataset.day]=el.value;});state=await api('/api/meals',body);render();showMsg('mealMsg','5-day dinner plan saved to TV!',true);}"
            + "async function addBin(){const l=document.getElementById('binLabel').value,d=document.getElementById('binDate').value,f=document.getElementById('binFreq').value;state=await api('/api/bins',{label:l,anchorDate:d||isoDay(0),everyWeeks:parseInt(f,10)||1,color:BIN_MAP[l]||'#22C55E'});render();}"
            + "async function delBin(id){state=await api('/api/bins/delete',{id});render();}"
            + "async function addCd(){const l=document.getElementById('cdLabel'),d=document.getElementById('cdDate');if(!l.value.trim()||!d.value)return;state=await api('/api/countdowns',{label:l.value,targetDate:d.value,color:cdCol});l.value='';render();}"
            + "async function delCd(id){state=await api('/api/countdowns/delete',{id});render();}"
            + "async function saveSched(){state=await api('/api/schedule',{activeStart:document.getElementById('actStart').value,activeEnd:document.getElementById('actEnd').value,autoStart:document.getElementById('autoStart').checked});render();showMsg('schedMsg','Schedule saved! Board active '+state.activeStart+' to '+state.activeEnd+(state.autoStart?' Â· Auto-start ON':' Â· Auto-start OFF'),true);}"
            + "async function previewClock(on){await api('/api/clock-preview',{on});showMsg('schedMsg',on?'Showing dimmed floating clock on TV (press any remote key or Show Board to exit).':'Back to full Family Board.',true);}"
            + "async function addCal(){const n=document.getElementById('calName'),u=document.getElementById('calUrl'),b=document.getElementById('addCalBtn');"
            + "const raw=u.value.trim();"
            + "if(!raw){showMsg('calMsg','First paste your Google Calendar Secret .ics URL into the box above (use the link below to copy it).',false);u.focus();return;}"
            + "b.disabled=true;b.textContent='Testing & syncing...';"
            + "try{const r=await fetch('/api/calendars',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({name:n.value||'Family',url:raw,color:calCol})});"
            + "const d=await r.json();"
            + "if(!r.ok||d.error){showMsg('calMsg',d.error||'Could not save calendar.',false);return;}"
            + "state=d;n.value='';u.value='';render();"
            + "if(d.syncWarning){showMsg('calMsg','Saved, but fetch had a warning: '+d.syncWarning,false);}else{showMsg('calMsg','Synced! Found '+(d.syncedEvents||0)+' event(s) in the next 5 days.',true);}"
            + "}catch(e){showMsg('calMsg','Connection error talking to TV: '+e.message,false);}"
            + "finally{b.disabled=false;b.textContent='Save & Sync Calendar';}}"
            + "async function toggleCal(id){state=await api('/api/calendars/toggle',{id});render();}"
            + "async function delCal(id){state=await api('/api/calendars/delete',{id});render();}"
            + "async function refreshTv(){await api('/api/refresh',{});}"
            + "async function searchCity(){const q=document.getElementById('cityQ').value.trim();if(!q)return;const d=await api('/api/geocode?q='+encodeURIComponent(q));const res=d.results||[];document.getElementById('cityRes').innerHTML=res.length?res.map(r=>{const lbl=[r.name,r.admin1,r.country].filter(Boolean).join(', ');return `<div class='row'><div class='txt'>${esc(lbl)}</div><button type='button' class='btn' onclick='setCity(${JSON.stringify(lbl)},${r.latitude},${r.longitude})'>Use</button></div>`;}).join(''):'<div style=\"color:#94a3b8\">No matches found.</div>';}"
            + "async function setCity(city,lat,lon){state=await api('/api/weather',{city,lat,lon});document.getElementById('cityRes').innerHTML='';render();}"
            + "pickTodoCol(COLORS[0]);pickCalCol(COLORS[0]);pickCdCol(COLORS[4]);load();"
            + "</script></body></html>";
}
