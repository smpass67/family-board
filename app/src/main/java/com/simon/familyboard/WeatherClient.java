package com.simon.familyboard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fetches Today + next 5 days weather from Open-Meteo (free, no API key) in Celsius & mph,
 * including sunrise/sunset times and derived smart alerts (frost, umbrella, wind, snow).
 */
public final class WeatherClient {

    public enum IconType {
        SUN, MOON, PARTLY_CLOUDY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, STORM
    }

    public static final class DayForecast {
        public LocalDate date;
        public int wmoCode;
        public int tempMax;
        public int tempMin;
        public int rainChance;
    }

    public static final class WeatherData {
        public String city;
        public int currentTemp;
        public int feelsLike;
        public int currentWmoCode;
        public boolean isDay;
        public int windMph;
        public int todayRainChance;
        public int todayMax;
        public int todayMin;
        public String sunrise = "";
        public String sunset = "";
        public final List<DayForecast> nextDays = new ArrayList<>();
        public long fetchedAt;

        /** Returns a short actionable alert label if weather warrants one, or empty string. */
        public String smartAlert() {
            if ((currentWmoCode >= 71 && currentWmoCode <= 77) || currentWmoCode == 85 || currentWmoCode == 86) {
                return "Snow";
            }
            if (currentWmoCode >= 95) {
                return "Storm alert";
            }
            int tomorrowMin = nextDays.isEmpty() ? 99 : nextDays.get(0).tempMin;
            if (todayMin <= 1 || tomorrowMin <= 1) {
                return "Frost tonight";
            }
            if (todayRainChance >= 50 || (currentWmoCode >= 51 && currentWmoCode <= 67)
                    || (currentWmoCode >= 80 && currentWmoCode <= 82)) {
                return "Umbrella needed";
            }
            if (windMph >= 20) {
                return "Windy " + windMph + " mph";
            }
            return "";
        }
    }

    public static String fetchRaw(double lat, double lon) throws Exception {
        String urlStr = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f"
                        + "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,is_day"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset"
                        + "&wind_speed_unit=mph&timezone=auto&forecast_days=6",
                lat, lon);
        return httpGet(urlStr);
    }

    public static String searchCityRaw(String query) throws Exception {
        String q = URLEncoder.encode(query.trim(), "UTF-8");
        String urlStr = "https://geocoding-api.open-meteo.com/v1/search?name=" + q + "&count=6&language=en&format=json";
        return httpGet(urlStr);
    }

    public static WeatherData parse(String city, String rawJson) {
        if (rawJson == null || rawJson.isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(rawJson);
            JSONObject cur = root.getJSONObject("current");
            JSONObject daily = root.getJSONObject("daily");

            WeatherData wd = new WeatherData();
            wd.city = city;
            wd.currentTemp = (int) Math.round(cur.optDouble("temperature_2m", 0));
            wd.feelsLike = (int) Math.round(cur.optDouble("apparent_temperature", wd.currentTemp));
            wd.currentWmoCode = cur.optInt("weather_code", 0);
            wd.isDay = cur.optInt("is_day", 1) == 1;
            wd.windMph = (int) Math.round(cur.optDouble("wind_speed_10m", 0));
            wd.fetchedAt = System.currentTimeMillis();

            JSONArray dates = daily.getJSONArray("time");
            JSONArray codes = daily.getJSONArray("weather_code");
            JSONArray maxs = daily.getJSONArray("temperature_2m_max");
            JSONArray mins = daily.getJSONArray("temperature_2m_min");
            JSONArray probs = daily.optJSONArray("precipitation_probability_max");
            JSONArray rises = daily.optJSONArray("sunrise");
            JSONArray sets = daily.optJSONArray("sunset");

            if (rises != null && rises.length() > 0) wd.sunrise = extractHHmm(rises.optString(0, ""));
            if (sets != null && sets.length() > 0) wd.sunset = extractHHmm(sets.optString(0, ""));

            for (int i = 0; i < dates.length(); i++) {
                int mx = (int) Math.round(maxs.optDouble(i, 0));
                int mn = (int) Math.round(mins.optDouble(i, 0));
                int pr = probs != null ? probs.optInt(i, 0) : 0;
                if (i == 0) {
                    wd.todayMax = mx;
                    wd.todayMin = mn;
                    wd.todayRainChance = pr;
                } else {
                    DayForecast df = new DayForecast();
                    df.date = LocalDate.parse(dates.getString(i));
                    df.wmoCode = codes.optInt(i, 0);
                    df.tempMax = mx;
                    df.tempMin = mn;
                    df.rainChance = pr;
                    wd.nextDays.add(df);
                }
            }
            return wd;
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractHHmm(String iso) {
        if (iso == null) return "";
        int t = iso.indexOf('T');
        if (t >= 0 && iso.length() >= t + 6) return iso.substring(t + 1, t + 6);
        return "";
    }

    public static IconType iconFor(int wmo, boolean isDay) {
        if (wmo == 0) return isDay ? IconType.SUN : IconType.MOON;
        if (wmo == 1 || wmo == 2) return IconType.PARTLY_CLOUDY;
        if (wmo == 3) return IconType.CLOUDY;
        if (wmo == 45 || wmo == 48) return IconType.FOG;
        if (wmo >= 51 && wmo <= 57) return IconType.DRIZZLE;
        if ((wmo >= 61 && wmo <= 67) || (wmo >= 80 && wmo <= 82)) return IconType.RAIN;
        if ((wmo >= 71 && wmo <= 77) || wmo == 85 || wmo == 86) return IconType.SNOW;
        if (wmo >= 95) return IconType.STORM;
        return IconType.CLOUDY;
    }

    public static String describe(int wmo) {
        switch (wmo) {
            case 0: return "Clear";
            case 1: return "Mainly clear";
            case 2: return "Partly cloudy";
            case 3: return "Overcast";
            case 45: case 48: return "Foggy";
            case 51: case 53: case 55: return "Drizzle";
            case 56: case 57: return "Freezing drizzle";
            case 61: return "Light rain";
            case 63: return "Rain";
            case 65: return "Heavy rain";
            case 66: case 67: return "Freezing rain";
            case 71: case 73: case 75: case 77: return "Snow";
            case 80: case 81: case 82: return "Showers";
            case 85: case 86: return "Snow showers";
            case 95: case 96: case 99: return "Thunderstorm";
            default: return "Cloudy";
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("User-Agent", "FamilyBoard/1.0");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            conn.disconnect();
            throw new Exception("HTTP " + code);
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        } finally {
            conn.disconnect();
        }
        return sb.toString();
    }
}
