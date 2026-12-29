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
 * Includes:
 *  - Live Clock + Date | Today Weather (with sunrise/sunset & smart alert pill) + 5-Day Forecast | Add Task pill
 *  - Slim Calendar Status Bar: "Next up" / "Now" countdown pill + colour-coded calendar legend
 *  - 5-Column Family Calendar (past events faded, live NOW highlight, bin day badges, 5-day dinner planner footer)
 *  - Family Sticky Note banner
 *  - Family To-Do List with daily/weekly recurring chores
 */
public final class DashboardView extends FrameLayout implements Store.Listener {

    private static final int BG_CANVAS = 0xFF090D16;
    private static final int BG_CARD = 0xFF111827;
    private static final int BG_TODAY = 0xFF132036;
    private static final int BG_EVENT = 0xFF1A2438;
    private static final int BORDER_CARD = 0xFF1F2B40;
    private static final int ACCENT_CYAN = 0xFF38BDF8;
    private static final int ACCENT_GREEN = 0xFF34D399;
    private static final int ACCENT_AMBER = 0xFFFBBF24;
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
    private final FloatingClockView floatingClock;
    private boolean nightClockActive = false;
    private long tempWakeUntilMs = 0L;
    private static volatile boolean previewClockRequested = false;

    public static void requestClockPreview(boolean on) {
        previewClockRequested = on;
        Store.notifyListeners(false);
    }

    /** Called on remote key press: if night floating clock is showing, temporarily wake board for 5 min. */
    public boolean handleRemoteWake() {
        if (nightClockActive) {
            previewClockRequested = false;
            tempWakeUntilMs = System.currentTimeMillis() + 5 * 60_000L;
            updateDisplayMode();
            return true;
        }
        return false;
    }
    private final TextView clockView;
    private final TextView dateView;

    // Weather views
    private final WeatherIconView todayIcon;
    private final TextView todayTemp;
    private final TextView todayCity;
    private final TextView todayAlertBadge;
    private final TextView todayMeta;
    private final LinearLayout forecastStrip;

    // Calendar header strip (Next Up + Countdowns + Legend) & columns
    private final LinearLayout calStatusBar;
    private final TextView nextUpPill;
    private final LinearLayout countdownRow;
    private final LinearLayout calLegendRow;
    private final LinearLayout calendarColumnsRow;
    private final TextView stickyNoteBar;
    private final TextView calendarHintBar;

    // To-do views
    private final LinearLayout todoListContainer;
    private final TextView todoBadge;
    private final TextView todoFooter;
    private TextView addTaskPill;

    private volatile List<IcalParser.CalEvent> currentEvents = new ArrayList<>();
    private volatile String lastCalError = "";
    private volatile WeatherClient.WeatherData currentWeather;
    private int shiftStep = 0;
    private long lastCalendarRenderMinute = -1;

    private static final float[][] PIXEL_SHIFTS = {
            {0f, 0f}, {3f, 0f}, {3f, 3f}, {0f, 3f}, {-3f, 3f}, {-3f, 0f}, {-3f, -3f}, {0f, -3f}
    };

