package com.shine.launcher;

import android.animation.*;
import android.app.Activity;
import android.appwidget.*;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.*;
import android.view.*;
import android.view.animation.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;

public class Main extends Activity {
    static class App { String name, id, pkg; long installed; int uses; Intent open; volatile Drawable icon; volatile boolean iconLoaded; }
    static class Folder { String name; List<String> ids = new ArrayList<>(); }

    final List<Object> homeItems = new ArrayList<>();
    LinearLayout strip, dots;
    FrameLayout root, drawer, folderLayer;
    View drawerBackdrop;
    LinearLayout panel;
    HorizontalScrollView pager;
    int PAGE_W, startPage, page, lastDotPage = -1;
    GridView hg;
    int insetTop, insetBottom, pendingWidget = -1;
    boolean editing, drawerOpen;
    LinearLayout editBar, widgetBox;
    TextView doneBtn;
    AppWidgetManager awm;
    AppWidgetHost host;
    LinearLayout dragBar;
    TextView dragRemove, dragInfo;
    View dropHint;
    FrameLayout pickerLayer;
    App dragApp;
    String dragSrc;
    float dragX0, dragY0;
    boolean dragMoved, dropAccepted;
    int dropType, dropIndex;
    String dropTargetId;
    final Rect dropRect = new Rect();
    ValueAnimator pa;
    final Handler hnd = new Handler(Looper.getMainLooper());
    final Runnable lpRun = () -> enterEdit();
    final Runnable filterRun = () -> filter();
    float lx, ly, downY;

    static class Pager extends HorizontalScrollView {
        Pager(Context c) { super(c); }
        @Override public void fling(int velocityX) { }
    }

    TextView bar;
    GestureDetector gd;
    ScaleGestureDetector sgd;
    final Map<String, String> packMap = new HashMap<>();
    Resources packRes;
    String packPkg = "";
    Drawable pBack, pMask, pUpon;
    float pScale = 1f;
    FrameLayout settingsLayer;

    final Map<String, Drawable> cache = new ConcurrentHashMap<>();
    final Map<String, Drawable> prevIcons = new ConcurrentHashMap<>();
    final Map<String, List<WeakReference<ImageView>>> iconViews = new HashMap<>();
    final Map<String, App> appById = new HashMap<>();
    ExecutorService pool;
    volatile int iconGen = 0;
    Drawable phDrawable;
    long lastLoad;
    VelocityTracker vt;

    // pre-rendered icon layers (shared by all icons)
    final Object assetLock = new Object();
    volatile Path shapePath;
    volatile Bitmap shadowBmp, rimBmp;
    int assetIcon = -1, assetRound = -1, assetShine = -1, assetShadow = -1;

