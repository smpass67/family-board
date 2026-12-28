package com.simon.familyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Persistent app state (calendars, to-dos, weather config, and last-fetched caches).
 */
public final class Store {
    private static final String PREFS = "family_board_prefs";
    private static final String KEY_CALENDARS = "calendars_json";
    private static final String KEY_TODOS = "todos_json";
    private static final String KEY_TODOS_INIT = "todos_seeded";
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

        public TodoItem(String id, String text, boolean done, String tag, String colorHex) {
            this.id = id;
            this.text = text;
            this.done = done;
            this.tag = tag;
            this.colorHex = colorHex;
        }

        public int colorInt() {
            try { return Color.parseColor(colorHex); } catch (Exception e) { return 0xFF38BDF8; }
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
                "Scan Setup QR from your phone to add Google Calendar", false, "Setup", "#38BDF8"));
        seed.add(new TodoItem(UUID.randomUUID().toString(),
                "Press OK on any task to mark it done", false, "Tip", "#34D399"));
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

    // ---- To-Dos ----

    public synchronized List<TodoItem> getTodos() {
        List<TodoItem> list = new ArrayList<>();
        String raw = prefs.getString(KEY_TODOS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new TodoItem(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("text", ""),
                        o.optBoolean("done", false),
                        o.optString("tag", ""),
                        o.optString("color", "#38BDF8")
                ));
            }
        } catch (Exception ignored) {}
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
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs.edit().putString(KEY_TODOS, arr.toString()).apply();
    }

    public synchronized TodoItem addTodo(String text, String tag, String colorHex) {
        List<TodoItem> list = getTodos();
        TodoItem item = new TodoItem(
                UUID.randomUUID().toString(),
                text == null ? "" : text.trim(),
                false,
                tag == null ? "" : tag.trim(),
                (colorHex == null || !colorHex.startsWith("#")) ? "#38BDF8" : colorHex.trim()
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
            if (t.id.equals(id)) { t.done = !t.done; break; }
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
            if (!t.done) next.add(t);
        }
        saveTodosInternal(next);
        notifyListeners(false);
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
                todos.put(o);
            }
            root.put("todos", todos);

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
