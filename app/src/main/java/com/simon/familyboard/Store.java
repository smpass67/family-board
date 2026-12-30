package com.simon.familyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Persistent app state: calendars, to-dos (with daily/weekly recurrence), bin schedules,
 * 5-day meal planner, family sticky note, weather config, and last-fetched caches.
 */
public final class Store {
    private static final String PREFS = "family_board_prefs";
    private static final String KEY_CALENDARS = "calendars_json";
    private static final String KEY_TODOS = "todos_json";
    private static final String KEY_TODOS_INIT = "todos_seeded";
    private static final String KEY_BINS = "bins_json";
    private static final String KEY_MEALS = "meals_json";
    private static final String KEY_NOTE = "sticky_note";
    private static final String KEY_COUNTDOWNS = "countdowns_json";
    private static final String KEY_ACTIVE_START = "active_start_hhmm";
    private static final String KEY_ACTIVE_END = "active_end_hhmm";
    private static final String KEY_AUTO_START = "auto_start_on_wake";

    public static final String DEFAULT_ACTIVE_START = "06:00";
    public static final String DEFAULT_ACTIVE_END = "23:00";
    private static final String KEY_CITY = "weather_city";
    private static final String KEY_LAT = "weather_lat";
    private static final String KEY_LON = "weather_lon";
    private static final String KEY_WEATHER_CACHE = "weather_cache";
    private static final String KEY_EVENTS_CACHE = "events_cache";

    public static final String DEFAULT_CITY = "London, United Kingdom";
    public static final double DEFAULT_LAT = 51.5074;
    public static final double DEFAULT_LON = -0.1278;

    public interface Listener {
        void onDataChanged(boolean refreshRemote);
    }

    public static final class CalendarSource {
        public String id;
        public String name;
        public String url;
        public String colorHex;
        public boolean enabled;

        public CalendarSource(String id, String name, String url, String colorHex, boolean enabled) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.colorHex = colorHex;
            this.enabled = enabled;
        }

