package com.simon.familyboard;

import android.service.dreams.DreamService;

/**
 * Fire TV / Android TV system screensaver showing the exact same live dark-mode Family Board.
 */
public final class FamilyBoardDream extends DreamService {
    private DashboardView dashboard;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);
        LocalWebServer.ensureStarted(this);
        dashboard = new DashboardView(this, false);
        setContentView(dashboard);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (dashboard != null) dashboard.startLoops();
    }

    @Override
    public void onDreamingStopped() {
        if (dashboard != null) dashboard.stopLoops();
        super.onDreamingStopped();
    }
}