    final BroadcastReceiver pkgs = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            if (i.getAction() != null && i.getAction().equals(Intent.ACTION_PACKAGE_REMOVED) && i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            cache.clear();
            iconGen++;
            loadPack();
            load();
        }
    };

    final List<App> all = new ArrayList<>(), shown = new ArrayList<>(), homeApps = new ArrayList<>();
    LinearLayout home, drawerColumn, dock, recentCard, recentRow;
    EditText search;
    BaseAdapter homeAdapter;
    TextView empty;

    float den;
    int ICON, PAD;

    int dp(float v) { return (int) (v * den + 0.5f); }

    GradientDrawable pill(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r));
        return g;
    }

    GradientDrawable roundTop(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float rr = dp(r);
        g.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0});
        return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        den = getResources().getDisplayMetrics().density;
        ICON = (int) (getResources().getDisplayMetrics().widthPixels * ci("iconpct", 16) / 100f);
        PAD = ICON / 12;
        pool = Executors.newFixedThreadPool(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        View dv = getWindow().getDecorView();
        dv.setSystemUiVisibility((dv.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION) & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        awm = AppWidgetManager.getInstance(this);
        host = new AppWidgetHost(this, 1024);

        root = new FrameLayout(this);
        PAGE_W = getResources().getDisplayMetrics().widthPixels - dp(28);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            insetTop = ins.getSystemWindowInsetTop();
            insetBottom = ins.getSystemWindowInsetBottom();
            applyInsets();
            return ins;
        });

        // ---------- HOME ----------
        home = column();
        home.setPadding(dp(14), dp(14), dp(14), dp(10));
        bar = label("Search");
        bar.setTextSize(15); bar.setElevation(dp(6)); bar.setTextColor(0xAAFFFFFF);
        bar.setBackground(pill(0xAA3A3A3E, 40));
        bar.setPadding(dp(24), dp(16), dp(24), dp(16));
        bar.setGravity(Gravity.START);
        bar.setOnClickListener(v -> showDrawer(true));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.setMargins(dp(8), dp(4), dp(8), dp(20));
        home.addView(bar, bp);

        widgetBox = column();
        home.addView(widgetBox);
        empty = label("Long-press an app in All apps to add it here");
        empty.setTextSize(13); empty.setTextColor(0x99FFFFFF);
        home.addView(empty);
        hg = new GridView(this);
        hg.setNumColumns(ci("cols", 4)); hg.setVerticalSpacing(dp(20));
        hg.setSelector(new ColorDrawable(0));
        homeAdapter = new BaseAdapter() {
            public int getCount() { return homeItems.size(); }
            public Object getItem(int i) { return homeItems.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) {
                Object o = homeItems.get(i);
                return o instanceof App ? tile((App) o, true, "home") : folderTile((Folder) o);
            }
        };
        hg.setAdapter(homeAdapter);
        home.addView(hg, new LinearLayout.LayoutParams(-1, 0, 1));
        View.OnLongClickListener open = v -> { enterEdit(); return true; };
        hg.setOnLongClickListener(open); home.setOnLongClickListener(open);
        bar.setOnLongClickListener(open); empty.setOnLongClickListener(open);

        dock = new LinearLayout(this);
        dock.setPadding(0, dp(8), 0, dp(4));
        home.addView(dock, new LinearLayout.LayoutParams(-1, -2));

        // ---------- DRAWER (overlay = backdrop + sliding panel) ----------
        drawer = new FrameLayout(this);
        drawer.setVisibility(View.GONE);
        drawerBackdrop = new View(this);
        drawerBackdrop.setBackgroundColor(0xFF000000);
        drawerBackdrop.setAlpha(0f);
        drawerBackdrop.setOnClickListener(v -> showDrawer(false));
        drawer.addView(drawerBackdrop, new FrameLayout.LayoutParams(-1, -1));

        panel = column();
        panel.setClickable(true);
        panel.setElevation(dp(16));
        drawer.addView(panel, new FrameLayout.LayoutParams(-1, -1));

        View handle = new View(this);
        handle.setBackground(pill(0x55FFFFFF, 4));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = dp(10); hlp.bottomMargin = dp(6);
        panel.addView(handle, hlp);

        drawerColumn = column();
        recentCard = column();
        recentCard.setBackground(pill(0x22FFFFFF, 26));
        recentCard.setPadding(dp(8), dp(10), dp(8), dp(4));
        TextView rt = label("Recent apps");
        rt.setGravity(Gravity.START); rt.setPadding(dp(10), 0, 0, dp(6));
        recentCard.addView(rt);
        recentRow = new LinearLayout(this);
        recentCard.addView(recentRow);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.bottomMargin = dp(14);
        drawerColumn.addView(recentCard, rp);
        panel.addView(drawerColumn, new LinearLayout.LayoutParams(-1, 0, 1));

        pager = new Pager(this);
        pager.setHorizontalScrollBarEnabled(false);
        pager.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pager.setFillViewport(true);
        pager.setClipChildren(false);
        pager.setClipToPadding(false);
        strip = new LinearLayout(this);
        strip.setClipChildren(false);
        pager.addView(strip, new FrameLayout.LayoutParams(-2, -1));
        pager.setOnScrollChangeListener((v, x, y, ox, oy) -> updateDots());
        drawerColumn.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        drawerColumn.addView(dots, new LinearLayout.LayoutParams(-1, dp(26)));

        search = new EditText(this);
        search.setHint("Search apps"); search.setSingleLine();
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        search.setTextSize(16); search.setElevation(dp(6));
        search.setTextColor(Color.WHITE); search.setHintTextColor(0xBBFFFFFF);
        search.setBackground(pill(0xFF38393E, 40));
        search.setPadding(dp(28), dp(14), dp(28), dp(14));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(26), dp(8), dp(26), dp(6));
        panel.addView(search, sp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {
                hnd.removeCallbacks(filterRun);
                hnd.postDelayed(filterRun, 90);
            }
            public void afterTextChanged(Editable e) {}
        });

        root.addView(home);
        root.addView(drawer);
        dropHint = new DropHint(this);
        dropHint.setVisibility(View.GONE);
        root.addView(dropHint, new FrameLayout.LayoutParams(-1, -1));

        dragBar = new LinearLayout(this);
        dragBar.setBackgroundColor(0xEE000000);
        dragRemove = label("Remove"); dragInfo = label("App info");
        dragRemove.setTextSize(15); dragInfo.setTextSize(15);
        dragRemove.setPadding(0, dp(24), 0, dp(24)); dragInfo.setPadding(0, dp(24), 0, dp(24));
        dragBar.addView(dragRemove, new LinearLayout.LayoutParams(0, -2, 1));
        dragBar.addView(dragInfo, new LinearLayout.LayoutParams(0, -2, 1));
        dragBar.setVisibility(View.GONE);
        root.addView(dragBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        root.setOnDragListener(this::onDrag);
        editBar = new LinearLayout(this);
        editBar.setGravity(Gravity.CENTER);
        editBar.setVisibility(View.GONE);
        String[] en = {"Wallpaper", "Effects", "Widgets", "Settings"};
        for (int i = 0; i < 4; i++) {
            final int k = i;
            LinearLayout it = column();
            it.setGravity(Gravity.CENTER);
            Glyph g = new Glyph(this, i);
            g.setBackground(pill(0x66222428, 60));
            it.addView(g, new LinearLayout.LayoutParams(dp(60), dp(60)));
            TextView l = label(en[i]);
            l.setTextSize(13); l.setPadding(0, dp(8), 0, 0);
            it.addView(l);
            it.setOnClickListener(v -> editAction(k));
            editBar.addView(it, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(editBar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        doneBtn = new TextView(this);
        doneBtn.setText("Done"); doneBtn.setTextColor(Color.WHITE); doneBtn.setTextSize(17);
        doneBtn.setBackground(pill(0xFF2B6BFF, 26));
        doneBtn.setPadding(dp(26), dp(12), dp(26), dp(12));
        doneBtn.setVisibility(View.GONE);
        doneBtn.setOnClickListener(v -> exitEdit());
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        dlp.rightMargin = dp(20);
        root.addView(doneBtn, dlp);
        setContentView(root);

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED); pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED); pf.addDataScheme("package");
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(pkgs, pf, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(pkgs, pf);

        gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) { act(ci("gdouble", 0)); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a != null && b != null && vy > 1500 && Math.abs(vy) > Math.abs(vx) * 2 && b.getY() - a.getY() > dp(100)) {
                    act(ci("gdown", 1)); return true;
                }
                return false;
            }
        });
        sgd = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public void onScaleEnd(ScaleGestureDetector d) { if (d.getScaleFactor() < 0.85f) act(ci("gpinch", 0)); }
        });
        loadPack();
        styleChrome();
        drawerBg();
        buildWidgets();
        root.requestApplyInsets();
    }

    @Override protected void onStart() { super.onStart(); host.startListening(); }
    @Override protected void onStop() { super.onStop(); host.stopListening(); }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(pkgs); } catch (Exception e) { }
        if (pool != null) pool.shutdownNow();
        hnd.removeCallbacksAndMessages(null);
    }

    @Override protected void onResume() {
        super.onResume();
        if (lastLoad == 0) load();
        else if (ci("sort", 0) == 1 && SystemClock.uptimeMillis() - lastLoad > 5000) load();
        else fillRecents();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        closeFolder(false);
        closeSettingsNow();
        closePickerNow();
        showDrawer(false, false);
    }

    @Override public void onBackPressed() {
        if (drawerOpen) showDrawer(false);
        else if (folderLayer != null) closeFolder(true);
        else if (pickerLayer != null) closePicker();
        else if (settingsLayer != null) closeSettings();
        else if (editing) exitEdit();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (drawer.getVisibility() == View.VISIBLE) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                if (pa != null) pa.cancel();
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                startPage = page;
            }
            if (vt != null) vt.addMovement(e);
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                float vx = 0;
                if (vt != null) { vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); vt.recycle(); vt = null; }
                final float fv = vx;
                pager.post(() -> snap(fv));
            }
        }
        if (home.getVisibility() == View.VISIBLE && folderLayer == null && settingsLayer == null && pickerLayer == null) {
            gd.onTouchEvent(e); sgd.onTouchEvent(e);
            int ac = e.getActionMasked();
            if (ac == MotionEvent.ACTION_DOWN) {
                lx = e.getRawX(); ly = e.getRawY();
                hnd.removeCallbacks(lpRun);
                if (!onTile(lx, ly)) hnd.postDelayed(lpRun, ViewConfiguration.getLongPressTimeout() + 150);
            } else if (ac == MotionEvent.ACTION_MOVE) {
                if (Math.hypot(e.getRawX() - lx, e.getRawY() - ly) > dp(12)) hnd.removeCallbacks(lpRun);
            } else if (ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) hnd.removeCallbacks(lpRun);
        }
        if (e.getAction() == MotionEvent.ACTION_DOWN) downY = e.getY();
        if (e.getAction() == MotionEvent.ACTION_UP && home.getVisibility() == View.VISIBLE
                && !drawerOpen && folderLayer == null && settingsLayer == null && pickerLayer == null
                && downY - e.getY() > dp(90)) { showDrawer(true); return true; }
        return super.dispatchTouchEvent(e);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    TextView label(String s) {
        TextView t = new TextView(this);
        int[] pal = {0xFFFFFFFF, 0xFF7DB8FF, 0xFFFFD54F, 0xFFBDBDBD};
        String[] fam = {"sans-serif", "serif", "monospace", "casual", "sans-serif-condensed"};
        t.setText(s); t.setGravity(Gravity.CENTER);
        t.setTextColor(pal[Math.min(ci("lcolor", 0), 3)]);
        t.setTextSize(12);
        t.setTypeface(Typeface.create(fam[Math.min(ci("font", 0), 4)], cb("lbold", false) ? Typeface.BOLD : Typeface.NORMAL));
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    // ---------- DRAWER SHOW / HIDE ANIMATION ----------
    float backAlpha() { return ci("dbg", 2) == 0 ? 0.55f : 0.42f; }

    void showDrawer(boolean on) { showDrawer(on, true); }

    void showDrawer(boolean on, boolean animate) {
        if (on) {
            if (drawerOpen) return;
            if (editing) exitEdit();
            drawerOpen = true;
            drawer.setVisibility(View.VISIBLE);
            drawerBg();
            int dur = Math.max(220, (int) (ci("aspeed", 220) * 1.6f));
            float from = Math.max(root.getHeight(), getResources().getDisplayMetrics().heightPixels);
            resetPageTransforms();
            panel.animate().cancel();
            drawerBackdrop.animate().cancel();
            if (!animate || ci("anim", 0) == 3) {
                panel.setTranslationY(0f); drawerBackdrop.setAlpha(backAlpha());
                resetPageTransforms();
                return;
            }
            panel.setTranslationY(from);
            panel.animate().translationY(0f).setDuration(dur).setInterpolator(new DecelerateInterpolator(1.8f)).start();
            drawerBackdrop.setAlpha(0f);
            drawerBackdrop.animate().alpha(backAlpha()).setDuration(dur).start();
            animatePageIn();
        } else {
            if (!drawerOpen && drawer.getVisibility() != View.VISIBLE) return;
            boolean wasOpen = drawerOpen;
            drawerOpen = false;
            drawerBg();
            final FrameLayout d = drawer;
            if (!animate || !wasOpen || ci("anim", 0) == 3) {
                panel.animate().cancel(); drawerBackdrop.animate().cancel();
                panel.setTranslationY(0f); drawerBackdrop.setAlpha(0f);
                d.setVisibility(View.GONE);
            } else {
                int dur = Math.max(150, (int) (ci("aspeed", 220) * 0.85f));
                float to = Math.max(root.getHeight(), getResources().getDisplayMetrics().heightPixels);
                panel.animate().cancel();
                panel.animate().translationY(to).setDuration(dur).setInterpolator(new AccelerateInterpolator(1.7f)).start();
                drawerBackdrop.animate().cancel();
                drawerBackdrop.animate().alpha(0f).setDuration(dur).start();
                hnd.postDelayed(() -> {
                    if (!drawerOpen) { d.setVisibility(View.GONE); panel.setTranslationY(0f); }
                }, dur + 30);
            }
            if (search.getText().length() > 0) search.setText("");
        }
    }

    void resetPageTransforms() {
        for (int p = 0; p < strip.getChildCount(); p++) {
            View pg = strip.getChildAt(p);
            if (!(pg instanceof ViewGroup)) continue;
            ViewGroup g = (ViewGroup) pg;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                c.animate().cancel();
                c.setAlpha(1f); c.setTranslationY(0f); c.setScaleX(1f); c.setScaleY(1f);
            }
        }
    }

    void animatePageIn() {
        int st = ci("anim", 0);
        if (st == 3 || strip.getChildCount() == 0) return;
        int idx = Math.max(0, Math.min(page, strip.getChildCount() - 1));
        View pg = strip.getChildAt(idx);
        if (!(pg instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) pg;
        int ms = Math.max(140, ci("aspeed", 220));
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            c.animate().cancel();
            c.setAlpha(0f);
            if (st == 0) c.setTranslationY(dp(24));
            if (st == 2) { c.setScaleX(0.82f); c.setScaleY(0.82f); }
            c.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(60 + i * 16L)
                .setDuration(ms + 140)
                .setInterpolator(new DecelerateInterpolator(1.7f))
                .start();
        }
    }

    // ---------- APPS + ICONS (background) ----------
    void load() {
        final int gen = iconGen;
        pool.execute(() -> {
            List<App> list = new ArrayList<>();
            try {
                PackageManager pm = getPackageManager();
                Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> ris = pm.queryIntentActivities(q, 0);
                final int so = ci("sort", 0);
                SharedPreferences usage = getSharedPreferences("usage", 0);
                for (ResolveInfo r : ris) {
                    if (r.activityInfo.packageName.equals(getPackageName())) continue;
                    App a = new App();
                    ComponentName c = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                    a.id = c.flattenToString();
                    a.pkg = r.activityInfo.packageName;
                    a.name = r.loadLabel(pm).toString();
                    a.open = new Intent(q).setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    a.uses = usage.getInt(a.id, 0);
                    if (so == 2) { try { a.installed = pm.getPackageInfo(a.pkg, 0).firstInstallTime; } catch (Exception e) { } }
                    Drawable cd = cache.get(a.id);
                    if (cd != null) { a.icon = cd; a.iconLoaded = true; }
                    else a.icon = prevIcons.get(a.id);
                    list.add(a);
                }
                list.sort((x, y) -> {
                    int c = so == 1 ? Integer.compare(y.uses, x.uses) : so == 2 ? Long.compare(y.installed, x.installed) : 0;
                    return c != 0 ? c : x.name.compareToIgnoreCase(y.name);
                });
            } catch (Throwable t) { }
            final List<App> result = list;
            hnd.post(() -> {
                if (isFinishing() || gen != iconGen) return;
                all.clear(); all.addAll(result);
                appById.clear();
                for (App a : all) appById.put(a.id, a);
                lastLoad = SystemClock.uptimeMillis();
                defaults();
                filter();
                refresh();
                startIconJobs(result, gen);
            });
        });
    }

    Drawable placeholder() {
        if (phDrawable != null) return phDrawable;
        int w = ICON + 2 * PAD, h = ICON + 3 * PAD;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x24FFFFFF);
        c.drawRoundRect(PAD, PAD, PAD + ICON, PAD + ICON, ICON * 0.28f, ICON * 0.28f, p);
        phDrawable = new BitmapDrawable(getResources(), b);
        return phDrawable;
    }

    void registerIconView(String key, ImageView iv) {
        List<WeakReference<ImageView>> l = iconViews.get(key);
        if (l == null) { l = new ArrayList<>(); iconViews.put(key, l); }
        l.add(new WeakReference<>(iv));
    }

    void updateIconViews(String key, Drawable d, boolean fade) {
        List<WeakReference<ImageView>> l = iconViews.get(key);
        if (l == null) return;
        for (WeakReference<ImageView> wr : l) {
            ImageView iv = wr.get();
            if (iv == null || iv.getParent() == null) continue;
            iv.setImageDrawable(d);
            if (fade) {
                iv.setAlpha(0f);
                iv.animate().alpha(1f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
            } else iv.setAlpha(1f);
        }
    }

    String folderKey(Folder f) { return "folder:" + f.name + ":" + TextUtils.join(",", f.ids); }

    void startIconJobs(List<App> list, final int gen) {
        for (final App a : list) {
            if (a.iconLoaded) continue;
            final String id = a.id;
            pool.execute(() -> {
                if (gen != iconGen) return;
                PackageManager pm = getPackageManager();
                Drawable ic = null;
                try {
                    ComponentName cn = ComponentName.unflattenFromString(id);
                    Drawable raw = null;
                    if (cn != null) {
                        try {
                            ActivityInfo ai = pm.getActivityInfo(cn, 0);
                            int rid = ai.getIconResource();
                            if (rid != 0) {
                                Resources res = pm.getResourcesForApplication(ai.applicationInfo);
                                int dens = Math.max(160, Math.min(480, (int) (ICON * 160f / 108f * 1.1f)));
                                raw = res.getDrawableForDensity(rid, dens, null);
                            }
                        } catch (Throwable t) { }
                        if (raw == null) raw = pm.getActivityIcon(cn);
                    }
                    if (raw == null) raw = pm.getDefaultActivityIcon();
                    ic = shine(raw, id);
                } catch (Throwable t) {
                    try { ic = shine(pm.getDefaultActivityIcon(), id); } catch (Throwable t2) { ic = null; }
                }
                if (ic == null || gen != iconGen) return;
                final Drawable out = ic;
                cache.put(id, out);
                hnd.post(() -> {
                    if (isFinishing() || gen != iconGen) return;
                    prevIcons.put(id, out);
                    App target = appById.get(id);
                    if (target != null) { target.icon = out; target.iconLoaded = true; updateIconViews(id, out, true); }
                    for (Folder f : folders()) {
                        if (f.ids.contains(id)) updateIconViews(folderKey(f), folderIcon(f), false);
                    }
                });
            });
        }
    }

    void record(App a) {
        SharedPreferences u = getSharedPreferences("usage", 0);
        u.edit().putInt(a.id, u.getInt(a.id, 0) + 1).apply();
        List<String> l = new ArrayList<>(Arrays.asList(getPreferences(0).getString("recent", "").split(",")));
        l.remove(a.id); l.remove("");
        l.add(0, a.id);
        if (l.size() > 8) l = new ArrayList<>(l.subList(0, 8));
        getPreferences(0).edit().putString("recent", TextUtils.join(",", l)).apply();
    }

    void fillRecents() {
        recentRow.removeAllViews();
        String r = getPreferences(0).getString("recent", "");
        int n = 0;
        if (!r.isEmpty()) for (String id : r.split(",")) {
            App a = appById.get(id);
            if (a != null) {
                recentRow.addView(tile(a, true), new LinearLayout.LayoutParams(0, -2, 1));
                n++;
            }
            if (n == 4) break;
        }
        for (int k = n; k < 4 && n > 0; k++) recentRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        recentCard.setVisibility(cb("recents", true) && n > 0 && search.getText().length() == 0 ? View.VISIBLE : View.GONE);
    }

    void defaults() {
        if (getPreferences(0).contains("dock")) return;
        PackageManager pm = getPackageManager();
        Intent[] in = {
            new Intent(Intent.ACTION_DIAL),
            new Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")),
            new Intent(MediaStore.ACTION_IMAGE_CAPTURE),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING)};
        Set<String> d = new HashSet<>();
        for (Intent i : in) {
            ResolveInfo r = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (r == null) continue;
            for (App a : all) if (a.pkg.equals(r.activityInfo.packageName)) { d.add(a.id); break; }
        }
        put("dock", d);
    }

    void filter() {
        String s = search.getText().toString().toLowerCase();
        shown.clear();
        Set<String> hid = cfg().getStringSet("hidden", new HashSet<String>());
        for (App a : all) if (a.name.toLowerCase().contains(s) && !hid.contains(a.id)) shown.add(a);
        buildPages();
        fillRecents();
    }

    Set<String> get(String k) { return new HashSet<>(getPreferences(0).getStringSet(k, new HashSet<>())); }
    void put(String k, Set<String> s) { getPreferences(0).edit().putStringSet(k, s).apply(); }

    List<App> ordered(Set<String> ids, String key, List<App> named) {
        List<App> out = new ArrayList<>();
        String raw = getPreferences(0).getString(key, "");
        if (!raw.isEmpty()) for (String id : raw.split(",")) {
            App x = appById.get(id);
            if (x != null && ids.contains(id) && !out.contains(x)) out.add(x);
        }
        for (App x : named) if (ids.contains(x.id) && !out.contains(x)) out.add(x);
        return out;
    }

    void refresh() {
        Set<String> h = get("home"), d = get("dock");
        homeApps.clear(); homeItems.clear();
        dock.removeAllViews();
        List<App> named = new ArrayList<>(all);
        named.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
        homeApps.addAll(ordered(h, "hord", named));
        homeItems.addAll(folders());
        homeItems.addAll(homeApps);
        for (App a : ordered(d, "dord", named))
            dock.addView(tile(a, false, "dock"), new LinearLayout.LayoutParams(0, -2, 1));
        homeAdapter.notifyDataSetChanged();
        empty.setVisibility(homeItems.isEmpty() ? View.VISIBLE : View.GONE);
    }

    void applyInsets() {
        home.setPadding(dp(14), dp(14) + insetTop, dp(14), dp(10) + insetBottom);
        panel.setPadding(dp(14), dp(6), dp(14), dp(10) + insetBottom);
        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) panel.getLayoutParams();
        plp.topMargin = insetTop + dp(10);
        panel.setLayoutParams(plp);
        dragBar.setPadding(0, insetTop, 0, 0);
        editBar.setPadding(dp(16), 0, dp(16), dp(28) + insetBottom);
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) doneBtn.getLayoutParams();
        l.topMargin = insetTop + dp(24);
        doneBtn.setLayoutParams(l);
    }

    void drawerBg() {
        int m = ci("dbg", 2);
        int color = m == 0 ? 0xFF16171B : 0xB315161B;
        panel.setBackground(roundTop(color, 30));
        if (android.os.Build.VERSION.SDK_INT >= 31) getWindow().setBackgroundBlurRadius(drawerOpen && m == 2 ? dp(36) : 0);
    }

    // ---------- EDIT MODE ----------
    void enterEdit() {
        if (editing || settingsLayer != null || folderLayer != null || drawerOpen || pickerLayer != null) return;
        editing = true;
        int ms = Math.max(140, ci("aspeed", 220));
        editBar.setVisibility(View.VISIBLE);
        doneBtn.setVisibility(View.VISIBLE);
        editBar.setTranslationY(dp(120)); editBar.setAlpha(0f);
        editBar.animate().translationY(0f).alpha(1f).setDuration(ms + 60).setInterpolator(new DecelerateInterpolator(1.7f)).start();
        doneBtn.setAlpha(0f); doneBtn.setScaleX(0.8f); doneBtn.setScaleY(0.8f);
        doneBtn.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(ms + 20).setInterpolator(new OvershootInterpolator(1.4f)).start();
        dock.animate().cancel();
        dock.animate().alpha(0f).setDuration(150).start();
    }

    void exitEdit() {
        if (!editing) return;
        editing = false;
        editBar.animate().cancel();
        editBar.animate().translationY(dp(100)).alpha(0f).setDuration(170).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
            if (!editing) editBar.setVisibility(View.GONE);
        }).start();
        doneBtn.animate().cancel();
        doneBtn.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(150).withEndAction(() -> {
            if (!editing) doneBtn.setVisibility(View.GONE);
        }).start();
        dock.animate().cancel();
        dock.animate().alpha(1f).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
    }

    void editAction(int k) {
        if (k == 0) startActivity(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER), "Set wallpaper"));
        else if (k == 2) pickWidget();
        else openSettings();
    }

    class Glyph extends View {
        final int type;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(Context c, int t) {
            super(c);
            type = t;
            p.setStyle(Paint.Style.STROKE); p.setColor(Color.WHITE);
            p.setStrokeWidth(dp(2)); p.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), m = w * 0.28f, u = dp(4);
            RectF r = new RectF(m, m, w - m, w - m);
            if (type == 0) {
                c.drawRoundRect(r, u, u, p);
                c.drawLine(r.left, r.bottom - r.height() * 0.3f, r.centerX(), r.centerY(), p);
                c.drawLine(r.centerX(), r.centerY(), r.right, r.bottom - r.height() * 0.2f, p);
            } else if (type == 1) {
                float rad = w * 0.15f;
                c.drawCircle(w / 2, w / 2 - rad * 0.7f, rad, p);
                c.drawCircle(w / 2 - rad * 0.8f, w / 2 + rad * 0.6f, rad, p);
                c.drawCircle(w / 2 + rad * 0.8f, w / 2 + rad * 0.6f, rad, p);
            } else if (type == 2) {
                float g = w * 0.03f, cw = (r.width() - g) / 2;
                for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++)
                    c.drawRoundRect(new RectF(r.left + j * (cw + g), r.top + i * (cw + g), r.left + j * (cw + g) + cw, r.top + i * (cw + g) + cw), u, u, p);
            } else {
                Path hx = new Path();
                for (int i = 0; i < 6; i++) {
                    double t = Math.toRadians(60 * i - 30);
                    float x = (float) (w / 2 + r.width() / 2 * Math.cos(t)), y = (float) (w / 2 + r.width() / 2 * Math.sin(t));
                    if (i == 0) hx.moveTo(x, y); else hx.lineTo(x, y);
                }
                hx.close();
                c.drawPath(hx, p);
                c.drawCircle(w / 2, w / 2, w * 0.1f, p);
            }
        }
    }

    // ---------- WIDGETS ----------
    void pickWidget() { openWidgetPicker(); }

    void openWidgetPicker() {
        if (pickerLayer != null) return;
        closeFolder(false);
        pickerLayer = new FrameLayout(this);
        pickerLayer.setBackgroundColor(0xF0101218);
        pickerLayer.setClickable(true);
        LinearLayout col = column();
        col.setPadding(dp(20), dp(22) + insetTop, dp(20), dp(24) + insetBottom);
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("Widgets");
        title.setTextSize(26); title.setGravity(Gravity.START);
        topRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = label("Close");
        close.setTextSize(15); close.setTextColor(Color.WHITE);
        close.setBackground(pill(0xFF2B6BFF, 24));
        close.setPadding(dp(18), dp(10), dp(18), dp(10));
        close.setOnClickListener(v -> closePicker());
        topRow.addView(close);
        col.addView(topRow, new LinearLayout.LayoutParams(-1, -2));
        TextView sub = label("Tap a widget to add it to your home screen");
        sub.setTextSize(13); sub.setTextColor(0x99FFFFFF); sub.setGravity(Gravity.START);
        sub.setPadding(dp(2), dp(8), 0, dp(14));
        col.addView(sub);

        List<AppWidgetProviderInfo> ps = new ArrayList<>();
        try { ps.addAll(awm.getInstalledProviders()); } catch (Throwable t) { }
        final PackageManager pm = getPackageManager();
        try {
            ps.sort((x, y) -> x.loadLabel(pm).toString().compareToIgnoreCase(y.loadLabel(pm).toString()));
        } catch (Throwable t) { }
        if (ps.isEmpty()) {
            TextView none = label("No widgets found on this phone.");
            none.setTextSize(15); none.setTextColor(0xAAFFFFFF);
            none.setPadding(0, dp(40), 0, 0);
            col.addView(none);
        }
        for (final AppWidgetProviderInfo info : ps) col.addView(widgetCard(info));
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        pickerLayer.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        root.addView(pickerLayer, new FrameLayout.LayoutParams(-1, -1));
        int ms = Math.max(160, ci("aspeed", 220));
        if (ci("anim", 0) != 3) {
            pickerLayer.setAlpha(0f);
            sv.setTranslationY(dp(30));
            pickerLayer.animate().alpha(1f).setDuration(ms).setInterpolator(new DecelerateInterpolator()).start();
            sv.animate().translationY(0f).setDuration(ms + 40).setInterpolator(new DecelerateInterpolator(1.8f)).start();
        }
    }

    View widgetCard(final AppWidgetProviderInfo info) {
        LinearLayout card = column();
        card.setBackground(pill(0xFF1C1E24, 22));
        card.setPadding(dp(14), dp(14), dp(14), dp(12));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Drawable prev = null;
        PackageManager pm = getPackageManager();
        try { prev = info.loadPreviewImage(this, getResources().getDisplayMetrics().densityDpi); } catch (Throwable t) { }
        if (prev == null) { try { prev = info.loadIcon(this, getResources().getDisplayMetrics().densityDpi); } catch (Throwable t) { } }
        if (prev == null) {
            try { prev = pm.getApplicationIcon(info.provider.getPackageName()); } catch (Throwable t) { }
        }
        if (prev != null) iv.setImageDrawable(prev);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, dp(92));
        ilp.bottomMargin = dp(10);
        card.addView(iv, ilp);
        String wl = "Widget";
        String alName = "";
        try { wl = info.loadLabel(pm).toString(); } catch (Throwable t) { }
        try { alName = pm.getApplicationLabel(pm.getApplicationInfo(info.provider.getPackageName(), 0)).toString(); } catch (Throwable t) { }
        TextView l = label(wl);
        l.setTextSize(15); l.setTextColor(Color.WHITE);
        card.addView(l, new LinearLayout.LayoutParams(-1, -2));
        if (!alName.isEmpty() && !alName.equals(wl)) {
            TextView al = label(alName);
            al.setTextSize(12); al.setTextColor(0x99FFFFFF);
            al.setPadding(0, dp(3), 0, 0);
            card.addView(al, new LinearLayout.LayoutParams(-1, -2));
        }
        card.setOnClickListener(v -> {
            closePicker();
            hnd.postDelayed(() -> addWidget(info), 190);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    void closePicker() {
        if (pickerLayer == null) return;
        final View layer = pickerLayer;
        pickerLayer = null;
        layer.animate().cancel();
        layer.animate().alpha(0f).setDuration(170).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> root.removeView(layer)).start();
    }

    void closePickerNow() {
        if (pickerLayer != null) {
            root.removeView(pickerLayer);
            pickerLayer = null;
        }
    }

    void addWidget(AppWidgetProviderInfo info) {
        pendingWidget = host.allocateAppWidgetId();
        if (awm.bindAppWidgetIdIfAllowed(pendingWidget, info.provider)) configureOrAdd(info);
        else {
            Intent i = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
            i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidget);
            i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider);
            startActivityForResult(i, 11);
        }
    }

    void configureOrAdd(AppWidgetProviderInfo info) {
        if (info != null && info.configure != null) host.startAppWidgetConfigureActivityForResult(this, pendingWidget, 0, 12, null);
        else saveWidget(pendingWidget);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 11 && req != 12) return;
        if (res != RESULT_OK) { if (pendingWidget >= 0) host.deleteAppWidgetId(pendingWidget); pendingWidget = -1; return; }
        if (req == 11) configureOrAdd(awm.getAppWidgetInfo(pendingWidget));
        else saveWidget(pendingWidget);
    }

    void saveWidget(int id) {
        String raw = getPreferences(0).getString("widgets", "");
        getPreferences(0).edit().putString("widgets", raw.isEmpty() ? "" + id : raw + "," + id).apply();
        pendingWidget = -1;
        buildWidgets();
    }

    void removeWidget(int id) {
        host.deleteAppWidgetId(id);
        List<String> l = new ArrayList<>(Arrays.asList(getPreferences(0).getString("widgets", "").split(",")));
        l.remove("" + id); l.remove("");
        getPreferences(0).edit().putString("widgets", TextUtils.join(",", l)).apply();
        buildWidgets();
    }

    void buildWidgets() {
        widgetBox.removeAllViews();
        String raw = getPreferences(0).getString("widgets", "");
        if (raw.isEmpty()) return;
        for (String sid : raw.split(",")) {
            final int id;
            try { id = Integer.parseInt(sid); } catch (Exception e) { continue; }
            AppWidgetProviderInfo info = awm.getAppWidgetInfo(id);
            if (info == null) continue;
            AppWidgetHostView hv = host.createView(this, id, info);
            hv.setAppWidget(id, info);
            int h = Math.min(dp(300), Math.max(dp(90), info.minHeight));
            int wd = (int) (PAGE_W / den), hd = (int) (h / den);
            hv.updateAppWidgetSize(null, wd, hd, wd, hd);
            hv.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setTitle("Widget").setItems(new String[]{"Remove widget"}, (dlg, w) -> removeWidget(id)).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, h);
            lp.bottomMargin = dp(12);
            widgetBox.addView(hv, lp);
        }
    }

    boolean onTile(float x, float y) {
        Rect r = new Rect();
        for (int i = 0; i < hg.getChildCount(); i++)
            if (hg.getChildAt(i).getGlobalVisibleRect(r) && r.contains((int) x, (int) y)) return true;
        for (int i = 0; i < dock.getChildCount(); i++)
            if (dock.getChildAt(i).getGlobalVisibleRect(r) && r.contains((int) x, (int) y)) return true;
        return false;
    }

    // ---------- DRAG AND DROP ----------
    boolean onDrag(View v, DragEvent e) {
        Object ls = e.getLocalState();
        if (!(ls instanceof Object[])) return false;
        App a = (App) ((Object[]) ls)[0];
        String src = (String) ((Object[]) ls)[1];
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                dragApp = a; dragSrc = src;
                dragMoved = false; dropAccepted = false;
                dragX0 = -1; dragY0 = -1;
                dropType = 0; dropIndex = -1; dropTargetId = null; dropRect.setEmpty();
                if (!"drawer".equals(src)) startDragUi();
                return true;
            case DragEvent.ACTION_DRAG_LOCATION: {
                if (dragApp == null) return true;
                int[] rl = new int[2];
                root.getLocationOnScreen(rl);
                if (dragX0 < 0) { dragX0 = e.getX(); dragY0 = e.getY(); }
                if (Math.hypot(e.getX() - dragX0, e.getY() - dragY0) > dp(14)) dragMoved = true;
                if ("drawer".equals(src) && drawerOpen) {
                    if (!dragMoved) return true;
                    showDrawer(false, false);
                    startDragUi();
                }
                if (!dragMoved) return true;
                updateDrag(rl[0] + e.getX(), rl[1] + e.getY());
                return true;
            }
            case DragEvent.ACTION_DROP: {
                if (dragApp == null || drawerOpen || !dragMoved) return false;
                int[] rl = new int[2];
                root.getLocationOnScreen(rl);
                computeDrop(rl[0] + e.getX(), rl[1] + e.getY());
                if (dropType == 0) return false;
                applyDrop(a);
                dropAccepted = true;
                return true;
            }
            case DragEvent.ACTION_DRAG_ENDED: {
                endDragUi();
                if (dragApp != null && !dragMoved && !dropAccepted) showAppMenu(dragApp);
                dragApp = null; dragSrc = null;
                return true;
            }
            default: return true;
        }
    }

    void startDragUi() {
        dragRemove.setAlpha(0.55f); dragInfo.setAlpha(0.55f);
        dragRemove.setScaleX(1f); dragRemove.setScaleY(1f);
        dragInfo.setScaleX(1f); dragInfo.setScaleY(1f);
        dropType = 0; dropRect.setEmpty();
        dragBar.setVisibility(View.VISIBLE);
        dropHint.setVisibility(View.VISIBLE);
        dropHint.invalidate();
    }

    void endDragUi() {
        dragBar.setVisibility(View.GONE);
        dropHint.setVisibility(View.GONE);
        dropType = 0; dropIndex = -1; dropTargetId = null; dropRect.setEmpty();
        dragRemove.setAlpha(1f); dragInfo.setAlpha(1f);
        dragRemove.setScaleX(1f); dragRemove.setScaleY(1f);
        dragInfo.setScaleX(1f); dragInfo.setScaleY(1f);
        dropHint.invalidate();
    }

    void updateDrag(float sx, float sy) {
        computeDrop(sx, sy);
        float big = 1.12f;
        dragRemove.setAlpha(dropType == 4 ? 1f : 0.55f);
        dragInfo.setAlpha(dropType == 5 ? 1f : 0.55f);
        dragRemove.setScaleX(dropType == 4 ? big : 1f);
        dragRemove.setScaleY(dropType == 4 ? big : 1f);
        dragInfo.setScaleX(dropType == 5 ? big : 1f);
        dragInfo.setScaleY(dropType == 5 ? big : 1f);
        dropHint.invalidate();
    }

    void computeDrop(float sx, float sy) {
        dropType = 0; dropIndex = -1; dropTargetId = null; dropRect.setEmpty();
        int[] bl = new int[2];
        dragBar.getLocationOnScreen(bl);
        if (dragBar.getVisibility() == View.VISIBLE && sy < bl[1] + dragBar.getHeight()) {
            int mid = bl[0] + root.getWidth() / 2;
            if (sx < mid) {
                dropType = 4;
                dropRect.set(bl[0], bl[1], mid, bl[1] + dragBar.getHeight());
            } else {
                dropType = 5;
                dropRect.set(mid, bl[1], bl[0] + root.getWidth(), bl[1] + dragBar.getHeight());
            }
            return;
        }
        Rect r = new Rect(), cr = new Rect();
        if (dock.getGlobalVisibleRect(r) && r.contains((int) sx, (int) sy)) {
            dropType = 2;
            int n = dock.getChildCount();
            int idx = n;
            for (int i = 0; i < n; i++) {
                View c0 = dock.getChildAt(i);
                if (c0.getGlobalVisibleRect(cr) && sx < cr.centerX()) { idx = i; break; }
            }
            dropIndex = idx;
            float gx;
            if (n == 0) gx = r.exactCenterX();
            else if (idx <= 0) gx = dock.getChildAt(0).getGlobalVisibleRect(cr) ? cr.left : r.left + dp(8);
            else if (idx >= n) gx = dock.getChildAt(n - 1).getGlobalVisibleRect(cr) ? cr.right : r.right - dp(8);
            else {
                int left = dock.getChildAt(idx).getGlobalVisibleRect(cr) ? cr.left : (int) r.centerX();
                int right = dock.getChildAt(idx - 1).getGlobalVisibleRect(cr) ? cr.right : (int) r.centerX();
                gx = (left + right) / 2f;
            }
            dropRect.set((int) (gx - dp(4)), r.top + dp(4), (int) (gx + dp(4)), r.bottom - dp(4));
            return;
        }
        if (hg.getGlobalVisibleRect(r) && r.contains((int) sx, (int) sy)) {
            for (int i = 0; i < hg.getChildCount(); i++) {
                View ch = hg.getChildAt(i);
                if (!ch.getGlobalVisibleRect(cr) || !cr.contains((int) sx, (int) sy)) continue;
                Object tag = ch.getTag();
                if (tag instanceof String && ((String) tag).startsWith("f:")) {
                    dropType = 3;
                    dropTargetId = ((String) tag).substring(2);
                    dropRect.set(cr);
                    return;
                }
                dropType = 1;
                int adp = hg.getPositionForView(ch);
                int fc = folders().size();
                dropIndex = Math.max(0, adp - fc) + (sx > cr.centerX() ? 1 : 0);
                dropRect.set(cr);
                return;
            }
            int cols = Math.max(1, ci("cols", 4));
            int cw = Math.max(1, hg.getWidth() / cols);
            int chh = hg.getChildCount() > 0 ? Math.max(dp(60), hg.getChildAt(0).getHeight()) : dp(84);
            int col = Math.max(0, Math.min(cols - 1, (int) ((sx - r.left) / cw)));
            int row = Math.max(0, (int) ((sy - r.top) / chh));
            int fc = folders().size();
            dropIndex = Math.max(0, Math.min(homeApps.size(), row * cols + col - fc));
            dropType = 1;
            int x0 = r.left + col * cw;
            int y0 = r.top + row * chh;
            if (y0 + chh > r.bottom) y0 = Math.max(r.top, r.bottom - chh);
            dropRect.set(x0, y0, Math.min(r.right, x0 + cw), y0 + chh);
        }
    }

    void applyDrop(App a) {
        if (dropType == 5) {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
            return;
        }
        if (dropType == 4) {
            if (cb("lock", false)) { Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show(); return; }
            Set<String> h = get("home"), k = get("dock");
            h.remove(a.id); k.remove(a.id);
            put("home", h); put("dock", k);
            unfolder(a);
            refresh();
            return;
        }
        if (cb("lock", false)) { Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show(); return; }
        if (dropType == 3) {
            List<Folder> fs = folders();
            for (Folder f : fs) {
                if (f.name.equals(dropTargetId)) { addTo(fs, f, a); return; }
            }
            return;
        }
        Set<String> h = get("home"), k = get("dock");
        List<String> ord = new ArrayList<>();
        if (dropType == 2) {
            boolean wasDock = k.contains(a.id);
            if (!wasDock && k.size() >= ci("dockn", 4)) { Toast.makeText(this, "Dock is full", Toast.LENGTH_SHORT).show(); return; }
            for (int i = 0; i < dock.getChildCount(); i++) ord.add((String) dock.getChildAt(i).getTag());
        } else {
            for (App x : homeApps) ord.add(x.id);
        }
        int ins = dropIndex < 0 ? ord.size() : dropIndex;
        int cur = ord.indexOf(a.id);
        if (cur >= 0) { ord.remove(cur); if (cur < ins) ins--; }
        ins = Math.max(0, Math.min(ord.size(), ins));
        ord.add(ins, a.id);
        unfolder(a);
        if (dropType == 2) { h.remove(a.id); k.add(a.id); put("dock", k); }
        else { k.remove(a.id); h.add(a.id); put("home", h); }
        getPreferences(0).edit().putString(dropType == 2 ? "dord" : "hord", TextUtils.join(",", ord)).apply();
        refresh();
    }

    class DropHint extends View {
        final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint strong = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint pillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Rect r1 = new Rect(), r2 = new Rect();
        DropHint(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(dp(2));
            stroke.setColor(0x66FFFFFF);
            strong.setStyle(Paint.Style.STROKE);
            strong.setStrokeWidth(dp(3));
            strong.setColor(0xFFFFFFFF);
            fill.setColor(0x44FFFFFF);
            solid.setColor(0xFFFFFFFF);
            pillP.setColor(0xE6000000);
            txt.setColor(0xFFFFFFFF);
            txt.setTextSize(dp(14));
            txt.setFakeBoldText(true);
            txt.setTextAlign(Paint.Align.CENTER);
        }
        @Override protected void onDraw(Canvas c) {
            if (dragApp == null) return;
            int[] me = new int[2];
            getLocationOnScreen(me);
            float rr = dp(20);
            boolean hasGrid = hg.getGlobalVisibleRect(r1) && r1.height() > dp(20);
            boolean hasDock = dock.getGlobalVisibleRect(r2) && r2.height() > 0;
            if (hasGrid) {
                RectF f = new RectF(r1.left - me[0] + dp(2), r1.top - me[1] + dp(2), r1.right - me[0] - dp(2), r1.bottom - me[1] - dp(2));
                c.drawRoundRect(f, rr, rr, stroke);
            }
            if (hasDock) {
                RectF f = new RectF(r2.left - me[0] + dp(2), r2.top - me[1] + dp(1), r2.right - me[0] - dp(2), r2.bottom - me[1] - dp(1));
                if (dropType == 2) c.drawRoundRect(f, rr, rr, fill);
                c.drawRoundRect(f, rr, rr, stroke);
            }
            if (!dropRect.isEmpty()) {
                RectF t = new RectF(dropRect.left - me[0], dropRect.top - me[1], dropRect.right - me[0], dropRect.bottom - me[1]);
                if (dropType == 1 || dropType == 3) {
                    t.inset(dp(2), dp(2));
                    c.drawRoundRect(t, rr * 0.6f, rr * 0.6f, fill);
                    c.drawRoundRect(t, rr * 0.6f, rr * 0.6f, strong);
                } else if (dropType == 2) {
                    c.drawRoundRect(t, dp(4), dp(4), solid);
                } else if (dropType == 4 || dropType == 5) {
                    c.drawRoundRect(t, 0, 0, fill);
                }
            }
            String tip = null;
            if (dropType == 1) tip = "Place here";
            else if (dropType == 2) tip = "Add to dock";
            else if (dropType == 3) tip = "Add to folder";
            else if (dropType == 4) tip = "Remove from home";
            else if (dropType == 5) tip = "App info";
            if (tip != null) {
                float w = txt.measureText(tip) + dp(34), h = dp(32);
                float cx = getWidth() / 2f;
                float cy = hasGrid ? (r1.top - me[1]) + dp(26) : dp(90);
                RectF pb = new RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
                c.drawRoundRect(pb, h / 2f, h / 2f, pillP);
                Paint.FontMetrics fm = txt.getFontMetrics();
                c.drawText(tip, cx, cy - (fm.ascent + fm.descent) / 2f, txt);
            }
        }
    }

    // ---------- SETTINGS ----------
    SharedPreferences cfg() { return getSharedPreferences("cfg", 0); }
    int ci(String k, int d) { return cfg().getInt(k, d); }
    boolean cb(String k, boolean d) { return cfg().getBoolean(k, d); }

    void applySettings() {
        ICON = (int) (getResources().getDisplayMetrics().widthPixels * ci("iconpct", 16) / 100f);
        PAD = ICON / 12;
        synchronized (assetLock) {
            shapePath = null; shadowBmp = null; rimBmp = null;
            assetIcon = -1; assetRound = -1; assetShine = -1; assetShadow = -1;
        }
        phDrawable = null;
        cache.clear();
        iconGen++;
        hg.setNumColumns(ci("cols", 4));
        loadPack();
        styleChrome();
        drawerBg();
        load();
    }

    void closeSettingsNow() {
        if (settingsLayer != null) {
            root.removeView(settingsLayer);
            settingsLayer = null;
        }
    }

    void closeSettings() {
        if (settingsLayer == null) return;
        final View layer = settingsLayer;
        settingsLayer = null;
        layer.animate().cancel();
        layer.animate().alpha(0f).setDuration(180).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> root.removeView(layer)).start();
    }

    View seek(String name, final String key, final int min, final int max, int def, final String unit) {
        LinearLayout r = column();
        r.setPadding(0, dp(10), 0, dp(10));
        final TextView t = label(name + ": " + ci(key, def) + unit);
        t.setTextColor(Color.WHITE); t.setGravity(Gravity.START); t.setTextSize(15);
        SeekBar b = new SeekBar(this);
        b.setMax(max - min); b.setProgress(ci(key, def) - min);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int p, boolean u) { t.setText(name + ": " + (p + min) + unit); }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) {
                if (ci(key, min) == sb.getProgress() + min) return;
                cfg().edit().putInt(key, sb.getProgress() + min).apply();
                applySettings();
            }
        });
        r.addView(t); r.addView(b);
        return r;
    }

    View toggle(String name, final String key, boolean def) {
        Switch sw = new Switch(this);
        sw.setText(name); sw.setTextColor(Color.WHITE); sw.setTextSize(15);
        sw.setPadding(0, dp(12), 0, dp(12));
        sw.setChecked(cb(key, def));
        sw.setOnCheckedChangeListener((v, c) -> {
            cfg().edit().putBoolean(key, c).apply();
            applySettings();
            if (GestureService.inst != null) GestureService.inst.rebuild();
        });
        return sw;
    }

    View header(String t0) {
        TextView t = label(t0);
        t.setTextColor(0xFF2B95FF); t.setTextSize(13); t.setGravity(Gravity.START);
        t.setPadding(0, dp(22), 0, dp(4));
        return t;
    }

    View action(String name, Runnable r) {
        TextView t = label(name);
        t.setTextColor(Color.WHITE); t.setTextSize(15); t.setGravity(Gravity.START);
        t.setPadding(0, dp(14), 0, dp(14));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    View choice(final String name, final String key, final String[] opts, int def) {
        final TextView t = label(name + ": " + opts[Math.min(ci(key, def), opts.length - 1)]);
        t.setTextColor(Color.WHITE); t.setTextSize(15); t.setGravity(Gravity.START);
        t.setPadding(0, dp(14), 0, dp(14));
        t.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(name).setItems(opts, (d, w) -> {
            cfg().edit().putInt(key, w).apply();
            t.setText(name + ": " + opts[w]);
            applySettings();
        }).show());
        return t;
    }

    void openHidden() {
        List<App> list = new ArrayList<>(all);
        list.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
        Set<String> hid = new HashSet<>(cfg().getStringSet("hidden", new HashSet<String>()));
        String[] names = new String[list.size()];
        boolean[] on = new boolean[list.size()];
        for (int i = 0; i < names.length; i++) { names[i] = list.get(i).name; on[i] = hid.contains(list.get(i).id); }
        new AlertDialog.Builder(this).setTitle("Hide from drawer")
            .setMultiChoiceItems(names, on, (d, w, c) -> on[w] = c)
            .setPositiveButton("Save", (d, w) -> {
                Set<String> out = new HashSet<>();
                for (int i = 0; i < on.length; i++) if (on[i]) out.add(list.get(i).id);
                cfg().edit().putStringSet("hidden", out).apply();
                filter();
            }).setNegativeButton("Cancel", null).show();
    }

    void openPacks() {
        PackageManager pm = getPackageManager();
        String[] acts = {"org.adw.launcher.THEMES", "com.novalauncher.THEME", "org.adw.launcher.icons.ACTION_PICK_ICON", "com.gau.go.launcherex.theme"};
        Map<String, String> found = new LinkedHashMap<>();
        for (String a : acts) for (ResolveInfo r : pm.queryIntentActivities(new Intent(a), 0))
            found.put(r.activityInfo.packageName, r.loadLabel(pm).toString());
        List<String> pk = new ArrayList<>(), nm = new ArrayList<>();
        pk.add(""); nm.add("None (Shine look)");
        for (Map.Entry<String, String> en : found.entrySet()) { pk.add(en.getKey()); nm.add(en.getValue()); }
        new AlertDialog.Builder(this).setTitle("Icon pack")
            .setItems(nm.toArray(new String[0]), (d, w) -> {
                cfg().edit().putString("pack", pk.get(w)).apply();
                applySettings();
            }).show();
    }

    void loadPack() {
        packMap.clear(); packRes = null; pBack = null; pMask = null; pUpon = null; pScale = 1f;
        packPkg = cfg().getString("pack", "");
        if (packPkg.isEmpty()) return;
        try {
            packRes = getPackageManager().getResourcesForApplication(packPkg);
            org.xmlpull.v1.XmlPullParser xp;
            int id = packRes.getIdentifier("appfilter", "xml", packPkg);
            if (id != 0) xp = packRes.getXml(id);
            else {
                xp = android.util.Xml.newPullParser();
                xp.setInput(packRes.getAssets().open("appfilter.xml"), "utf-8");
            }
            int ev;
            while ((ev = xp.next()) != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (ev != org.xmlpull.v1.XmlPullParser.START_TAG) continue;
                String n = xp.getName();
                if (n.equals("item")) {
                    String comp = xp.getAttributeValue(null, "component"), dr = xp.getAttributeValue(null, "drawable");
                    if (comp != null && dr != null) packMap.put(comp, dr);
                } else if (n.equals("iconback")) pBack = packDrawable(xp.getAttributeValue(null, "img1"));
                else if (n.equals("iconmask")) pMask = packDrawable(xp.getAttributeValue(null, "img1"));
                else if (n.equals("iconupon")) pUpon = packDrawable(xp.getAttributeValue(null, "img1"));
                else if (n.equals("scale")) {
                    try { pScale = Float.parseFloat(xp.getAttributeValue(null, "factor")); } catch (Exception e) { }
                }
            }
        } catch (Exception e) { packRes = null; }
    }

    Drawable packDrawable(String name) {
        if (name == null || packRes == null) return null;
        try {
            int id = packRes.getIdentifier(name, "drawable", packPkg);
            return id == 0 ? null : packRes.getDrawableForDensity(id, 640, null);
        } catch (Exception e) { return null; }
    }

    Bitmap bmp(Drawable dr, int sz) {
        Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
        dr.setBounds(0, 0, sz, sz);
        dr.draw(new Canvas(b));
        return b;
    }

    Drawable packIcon(Drawable d, String id) {
        int n = ICON, pad = PAD;
        Bitmap out = Bitmap.createBitmap(n + 2 * pad, n + 3 * pad, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        String dn = packMap.get("ComponentInfo{" + id + "}");
        Drawable pd = dn == null ? null : packDrawable(dn);
        if (pd != null) {
            c.drawBitmap(bmp(pd, n), pad, pad, null);
            return new BitmapDrawable(getResources(), out);
        }
        if (pBack == null && pMask == null && pUpon == null) return null;
        Bitmap ib = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(ib);
        if (pBack != null) { pBack.setBounds(0, 0, n, n); pBack.draw(k); }
        Bitmap fg = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        int m = (int) (n * (1 - pScale) / 2);
        d.setBounds(m, m, n - m, n - m);
        d.draw(new Canvas(fg));
        if (pMask != null) {
            Paint mp = new Paint(Paint.ANTI_ALIAS_FLAG);
            mp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            new Canvas(fg).drawBitmap(bmp(pMask, n), 0, 0, mp);
        }
        k.drawBitmap(fg, 0, 0, null);
        if (pUpon != null) { pUpon.setBounds(0, 0, n, n); pUpon.draw(k); }
        c.drawBitmap(ib, pad, pad, null);
        return new BitmapDrawable(getResources(), out);
    }

    // ---------- ICON RENDERING (runs on worker threads) ----------
    void ensureAssets() {
        int n = ICON, pad = PAD;
        int round = ci("round", 62), shine = ci("shine", 100), shadow = ci("shadow", 100);
        synchronized (assetLock) {
            if (shapePath != null && assetIcon == n && assetRound == round && assetShine == shine && assetShadow == shadow) return;
            assetIcon = n; assetRound = round; assetShine = shine; assetShadow = shadow;
            int tot = n + 2 * pad, H = n + 3 * pad;
            double ex = round / 100.0;
            Path sp = new Path();
            int steps = 72;
            for (int k = 0; k < steps; k++) {
                double t = Math.toRadians(k * 360.0 / steps), cs = Math.cos(t), sn = Math.sin(t);
                float x = (float) (pad + n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(cs), ex), cs)));
                float y = (float) (pad + n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(sn), ex), sn)));
                if (k == 0) sp.moveTo(x, y); else sp.lineTo(x, y);
            }
            sp.close();
            shapePath = sp;

            Bitmap sb = Bitmap.createBitmap(tot, H, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(sb);
            Paint spaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            spaint.setColor(0xFF000000);
            spaint.setShadowLayer(pad * 0.85f, 0, pad * 0.5f, Math.min(255, (int) (0x99 * shadow / 100f)) << 24);
            sc.drawPath(sp, spaint);
            shadowBmp = sb;

            Bitmap rb = Bitmap.createBitmap(tot, H, Bitmap.Config.ARGB_8888);
            Canvas rc = new Canvas(rb);
            rc.save();
            rc.clipPath(sp);
            Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(dp(2.2f));
            int a1 = Math.min(255, (int) (0x99 * shine / 100f));
            int a2 = Math.min(255, (int) (0x26 * shine / 100f));
            rim.setShader(new LinearGradient(0, pad, 0, pad + n,
                    new int[]{(a1 << 24) | 0xFFFFFF, (a2 << 24) | 0xFFFFFF, 0x66000000}, null, Shader.TileMode.CLAMP));
            rc.drawPath(sp, rim);
            rc.restore();
            rimBmp = rb;
        }
    }

    Drawable shine(Drawable d, String id) {
        if (packRes != null) { try { Drawable pd = packIcon(d, id); if (pd != null) return pd; } catch (Throwable t) { } }
        ensureAssets();
        Path sp = shapePath;
        Bitmap shb = shadowBmp, rimb = rimBmp;
        if (sp == null || shb == null || rimb == null) return new BitmapDrawable(getResources(), bmp(d, ICON));
        int n = ICON, pad = PAD, tot = n + 2 * pad, H = n + 3 * pad;
        Bitmap out = Bitmap.createBitmap(tot, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(shb, 0, 0, null);
        c.save();
        c.clipPath(sp);
        c.translate(pad, pad);
        Paint tile = new Paint();
        tile.setShader(new LinearGradient(0, 0, 0, n, 0xFFEFEFF2, 0xFFD2D3D8, Shader.TileMode.CLAMP));
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            Drawable bg = a.getBackground(), fg = a.getForeground();
            Rect sb = null;
            if (fg != null) sb = solidBox(fg, false);
            if (sb != null) {
                float sx = n / (float) sb.width(), sy = n / (float) sb.height();
                fg.setBounds((int) (-sb.left * sx), (int) (-sb.top * sy), (int) ((96 - sb.left) * sx), (int) ((96 - sb.top) * sy));
                fg.draw(c);
            } else {
                int e = n / 4;
                if (cb("gtile", true) && light(bg)) c.drawRect(0, 0, n, n, tile);
                else if (bg != null) { bg.setBounds(-e, -e, n + e, n + e); bg.draw(c); }
                if (fg != null) { fg.setBounds(-e, -e, n + e, n + e); fg.draw(c); }
            }
        } else {
            Rect sb = solidBox(d, true);
            if (sb != null) {
                float sx = n / (float) sb.width(), sy = n / (float) sb.height();
                d.setBounds((int) (-sb.left * sx), (int) (-sb.top * sy), (int) ((96 - sb.left) * sx), (int) ((96 - sb.top) * sy));
                d.draw(c);
            } else {
                c.drawRect(0, 0, n, n, tile);
                d.setBounds(n * 14 / 100, n * 14 / 100, n * 86 / 100, n * 86 / 100);
                d.draw(c);
            }
        }
        c.restore();
        c.drawBitmap(rimb, 0, 0, null);
        return new BitmapDrawable(getResources(), out);
    }

    Rect solidBox(Drawable dr, boolean allowFull) {
        final int S = 48;
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        dr.setBounds(0, 0, S, S);
        dr.draw(new Canvas(b));
        int[] px = new int[S * S];
        b.getPixels(px, 0, S, 0, 0, S, S);
        int x0 = S, y0 = S, x1 = -1, y1 = -1;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++)
            if ((px[y * S + x] >>> 24) > 30) { if (x < x0) x0 = x; if (y < y0) y0 = y; if (x > x1) x1 = x; if (y > y1) y1 = y; }
        if (x1 < 0) return null;
        int w = x1 - x0 + 1, h = y1 - y0 + 1, solid = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) if ((px[y * S + x] >>> 24) > 230) solid++;
        float frac = solid / (float) (w * h), asp = w / (float) h;
        if (frac > 0.82f && asp > 0.85f && asp < 1.18f && w > S * 0.35f && (allowFull || w < S * 0.92f)) {
            float sc = 96f / S;
            return new Rect((int) (x0 * sc), (int) (y0 * sc), (int) ((x1 + 1) * sc), (int) ((y1 + 1) * sc));
        }
        return null;
    }

    boolean light(Drawable bg) {
        if (bg == null) return false;
        Bitmap b = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        bg.setBounds(0, 0, 8, 8);
        bg.draw(new Canvas(b));
        int p = b.getPixel(4, 4);
        double lum = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p);
        return Color.alpha(p) > 200 && lum > 235;
    }

    void openSettings() {
        if (settingsLayer != null) return;
        closeFolder(false);
        settingsLayer = new FrameLayout(this);
        settingsLayer.setBackgroundColor(0xF0101218);
        settingsLayer.setClickable(true);
        final ScrollView sv = new ScrollView(this);
        LinearLayout col = column();
        col.setPadding(dp(22), dp(28) + insetTop, dp(22), dp(28) + insetBottom);
        TextView title = label("Launcher settings");
        title.setTextSize(26); title.setGravity(Gravity.START); title.setPadding(0, 0, 0, dp(16));
        col.addView(title);
        col.addView(header("ICONS"));
        col.addView(seek("Icon size", "iconpct", 12, 20, 16, "%"));
        col.addView(seek("Roundness", "round", 50, 100, 62, ""));
        col.addView(seek("Shine strength", "shine", 0, 150, 100, "%"));
        col.addView(seek("Shadow depth", "shadow", 0, 200, 100, "%"));
        col.addView(toggle("Grey tile for light icons", "gtile", true));
        col.addView(action("Icon pack...", () -> openPacks()));
        col.addView(header("TEXT"));
        col.addView(seek("Label size", "lsp", 9, 16, 12, "sp"));
        col.addView(toggle("Show app labels", "labels", true));
        col.addView(toggle("Bold labels", "lbold", false));
        col.addView(choice("Label colour", "lcolor", new String[]{"White", "Blue", "Yellow", "Grey"}, 0));
        col.addView(choice("Font", "font", new String[]{"Default", "Serif", "Mono", "Casual", "Condensed"}, 0));
        col.addView(header("LAYOUT"));
        col.addView(seek("Columns", "cols", 3, 6, 4, ""));
        col.addView(seek("Drawer rows", "rows", 4, 7, 5, ""));
        col.addView(seek("Dock icons", "dockn", 3, 6, 4, ""));
        col.addView(toggle("Search bar on home", "homesearch", true));
        col.addView(toggle("Dock background", "dockbg", false));
        col.addView(toggle("Lock home layout", "lock", false));
        col.addView(header("DRAWER"));
        col.addView(choice("Sort", "sort", new String[]{"A to Z", "Most used", "Newest first"}, 0));
        col.addView(toggle("Recent apps", "recents", true));
        col.addView(action("Hidden apps...", () -> openHidden()));
        col.addView(choice("Drawer background", "dbg", new String[]{"Dark", "Wallpaper", "Wallpaper blurred"}, 2));
        col.addView(action("Add widget...", () -> pickWidget()));
        col.addView(header("ANIMATION"));
        col.addView(choice("Style", "anim", new String[]{"Slide up", "Fade", "Zoom", "None"}, 0));
        col.addView(seek("Speed (ms)", "aspeed", 100, 500, 220, ""));
        col.addView(toggle("Press bounce", "bounce", true));
        col.addView(header("GESTURES"));
        String[] acts = {"Nothing", "Notification panel", "App drawer", "Launcher settings", "Lock screen (needs access)", "Recent apps (needs access)"};
        col.addView(choice("Swipe down", "gdown", acts, 1));
        col.addView(choice("Double tap", "gdouble", acts, 0));
        col.addView(choice("Pinch in", "gpinch", acts, 0));
        col.addView(action("Turn on system gestures (Accessibility)...", () -> startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        col.addView(toggle("Swipe up from bottom: Home / hold: Recents", "sgbottom", true));
        col.addView(toggle("Swipe from screen edges: Back", "sgback", true));
        Button reset = new Button(this);
        reset.setText("Reset to Samsung look");
        reset.setOnClickListener(v -> { cfg().edit().clear().apply(); applySettings(); closeSettings(); });
        col.addView(reset);
        Button done = new Button(this);
        done.setText("Done");
        done.setOnClickListener(v -> closeSettings());
        col.addView(done);
        sv.addView(col);
        settingsLayer.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        root.addView(settingsLayer);
        int ms = Math.max(160, ci("aspeed", 220));
        if (ci("anim", 0) != 3) {
            settingsLayer.setAlpha(0f);
            sv.setTranslationY(dp(30));
            settingsLayer.animate().alpha(1f).setDuration(ms).setInterpolator(new DecelerateInterpolator()).start();
            sv.animate().translationY(0f).setDuration(ms + 40).setInterpolator(new DecelerateInterpolator(1.8f)).start();
        }
    }

    void styleChrome() {
        bar.setVisibility(cb("homesearch", true) ? View.VISIBLE : View.GONE);
        dock.setBackground(cb("dockbg", false) ? pill(0x33FFFFFF, 30) : null);
    }

    void act(int a) {
        if (a == 1) {
            try { Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar")); }
            catch (Exception e) { Toast.makeText(this, "Could not open notifications", Toast.LENGTH_SHORT).show(); }
        } else if (a == 2) showDrawer(true);
        else if (a == 3) openSettings();
        else if (a == 4 || a == 5) {
            if (GestureService.inst != null) GestureService.inst.global(a == 4 ? android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN : android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS);
            else Toast.makeText(this, "Turn on Shine gestures in Accessibility first", Toast.LENGTH_LONG).show();
        }
    }

    // ---------- DRAWER PAGES ----------
    void snap(float vx) {
        float delta = pager.getScrollX() - startPage * (float) PAGE_W;
        int t = startPage;
        if (vx < -300 || delta > PAGE_W * 0.12f) t = startPage + 1;
        else if (vx > 300 || delta < -PAGE_W * 0.12f) t = startPage - 1;
        t = Math.max(0, Math.min(t, strip.getChildCount() - 1));
        page = t;
        if (pa != null) pa.cancel();
        int dist = Math.abs(t * PAGE_W - pager.getScrollX());
        int dur = Math.min(420, Math.max(200, (int) (180 + 260f * Math.min(1f, dist / (float) PAGE_W))));
        pa = ValueAnimator.ofInt(pager.getScrollX(), t * PAGE_W);
        pa.setDuration(dur);
        pa.setInterpolator(new DecelerateInterpolator(2.4f));
        pa.addUpdateListener(an -> pager.scrollTo((Integer) an.getAnimatedValue(), 0));
        pa.start();
    }

    void updateDots() {
        if (dots.getChildCount() == 0) return;
        float sx = pager.getScrollX();
        int p = Math.max(0, Math.min(dots.getChildCount() - 1, Math.round(sx / (float) PAGE_W)));
        if (p != lastDotPage) {
            lastDotPage = p;
            for (int i = 0; i < dots.getChildCount(); i++) {
                View d = dots.getChildAt(i);
                d.animate().cancel();
                d.animate().scaleX(i == p ? 2.2f : 1f).alpha(i == p ? 1f : 0.35f)
                    .setDuration(200).setInterpolator(new DecelerateInterpolator(1.6f)).start();
            }
        }
        for (int i = 0; i < strip.getChildCount(); i++) {
            float off = Math.min(1f, Math.abs(i * (float) PAGE_W - sx) / PAGE_W);
            View pg = strip.getChildAt(i);
            pg.setAlpha(1f - 0.45f * off);
            pg.setPivotX(PAGE_W / 2f);
            pg.setPivotY(pg.getHeight() / 2f);
            pg.setScaleX(1f - 0.06f * off); pg.setScaleY(1f - 0.06f * off);
        }
    }

    void buildPages() {
        strip.removeAllViews(); dots.removeAllViews();
        lastDotPage = -1;
        int cols = ci("cols", 4), rows = ci("rows", 5), per = cols * rows, pages = Math.max(1, (shown.size() + per - 1) / per);
        for (int p = 0; p < pages; p++) {
            GridLayout g = new GridLayout(this);
            g.setColumnCount(cols); g.setRowCount(rows);
            g.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
            for (int i = 0; i < per && p * per + i < shown.size(); i++) {
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                        GridLayout.spec(i / cols, GridLayout.FILL, 1f), GridLayout.spec(i % cols, GridLayout.FILL, 1f));
                lp.width = 0; lp.height = 0;
                g.addView(tile(shown.get(p * per + i), true), lp);
            }
            strip.addView(g, new LinearLayout.LayoutParams(PAGE_W, -1));
            View dot = new View(this);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(7), dp(7));
            dl.setMargins(dp(5), 0, dp(5), 0);
            dot.setBackground(pill(0xFFFFFFFF, 20));
            dot.setAlpha(0.35f);
            dots.addView(dot, dl);
        }
        pager.scrollTo(0, 0);
        page = 0;
        updateDots();
    }

    App byId(String id) { return appById.get(id); }

    List<Folder> folders() {
        List<Folder> out = new ArrayList<>();
        String raw = getPreferences(0).getString("folders", "");
        if (raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] kv = line.split("\t", -1);
            Folder f = new Folder();
            f.name = kv[0];
            if (kv.length > 1 && !kv[1].isEmpty()) f.ids.addAll(Arrays.asList(kv[1].split(",")));
            out.add(f);
        }
        return out;
    }

    void saveFolders(List<Folder> fs) {
        StringBuilder sb = new StringBuilder();
        for (Iterator<Folder> it = fs.iterator(); it.hasNext();) if (it.next().ids.isEmpty()) it.remove();
        for (Folder f : fs) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(f.name).append("\t").append(TextUtils.join(",", f.ids));
        }
        getPreferences(0).edit().putString("folders", sb.toString()).apply();
    }

    void unfolder(App a) {
        List<Folder> fs = folders();
        for (Folder f : fs) f.ids.remove(a.id);
        saveFolders(fs);
    }

    void addTo(List<Folder> fs, Folder f, App a) {
        for (Folder o : fs) o.ids.remove(a.id);
        f.ids.add(a.id);
        Set<String> h = get("home"), k = get("dock");
        h.remove(a.id); k.remove(a.id);
        put("home", h); put("dock", k);
        saveFolders(fs);
        refresh();
    }

    void chooseFolder(App a) {
        List<Folder> fs = folders();
        List<String> names = new ArrayList<>();
        for (Folder f : fs) names.add(f.name);
        names.add("New folder");
        new AlertDialog.Builder(this).setTitle("Add to folder")
            .setItems(names.toArray(new String[0]), (dlg, w) -> {
                if (w < fs.size()) { addTo(fs, fs.get(w), a); return; }
                EditText in = new EditText(this);
                in.setHint("Folder name");
                new AlertDialog.Builder(this).setTitle("New folder").setView(in)
                    .setPositiveButton("Create", (d2, x) -> {
                        String n = in.getText().toString().trim().replace("\n", " ").replace("\t", " ");
                        Folder f = new Folder();
                        f.name = n.isEmpty() ? "Folder" : n;
                        fs.add(f);
                        addTo(fs, f, a);
                    }).setNegativeButton("Cancel", null).show();
            }).show();
    }

    Drawable folderIcon(Folder f) {
        Bitmap b = Bitmap.createBitmap(ICON + 2 * PAD, ICON + 3 * PAD, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xCC15161A);
        c.drawRoundRect(PAD, PAD, PAD + ICON, PAD + ICON, ICON * 0.3f, ICON * 0.3f, p);
        int cell = ICON / 3, k = 0;
        for (String id : f.ids) {
            App a = byId(id);
            if (a == null || a.icon == null || k >= 9) continue;
            int x = PAD + (k % 3) * cell + cell / 10, y = PAD + (k / 3) * cell + cell / 10, sz = cell * 8 / 10;
            Drawable di = a.icon;
            di.setBounds(x, y, x + sz, y + sz);
            di.draw(c);
            k++;
        }
        return new BitmapDrawable(getResources(), b);
    }

    View folderTile(final Folder f) {
        LinearLayout t = column();
        t.setTag("f:" + f.name);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        i.setImageDrawable(folderIcon(f));
        registerIconView(folderKey(f), i);
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 3 * PAD));
        TextView l = label(f.name);
        l.setTextSize(ci("lsp", 12));
        l.setPadding(dp(2), dp(4), dp(2), 0);
        t.addView(l);
        t.setOnClickListener(v -> openFolder(f));
        t.setOnTouchListener((v, e) -> { press(v, e); return false; });
        t.setOnLongClickListener(v -> {
            if (cb("lock", false)) { Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show(); return true; }
            new AlertDialog.Builder(this).setTitle(f.name).setItems(new String[]{"Delete folder"}, (dlg, w) -> {
                List<Folder> fs = folders();
                for (Iterator<Folder> it = fs.iterator(); it.hasNext();) if (it.next().name.equals(f.name)) it.remove();
                saveFolders(fs); refresh();
            }).show();
            return true;
        });
        return t;
    }

    void closeFolder() { closeFolder(true); }

    void closeFolder(boolean animated) {
        if (folderLayer == null) return;
        final FrameLayout layer = folderLayer;
        folderLayer = null;
        if (!animated || ci("anim", 0) == 3) { root.removeView(layer); return; }
        layer.animate().cancel();
        layer.animate().alpha(0f).setDuration(160).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> root.removeView(layer)).start();
    }

    void openFolder(Folder f) {
        closeFolder(false);
        folderLayer = new FrameLayout(this);
        folderLayer.setClickable(true);
        View back = new View(this);
        back.setBackgroundColor(0xCC000000);
        back.setOnClickListener(v -> closeFolder(true));
        folderLayer.addView(back, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = label(f.name);
        title.setTextSize(34);
        title.setPadding(0, dp(12), 0, dp(32));
        box.addView(title);
        LinearLayout fp = column();
        fp.setBackground(pill(0xFF141418, 36));
        fp.setPadding(dp(8), dp(24), dp(8), dp(16));
        fp.setClickable(true);
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        int k = 0;
        for (String id : f.ids) {
            App a = byId(id);
            if (a == null) continue;
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(k / 3), GridLayout.spec(k % 3, GridLayout.FILL, 1f));
            lp.width = 0;
            View t = tile(a, true);
            t.setOnLongClickListener(v -> {
                if (cb("lock", false)) return true;
                new AlertDialog.Builder(this).setTitle(a.name).setItems(new String[]{"Remove from folder"}, (dlg, w) -> {
                    unfolder(a); closeFolder(true); refresh();
                }).show();
                return true;
            });
            g.addView(t, lp);
            k++;
        }
        fp.addView(g);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.setMargins(dp(18), 0, dp(18), 0);
        box.addView(fp, pp);
        folderLayer.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        root.addView(folderLayer, new FrameLayout.LayoutParams(-1, -1));
        int ms = Math.max(180, (int) (ci("aspeed", 220) * 1.25f));
        if (ci("anim", 0) != 3) {
            back.setAlpha(0f);
            back.animate().alpha(1f).setDuration(ms).start();
            box.setPivotX(getResources().getDisplayMetrics().widthPixels / 2f);
            box.setPivotY(getResources().getDisplayMetrics().heightPixels / 2f);
            box.setScaleX(0.76f); box.setScaleY(0.76f); box.setAlpha(0f);
            box.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(ms + 50).setInterpolator(new OvershootInterpolator(0.8f)).start();
        }
    }

    // ---------- APP TILES ----------
    void press(View v, MotionEvent e) {
        if (!cb("bounce", true)) return;
        int ac = e.getActionMasked();
        if (ac == MotionEvent.ACTION_DOWN) {
            v.animate().cancel();
            v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).setInterpolator(new DecelerateInterpolator()).start();
        } else if (ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) {
            v.animate().cancel();
            v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(2.2f)).start();
        }
    }

    View tile(App a, boolean named) { return tile(a, named, "drawer"); }

    View tile(final App a, boolean named, final String src) {
        LinearLayout t = column();
        t.setTag(a.id);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        Drawable ic = a.icon;
        if (ic != null) i.setImageDrawable(ic);
        else {
            i.setImageDrawable(placeholder());
            registerIconView(a.id, i);
        }
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 3 * PAD));
        if (named && cb("labels", true)) {
            TextView l = label(a.name);
            l.setTextSize(ci("lsp", 12));
            l.setPadding(dp(2), dp(4), dp(2), 0);
            t.addView(l);
        }
        t.setOnClickListener(v -> { record(a); startActivity(a.open); });
        t.setOnTouchListener((v, e) -> { press(v, e); return false; });
        t.setOnLongClickListener(v -> {
            if (cb("lock", false) && (src.equals("home") || src.equals("dock"))) {
                Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show();
                return true;
            }
            v.animate().cancel();
            v.animate().scaleX(1f).scaleY(1f).setDuration(80).start();
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            v.startDragAndDrop(ClipData.newPlainText("id", a.id), new View.DragShadowBuilder(v), new Object[]{a, src}, 0);
            return true;
        });
        return t;
    }

    void showAppMenu(final App a) {
        new AlertDialog.Builder(this).setTitle(a.name)
            .setItems(new String[]{"Add to home", "Add to dock", "Add to folder", "Remove", "App info", "Uninstall"}, (dlg, w) -> {
                if (w == 2) { chooseFolder(a); return; }
                if (w == 4) { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))); return; }
                if (w == 5) { startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))); return; }
                if (cb("lock", false) && placed(a)) { Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show(); return; }
                Set<String> h = get("home"), k = get("dock");
                if (w == 1) {
                    if (k.size() >= ci("dockn", 4) && !k.contains(a.id)) { Toast.makeText(this, "Dock is full", Toast.LENGTH_SHORT).show(); return; }
                }
                unfolder(a);
                if (w == 0) { h.add(a.id); k.remove(a.id); }
                else if (w == 1) { k.add(a.id); h.remove(a.id); }
                else { h.remove(a.id); k.remove(a.id); }
                put("home", h); put("dock", k); refresh();
            }).show();
    }

    boolean placed(App a) {
        if (get("home").contains(a.id) || get("dock").contains(a.id)) return true;
        for (Folder f : folders()) if (f.ids.contains(a.id)) return true;
        return false;
    }
}