    private final Runnable clockTicker = new Runnable() {
        @Override public void run() {
            updateClock();
            long minuteBucket = System.currentTimeMillis() / 60_000L;
            if (minuteBucket != lastCalendarRenderMinute) {
                lastCalendarRenderMinute = minuteBucket;
                renderCalendars(); // Keep Next Up countdown & past-event fading fresh each minute
                renderTodos();     // Auto-reset recurring daily/weekly chores at midnight
            }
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
        int padV = dp(16);
        container.setPadding(padH, padV, padH, padV);
        addView(container, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        floatingClock = new FloatingClockView(ctx);
        floatingClock.setVisibility(GONE);
        addView(floatingClock, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // ===================== TOP STRIP =====================
        LinearLayout topStrip = new LinearLayout(ctx);
        topStrip.setOrientation(LinearLayout.HORIZONTAL);
        topStrip.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(12);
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
        dateView.setTextSize(12.5f);
        dateView.setAllCaps(true);
        dateView.setLetterSpacing(0.08f);
        clockBox.addView(dateView);

        LinearLayout.LayoutParams clockLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clockLp.rightMargin = dp(20);
        topStrip.addView(clockBox, clockLp);

        // Center-Right: Weather Card (Today + Sunrise/Sunset + Smart Alert + Next 5 Days)
        LinearLayout weatherCard = new LinearLayout(ctx);
        weatherCard.setOrientation(LinearLayout.HORIZONTAL);
        weatherCard.setGravity(Gravity.CENTER_VERTICAL);
        weatherCard.setPadding(dp(14), dp(9), dp(14), dp(9));
        weatherCard.setBackground(roundRect(BG_CARD, BORDER_CARD, 14));
        topStrip.addView(weatherCard, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Today Weather block
        LinearLayout todayBlock = new LinearLayout(ctx);
        todayBlock.setOrientation(LinearLayout.HORIZONTAL);
        todayBlock.setGravity(Gravity.CENTER_VERTICAL);

        todayIcon = new WeatherIconView(ctx);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(dp(42), dp(42));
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

        LinearLayout cityAlertRow = new LinearLayout(ctx);
        cityAlertRow.setOrientation(LinearLayout.HORIZONTAL);
        cityAlertRow.setGravity(Gravity.CENTER_VERTICAL);

        todayCity = new TextView(ctx);
        todayCity.setText(store.getWeatherConfig().city);
        todayCity.setTextColor(TEXT_PRIMARY);
        todayCity.setTextSize(13f);
        todayCity.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        todayCity.setSingleLine(true);
        cityAlertRow.addView(todayCity);

        todayAlertBadge = new TextView(ctx);
        todayAlertBadge.setTextSize(10f);
        todayAlertBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        todayAlertBadge.setPadding(dp(7), dp(1.5f), dp(7), dp(1.5f));
        todayAlertBadge.setVisibility(GONE);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        abLp.leftMargin = dp(8);
        cityAlertRow.addView(todayAlertBadge, abLp);
        todayTextCol.addView(cityAlertRow);

        todayMeta = new TextView(ctx);
        todayMeta.setText("Loading weather...");
        todayMeta.setTextColor(TEXT_SECONDARY);
        todayMeta.setTextSize(10.8f);
        todayMeta.setMaxLines(2);
        todayMeta.setLineSpacing(dp(1.5f), 1f);
        todayTextCol.addView(todayMeta);
        todayBlock.addView(todayTextCol);

        weatherCard.addView(todayBlock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Vertical divider inside Weather Card
        View vDiv = new View(ctx);
        vDiv.setBackgroundColor(BORDER_CARD);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(1), dp(44));
        divLp.leftMargin = dp(14);
        divLp.rightMargin = dp(10);
        weatherCard.addView(vDiv, divLp);

        // 5-Day Forecast Strip
        forecastStrip = new LinearLayout(ctx);
        forecastStrip.setOrientation(LinearLayout.HORIZONTAL);
        forecastStrip.setGravity(Gravity.CENTER_VERTICAL);
        weatherCard.addView(forecastStrip, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Far-right Add Task pill (only in interactive app mode)
        if (interactive) {
            addTaskPill = new TextView(ctx);
            addTaskPill.setText("Add Task");
            addTaskPill.setTextColor(TEXT_SECONDARY);
            addTaskPill.setTextSize(12.5f);
            addTaskPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            addTaskPill.setPadding(dp(14), dp(10), dp(14), dp(10));
            addTaskPill.setFocusable(true);
            addTaskPill.setClickable(true);
            styleAddTaskPill(false);
            addTaskPill.setOnFocusChangeListener((v, f) -> styleAddTaskPill(f));
            addTaskPill.setOnClickListener(v -> openQrSetup());
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            spLp.leftMargin = dp(12);
            topStrip.addView(addTaskPill, spLp);
        }

        // ===================== MAIN AREA (72% Calendar / 28% To-Do) =====================
        LinearLayout mainRow = new LinearLayout(ctx);
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        container.addView(mainRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Left 72%: Calendar Status Strip + 5-Day Columns + Sticky Note / Hint
        LinearLayout calWrapper = new LinearLayout(ctx);
        calWrapper.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams calWrapLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 72f);
        calWrapLp.rightMargin = dp(14);
        mainRow.addView(calWrapper, calWrapLp);

        // Slim Calendar Status Bar (Next Up pill on left + Calendar Colour Legend on right)
        calStatusBar = new LinearLayout(ctx);
        calStatusBar.setOrientation(LinearLayout.HORIZONTAL);
        calStatusBar.setGravity(Gravity.CENTER_VERTICAL);
        calStatusBar.setVisibility(GONE);
        LinearLayout.LayoutParams csbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        csbLp.bottomMargin = dp(8);
        calWrapper.addView(calStatusBar, csbLp);

        nextUpPill = new TextView(ctx);
        nextUpPill.setTextSize(11.5f);
        nextUpPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nextUpPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        nextUpPill.setSingleLine(true);
        nextUpPill.setEllipsize(TextUtils.TruncateAt.END);
        nextUpPill.setVisibility(GONE);
        calStatusBar.addView(nextUpPill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        countdownRow = new LinearLayout(ctx);
        countdownRow.setOrientation(LinearLayout.HORIZONTAL);
        countdownRow.setGravity(Gravity.CENTER_VERTICAL);
        calStatusBar.addView(countdownRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View spacer = new View(ctx);
        calStatusBar.addView(spacer, new LinearLayout.LayoutParams(0, dp(1), 1f));

        calLegendRow = new LinearLayout(ctx);
        calLegendRow.setOrientation(LinearLayout.HORIZONTAL);
        calLegendRow.setGravity(Gravity.CENTER_VERTICAL);
        calStatusBar.addView(calLegendRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 5 Day Columns
        calendarColumnsRow = new LinearLayout(ctx);
        calendarColumnsRow.setOrientation(LinearLayout.HORIZONTAL);
        calWrapper.addView(calendarColumnsRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Family Sticky Note Banner
        stickyNoteBar = new TextView(ctx);
        stickyNoteBar.setTextColor(0xFFFEF3C7);
        stickyNoteBar.setTextSize(12.5f);
        stickyNoteBar.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        stickyNoteBar.setPadding(dp(12), dp(7), dp(12), dp(7));
        stickyNoteBar.setBackground(roundRect(0xFF231D11, 0xFF92600A, 10));
        stickyNoteBar.setSingleLine(true);
        stickyNoteBar.setEllipsize(TextUtils.TruncateAt.END);
        stickyNoteBar.setVisibility(GONE);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(8);
        calWrapper.addView(stickyNoteBar, noteLp);

        // Setup Hint / Warning Bar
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
        updateDisplayMode();
    }

    private void updateDisplayMode() {
        long nowMs = System.currentTimeMillis();
        boolean inNightWindow = store.isNightClockTime(LocalTime.now());
        boolean shouldShowClock = previewClockRequested || (inNightWindow && nowMs >= tempWakeUntilMs);
        if (!inNightWindow) {
            tempWakeUntilMs = 0L; // Reset temp wake once morning arrives
        }
        if (shouldShowClock == nightClockActive) return;
        nightClockActive = shouldShowClock;
        if (nightClockActive) {
            container.setVisibility(INVISIBLE);
            floatingClock.setVisibility(VISIBLE);
            floatingClock.bringToFront();
            floatingClock.startFloating();
        } else {
            floatingClock.stopFloating();
            floatingClock.setVisibility(GONE);
            container.setVisibility(VISIBLE);
        }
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
        updateDisplayMode();
        ui.post(clockTicker);
        ui.postDelayed(pixelShifter, 180_000L);
        ui.post(calendarRefresher);
        ui.post(weatherRefresher);
    }

    public void stopLoops() {
        Store.removeListener(this);
        ui.removeCallbacksAndMessages(null);
        floatingClock.stopFloating();
    }

    @Override
    public void onDataChanged(boolean refreshRemote) {
        updateDisplayMode();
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
        updateDisplayMode();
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
            todayAlertBadge.setVisibility(GONE);
            return;
        }
        todayIcon.setIcon(WeatherClient.iconFor(w.currentWmoCode, w.isDay));
        todayTemp.setText(w.currentTemp + "°");
        todayCity.setText(w.city);

        String alert = w.smartAlert();
        if (!alert.isEmpty()) {
            todayAlertBadge.setText(alert);
            boolean coldOrRain = alert.contains("Frost") || alert.contains("Umbrella") || alert.contains("Snow");
            int bgCol = coldOrRain ? 0xFF102A43 : 0xFF3B240A;
            int bdrCol = coldOrRain ? ACCENT_CYAN : ACCENT_AMBER;
            int txtCol = coldOrRain ? 0xFFBAE6FD : 0xFFFDE68A;
            todayAlertBadge.setTextColor(txtCol);
            todayAlertBadge.setBackground(roundRect(bgCol, bdrCol, 8));
            todayAlertBadge.setVisibility(VISIBLE);
        } else {
            todayAlertBadge.setVisibility(GONE);
        }

        String sunLine = (!w.sunrise.isEmpty() && !w.sunset.isEmpty())
                ? ("↑ " + w.sunrise + "  ↓ " + w.sunset + " · " + w.todayRainChance + "% rain")
                : (w.todayRainChance + "% rain");
        todayMeta.setText(WeatherClient.describe(w.currentWmoCode)
                + " · Feels " + w.feelsLike + "° · " + w.windMph + " mph\n"
                + sunLine);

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
        long nowMs = System.currentTimeMillis();

        Map<LocalDate, List<IcalParser.CalEvent>> byDay = new HashMap<>();
        IcalParser.CalEvent currentNowEvent = null;
        IcalParser.CalEvent nextUpcomingToday = null;

        for (IcalParser.CalEvent ev : currentEvents) {
            byDay.computeIfAbsent(ev.day, k -> new ArrayList<>()).add(ev);
            if (!ev.allDay && ev.day.equals(today)) {
                if (ev.startMillis <= nowMs && ev.endMillis > nowMs && currentNowEvent == null) {
                    currentNowEvent = ev;
                } else if (ev.startMillis > nowMs && nextUpcomingToday == null) {
                    nextUpcomingToday = ev;
                }
            }
        }

        // ---- Next Up Pill + Calendar Colour Legend ----
        List<Store.CalendarSource> sources = store.getCalendars();
        List<Store.CalendarSource> activeSources = new ArrayList<>();
        for (Store.CalendarSource s : sources) {
            if (s.enabled) activeSources.add(s);
        }

        boolean showNextUp = false;
        if (currentNowEvent != null) {
            long minsLeft = Math.max(1, (currentNowEvent.endMillis - nowMs) / 60_000L);
            nextUpPill.setText("NOW · " + currentNowEvent.title + " (" + formatRelMins(minsLeft) + " left)");
            nextUpPill.setTextColor(0xFFA7F3D0);
            nextUpPill.setBackground(roundRect(0xFF0E2F26, ACCENT_GREEN, 10));
            nextUpPill.setVisibility(VISIBLE);
            showNextUp = true;
        } else if (nextUpcomingToday != null) {
            long minsUntil = Math.max(1, (nextUpcomingToday.startMillis - nowMs) / 60_000L);
            nextUpPill.setText("NEXT UP · " + nextUpcomingToday.title + " in " + formatRelMins(minsUntil));
            nextUpPill.setTextColor(0xFFBAE6FD);
            nextUpPill.setBackground(roundRect(0xFF0F2740, ACCENT_CYAN, 10));
            nextUpPill.setVisibility(VISIBLE);
            showNextUp = true;
        } else {
            nextUpPill.setVisibility(GONE);
        }

        // ---- Milestone Countdown Chips ----
        countdownRow.removeAllViews();
        List<Store.CountdownItem> cds = store.getCountdowns();
        List<Store.CountdownItem> upcomingCds = new ArrayList<>();
        for (Store.CountdownItem c : cds) {
            if (c.daysRemaining(today) >= 0) upcomingCds.add(c);
        }
        upcomingCds.sort((a, b) -> Long.compare(a.daysRemaining(today), b.daysRemaining(today)));
        int cdShown = Math.min(4, upcomingCds.size());
        for (int idx = 0; idx < cdShown; idx++) {
            Store.CountdownItem cd = upcomingCds.get(idx);
            long days = cd.daysRemaining(today);
            String suffix = days == 0 ? "Today!" : (days == 1 ? "1d" : (days + "d"));
            TextView chip = new TextView(getContext());
            chip.setText(cd.label + " · " + suffix);
            chip.setTextColor(0xFFF8FAFC);
            chip.setTextSize(11f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setPadding(dp(9), dp(3.5f), dp(9), dp(3.5f));
            int tinted = (0x30 << 24) | (cd.colorInt() & 0x00FFFFFF);
            chip.setBackground(roundRect(tinted, cd.colorInt(), 10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = (showNextUp || idx > 0) ? dp(8) : 0;
            countdownRow.addView(chip, clp);
        }

        calLegendRow.removeAllViews();
        for (Store.CalendarSource src : activeSources) {
            LinearLayout chip = new LinearLayout(getContext());
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            chLp.leftMargin = dp(12);
            calLegendRow.addView(chip, chLp);

            View dot = new View(getContext());
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(src.colorInt());
            dot.setBackground(dg);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dotLp.rightMargin = dp(5);
            chip.addView(dot, dotLp);

            TextView lbl = new TextView(getContext());
            lbl.setText(src.name);
            lbl.setTextColor(TEXT_SECONDARY);
            lbl.setTextSize(11f);
            chip.addView(lbl);
        }
        calStatusBar.setVisibility((showNextUp || cdShown > 0 || !activeSources.isEmpty()) ? VISIBLE : GONE);

        // ---- 5 Equal Day Columns (with Bin Day badges + 5-day Meal Planner footer) ----
        List<Store.BinSchedule> bins = store.getBins();
        Map<String, String> meals = store.getMeals();

        for (int i = 0; i < 5; i++) {
            LocalDate day = today.plusDays(i);
            boolean isToday = (i == 0);

            LinearLayout col = new LinearLayout(getContext());
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(10), dp(10), dp(10), dp(9));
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
            numLp.bottomMargin = dp(6);
            col.addView(numTv, numLp);

            // Bin / Recycling Day badges for this date (Food / Green / Blue / All with custom coloured bin icon)
            for (Store.BinSchedule b : bins) {
                if (b.matchesDate(day)) {
                    boolean isAll = "All".equalsIgnoreCase(b.label);
                    LinearLayout binChip = new LinearLayout(getContext());
                    binChip.setOrientation(LinearLayout.HORIZONTAL);
                    binChip.setGravity(Gravity.CENTER_VERTICAL);
                    binChip.setPadding(dp(7), dp(3.5f), dp(8), dp(3.5f));
                    int tinted = (0x36 << 24) | (b.colorInt() & 0x00FFFFFF);
                    binChip.setBackground(roundRect(tinted, b.colorInt(), 8));

                    BinIconView icon = new BinIconView(getContext());
                    icon.setBinStyle(b.colorInt(), isAll);
                    LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(15), dp(15));
                    icLp.rightMargin = dp(6);
                    binChip.addView(icon, icLp);

                    TextView binTxt = new TextView(getContext());
                    binTxt.setText(isAll ? "All Bins" : (b.label + " Bin"));
                    binTxt.setTextColor(0xFFFFFFFF);
                    binTxt.setTextSize(10.5f);
                    binTxt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                    binTxt.setSingleLine(true);
                    binTxt.setEllipsize(TextUtils.TruncateAt.END);
                    binChip.addView(binTxt);

                    LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    bLp.bottomMargin = dp(6);
                    col.addView(binChip, bLp);
                }
            }

            View sep = new View(getContext());
            sep.setBackgroundColor(isToday ? 0x5538BDF8 : BORDER_CARD);
            LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
            sepLp.bottomMargin = dp(7);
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
                    boolean isNextUp = (ev == nextUpcomingToday);
                    evList.addView(buildEventCard(ev, zone, isToday, nowMs, isNextUp));
                }
            }

            // 5-Day Meal Planner Footer (shown only when a dinner is set for this date)
            String meal = meals.get(day.toString());
            if (meal != null && !meal.isEmpty()) {
                LinearLayout mealBox = new LinearLayout(getContext());
                mealBox.setOrientation(LinearLayout.VERTICAL);
                mealBox.setPadding(dp(8), dp(6), dp(8), dp(6));
                mealBox.setBackground(roundRect(0xFF1A1D28, 0xFF334155, 8));
                LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                mLp.topMargin = dp(7);

                TextView mLbl = new TextView(getContext());
                mLbl.setText("DINNER");
                mLbl.setTextColor(ACCENT_AMBER);
                mLbl.setTextSize(9f);
                mLbl.setLetterSpacing(0.10f);
                mLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                mealBox.addView(mLbl);

                TextView mVal = new TextView(getContext());
                mVal.setText(meal);
                mVal.setTextColor(TEXT_PRIMARY);
                mVal.setTextSize(11.5f);
                mVal.setMaxLines(2);
                mVal.setEllipsize(TextUtils.TruncateAt.END);
                mealBox.addView(mVal);

                col.addView(mealBox, mLp);
            }
        }

        // ---- Sticky Note Banner ----
        String note = store.getStickyNote();
        if (!note.isEmpty()) {
            stickyNoteBar.setText("NOTE · " + note);
            stickyNoteBar.setVisibility(VISIBLE);
        } else {
            stickyNoteBar.setVisibility(GONE);
        }

        // ---- Setup Hint / Sync Warning ----
        if (sources.isEmpty()) {
            calendarHintBar.setText("No Google Calendar linked yet — open " + LocalWebServer.getUrl() + " on your phone (or select Add Task) to link a calendar.");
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

    private View buildEventCard(IcalParser.CalEvent ev, ZoneId zone, boolean isToday, long nowMs, boolean isNextUp) {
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

        boolean isPast = isToday && ev.endMillis <= nowMs;
        boolean isNow = isToday && ev.startMillis <= nowMs && ev.endMillis > nowMs;

        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(6), dp(8), dp(6));
        int bgCol = isNow ? 0xFF132D2B : (isNextUp ? 0xFF12273F : BG_EVENT);
        int bdrCol = isNow ? ACCENT_GREEN : (isNextUp ? ACCENT_CYAN : 0xFF24324B);
        row.setBackground(roundRect(bgCol, bdrCol, 8));
        if (isPast) row.setAlpha(0.42f);

        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(6);
        row.setLayoutParams(rowLp);

        View bar = new View(getContext());
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(isNow ? ACCENT_GREEN : (isNextUp ? ACCENT_CYAN : ev.color));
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
        String prefix = isNow ? "NOW · " : (isNextUp ? "NEXT · " : "");
        timeTv.setText(prefix + startStr + "–" + endStr);
        timeTv.setTextColor(isNow ? ACCENT_GREEN : (isNextUp ? ACCENT_CYAN : ev.color));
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
            empty.setText("All caught up!\nSelect Add Task to add from your phone.");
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
                chkBg.setColor(ACCENT_GREEN);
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

            StringBuilder meta = new StringBuilder();
            if (item.tag != null && !item.tag.isEmpty()) meta.append(item.tag);
            if (item.recur != null && !"none".equals(item.recur)) {
                if (meta.length() > 0) meta.append(" · ");
                meta.append("daily".equals(item.recur) ? "↻ Daily" : "↻ Weekly");
            }
            if (meta.length() > 0) {
                TextView tagTv = new TextView(getContext());
                tagTv.setText(meta.toString());
                tagTv.setTextSize(10f);
                tagTv.setTextColor(item.done ? TEXT_MUTED : item.colorInt());
                txtCol.addView(tagTv);
            }

            row.addView(txtCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            todoListContainer.addView(row);
        }
    }

    private static String formatRelMins(long mins) {
        if (mins < 60) return mins + "m";
        long h = mins / 60;
        long m = mins % 60;
        return m == 0 ? (h + "h") : (h + "h " + m + "m");
    }

    private void styleTodoRow(LinearLayout row, boolean focused, boolean done) {
        if (focused) {
            row.setBackground(roundRect(0xFF1D3354, ACCENT_CYAN, 10));
        } else {
            row.setBackground(roundRect(done ? 0xFF0D131F : BG_EVENT, 0xFF1E293B, 10));
        }
    }

    private void styleAddTaskPill(boolean focused) {
        if (addTaskPill == null) return;
        if (focused) {
            addTaskPill.setBackground(roundRect(ACCENT_CYAN, ACCENT_CYAN, 20));
            addTaskPill.setTextColor(0xFF04101F);
        } else {
            addTaskPill.setBackground(roundRect(BG_CARD, BORDER_CARD, 20));
            addTaskPill.setTextColor(TEXT_SECONDARY);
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