        public int colorInt() {
            try { return Color.parseColor(colorHex); } catch (Exception e) { return 0xFF38BDF8; }
        }
    }

    public static final class TodoItem {
        public String id;
        public String text;
        public boolean done;
        public String tag;
        public String colorHex;
        public String recur;     // "none", "daily", "weekly"
        public String doneDate;  // YYYY-MM-DD when marked done

        public TodoItem(String id, String text, boolean done, String tag, String colorHex, String recur, String doneDate) {
            this.id = id;
            this.text = text;
            this.done = done;
            this.tag = tag;
            this.colorHex = colorHex;
            this.recur = (recur == null || recur.isEmpty()) ? "none" : recur;
            this.doneDate = doneDate == null ? "" : doneDate;
        }

        public int colorInt() {
            try { return Color.parseColor(colorHex); } catch (Exception e) { return 0xFF38BDF8; }
        }
    }

    public static final class BinSchedule {
        public String id;
        public String label;
        public String colorHex;
        public int everyWeeks;     // 1 = weekly, 2 = fortnightly
        public String anchorDate;  // YYYY-MM-DD of a known collection date

        public BinSchedule(String id, String label, String colorHex, int everyWeeks, String anchorDate) {
            this.id = id;
            this.label = label;
            this.colorHex = colorHex;
            this.everyWeeks = Math.max(1, everyWeeks);
            this.anchorDate = anchorDate;
        }

        public int colorInt() {
            try { return Color.parseColor(colorHex); } catch (Exception e) { return 0xFF34D399; }
        }

        public boolean matchesDate(LocalDate day) {
            try {
                LocalDate anchor = LocalDate.parse(anchorDate);
                if (day.getDayOfWeek() != anchor.getDayOfWeek()) return false;
                long daysDiff = ChronoUnit.DAYS.between(anchor, day);
                long weeksDiff = Math.floorDiv(daysDiff, 7L);
                return Math.floorMod(weeksDiff, (long) everyWeeks) == 0L;
            } catch (Exception e) {
                return false;
            }
        }
    }

    public static final class CountdownItem {
        public String id;
        public String label;
        public String targetDate; // YYYY-MM-DD
        public String colorHex;

        public CountdownItem(String id, String label, String targetDate, String colorHex) {
            this.id = id;
            this.label = label;
            this.targetDate = targetDate;
            this.colorHex = colorHex;
        }

        public int colorInt() {
            try { return Color.parseColor(colorHex); } catch (Exception e) { return 0xFFA78BFA; }
        }

        public long daysRemaining(LocalDate today) {
            try {
                return ChronoUnit.DAYS.between(today, LocalDate.parse(targetDate));
            } catch (Exception e) {
                return -1;
            }
        }
    }

    public static final class WeatherConfig {
        public String city;
        public double lat;
        public double lon;

        public WeatherConfig(String city, double lat, double lon) {
            this.city = city;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;

    private Store(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        seedInitialTodosIfNeeded();
    }

    private static volatile Store instance;

    public static Store get(Context ctx) {
        if (instance == null) {
            synchronized (Store.class) {
                if (instance == null) instance = new Store(ctx);
            }
        }
        return instance;
    }

    public static void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    public static void notifyListeners(boolean refreshRemote) {
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                try { l.onDataChanged(refreshRemote); } catch (Exception ignored) {}
            }
        });
    }

    private void seedInitialTodosIfNeeded() {
        if (prefs.getBoolean(KEY_TODOS_INIT, false)) return;
        List<TodoItem> seed = new ArrayList<>();
        seed.add(new TodoItem(UUID.randomUUID().toString(),
                "Select Add Task (top right) to scan QR from your phone", false, "Setup", "#38BDF8", "none", ""));
        seed.add(new TodoItem(UUID.randomUUID().toString(),
                "Press OK on any task to mark it done", false, "Tip", "#34D399", "none", ""));
        saveTodosInternal(seed);
        prefs.edit().putBoolean(KEY_TODOS_INIT, true).apply();
    }

    // ---- Calendars ----

    public synchronized List<CalendarSource> getCalendars() {
        List<CalendarSource> list = new ArrayList<>();
        String raw = prefs.getString(KEY_CALENDARS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new CalendarSource(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("name", "Family"),
                        o.optString("url", ""),
                        o.optString("color", "#38BDF8"),
                        o.optBoolean("enabled", true)
                ));
            }
        } catch (Exception ignored) {}
        return list;
    }

    public synchronized void saveCalendars(List<CalendarSource> list) {
        JSONArray arr = new JSONArray();
        for (CalendarSource c : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", c.id);
                o.put("name", c.name);
                o.put("url", c.url);
                o.put("color", c.colorHex);
                o.put("enabled", c.enabled);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_CALENDARS, arr.toString()).apply();
        notifyListeners(true);
    }

    public synchronized CalendarSource addCalendar(String name, String url, String colorHex) {
        List<CalendarSource> list = getCalendars();
        CalendarSource item = new CalendarSource(
                UUID.randomUUID().toString(),
                (name == null || name.trim().isEmpty()) ? "Family" : name.trim(),
                url == null ? "" : url.trim(),
                (colorHex == null || !colorHex.startsWith("#")) ? "#38BDF8" : colorHex.trim(),
                true
        );
        list.add(item);
        saveCalendars(list);
        return item;
    }

    public synchronized void deleteCalendar(String id) {
        List<CalendarSource> list = getCalendars();
        List<CalendarSource> next = new ArrayList<>();
        for (CalendarSource c : list) {
            if (!c.id.equals(id)) next.add(c);
        }
        saveCalendars(next);
    }

    public synchronized void toggleCalendar(String id) {
        List<CalendarSource> list = getCalendars();
        for (CalendarSource c : list) {
            if (c.id.equals(id)) { c.enabled = !c.enabled; break; }
        }
        saveCalendars(list);
    }

    // ---- To-Dos (with automatic daily/weekly chore reset) ----

    public synchronized List<TodoItem> getTodos() {
        List<TodoItem> list = new ArrayList<>();
        String raw = prefs.getString(KEY_TODOS, "[]");
        boolean dirty = false;
        LocalDate today = LocalDate.now();
        WeekFields wf = WeekFields.ISO;
        int curWeek = today.get(wf.weekOfWeekBasedYear());
        int curWeekYear = today.get(wf.weekBasedYear());

        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                TodoItem item = new TodoItem(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("text", ""),
                        o.optBoolean("done", false),
                        o.optString("tag", ""),
                        o.optString("color", "#38BDF8"),
                        o.optString("recur", "none"),
                        o.optString("doneDate", "")
                );
                if (item.done && !"none".equals(item.recur) && !item.doneDate.isEmpty()) {
                    try {
                        LocalDate dd = LocalDate.parse(item.doneDate);
                        if ("daily".equals(item.recur) && dd.isBefore(today)) {
                            item.done = false;
                            item.doneDate = "";
                            dirty = true;
                        } else if ("weekly".equals(item.recur)) {
                            int dw = dd.get(wf.weekOfWeekBasedYear());
                            int dy = dd.get(wf.weekBasedYear());
                            if (dy < curWeekYear || (dy == curWeekYear && dw < curWeek)) {
                                item.done = false;
                                item.doneDate = "";
                                dirty = true;
                            }
                        }
                    } catch (Exception ignored) {}
                }
                list.add(item);
            }
        } catch (Exception ignored) {}
        if (dirty) saveTodosInternal(list);
        return list;
    }

    private void saveTodosInternal(List<TodoItem> list) {
        JSONArray arr = new JSONArray();
        for (TodoItem t : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", t.id);
                o.put("text", t.text);
                o.put("done", t.done);
                o.put("tag", t.tag);
                o.put("color", t.colorHex);
                o.put("recur", t.recur);
                o.put("doneDate", t.doneDate);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_TODOS, arr.toString()).apply();
    }

    public synchronized TodoItem addTodo(String text, String tag, String colorHex, String recur) {
        List<TodoItem> list = getTodos();
        String r = ("daily".equals(recur) || "weekly".equals(recur)) ? recur : "none";
        TodoItem item = new TodoItem(
                UUID.randomUUID().toString(),
                text == null ? "" : text.trim(),
                false,
                tag == null ? "" : tag.trim(),
                (colorHex == null || !colorHex.startsWith("#")) ? "#38BDF8" : colorHex.trim(),
                r,
                ""
        );
        if (item.text.isEmpty()) return item;
        list.add(0, item);
        saveTodosInternal(list);
        notifyListeners(false);
        return item;
    }

    public synchronized void toggleTodo(String id) {
        List<TodoItem> list = getTodos();
        for (TodoItem t : list) {
            if (t.id.equals(id)) {
                t.done = !t.done;
                t.doneDate = t.done ? LocalDate.now().toString() : "";
                break;
            }
        }
        saveTodosInternal(list);
        notifyListeners(false);
    }

    public synchronized void deleteTodo(String id) {
        List<TodoItem> list = getTodos();
        List<TodoItem> next = new ArrayList<>();
        for (TodoItem t : list) {
            if (!t.id.equals(id)) next.add(t);
        }
        saveTodosInternal(next);
        notifyListeners(false);
    }

    public synchronized void clearDoneTodos() {
        List<TodoItem> list = getTodos();
        List<TodoItem> next = new ArrayList<>();
        for (TodoItem t : list) {
            // Keep recurring chores even if completed today; clear only one-off completed items
            if (!t.done || !"none".equals(t.recur)) next.add(t);
        }
        saveTodosInternal(next);
        notifyListeners(false);
    }

    // ---- Bin Schedules ----

    public synchronized List<BinSchedule> getBins() {
        List<BinSchedule> list = new ArrayList<>();
        String raw = prefs.getString(KEY_BINS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new BinSchedule(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("label", "Bin"),
                        o.optString("color", "#34D399"),
                        o.optInt("everyWeeks", 1),
                        o.optString("anchorDate", LocalDate.now().toString())
                ));
            }
        } catch (Exception ignored) {}
        return list;
    }

    private void saveBinsInternal(List<BinSchedule> list) {
        JSONArray arr = new JSONArray();
        for (BinSchedule b : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", b.id);
                o.put("label", b.label);
                o.put("color", b.colorHex);
                o.put("everyWeeks", b.everyWeeks);
                o.put("anchorDate", b.anchorDate);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_BINS, arr.toString()).apply();
        notifyListeners(false);
    }

    public synchronized void addBin(String label, String colorHex, int everyWeeks, String anchorDate) {
        List<BinSchedule> list = getBins();
        String cleanLabel = normalizeBinType(label);
        String cleanColor = (colorHex != null && colorHex.startsWith("#")) ? colorHex.trim() : defaultBinColor(cleanLabel);
        String cleanAnchor = (anchorDate == null || anchorDate.trim().isEmpty()) ? LocalDate.now().toString() : anchorDate.trim();
        try { LocalDate.parse(cleanAnchor); } catch (Exception e) { cleanAnchor = LocalDate.now().toString(); }
        list.add(new BinSchedule(UUID.randomUUID().toString(), cleanLabel, cleanColor, Math.max(1, Math.min(4, everyWeeks)), cleanAnchor));
        saveBinsInternal(list);
    }

    public static String normalizeBinType(String raw) {
        if (raw == null) return "Green";
        String s = raw.trim();
        if (s.equalsIgnoreCase("Food")) return "Food";
        if (s.equalsIgnoreCase("Green")) return "Green";
        if (s.equalsIgnoreCase("Blue")) return "Blue";
        if (s.equalsIgnoreCase("All")) return "All";
        return s.isEmpty() ? "Green" : s;
    }

    public static String defaultBinColor(String type) {
        if ("Food".equalsIgnoreCase(type)) return "#F59E0B";
        if ("Green".equalsIgnoreCase(type)) return "#22C55E";
        if ("Blue".equalsIgnoreCase(type)) return "#3B82F6";
        if ("All".equalsIgnoreCase(type)) return "#A855F7";
        return "#22C55E";
    }

    public synchronized void deleteBin(String id) {
        List<BinSchedule> list = getBins();
        List<BinSchedule> next = new ArrayList<>();
        for (BinSchedule b : list) {
            if (!b.id.equals(id)) next.add(b);
        }
        saveBinsInternal(next);
    }

    // ---- 5-Day Meal Planner (YYYY-MM-DD -> dinner string) ----

    public synchronized Map<String, String> getMeals() {
        Map<String, String> map = new HashMap<>();
        String raw = prefs.getString(KEY_MEALS, "{}");
        try {
            JSONObject obj = new JSONObject(raw);
            Iterator<String> keys = obj.keys();
            LocalDate cutoff = LocalDate.now().minusDays(2);
            while (keys.hasNext()) {
                String k = keys.next();
                String v = obj.optString(k, "").trim();
                if (!v.isEmpty()) {
                    try {
                        if (!LocalDate.parse(k).isBefore(cutoff)) map.put(k, v);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    public synchronized void setMeals(Map<String, String> updates) {
        Map<String, String> cur = getMeals();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String v = e.getValue() == null ? "" : e.getValue().trim();
            if (v.isEmpty()) cur.remove(e.getKey());
            else cur.put(e.getKey(), v);
        }
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, String> e : cur.entrySet()) {
            try { obj.put(e.getKey(), e.getValue()); } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_MEALS, obj.toString()).apply();
        notifyListeners(false);
    }

    // ---- Family Sticky Note ----

    public synchronized String getStickyNote() {
        return prefs.getString(KEY_NOTE, "").trim();
    }

    public synchronized void setStickyNote(String note) {
        prefs.edit().putString(KEY_NOTE, note == null ? "" : note.trim()).apply();
        notifyListeners(false);
    }

    // ---- Countdowns (Upcoming Milestones) ----

    public synchronized List<CountdownItem> getCountdowns() {
        List<CountdownItem> list = new ArrayList<>();
        String raw = prefs.getString(KEY_COUNTDOWNS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new CountdownItem(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("label", ""),
                        o.optString("targetDate", LocalDate.now().toString()),
                        o.optString("color", "#A78BFA")
                ));
            }
        } catch (Exception ignored) {}
        return list;
    }

    private void saveCountdownsInternal(List<CountdownItem> list) {
        JSONArray arr = new JSONArray();
        for (CountdownItem c : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", c.id);
                o.put("label", c.label);
                o.put("targetDate", c.targetDate);
                o.put("color", c.colorHex);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_COUNTDOWNS, arr.toString()).apply();
        notifyListeners(false);
    }

    public synchronized void addCountdown(String label, String targetDate, String colorHex) {
        if (label == null || label.trim().isEmpty()) return;
        String cleanDate = (targetDate == null || targetDate.trim().isEmpty()) ? LocalDate.now().toString() : targetDate.trim();
        try { LocalDate.parse(cleanDate); } catch (Exception e) { return; }
        String cleanColor = (colorHex == null || !colorHex.startsWith("#")) ? "#A78BFA" : colorHex.trim();
        List<CountdownItem> list = getCountdowns();
        list.add(new CountdownItem(UUID.randomUUID().toString(), label.trim(), cleanDate, cleanColor));
        saveCountdownsInternal(list);
    }

    public synchronized void deleteCountdown(String id) {
        List<CountdownItem> list = getCountdowns();
        List<CountdownItem> next = new ArrayList<>();
        for (CountdownItem c : list) {
            if (!c.id.equals(id)) next.add(c);
        }
        saveCountdownsInternal(next);
    }

    // ---- Active Hours Schedule (default 06:00 to 23:00; outside -> dimmed floating clock) ----

    public synchronized String getActiveStart() {
        return prefs.getString(KEY_ACTIVE_START, DEFAULT_ACTIVE_START);
    }

    public synchronized String getActiveEnd() {
        return prefs.getString(KEY_ACTIVE_END, DEFAULT_ACTIVE_END);
    }

    public synchronized void setActiveHours(String startHHmm, String endHHmm) {
        String s = isValidHHmm(startHHmm) ? startHHmm.trim() : DEFAULT_ACTIVE_START;
        String e = isValidHHmm(endHHmm) ? endHHmm.trim() : DEFAULT_ACTIVE_END;
        prefs.edit().putString(KEY_ACTIVE_START, s).putString(KEY_ACTIVE_END, e).apply();
        notifyListeners(false);
    }

    public synchronized boolean isAutoStartEnabled() {
        return prefs.getBoolean(KEY_AUTO_START, true);
    }

    public synchronized void setAutoStartEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_START, enabled).apply();
        notifyListeners(false);
    }

    public boolean isNightClockTime(java.time.LocalTime now) {
        int cur = now.getHour() * 60 + now.getMinute();
        int start = parseMinutes(getActiveStart(), 6 * 60);
        int end = parseMinutes(getActiveEnd(), 23 * 60);
        if (start == end) return false; // 24h active
        if (start < end) {
            // Normal daytime window e.g. 06:00..23:00 -> active inside [start, end), night outside
            return cur < start || cur >= end;
        } else {
            // Overnight active window e.g. 22:00..06:00
            return cur >= end && cur < start;
        }
    }

    private static boolean isValidHHmm(String s) {
        return s != null && s.trim().matches("^([01]\\d|2[0-3]):[0-5]\\d$");
    }

    private static int parseMinutes(String hhmm, int fallback) {
        try {
            String[] p = hhmm.trim().split(":");
            return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---- Weather config & caches ----

    public synchronized WeatherConfig getWeatherConfig() {
        String city = prefs.getString(KEY_CITY, DEFAULT_CITY);
        double lat = Double.longBitsToDouble(prefs.getLong(KEY_LAT, Double.doubleToLongBits(DEFAULT_LAT)));
        double lon = Double.longBitsToDouble(prefs.getLong(KEY_LON, Double.doubleToLongBits(DEFAULT_LON)));
        return new WeatherConfig(city, lat, lon);
    }

    public synchronized void setWeatherConfig(String city, double lat, double lon) {
        prefs.edit()
                .putString(KEY_CITY, city)
                .putLong(KEY_LAT, Double.doubleToLongBits(lat))
                .putLong(KEY_LON, Double.doubleToLongBits(lon))
                .apply();
        notifyListeners(true);
    }

    public synchronized void saveWeatherCache(String rawJson) {
        prefs.edit().putString(KEY_WEATHER_CACHE, rawJson).apply();
    }

    public synchronized String getWeatherCache() {
        return prefs.getString(KEY_WEATHER_CACHE, null);
    }

    public synchronized void saveEventsCache(String rawJson) {
        prefs.edit().putString(KEY_EVENTS_CACHE, rawJson).apply();
    }

    public synchronized String getEventsCache() {
        return prefs.getString(KEY_EVENTS_CACHE, null);
    }

    public JSONObject exportStateJson() {
        JSONObject root = new JSONObject();
        try {
            JSONArray cals = new JSONArray();
            for (CalendarSource c : getCalendars()) {
                JSONObject o = new JSONObject();
                o.put("id", c.id);
                o.put("name", c.name);
                o.put("url", c.url);
                o.put("color", c.colorHex);
                o.put("enabled", c.enabled);
                cals.put(o);
            }
            root.put("calendars", cals);

            JSONArray todos = new JSONArray();
            for (TodoItem t : getTodos()) {
                JSONObject o = new JSONObject();
                o.put("id", t.id);
                o.put("text", t.text);
                o.put("done", t.done);
                o.put("tag", t.tag);
                o.put("color", t.colorHex);
                o.put("recur", t.recur);
                todos.put(o);
            }
            root.put("todos", todos);

            JSONArray bins = new JSONArray();
            for (BinSchedule b : getBins()) {
                JSONObject o = new JSONObject();
                o.put("id", b.id);
                o.put("label", b.label);
                o.put("color", b.colorHex);
                o.put("everyWeeks", b.everyWeeks);
                o.put("anchorDate", b.anchorDate);
                bins.put(o);
            }
            root.put("bins", bins);

            JSONObject meals = new JSONObject();
            for (Map.Entry<String, String> e : getMeals().entrySet()) {
                meals.put(e.getKey(), e.getValue());
            }
            root.put("meals", meals);
            root.put("stickyNote", getStickyNote());

            JSONArray cds = new JSONArray();
            for (CountdownItem cd : getCountdowns()) {
                JSONObject o = new JSONObject();
                o.put("id", cd.id);
                o.put("label", cd.label);
                o.put("targetDate", cd.targetDate);
                o.put("color", cd.colorHex);
                cds.put(o);
            }
            root.put("countdowns", cds);
            root.put("activeStart", getActiveStart());
            root.put("activeEnd", getActiveEnd());
            root.put("autoStart", isAutoStartEnabled());

            WeatherConfig wc = getWeatherConfig();
            JSONObject w = new JSONObject();
            w.put("city", wc.city);
            w.put("lat", wc.lat);
            w.put("lon", wc.lon);
            root.put("weather", w);
        } catch (Exception ignored) {}
        return root;
    }
}
