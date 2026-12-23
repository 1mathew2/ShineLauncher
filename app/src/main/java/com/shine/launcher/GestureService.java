package com.shine.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import java.util.ArrayList;
import java.util.List;

public class GestureService extends AccessibilityService {
    static GestureService inst;
    WindowManager wm;
    final List<View> strips = new ArrayList<>();

    @Override protected void onServiceConnected() {
        inst = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        rebuild();
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        rebuild();
    }

    void global(int action) { performGlobalAction(action); }

    void clear() {
        for (View v : strips) { try { wm.removeView(v); } catch (Exception e) { } }
        strips.clear();
    }

    void rebuild() {
        if (wm == null) return;
        clear();
        SharedPreferences c = getSharedPreferences("cfg", 0);
        float d = getResources().getDisplayMetrics().density;
        int h = getResources().getDisplayMetrics().heightPixels;
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        int nav = id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        if (c.getBoolean("sgbottom", true)) add(0, Gravity.BOTTOM, -1, (int) (16 * d), nav);
        if (c.getBoolean("sgback", true)) {
            add(1, Gravity.LEFT | Gravity.CENTER_VERTICAL, (int) (10 * d), (int) (h * 0.45f), 0);
            add(2, Gravity.RIGHT | Gravity.CENTER_VERTICAL, (int) (10 * d), (int) (h * 0.45f), 0);
        }
    }

    void add(final int mode, int gravity, int w, int h, int y) {
        View v = new View(this);
        v.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0;
            long t0;
            @Override public boolean onTouch(View view, MotionEvent e) {
                float d = getResources().getDisplayMetrics().density;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    x0 = e.getRawX(); y0 = e.getRawY(); t0 = e.getEventTime();
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    float dx = e.getRawX() - x0, dy = y0 - e.getRawY();
                    long dt = e.getEventTime() - t0;
                    if (mode == 0 && dy > 50 * d && dy > Math.abs(dx))
                        performGlobalAction(dt > 500 ? GLOBAL_ACTION_RECENTS : GLOBAL_ACTION_HOME);
                    else if (mode == 1 && dx > 50 * d) performGlobalAction(GLOBAL_ACTION_BACK);
                    else if (mode == 2 && -dx > 50 * d) performGlobalAction(GLOBAL_ACTION_BACK);
                }
                return true;
            }
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = gravity;
        lp.y = y;
        try { wm.addView(v, lp); strips.add(v); } catch (Exception e) { }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent i) { clear(); inst = null; return super.onUnbind(i); }
}
