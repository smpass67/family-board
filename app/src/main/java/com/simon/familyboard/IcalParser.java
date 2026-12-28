package com.simon.familyboard;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches and parses RFC 5545 Google Calendar .ics feeds into a 5-day family schedule,
 * including multi-day events and RRULE recurrences (DAILY, WEEKLY+BYDAY, MONTHLY, YEARLY, EXDATE).
 */
public final class IcalParser {

    public static final class CalEvent {
        public String title;
        public String location;
        public String calendarName;
        public int color;
        public boolean allDay;
        public long startMillis;
        public long endMillis;
        public LocalDate day; // Which column day this occurrence belongs to

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("title", title);
                o.put("location", location == null ? "" : location);
                o.put("calendarName", calendarName == null ? "" : calendarName);
                o.put("color", color);
                o.put("allDay", allDay);
                o.put("startMillis", startMillis);
                o.put("endMillis", endMillis);
                o.put("day", day.toString());
            } catch (Exception ignored) {}
            return o;
        }

        public static CalEvent fromJson(JSONObject o) {
            CalEvent e = new CalEvent();
            e.title = o.optString("title", "");
            e.location = o.optString("location", "");
            e.calendarName = o.optString("calendarName", "");
            e.color = o.optInt("color", 0xFF38BDF8);
            e.allDay = o.optBoolean("allDay", false);
            e.startMillis = o.optLong("startMillis", 0);
            e.endMillis = o.optLong("endMillis", 0);
            e.day = LocalDate.parse(o.optString("day", LocalDate.now().toString()));
            return e;
        }
    }

    public static final class FetchResult {
        public List<CalEvent> events = new ArrayList<>();
        public String errorSummary = "";
    }

    private static final class RawEvent {
        String uid = "";
        String summary = "";
        String location = "";
        String status = "";
        String dtStartRaw = "";
        String dtStartParams = "";
        String dtEndRaw = "";
        String dtEndParams = "";
        String durationRaw = "";
        String rrule = "";
        String recurrenceIdRaw = "";
        String recurrenceIdParams = "";
        final List<String> exdateLines = new ArrayList<>();
    }

    private static final Map<String, String> WINDOWS_TZ = new HashMap<>();
    static {
        WINDOWS_TZ.put("GMT Standard Time", "Europe/London");
        WINDOWS_TZ.put("W. Europe Standard Time", "Europe/Berlin");
        WINDOWS_TZ.put("Romance Standard Time", "Europe/Paris");
        WINDOWS_TZ.put("Eastern Standard Time", "America/New_York");
        WINDOWS_TZ.put("Central Standard Time", "America/Chicago");
        WINDOWS_TZ.put("Mountain Standard Time", "America/Denver");
        WINDOWS_TZ.put("Pacific Standard Time", "America/Los_Angeles");
        WINDOWS_TZ.put("UTC", "UTC");
    }

    public static FetchResult fetchAll(List<Store.CalendarSource> sources, LocalDate windowStart, int days) {
        FetchResult res = new FetchResult();
        ZoneId localZone = ZoneId.systemDefault();
        LocalDate windowEnd = windowStart.plusDays(days);
        List<String> errors = new ArrayList<>();

        for (Store.CalendarSource src : sources) {
            if (!src.enabled || src.url == null || src.url.trim().isEmpty()) continue;
            try {
                String ics = httpGet(src.url.trim());
                List<CalEvent> parsed = parseIcs(ics, src.name, src.colorInt(), windowStart, windowEnd, localZone);
                res.events.addAll(parsed);
            } catch (Exception ex) {
                errors.add(src.name + ": " + ex.getMessage());
            }
        }

        Collections.sort(res.events, (a, b) -> {
            int d = a.day.compareTo(b.day);
            if (d != 0) return d;
            if (a.allDay != b.allDay) return a.allDay ? -1 : 1;
            return Long.compare(a.startMillis, b.startMillis);
        });
        if (!errors.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < errors.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(errors.get(i));
            }
            res.errorSummary = sb.toString();
        }
        return res;
    }

    public static String serializeEvents(List<CalEvent> events) {
        JSONArray arr = new JSONArray();
        for (CalEvent e : events) arr.put(e.toJson());
        return arr.toString();
    }

    public static List<CalEvent> deserializeEvents(String raw) {
        List<CalEvent> list = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return list;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                list.add(CalEvent.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return list;
    }

    private static String httpGet(String urlStr) throws Exception {
        String current = urlStr;
        for (int hops = 0; hops < 4; hops++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "FamilyBoard/1.0");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null) throw new Exception("Redirect without Location");
                current = loc;
                continue;
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                throw new Exception("HTTP " + code);
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            } finally {
                conn.disconnect();
            }
            return sb.toString();
        }
        throw new Exception("Too many redirects");
    }

    static List<CalEvent> parseIcs(String ics, String calName, int color,
                                   LocalDate windowStart, LocalDate windowEnd, ZoneId localZone) {
        // 1. Unfold folded lines (RFC 5545 section 3.1)
        List<String> lines = unfold(ics);

        // 2. Extract VEVENT blocks
        List<RawEvent> rawEvents = new ArrayList<>();
        RawEvent cur = null;
        int depth = 0;
        for (String line : lines) {
            if (line.equals("BEGIN:VEVENT")) {
                cur = new RawEvent();
                depth = 1;
                continue;
            }
            if (cur == null) continue;
            if (line.startsWith("BEGIN:")) {
                depth++;
                continue;
            }
            if (line.startsWith("END:")) {
                depth--;
                if (depth == 0 && line.equals("END:VEVENT")) {
                    rawEvents.add(cur);
                    cur = null;
                }
                continue;
            }
            if (depth != 1) continue;

            int colon = findPropColon(line);
            if (colon <= 0) continue;
            String left = line.substring(0, colon);
            String val = line.substring(colon + 1);
            int semi = left.indexOf(';');
            String prop = (semi >= 0 ? left.substring(0, semi) : left).toUpperCase(Locale.US);
            String params = semi >= 0 ? left.substring(semi + 1) : "";

            switch (prop) {
                case "UID": cur.uid = val.trim(); break;
                case "SUMMARY": cur.summary = unescape(val.trim()); break;
                case "LOCATION": cur.location = unescape(val.trim()); break;
                case "STATUS": cur.status = val.trim().toUpperCase(Locale.US); break;
                case "DTSTART": cur.dtStartRaw = val.trim(); cur.dtStartParams = params; break;
                case "DTEND": cur.dtEndRaw = val.trim(); cur.dtEndParams = params; break;
                case "DURATION": cur.durationRaw = val.trim(); break;
                case "RRULE": cur.rrule = val.trim(); break;
                case "RECURRENCE-ID": cur.recurrenceIdRaw = val.trim(); cur.recurrenceIdParams = params; break;
                case "EXDATE": cur.exdateLines.add(params + "::" + val.trim()); break;
            }
        }

        // Collect overridden recurrence instances (UID + start day/instant)
        Map<String, Set<Long>> overriddenInstants = new HashMap<>();
        Map<String, Set<LocalDate>> overriddenDates = new HashMap<>();
        for (RawEvent r : rawEvents) {
            if (!r.recurrenceIdRaw.isEmpty() && !r.uid.isEmpty()) {
                ParsedDate pd = parseDate(r.recurrenceIdRaw, r.recurrenceIdParams, localZone);
                if (pd != null) {
                    overriddenInstants.computeIfAbsent(r.uid, k -> new HashSet<>()).add(pd.zdt.toInstant().toEpochMilli());
                    overriddenDates.computeIfAbsent(r.uid, k -> new HashSet<>()).add(pd.zdt.toLocalDate());
                }
            }
        }

        long winStartMs = windowStart.atStartOfDay(localZone).toInstant().toEpochMilli();
        long winEndMs = windowEnd.atStartOfDay(localZone).toInstant().toEpochMilli();

        List<CalEvent> out = new ArrayList<>();
        for (RawEvent r : rawEvents) {
            if ("CANCELLED".equals(r.status)) continue;
            if (r.dtStartRaw.isEmpty()) continue;

            ParsedDate start = parseDate(r.dtStartRaw, r.dtStartParams, localZone);
            if (start == null) continue;

            long durationMs = computeDurationMs(start, r.dtEndRaw, r.dtEndParams, r.durationRaw, localZone);
            String title = r.summary.isEmpty() ? "(No title)" : r.summary;

            if (r.rrule.isEmpty()) {
                emitSpanningDays(out, title, r.location, calName, color, start.allDay,
                        start.zdt, durationMs, windowStart, windowEnd, localZone);
            } else {
                Set<Long> exInstants = new HashSet<>();
                Set<LocalDate> exDates = new HashSet<>();
                for (String exLine : r.exdateLines) {
                    int sep = exLine.indexOf("::");
                    String p = sep >= 0 ? exLine.substring(0, sep) : "";
                    String v = sep >= 0 ? exLine.substring(sep + 2) : exLine;
                    for (String tok : v.split(",")) {
                        ParsedDate ex = parseDate(tok.trim(), p, localZone);
                        if (ex != null) {
                            exInstants.add(ex.zdt.toInstant().toEpochMilli());
                            exDates.add(ex.zdt.toLocalDate());
                        }
                    }
                }
                if (overriddenInstants.containsKey(r.uid)) exInstants.addAll(overriddenInstants.get(r.uid));
                if (overriddenDates.containsKey(r.uid)) exDates.addAll(overriddenDates.get(r.uid));

                expandRrule(out, r.rrule, title, r.location, calName, color, start, durationMs,
                        exInstants, exDates, windowStart, windowEnd, winStartMs, winEndMs, localZone);
            }
        }
        return out;
    }

    private static void emitSpanningDays(List<CalEvent> out, String title, String location, String calName,
                                         int color, boolean allDay, ZonedDateTime startLocal, long durationMs,
                                         LocalDate windowStart, LocalDate windowEnd, ZoneId localZone) {
        long startMs = startLocal.toInstant().toEpochMilli();
        long endMs = startMs + Math.max(durationMs, allDay ? 86_400_000L : 60_000L);
        long winStartMs = windowStart.atStartOfDay(localZone).toInstant().toEpochMilli();
        long winEndMs = windowEnd.atStartOfDay(localZone).toInstant().toEpochMilli();
        if (endMs <= winStartMs || startMs >= winEndMs) return;

        LocalDate firstDay = startLocal.toLocalDate();
        // For all-day events or events ending at midnight, end is exclusive
        ZonedDateTime endZdt = Instant.ofEpochMilli(endMs - 1).atZone(localZone);
        LocalDate lastDay = endZdt.toLocalDate();
        if (lastDay.isBefore(firstDay)) lastDay = firstDay;

        LocalDate d = firstDay.isBefore(windowStart) ? windowStart : firstDay;
        LocalDate cap = lastDay.isAfter(windowEnd.minusDays(1)) ? windowEnd.minusDays(1) : lastDay;
        while (!d.isAfter(cap)) {
            CalEvent ev = new CalEvent();
            ev.title = title;
            ev.location = location;
            ev.calendarName = calName;
            ev.color = color;
            ev.allDay = allDay || (!d.equals(firstDay) && !d.equals(lastDay));
            ev.startMillis = startMs;
            ev.endMillis = endMs;
            ev.day = d;
            out.add(ev);
            d = d.plusDays(1);
        }
    }

    private static void expandRrule(List<CalEvent> out, String rrule, String title, String location, String calName,
                                    int color, ParsedDate start, long durationMs,
                                    Set<Long> exInstants, Set<LocalDate> exDates,
                                    LocalDate windowStart, LocalDate windowEnd,
                                    long winStartMs, long winEndMs, ZoneId localZone) {
        Map<String, String> parts = new HashMap<>();
        for (String kv : rrule.split(";")) {
            int eq = kv.indexOf('=');
            if (eq > 0) parts.put(kv.substring(0, eq).toUpperCase(Locale.US), kv.substring(eq + 1).trim());
        }
        String freq = parts.getOrDefault("FREQ", "");
        int interval = 1;
        try { interval = Math.max(1, Integer.parseInt(parts.getOrDefault("INTERVAL", "1"))); } catch (Exception ignored) {}
        int countLimit = Integer.MAX_VALUE;
        if (parts.containsKey("COUNT")) {
            try { countLimit = Integer.parseInt(parts.get("COUNT")); } catch (Exception ignored) {}
        }
        long untilMs = Long.MAX_VALUE;
        if (parts.containsKey("UNTIL")) {
            ParsedDate u = parseDate(parts.get("UNTIL"), "", localZone);
            if (u != null) {
                untilMs = u.allDay
                        ? u.zdt.toLocalDate().plusDays(1).atStartOfDay(localZone).toInstant().toEpochMilli() - 1
                        : u.zdt.toInstant().toEpochMilli();
            }
        }
        String byDayRaw = parts.getOrDefault("BYDAY", "");
        Set<DayOfWeek> byDays = new HashSet<>();
        int nthWeekday = 0;
        DayOfWeek nthDow = null;
        if (!byDayRaw.isEmpty()) {
            Pattern p = Pattern.compile("^([+-]?\\d+)?(MO|TU|WE|TH|FR|SA|SU)$");
            for (String tok : byDayRaw.split(",")) {
                Matcher m = p.matcher(tok.trim().toUpperCase(Locale.US));
                if (m.matches()) {
                    DayOfWeek dow = parseDow(m.group(2));
                    if (dow != null) {
                        byDays.add(dow);
                        if (m.group(1) != null && !m.group(1).isEmpty()) {
                            nthWeekday = Integer.parseInt(m.group(1));
                            nthDow = dow;
                        }
                    }
                }
            }
        }

        ZoneId origZone = start.origZone != null ? start.origZone : localZone;
        LocalDate startDate = start.origDate;
        LocalTime startTime = start.origTime;

        // Fast-forward safely when no COUNT limit and start is far in the past
        LocalDate curDate = startDate;
        int emittedCount = 0;
        LocalDate searchStart = windowStart.minusDays(7);
        if (countLimit == Integer.MAX_VALUE && curDate.isBefore(searchStart)) {
            if ("DAILY".equals(freq)) {
                long diff = java.time.temporal.ChronoUnit.DAYS.between(curDate, searchStart);
                long steps = (diff / interval) * interval;
                curDate = curDate.plusDays(steps);
            } else if ("WEEKLY".equals(freq)) {
                long diffWeeks = java.time.temporal.ChronoUnit.WEEKS.between(curDate, searchStart);
                long steps = (diffWeeks / interval) * interval;
                curDate = curDate.plusWeeks(steps);
            } else if ("MONTHLY".equals(freq)) {
                long diffMonths = java.time.temporal.ChronoUnit.MONTHS.between(curDate.withDayOfMonth(1), searchStart.withDayOfMonth(1));
                long steps = Math.max(0, (diffMonths / interval - 1) * interval);
                curDate = curDate.plusMonths(steps);
            } else if ("YEARLY".equals(freq)) {
                long diffYears = searchStart.getYear() - curDate.getYear();
                long steps = Math.max(0, (diffYears / interval - 1) * interval);
                curDate = curDate.plusYears(steps);
            }
        }

        int safety = 0;
        while (safety++ < 4000 && emittedCount < countLimit) {
            if ("WEEKLY".equals(freq) && !byDays.isEmpty()) {
                // Iterate days in this week (Mon..Sun)
                LocalDate weekMon = curDate.with(DayOfWeek.MONDAY);
                boolean stop = false;
                for (int i = 0; i < 7; i++) {
                    LocalDate cand = weekMon.plusDays(i);
                    if (cand.isBefore(startDate)) continue;
                    if (!byDays.contains(cand.getDayOfWeek())) continue;
                    ZonedDateTime z = ZonedDateTime.of(cand, startTime, origZone).withZoneSameInstant(localZone);
                    long ms = z.toInstant().toEpochMilli();
                    if (ms > untilMs || ms >= winEndMs) { stop = true; break; }
                    emittedCount++;
                    if (emittedCount > countLimit) { stop = true; break; }
                    if (ms + durationMs > winStartMs && !isExcluded(ms, z.toLocalDate(), start.allDay, exInstants, exDates)) {
                        emitSpanningDays(out, title, location, calName, color, start.allDay,
                                z, durationMs, windowStart, windowEnd, localZone);
                    }
                }
                if (stop) break;
                curDate = curDate.plusWeeks(interval);
            } else {
                LocalDate cand = curDate;
                if ("MONTHLY".equals(freq) && nthDow != null && nthWeekday != 0) {
                    cand = nthWeekdayOfMonth(curDate.getYear(), curDate.getMonthValue(), nthDow, nthWeekday);
                }
                if (cand != null && !cand.isBefore(startDate)) {
                    ZonedDateTime z = ZonedDateTime.of(cand, startTime, origZone).withZoneSameInstant(localZone);
                    long ms = z.toInstant().toEpochMilli();
                    if (ms > untilMs || ms >= winEndMs) break;
                    emittedCount++;
                    if (ms + durationMs > winStartMs && !isExcluded(ms, z.toLocalDate(), start.allDay, exInstants, exDates)) {
                        emitSpanningDays(out, title, location, calName, color, start.allDay,
                                z, durationMs, windowStart, windowEnd, localZone);
                    }
                }
                switch (freq) {
                    case "DAILY": curDate = curDate.plusDays(interval); break;
                    case "WEEKLY": curDate = curDate.plusWeeks(interval); break;
                    case "MONTHLY": curDate = curDate.plusMonths(interval); break;
                    case "YEARLY": curDate = curDate.plusYears(interval); break;
                    default: return;
                }
            }
        }
    }

    private static boolean isExcluded(long ms, LocalDate day, boolean allDay, Set<Long> exInstants, Set<LocalDate> exDates) {
        if (exInstants.contains(ms)) return true;
        return allDay && exDates.contains(day);
    }

    private static LocalDate nthWeekdayOfMonth(int year, int month, DayOfWeek dow, int nth) {
        LocalDate first = LocalDate.of(year, month, 1);
        if (nth > 0) {
            int offset = (dow.getValue() - first.getDayOfWeek().getValue() + 7) % 7;
            int day = 1 + offset + (nth - 1) * 7;
            if (day > first.lengthOfMonth()) return null;
            return LocalDate.of(year, month, day);
        } else {
            LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
            int offset = (last.getDayOfWeek().getValue() - dow.getValue() + 7) % 7;
            int day = last.getDayOfMonth() - offset + (nth + 1) * 7;
            if (day < 1) return null;
            return LocalDate.of(year, month, day);
        }
    }

    private static DayOfWeek parseDow(String s) {
        switch (s) {
            case "MO": return DayOfWeek.MONDAY;
            case "TU": return DayOfWeek.TUESDAY;
            case "WE": return DayOfWeek.WEDNESDAY;
            case "TH": return DayOfWeek.THURSDAY;
            case "FR": return DayOfWeek.FRIDAY;
            case "SA": return DayOfWeek.SATURDAY;
            case "SU": return DayOfWeek.SUNDAY;
            default: return null;
        }
    }

    private static final class ParsedDate {
        ZonedDateTime zdt;
        ZoneId origZone;
        LocalDate origDate;
        LocalTime origTime;
        boolean allDay;
    }

    private static ParsedDate parseDate(String raw, String params, ZoneId localZone) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            ParsedDate pd = new ParsedDate();
            if (raw.length() == 8 || params.toUpperCase(Locale.US).contains("VALUE=DATE")) {
                String d8 = raw.length() >= 8 ? raw.substring(0, 8) : raw;
                LocalDate ld = LocalDate.parse(d8, DateTimeFormatter.BASIC_ISO_DATE);
                pd.allDay = true;
                pd.origDate = ld;
                pd.origTime = LocalTime.MIDNIGHT;
                pd.origZone = localZone;
                pd.zdt = ld.atStartOfDay(localZone);
                return pd;
            }
            boolean utc = raw.endsWith("Z");
            String clean = utc ? raw.substring(0, raw.length() - 1) : raw;
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.US);
            LocalDateTime ldt = LocalDateTime.parse(clean, fmt);
            ZoneId zone = utc ? ZoneId.of("UTC") : extractTz(params, localZone);
            pd.allDay = false;
            pd.origDate = ldt.toLocalDate();
            pd.origTime = ldt.toLocalTime();
            pd.origZone = zone;
            pd.zdt = ZonedDateTime.of(ldt, zone).withZoneSameInstant(localZone);
            return pd;
        } catch (Exception e) {
            return null;
        }
    }

    private static ZoneId extractTz(String params, ZoneId fallback) {
        if (params == null || params.isEmpty()) return fallback;
        for (String p : params.split(";")) {
            if (p.toUpperCase(Locale.US).startsWith("TZID=")) {
                String tz = p.substring(5).replace("\"", "").trim();
                if (WINDOWS_TZ.containsKey(tz)) tz = WINDOWS_TZ.get(tz);
                try { return ZoneId.of(tz); } catch (Exception ignored) {}
            }
        }
        return fallback;
    }

    private static long computeDurationMs(ParsedDate start, String dtEndRaw, String dtEndParams,
                                          String durationRaw, ZoneId localZone) {
        if (dtEndRaw != null && !dtEndRaw.isEmpty()) {
            ParsedDate end = parseDate(dtEndRaw, dtEndParams, localZone);
            if (end != null) {
                long diff = end.zdt.toInstant().toEpochMilli() - start.zdt.toInstant().toEpochMilli();
                if (diff > 0) return diff;
            }
        }
        if (durationRaw != null && !durationRaw.isEmpty()) {
            try {
                // Convert P1W to P7D for java.time.Duration
                String d = durationRaw.toUpperCase(Locale.US);
                Matcher wm = Pattern.compile("^P(\\d+)W$").matcher(d);
                if (wm.matches()) {
                    return Long.parseLong(wm.group(1)) * 7L * 86_400_000L;
                }
                return Duration.parse(d).toMillis();
            } catch (Exception ignored) {}
        }
        return start.allDay ? 86_400_000L : 3_600_000L;
    }

    private static List<String> unfold(String ics) {
        List<String> out = new ArrayList<>();
        String[] rawLines = ics.replace("\r\n", "\n").replace("\r", "\n").split("\n");
        StringBuilder cur = null;
        for (String l : rawLines) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && cur != null) {
                cur.append(l.substring(1));
            } else {
                if (cur != null) out.add(cur.toString());
                cur = new StringBuilder(l);
            }
        }
        if (cur != null) out.add(cur.toString());
        return out;
    }

    private static int findPropColon(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') inQuotes = !inQuotes;
            else if (c == ':' && !inQuotes) return i;
        }
        return -1;
    }

    private static String unescape(String s) {
        return s.replace("\\n", " ").replace("\\N", " ")
                .replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\");
    }
}
