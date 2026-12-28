package com.simon.familyboard;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared dark-mode 16:9 Family Dashboard view used by both MainActivity (always-on app)
 * and FamilyBoardDream (Fire TV screensaver).
 *
 * Layout:
 *  - Top Strip: Live Clock + Date (left) | Today Weather + 5-Day Forecast Strip (center-right) | Setup pill
 *  - Main Body: 5-Column Family Calendar (left 72%) | Family To-Do List (right 28%)
 */
public final class DashboardView extends FrameLayout implements Store.Listener {

    private static final int BG_CANVAS = 0xFF090D16;
    private static final int BG_CARD = 0xFF111827;
    private static final int BG_TODAY = 0xFF132036;
    private static final int BG_EVENT = 0xFF1A2438;
    private static final int BORDER_CARD = 0xFF1F2B40;
    private static final int ACCENT_CYAN = 0xFF38BDF8;
    private static final int TEXT_PRIMARY = 0xFFF8FAFC;
    private static final int TEXT_SECONDARY = 0xFF94A3B8;
    private static final int TEXT_MUTED = 0xFF64748B;

    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.UK);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.UK);
    private static final DateTimeFormatter DAY_SHORT = DateTimeFormatter.ofPattern("EEE", Locale.UK);
    private static final DateTimeFormatter DAY_NUM = DateTimeFormatter.ofPattern("d MMM", Locale.UK);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm", Locale.UK);

    private final boolean interactive;
    private final Store store;
    private final float d;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newFixedThreadPool(2);

    private final LinearLayout container;
    private final TextView clockView;
    private final TextView dateView;

    // Weather views
    private final WeatherIconView todayIcon;
    private final TextView todayTemp;
    private final TextView todayCity;
    private final TextView todayMeta;
    private final LinearLayout forecastStrip;

    // Calendar & To-do containers
    private final LinearLayout calendarColumnsRow;
    private final TextView calendarHintBar;
    private final LinearLayout todoListContainer;
    private final TextView todoBadge;
    private final TextView todoFooter;
    private TextView setupPill;

    private volatile List<IcalParser.CalEvent> currentEvents = new ArrayList<>();
    private volatile String lastCalError = "";
    private volatile WeatherClient.WeatherData currentWeather;
    private int shiftStep = 0;

    private static final float[][] PIXEL_SHIFTS = {
            {0f, 0f}, {3f, 0f}, {3f, 3f}, {0f, 3f}, {-3f, 3f}, {-3f, 0f}, {-3f, -3f}, {0f, -3f}
    };

    private final Runnable clockTicker = new Runnable() {
        @Override public void run() {
            updateClock();
            ui.postDelayed(this, 15_000L);
        }
    };

    private final Runnable pixelShifter = new Runnable() {
        @Override public void run() {
            shiftStep = (shiftStep + 1) % PIXEL_SHIFTS.length;
            container.animate()
                    .translationX(PIXEL_SHIFTS[shiftStep][0])
                    .translationY(PIXEL_SHIFTS[shiftStep][1])
                    .setDuration(600)
                    .start();
            ui.postDelayed(this, 180_000L); // Gentle anti-burn-in drift every 3 min
        }
    };

    private final Runnable calendarRefresher = new Runnable() {
        @Override public void run() {
            refreshCalendarsAsync();
            ui.postDelayed(this, 15 * 60_000L); // Every 15 min
        }
    };

    private final Runnable weatherRefresher = new Runnable() {
        @Override public void run() {
            refreshWeatherAsync();
            ui.postDelayed(this, 30 * 60_000L); // Every 30 min
        }
    };

    public DashboardView(Context ctx, boolean interactive) {
        super(ctx);
        this.interactive = interactive;
        this.store = Store.get(ctx);
        this.d = ctx.getResources().getDisplayMetrics().density;

        setBackgroundColor(BG_CANVAS);

        container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(24);
        int padV = dp(18);
        container.setPadding(padH, padV, padH, padV);
        addView(container, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===================== TOP STRIP =====================
        LinearLayout topStrip = new LinearLayout(ctx);
        topStrip.setOrientation(LinearLayout.HORIZONTAL);
        topStrip.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(14);
        container.addView(topStrip, topLp);

        // Left: Clock & Date
        LinearLayout clockBox = new LinearLayout(ctx);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockView = new TextView(ctx);
        clockView.setTextColor(TEXT_PRIMARY);
        clockView.setTextSize(42);
        clockView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockView.setIncludeFontPadding(false);
        clockBox.addView(clockView);

        dateView = new TextView(ctx);
        dateView.setTextColor(TEXT_SECONDARY);
        dateView.setTextSize(13);
        dateView.setAllCaps(true);
        dateView.setLetterSpacing(0.08f);
        clockBox.addView(dateView);

        LinearLayout.LayoutParams clockLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clockLp.rightMargin = dp(22);
        topStrip.addView(clockBox, clockLp);

        // Center-Right: Weather Card (Today + next 5 days)
        LinearLayout weatherCard = new LinearLayout(ctx);
        weatherCard.setOrientation(LinearLayout.HORIZONTAL);
        weatherCard.setGravity(Gravity.CENTER_VERTICAL);
        weatherCard.setPadding(dp(14), dp(10), dp(14), dp(10));
        weatherCard.setBackground(roundRect(BG_CARD, BORDER_CARD, 14));
        LinearLayout.LayoutParams wxCardLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topStrip.addView(weatherCard, wxCardLp);

        // Today Weather block
        LinearLayout todayBlock = new LinearLayout(ctx);
        todayBlock.setOrientation(LinearLayout.HORIZONTAL);
        todayBlock.setGravity(Gravity.CENTER_VERTICAL);

        todayIcon = new WeatherIconView(ctx);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        tiLp.rightMargin = dp(10);
        todayBlock.addView(todayIcon, tiLp);

        todayTemp = new TextView(ctx);
        todayTemp.setText("--°");
        todayTemp.setTextColor(TEXT_PRIMARY);
        todayTemp.setTextSize(34);
        todayTemp.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        todayTemp.setIncludeFontPadding(false);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ttLp.rightMargin = dp(12);
        todayBlock.addView(todayTemp, ttLp);

        LinearLayout todayTextCol = new LinearLayout(ctx);
        todayTextCol.setOrientation(LinearLayout.VERTICAL);
        todayCity = new TextView(ctx);
        todayCity.setText(store.getWeatherConfig().city);
        todayCity.setTextColor(TEXT_PRIMARY);
        todayCity.setTextSize(13);
        todayCity.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        todayCity.setSingleLine(true);
        todayTextCol.addView(todayCity);

        todayMeta = new TextView(ctx);
        todayMeta.setText("Loading weather...");
        todayMeta.setTextColor(TEXT_SECONDARY);
        todayMeta.setTextSize(11f);
        todayMeta.setMaxLines(2);
        todayMeta.setLineSpacing(dp(1.5f), 1f);
        todayTextCol.addView(todayMeta);
        todayBlock.addView(todayTextCol);

        weatherCard.addView(todayBlock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Vertical divider inside Weather Card
        View vDiv = new View(ctx);
        vDiv.setBackgroundColor(BORDER_CARD);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(1), dp(42));
        divLp.leftMargin = dp(16);
        divLp.rightMargin = dp(12);
        weatherCard.addView(vDiv, divLp);

        // 5-Day Forecast Strip
        forecastStrip = new LinearLayout(ctx);
        forecastStrip.setOrientation(LinearLayout.HORIZONTAL);
        forecastStrip.setGravity(Gravity.CENTER_VERTICAL);
        weatherCard.addView(forecastStrip, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Far-right Setup / QR pill (only in interactive app mode)
        if (interactive) {
            setupPill = new TextView(ctx);
            setupPill.setText("Setup");
            setupPill.setTextColor(TEXT_SECONDARY);
            setupPill.setTextSize(12.5f);
            setupPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            setupPill.setPadding(dp(14), dp(10), dp(14), dp(10));
            setupPill.setFocusable(true);
            setupPill.setClickable(true);
            styleSetupPill(false);
            setupPill.setOnFocusChangeListener((v, f) -> styleSetupPill(f));
            setupPill.setOnClickListener(v -> openQrSetup());
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            spLp.leftMargin = dp(12);
            topStrip.addView(setupPill, spLp);
        }

        // ===================== MAIN AREA (72% Calendar / 28% To-Do) =====================
        LinearLayout mainRow = new LinearLayout(ctx);
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        container.addView(mainRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Left 72%: 5-Day Family Calendar Wrapper
        LinearLayout calWrapper = new LinearLayout(ctx);
        calWrapper.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams calWrapLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 72f);
        calWrapLp.rightMargin = dp(14);
        mainRow.addView(calWrapper, calWrapLp);

        calendarColumnsRow = new LinearLayout(ctx);
        calendarColumnsRow.setOrientation(LinearLayout.HORIZONTAL);
        calWrapper.addView(calendarColumnsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        calendarHintBar = new TextView(ctx);
        calendarHintBar.setTextColor(TEXT_SECONDARY);
        calendarHintBar.setTextSize(11.5f);
        calendarHintBar.setPadding(dp(12), dp(6), dp(12), dp(6));
        calendarHintBar.setBackground(roundRect(0xFF0E1726, BORDER_CARD, 8));
        calendarHintBar.setVisibility(GONE);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(8);
        calWrapper.addView(calendarHintBar, hintLp);

        // Right 28%: Family To-Do Card
        LinearLayout todoCard = new LinearLayout(ctx);
        todoCard.setOrientation(LinearLayout.VERTICAL);
        todoCard.setPadding(dp(14), dp(12), dp(14), dp(10));
        todoCard.setBackground(roundRect(BG_CARD, BORDER_CARD, 14));
        mainRow.addView(todoCard, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 28f));

        LinearLayout todoHeader = new LinearLayout(ctx);
        todoHeader.setOrientation(LinearLayout.HORIZONTAL);
        todoHeader.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        thLp.bottomMargin = dp(10);
        todoCard.addView(todoHeader, thLp);

        TextView todoTitle = new TextView(ctx);
        todoTitle.setText("TO-DO");
        todoTitle.setTextColor(TEXT_PRIMARY);
        todoTitle.setTextSize(13.5f);
        todoTitle.setLetterSpacing(0.10f);
        todoTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        todoHeader.addView(todoTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        todoBadge = new TextView(ctx);
        todoBadge.setText("0");
        todoBadge.setTextColor(ACCENT_CYAN);
        todoBadge.setTextSize(11.5f);
        todoBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        todoBadge.setPadding(dp(8), dp(2), dp(8), dp(2));
        todoBadge.setBackground(roundRect(0xFF0F2740, 0xFF1E4A73, 10));
        todoHeader.addView(todoBadge);

        ScrollView todoScroll = new ScrollView(ctx);
        todoScroll.setVerticalScrollBarEnabled(false);
        todoListContainer = new LinearLayout(ctx);
        todoListContainer.setOrientation(LinearLayout.VERTICAL);
        todoScroll.addView(todoListContainer, new ScrollView.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        todoCard.addView(todoScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        todoFooter = new TextView(ctx);
        todoFooter.setTextColor(TEXT_MUTED);
        todoFooter.setTextSize(10.5f);
        todoFooter.setSingleLine(true);
        todoFooter.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tfLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tfLp.topMargin = dp(8);
        todoCard.addView(todoFooter, tfLp);

        // Hydrate cached data immediately so first frame is never blank
        loadCachedData();
        updateClock();
        renderWeather();
        renderCalendars();
        renderTodos();
    }

    public void openQrSetup() {
        if (!interactive) return;
        QrDialog.show(getContext(), () -> {
            refreshCalendarsAsync();
            refreshWeatherAsync();
        });
    }

    public void startLoops() {
        Store.addListener(this);
        ui.removeCallbacksAndMessages(null);
        ui.post(clockTicker);
        ui.postDelayed(pixelShifter, 180_000L);
        ui.post(calendarRefresher);
        ui.post(weatherRefresher);
    }

    public void stopLoops() {
        Store.removeListener(this);
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    public void onDataChanged(boolean refreshRemote) {
        renderTodos();
        if (refreshRemote) {
            refreshCalendarsAsync();
            refreshWeatherAsync();
        } else {
            renderCalendars();
        }
    }

    private void loadCachedData() {
        String wRaw = store.getWeatherCache();
        if (wRaw != null) {
            currentWeather = WeatherClient.parse(store.getWeatherConfig().city, wRaw);
        }
        String eRaw = store.getEventsCache();
        if (eRaw != null) {
            currentEvents = IcalParser.deserializeEvents(eRaw);
        }
    }

    private void updateClock() {
        clockView.setText(LocalTime.now().format(CLOCK_FMT));
        dateView.setText(LocalDate.now().format(DATE_FMT));
        todoFooter.setText("Phone edit: " + LocalWebServer.getUrl().replace("http://", ""));
    }

    private void refreshWeatherAsync() {
        Store.WeatherConfig cfg = store.getWeatherConfig();
        bg.execute(() -> {
            try {
                String raw = WeatherClient.fetchRaw(cfg.lat, cfg.lon);
                WeatherClient.WeatherData parsed = WeatherClient.parse(cfg.city, raw);
                if (parsed != null) {
                    store.saveWeatherCache(raw);
                    currentWeather = parsed;
                    ui.post(this::renderWeather);
                }
            } catch (Exception ignored) {}
        });
    }

    private void refreshCalendarsAsync() {
        List<Store.CalendarSource> sources = store.getCalendars();
        LocalDate today = LocalDate.now();
        if (sources.isEmpty()) {
            currentEvents = new ArrayList<>();
            lastCalError = "";
            ui.post(this::renderCalendars);
            return;
        }
        bg.execute(() -> {
            IcalParser.FetchResult res = IcalParser.fetchAll(sources, today, 5);
            currentEvents = res.events;
            lastCalError = res.errorSummary;
            store.saveEventsCache(IcalParser.serializeEvents(res.events));
            ui.post(this::renderCalendars);
        });
    }

    private void renderWeather() {
        WeatherClient.WeatherData w = currentWeather;
        if (w == null) {
            todayCity.setText(store.getWeatherConfig().city);
            todayMeta.setText("Fetching forecast...");
            return;
        }
        todayIcon.setIcon(WeatherClient.iconFor(w.currentWmoCode, w.isDay));
        todayTemp.setText(w.currentTemp + "°");
        todayCity.setText(w.city);
        todayMeta.setText(WeatherClient.describe(w.currentWmoCode)
                + " · Feels " + w.feelsLike + "°\n"
                + w.todayRainChance + "% rain · " + w.windMph + " mph");

        forecastStrip.removeAllViews();
        int shown = Math.min(5, w.nextDays.size());
        for (int i = 0; i < shown; i++) {
            WeatherClient.DayForecast df = w.nextDays.get(i);
            LinearLayout cell = new LinearLayout(getContext());
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(4), dp(2), dp(4), dp(2));

            TextView dayTv = new TextView(getContext());
            dayTv.setText(df.date.format(DAY_SHORT).toUpperCase(Locale.UK));
            dayTv.setTextColor(TEXT_SECONDARY);
            dayTv.setTextSize(10.5f);
            dayTv.setGravity(Gravity.CENTER_HORIZONTAL);
            dayTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            cell.addView(dayTv);

            WeatherIconView iv = new WeatherIconView(getContext());
            iv.setIcon(WeatherClient.iconFor(df.wmoCode, true));
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            ivLp.topMargin = dp(2);
            ivLp.bottomMargin = dp(2);
            ivLp.gravity = Gravity.CENTER_HORIZONTAL;
            cell.addView(iv, ivLp);

            TextView hiLo = new TextView(getContext());
            hiLo.setText(df.tempMax + "° / " + df.tempMin + "°");
            hiLo.setTextColor(TEXT_PRIMARY);
            hiLo.setTextSize(11.5f);
            hiLo.setGravity(Gravity.CENTER_HORIZONTAL);
            hiLo.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            cell.addView(hiLo);

            TextView rainTv = new TextView(getContext());
            rainTv.setText(df.rainChance + "%");
            rainTv.setTextColor(df.rainChance >= 40 ? ACCENT_CYAN : TEXT_MUTED);
            rainTv.setTextSize(10f);
            rainTv.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.addView(rainTv);

            forecastStrip.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private void renderCalendars() {
        calendarColumnsRow.removeAllViews();
        LocalDate today = LocalDate.now();
        ZoneId zone = ZoneId.systemDefault();

        Map<LocalDate, List<IcalParser.CalEvent>> byDay = new HashMap<>();
        for (IcalParser.CalEvent ev : currentEvents) {
            byDay.computeIfAbsent(ev.day, k -> new ArrayList<>()).add(ev);
        }

        for (int i = 0; i < 5; i++) {
            LocalDate day = today.plusDays(i);
            boolean isToday = (i == 0);

            LinearLayout col = new LinearLayout(getContext());
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(10), dp(10), dp(10), dp(10));
            col.setBackground(roundRect(isToday ? BG_TODAY : BG_CARD, isToday ? ACCENT_CYAN : BORDER_CARD, 14));

            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i < 4) colLp.rightMargin = dp(10);
            calendarColumnsRow.addView(col, colLp);

            // Day Header
            TextView dowTv = new TextView(getContext());
            dowTv.setText(isToday ? "TODAY" : day.format(DAY_SHORT).toUpperCase(Locale.UK));
            dowTv.setTextColor(isToday ? ACCENT_CYAN : TEXT_SECONDARY);
            dowTv.setTextSize(11.5f);
            dowTv.setLetterSpacing(0.10f);
            dowTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            col.addView(dowTv);

            TextView numTv = new TextView(getContext());
            numTv.setText(day.format(DAY_NUM));
            numTv.setTextColor(TEXT_PRIMARY);
            numTv.setTextSize(18f);
            numTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            numLp.bottomMargin = dp(8);
            col.addView(numTv, numLp);

            View sep = new View(getContext());
            sep.setBackgroundColor(isToday ? 0x5538BDF8 : BORDER_CARD);
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
            sepLp.bottomMargin = dp(8);
            col.addView(sep, sepLp);

            ScrollView sv = new ScrollView(getContext());
            sv.setVerticalScrollBarEnabled(false);
            LinearLayout evList = new LinearLayout(getContext());
            evList.setOrientation(LinearLayout.VERTICAL);
            sv.addView(evList, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            List<IcalParser.CalEvent> list = byDay.get(day);
            if (list == null || list.isEmpty()) {
                TextView empty = new TextView(getContext());
                empty.setText("No events");
                empty.setTextColor(TEXT_MUTED);
                empty.setTextSize(12f);
                empty.setPadding(dp(2), dp(6), dp(2), dp(6));
                evList.addView(empty);
            } else {
                for (IcalParser.CalEvent ev : list) {
                    evList.addView(buildEventCard(ev, zone));
                }
            }
        }

        List<Store.CalendarSource> sources = store.getCalendars();
        if (sources.isEmpty()) {
            calendarHintBar.setText("No Google Calendar linked yet — open " + LocalWebServer.getUrl() + " on your phone (or select Setup) to paste your Secret .ics URL.");
            calendarHintBar.setTextColor(TEXT_SECONDARY);
            calendarHintBar.setVisibility(VISIBLE);
        } else if (!lastCalError.isEmpty()) {
            calendarHintBar.setText("Calendar sync warning: " + lastCalError);
            calendarHintBar.setTextColor(0xFFFCA5A5);
            calendarHintBar.setVisibility(VISIBLE);
        } else {
            calendarHintBar.setVisibility(GONE);
        }
    }

    private View buildEventCard(IcalParser.CalEvent ev, ZoneId zone) {
        if (ev.allDay) {
            TextView pill = new TextView(getContext());
            pill.setText(ev.title);
            pill.setTextColor(0xFFFFFFFF);
            pill.setTextSize(11.5f);
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            pill.setMaxLines(2);
            pill.setEllipsize(TextUtils.TruncateAt.END);
            pill.setPadding(dp(8), dp(5), dp(8), dp(5));
            int tintedBg = (0x38 << 24) | (ev.color & 0x00FFFFFF);
            pill.setBackground(roundRect(tintedBg, ev.color, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            pill.setLayoutParams(lp);
            return pill;
        }

        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(6), dp(8), dp(6));
        row.setBackground(roundRect(BG_EVENT, 0xFF24324B, 8));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(6);
        row.setLayoutParams(rowLp);

        View bar = new View(getContext());
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(ev.color);
        barBg.setCornerRadius(dp(2));
        bar.setBackground(barBg);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(3.5f), LinearLayout.LayoutParams.MATCH_PARENT);
        barLp.rightMargin = dp(7);
        row.addView(bar, barLp);

        LinearLayout txtCol = new LinearLayout(getContext());
        txtCol.setOrientation(LinearLayout.VERTICAL);

        String startStr = Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(TIME_FMT);
        String endStr = Instant.ofEpochMilli(ev.endMillis).atZone(zone).format(TIME_FMT);
        TextView timeTv = new TextView(getContext());
        timeTv.setText(startStr + "–" + endStr);
        timeTv.setTextColor(ev.color);
        timeTv.setTextSize(10.5f);
        timeTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        txtCol.addView(timeTv);

        TextView titleTv = new TextView(getContext());
        titleTv.setText(ev.title);
        titleTv.setTextColor(TEXT_PRIMARY);
        titleTv.setTextSize(12f);
        titleTv.setMaxLines(2);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        txtCol.addView(titleTv);

        if (ev.location != null && !ev.location.isEmpty()) {
            TextView locTv = new TextView(getContext());
            locTv.setText(ev.location);
            locTv.setTextColor(TEXT_MUTED);
            locTv.setTextSize(10f);
            locTv.setSingleLine(true);
            locTv.setEllipsize(TextUtils.TruncateAt.END);
            txtCol.addView(locTv);
        }

        row.addView(txtCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void renderTodos() {
        todoListContainer.removeAllViews();
        List<Store.TodoItem> all = store.getTodos();
        List<Store.TodoItem> ordered = new ArrayList<>();
        int openCount = 0;
        for (Store.TodoItem t : all) {
            if (!t.done) { ordered.add(t); openCount++; }
        }
        for (Store.TodoItem t : all) {
            if (t.done) ordered.add(t);
        }
        todoBadge.setText(String.valueOf(openCount));

        if (ordered.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText("All caught up!\nAdd tasks from your phone.");
            empty.setTextColor(TEXT_MUTED);
            empty.setTextSize(12.5f);
            empty.setPadding(dp(4), dp(12), dp(4), dp(12));
            todoListContainer.addView(empty);
            return;
        }

        for (Store.TodoItem item : ordered) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            styleTodoRow(row, false, item.done);

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = dp(6);
            row.setLayoutParams(rLp);

            if (interactive) {
                row.setFocusable(true);
                row.setClickable(true);
                row.setOnFocusChangeListener((v, hasFocus) -> styleTodoRow(row, hasFocus, item.done));
                row.setOnClickListener(v -> store.toggleTodo(item.id));
            }

            // Checkbox indicator
            TextView chk = new TextView(getContext());
            chk.setText(item.done ? "✓" : "");
            chk.setGravity(Gravity.CENTER);
            chk.setTextSize(11f);
            chk.setTextColor(0xFF04101F);
            GradientDrawable chkBg = new GradientDrawable();
            chkBg.setCornerRadius(dp(5));
            if (item.done) {
                chkBg.setColor(0xFF34D399);
            } else {
                chkBg.setColor(0x00000000);
                chkBg.setStroke(dp(1.5f), item.colorInt());
            }
            chk.setBackground(chkBg);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(dp(18), dp(18));
            cLp.rightMargin = dp(10);
            row.addView(chk, cLp);

            LinearLayout txtCol = new LinearLayout(getContext());
            txtCol.setOrientation(LinearLayout.VERTICAL);

            TextView tv = new TextView(getContext());
            tv.setText(item.text);
            tv.setTextSize(12.5f);
            tv.setTextColor(item.done ? TEXT_MUTED : TEXT_PRIMARY);
            if (item.done) tv.setPaintFlags(tv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            tv.setMaxLines(2);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            txtCol.addView(tv);

            if (item.tag != null && !item.tag.isEmpty()) {
                TextView tagTv = new TextView(getContext());
                tagTv.setText(item.tag);
                tagTv.setTextSize(10f);
                tagTv.setTextColor(item.done ? TEXT_MUTED : item.colorInt());
                txtCol.addView(tagTv);
            }

            row.addView(txtCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            todoListContainer.addView(row);
        }
    }

    private void styleTodoRow(LinearLayout row, boolean focused, boolean done) {
        if (focused) {
            row.setBackground(roundRect(0xFF1D3354, ACCENT_CYAN, 10));
        } else {
            row.setBackground(roundRect(done ? 0xFF0D131F : BG_EVENT, 0xFF1E293B, 10));
        }
    }

    private void styleSetupPill(boolean focused) {
        if (setupPill == null) return;
        if (focused) {
            setupPill.setBackground(roundRect(ACCENT_CYAN, ACCENT_CYAN, 20));
            setupPill.setTextColor(0xFF04101F);
        } else {
            setupPill.setBackground(roundRect(BG_CARD, BORDER_CARD, 20));
            setupPill.setTextColor(TEXT_SECONDARY);
        }
    }

    private GradientDrawable roundRect(int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusDp * d);
        g.setStroke(Math.max(1, (int) (1f * d)), stroke);
        return g;
    }

    private int dp(float v) {
        return Math.round(v * d);
    }
}
