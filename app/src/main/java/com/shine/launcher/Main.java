package com.shine.launcher;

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
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.provider.MediaStore;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class Main extends Activity {
    static class App { String name, id, pkg; long installed; int uses; Intent open; Drawable icon; }
    static class Folder { String name; List<String> ids = new ArrayList<>(); }
    final List<Object> homeItems = new ArrayList<>();
    LinearLayout strip, dots;
    FrameLayout root, folderLayer;
    HorizontalScrollView pager;
    int PAGE_W, startPage, page;
    GridView hg;
    int insetTop, insetBottom, pendingWidget = -1;
    boolean editing;
    LinearLayout editBar, widgetBox;
    TextView doneBtn;
    AppWidgetManager awm;
    AppWidgetHost host;
    LinearLayout dragBar;
    ValueAnimator pa;
    final Handler hnd = new Handler(Looper.getMainLooper());
    final Runnable lpRun = () -> enterEdit();
    float lx, ly;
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
    final Map<String, Drawable> cache = new HashMap<>();
    final BroadcastReceiver pkgs = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { cache.clear(); loadPack(); load(); }
    };
    VelocityTracker vt;
    final List<App> all = new ArrayList<>(), shown = new ArrayList<>(), homeApps = new ArrayList<>();
    LinearLayout home, drawer, dock, recentCard, recentRow;
    EditText search;
    BaseAdapter homeAdapter;
    TextView empty;
    float downY;

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    GradientDrawable pill(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r));
        return g;
    }

    int ICON, PAD;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ICON = (int) (getResources().getDisplayMetrics().widthPixels * ci("iconpct", 16) / 100f);
        PAD = ICON / 12;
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

        drawer = column();
        drawer.setBackgroundColor(0xFF16171B);
        drawer.setPadding(dp(14), dp(24), dp(14), dp(10));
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
        drawer.addView(recentCard, rp);
        pager = new Pager(this);
        pager.setHorizontalScrollBarEnabled(false);
        pager.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pager.setFillViewport(true);
        strip = new LinearLayout(this);
        pager.addView(strip, new FrameLayout.LayoutParams(-2, -1));
        pager.setOnScrollChangeListener((v, x, y, ox, oy) -> updateDots());
        drawer.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        drawer.addView(dots, new LinearLayout.LayoutParams(-1, dp(24)));
        search = new EditText(this);
        search.setHint("Search"); search.setSingleLine();
        search.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        search.setTextSize(16); search.setElevation(dp(6));
        search.setTextColor(Color.WHITE); search.setHintTextColor(0xBBFFFFFF);
        search.setBackground(pill(0xFF38393E, 40));
        search.setPadding(dp(28), dp(14), dp(28), dp(14));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(40), dp(10), dp(40), dp(6));
        drawer.addView(search, sp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) { filter(); }
            public void afterTextChanged(Editable e) {}
        });

        root.addView(home); root.addView(drawer);
        dragBar = new LinearLayout(this);
        dragBar.setBackgroundColor(0xEE000000);
        TextView rm = label("Remove"), inf = label("App info");
        rm.setTextSize(15); inf.setTextSize(15);
        rm.setPadding(0, dp(24), 0, dp(24)); inf.setPadding(0, dp(24), 0, dp(24));
        dragBar.addView(rm, new LinearLayout.LayoutParams(0, -2, 1));
        dragBar.addView(inf, new LinearLayout.LayoutParams(0, -2, 1));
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
        registerReceiver(pkgs, pf);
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
        showDrawer(false);
        buildWidgets();
        root.requestApplyInsets();
    }

    @Override protected void onStart() { super.onStart(); host.startListening(); }
    @Override protected void onStop() { super.onStop(); host.stopListening(); }

    @Override protected void onDestroy() { super.onDestroy(); unregisterReceiver(pkgs); }

    @Override protected void onResume() { super.onResume(); load(); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); closeFolder(); showDrawer(false); }
    @Override public void onBackPressed() { if (settingsLayer != null) closeSettings(); else if (folderLayer != null) closeFolder(); else if (editing) exitEdit(); else showDrawer(false); }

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
        if (home.getVisibility() == View.VISIBLE && folderLayer == null && settingsLayer == null) {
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
        t.setTypeface(Typeface.create(fam[Math.min(ci("font", 0), 4)], cb("lbold", false) ? Typeface.BOLD : Typeface.NORMAL)); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    void showDrawer(boolean on) {
        if (on && editing) exitEdit();
        home.setVisibility(on ? View.GONE : View.VISIBLE);
        drawer.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) animateIn(drawer);
        drawerBg();
        if (!on) search.setText("");
    }

    void load() {
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        all.clear();
        for (ResolveInfo r : pm.queryIntentActivities(q, 0)) {
            if (r.activityInfo.packageName.equals(getPackageName())) continue;
            App a = new App();
            ComponentName c = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
            a.id = c.flattenToString();
            a.pkg = r.activityInfo.packageName;
            a.name = r.loadLabel(pm).toString();
            a.open = new Intent(q).setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Drawable ic = cache.get(a.id);
            if (ic == null) { ic = shine(raw(pm, r), a.id); cache.put(a.id, ic); }
            a.icon = ic;
            try { a.installed = pm.getPackageInfo(a.pkg, 0).firstInstallTime; } catch (Exception e) { }
            a.uses = getSharedPreferences("usage", 0).getInt(a.id, 0);
            all.add(a);
        }
        final int so = ci("sort", 0);
        all.sort((x, y) -> {
            int c = so == 1 ? Integer.compare(y.uses, x.uses) : so == 2 ? Long.compare(y.installed, x.installed) : 0;
            return c != 0 ? c : x.name.compareToIgnoreCase(y.name);
        });
        defaults();
        filter();
        refresh();
    }

    Drawable raw(PackageManager pm, ResolveInfo r) {
        try {
            int id = r.activityInfo.getIconResource();
            if (id != 0) {
                Drawable d = pm.getResourcesForApplication(r.activityInfo.applicationInfo)
                        .getDrawableForDensity(id, 640, null);
                if (d != null) return d;
            }
        } catch (Exception e) { }
        return r.loadIcon(pm);
    }

    boolean placed(App a) {
        if (get("home").contains(a.id) || get("dock").contains(a.id)) return true;
        for (Folder f : folders()) if (f.ids.contains(a.id)) return true;
        return false;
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
            for (App a : all) if (a.id.equals(id)) {
                recentRow.addView(tile(a, true), new LinearLayout.LayoutParams(0, -2, 1));
                n++;
                break;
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
            App x = byId(id);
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
        drawer.setPadding(dp(14), dp(24) + insetTop, dp(14), dp(10) + insetBottom);
        dragBar.setPadding(0, insetTop, 0, 0);
        editBar.setPadding(dp(16), 0, dp(16), dp(28) + insetBottom);
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) doneBtn.getLayoutParams();
        l.topMargin = insetTop + dp(24);
        doneBtn.setLayoutParams(l);
    }

    void drawerBg() {
        int m = ci("dbg", 2);
        drawer.setBackgroundColor(m == 0 ? 0xFF16171B : m == 1 ? 0x66000000 : 0x77000000);
        boolean on = drawer.getVisibility() == View.VISIBLE;
        if (android.os.Build.VERSION.SDK_INT >= 31) getWindow().setBackgroundBlurRadius(on && m == 2 ? dp(40) : 0);
    }

    void enterEdit() {
        if (editing || settingsLayer != null || folderLayer != null || drawer.getVisibility() == View.VISIBLE) return;
        editing = true;
        editBar.setVisibility(View.VISIBLE);
        doneBtn.setVisibility(View.VISIBLE);
        dock.setVisibility(View.INVISIBLE);
        animateIn(editBar);
    }

    void exitEdit() {
        editing = false;
        editBar.setVisibility(View.GONE);
        doneBtn.setVisibility(View.GONE);
        dock.setVisibility(View.VISIBLE);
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

    void pickWidget() {
        List<AppWidgetProviderInfo> ps = awm.getInstalledProviders();
        List<String> names = new ArrayList<>();
        PackageManager pm = getPackageManager();
        for (AppWidgetProviderInfo i : ps) names.add(i.loadLabel(pm));
        new AlertDialog.Builder(this).setTitle("Add widget")
            .setItems(names.toArray(new String[0]), (d, w) -> addWidget(ps.get(w))).show();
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
            final int id = Integer.parseInt(sid);
            AppWidgetProviderInfo info = awm.getAppWidgetInfo(id);
            if (info == null) continue;
            AppWidgetHostView hv = host.createView(this, id, info);
            hv.setAppWidget(id, info);
            int h = Math.min(dp(300), Math.max(dp(90), info.minHeight));
            float dn = getResources().getDisplayMetrics().density;
            int wd = (int) (PAGE_W / dn), hd = (int) (h / dn);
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

    boolean onDrag(View v, DragEvent e) {
        Object ls = e.getLocalState();
        if (!(ls instanceof Object[])) return false;
        App a = (App) ((Object[]) ls)[0];
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED: dragBar.setVisibility(View.VISIBLE); return true;
            case DragEvent.ACTION_DRAG_ENDED: dragBar.setVisibility(View.GONE); return true;
            case DragEvent.ACTION_DROP: {
                int[] loc = new int[2];
                root.getLocationOnScreen(loc);
                drop(a, loc[0] + e.getX(), loc[1] + e.getY());
                return true;
            }
            default: return true;
        }
    }

    void drop(App a, float sx, float sy) {
        int[] bl = new int[2];
        dragBar.getLocationOnScreen(bl);
        if (sy < bl[1] + dragBar.getHeight()) {
            if (sx < root.getWidth() / 2f) {
                Set<String> h = get("home"), k = get("dock");
                h.remove(a.id); k.remove(a.id);
                put("home", h); put("dock", k);
            } else startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
            refresh();
            return;
        }
        Rect r = new Rect(), cr = new Rect();
        boolean toDock = dock.getGlobalVisibleRect(r) && r.contains((int) sx, (int) sy);
        String before = null;
        if (toDock) {
            for (int i = 0; i < dock.getChildCount(); i++)
                if (dock.getChildAt(i).getGlobalVisibleRect(cr) && sx < cr.centerX()) { before = (String) dock.getChildAt(i).getTag(); break; }
        } else {
            for (int i = 0; i < hg.getChildCount(); i++)
                if (hg.getChildAt(i).getGlobalVisibleRect(cr) && cr.contains((int) sx, (int) sy)) { before = (String) hg.getChildAt(i).getTag(); break; }
        }
        Set<String> h = get("home"), k = get("dock");
        boolean wasDock = k.contains(a.id);
        if (toDock && !wasDock && k.size() >= ci("dockn", 4)) {
            Toast.makeText(this, "Dock is full", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> ord = new ArrayList<>();
        if (toDock) for (int i = 0; i < dock.getChildCount(); i++) ord.add((String) dock.getChildAt(i).getTag());
        else for (App x : homeApps) ord.add(x.id);
        ord.remove(a.id);
        int idx = before == null ? -1 : ord.indexOf(before);
        if (idx >= 0) ord.add(idx, a.id); else ord.add(a.id);
        unfolder(a);
        h.remove(a.id); k.remove(a.id);
        if (toDock) k.add(a.id); else h.add(a.id);
        put("home", h); put("dock", k);
        getPreferences(0).edit().putString(toDock ? "dord" : "hord", TextUtils.join(",", ord)).apply();
        refresh();
    }

    SharedPreferences cfg() { return getSharedPreferences("cfg", 0); }
    int ci(String k, int d) { return cfg().getInt(k, d); }
    boolean cb(String k, boolean d) { return cfg().getBoolean(k, d); }

    void applySettings() {
        ICON = (int) (getResources().getDisplayMetrics().widthPixels * ci("iconpct", 16) / 100f);
        PAD = ICON / 12;
        cache.clear();
        hg.setNumColumns(ci("cols", 4));
        loadPack();
        styleChrome();
        drawerBg();
        load();
    }

    void closeSettings() {
        if (settingsLayer != null) { root.removeView(settingsLayer); settingsLayer = null; }
    }

    View seek(String name, String key, int min, int max, int def, String unit) {
        LinearLayout r = column();
        r.setPadding(0, dp(10), 0, dp(10));
        TextView t = label(name + ": " + ci(key, def) + unit);
        t.setTextColor(Color.WHITE); t.setGravity(Gravity.START); t.setTextSize(15);
        SeekBar b = new SeekBar(this);
        b.setMax(max - min); b.setProgress(ci(key, def) - min);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int p, boolean u) { t.setText(name + ": " + (p + min) + unit); }
            public void onStartTrackingTouch(SeekBar sb) {}
            public void onStopTrackingTouch(SeekBar sb) { cfg().edit().putInt(key, sb.getProgress() + min).apply(); applySettings(); }
        });
        r.addView(t); r.addView(b);
        return r;
    }

    View toggle(String name, String key, boolean def) {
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

    View choice(String name, String key, String[] opts, int def) {
        TextView t = label(name + ": " + opts[Math.min(ci(key, def), opts.length - 1)]);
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

    void openSettings() {
        if (settingsLayer != null) return;
        closeFolder();
        settingsLayer = new FrameLayout(this);
        settingsLayer.setBackgroundColor(0xF0101218);
        settingsLayer.setClickable(true);
        ScrollView sv = new ScrollView(this);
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
    }

    void animateIn(View v) {
        int st = ci("anim", 0), ms = ci("aspeed", 220);
        v.animate().cancel();
        v.setAlpha(1f); v.setTranslationY(0); v.setScaleX(1f); v.setScaleY(1f);
        if (st == 3) return;
        v.setAlpha(0f);
        if (st == 0) v.setTranslationY(dp(60));
        if (st == 2) { v.setScaleX(.92f); v.setScaleY(.92f); }
        v.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setDuration(ms).start();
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

    void snap(float vx) {
        float delta = pager.getScrollX() - startPage * (float) PAGE_W;
        int t = startPage;
        if (vx < -300 || delta > PAGE_W * 0.12f) t = startPage + 1;
        else if (vx > 300 || delta < -PAGE_W * 0.12f) t = startPage - 1;
        t = Math.max(0, Math.min(t, strip.getChildCount() - 1));
        page = t;
        if (pa != null) pa.cancel();
        pa = ValueAnimator.ofInt(pager.getScrollX(), t * PAGE_W);
        pa.setDuration(340);
        pa.setInterpolator(new DecelerateInterpolator(2.2f));
        pa.addUpdateListener(an -> pager.scrollTo((Integer) an.getAnimatedValue(), 0));
        pa.start();
    }

    void updateDots() {
        int p = Math.round(pager.getScrollX() / (float) PAGE_W);
        for (int i = 0; i < dots.getChildCount(); i++)
            dots.getChildAt(i).setBackground(pill(i == p ? 0xFFFFFFFF : 0x55FFFFFF, 20));
        for (int i = 0; i < strip.getChildCount(); i++) {
            float off = Math.min(1f, Math.abs(i * (float) PAGE_W - pager.getScrollX()) / PAGE_W);
            View pg = strip.getChildAt(i);
            pg.setAlpha(1f - 0.4f * off);
            pg.setScaleX(1f - 0.08f * off); pg.setScaleY(1f - 0.08f * off);
        }
    }

    void buildPages() {
        strip.removeAllViews(); dots.removeAllViews();
        int cols = ci("cols", 4), rows = ci("rows", 5), per = cols * rows, pages = Math.max(1, (shown.size() + per - 1) / per);
        for (int p = 0; p < pages; p++) {
            GridLayout g = new GridLayout(this);
            g.setColumnCount(cols); g.setRowCount(rows);
            for (int i = 0; i < per && p * per + i < shown.size(); i++) {
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                        GridLayout.spec(i / cols, GridLayout.FILL, 1f), GridLayout.spec(i % cols, GridLayout.FILL, 1f));
                lp.width = 0; lp.height = 0;
                g.addView(tile(shown.get(p * per + i), true), lp);
            }
            strip.addView(g, new LinearLayout.LayoutParams(PAGE_W, -1));
            View dot = new View(this);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(7), dp(7));
            dl.setMargins(dp(4), 0, dp(4), 0);
            dots.addView(dot, dl);
        }
        pager.scrollTo(0, 0);
        page = 0;
        updateDots();
    }

    App byId(String id) { for (App a : all) if (a.id.equals(id)) return a; return null; }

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
            if (a == null || k >= 9) continue;
            int x = PAD + (k % 3) * cell + cell / 10, y = PAD + (k / 3) * cell + cell / 10, sz = cell * 8 / 10;
            c.drawBitmap(((BitmapDrawable) a.icon).getBitmap(), null, new Rect(x, y, x + sz, y + sz), null);
            k++;
        }
        return new BitmapDrawable(getResources(), b);
    }

    View folderTile(Folder f) {
        LinearLayout t = column();
        t.setTag("f:" + f.name);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        i.setImageDrawable(folderIcon(f));
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 3 * PAD));
        TextView l = label(f.name);
        l.setTextSize(ci("lsp", 12));
        l.setPadding(dp(2), dp(4), dp(2), 0);
        t.addView(l);
        t.setOnClickListener(v -> openFolder(f));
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

    void closeFolder() {
        if (folderLayer != null) { root.removeView(folderLayer); folderLayer = null; }
    }

    void openFolder(Folder f) {
        closeFolder();
        folderLayer = new FrameLayout(this);
        folderLayer.setBackgroundColor(0xCC000000);
        folderLayer.setOnClickListener(v -> closeFolder());
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = label(f.name);
        title.setTextSize(34);
        title.setPadding(0, dp(48) + insetTop, 0, dp(40));
        box.addView(title);
        LinearLayout panel = column();
        panel.setBackground(pill(0xFF141418, 36));
        panel.setPadding(dp(8), dp(24), dp(8), dp(16));
        panel.setClickable(true);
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
                    unfolder(a); closeFolder(); refresh();
                }).show();
                return true;
            });
            g.addView(t, lp);
            k++;
        }
        panel.addView(g);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.setMargins(dp(18), 0, dp(18), 0);
        box.addView(panel, pp);
        folderLayer.addView(box, new FrameLayout.LayoutParams(-1, -1));
        root.addView(folderLayer);
        animateIn(box);
    }

    View tile(App a, boolean named) { return tile(a, named, "drawer"); }

    View tile(App a, boolean named, String src) {
        LinearLayout t = column();
        t.setTag(a.id);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        i.setImageDrawable(a.icon);
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 3 * PAD));
        if (named && cb("labels", true)) {
            TextView l = label(a.name);
            l.setTextSize(ci("lsp", 12));
            l.setPadding(dp(2), dp(4), dp(2), 0);
            t.addView(l);
        }
        t.setOnClickListener(v -> { record(a); startActivity(a.open); });
        t.setOnTouchListener((v, e) -> {
            int ac = e.getActionMasked();
            if (cb("bounce", true)) {
                if (ac == MotionEvent.ACTION_DOWN) v.animate().scaleX(.92f).scaleY(.92f).setDuration(90).start();
                else if (ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            return false;
        });
        t.setOnLongClickListener(v -> {
            if (src.equals("home") || src.equals("dock")) {
                if (cb("lock", false)) Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show();
                else {
                    v.startDragAndDrop(ClipData.newPlainText("id", a.id), new View.DragShadowBuilder(v), new Object[]{a, src}, 0);
                }
                return true;
            }
            if (cb("lock", false) && placed(a)) { Toast.makeText(this, "Layout is locked", Toast.LENGTH_SHORT).show(); return true; }
            new AlertDialog.Builder(this).setTitle(a.name)
                .setItems(new String[]{"Add to home", "Add to dock", "Add to folder", "Remove", "App info", "Uninstall"}, (dlg, w) -> {
                    if (w == 2) { chooseFolder(a); return; }
                    if (w == 4) { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))); return; }
                    if (w == 5) { startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))); return; }
                    unfolder(a);
                    Set<String> h = get("home"), k = get("dock");
                    if (w == 0) { h.add(a.id); k.remove(a.id); }
                    else if (w == 1) {
                        if (k.size() >= ci("dockn", 4) && !k.contains(a.id)) { Toast.makeText(this, "Dock is full", Toast.LENGTH_SHORT).show(); return; }
                        k.add(a.id); h.remove(a.id);
                    } else { h.remove(a.id); k.remove(a.id); }
                    put("home", h); put("dock", k); refresh();
                }).show();
            return true;
        });
        return t;
    }

    Rect solidBox(Drawable dr, boolean allowFull) {
        int S = 96;
        Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Rect old = dr.copyBounds();
        dr.setBounds(0, 0, S, S);
        dr.draw(new Canvas(b));
        dr.setBounds(old);
        int[] px = new int[S * S];
        b.getPixels(px, 0, S, 0, 0, S, S);
        int x0 = S, y0 = S, x1 = -1, y1 = -1;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++)
            if ((px[y * S + x] >>> 24) > 30) { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); }
        if (x1 < 0) return null;
        int w = x1 - x0 + 1, h = y1 - y0 + 1, solid = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) if ((px[y * S + x] >>> 24) > 230) solid++;
        float frac = solid / (float) (w * h), asp = w / (float) h;
        if (frac > 0.82f && asp > 0.85f && asp < 1.18f && w > S * 0.35f && (allowFull || w < S * 0.92f))
            return new Rect(x0, y0, x1 + 1, y1 + 1);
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

    Drawable shine(Drawable d, String id) {
        if (packRes != null) { Drawable pd = packIcon(d, id); if (pd != null) return pd; }
        int n = ICON, pad = PAD, tot = n + 2 * pad;
        Bitmap out = Bitmap.createBitmap(tot, n + 3 * pad, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.translate(pad, pad);
        double ex = ci("round", 62) / 100.0;
        Path shape = new Path();
        for (int k = 0; k < 360; k++) {
            double t = Math.toRadians(k), cs = Math.cos(t), sn = Math.sin(t);
            float x = (float) (n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(cs), ex), cs)));
            float y = (float) (n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(sn), ex), sn)));
            if (k == 0) shape.moveTo(x, y); else shape.lineTo(x, y);
        }
        shape.close();
        Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
        sh.setColor(0xFF000000);
        int shd = ci("shadow", 100);
        sh.setShadowLayer(pad * 0.9f, 0, pad * 0.55f, Math.min(255, 0x88 * shd / 100) << 24);
        c.drawPath(shape, sh);
        Paint ed = new Paint(Paint.ANTI_ALIAS_FLAG);
        ed.setColor(Math.min(255, 0x66 * shd / 100) << 24);
        c.save(); c.translate(0, pad * 0.3f); c.drawPath(shape, ed); c.restore();
        c.save();
        c.clipPath(shape);
        Paint tile = new Paint();
        tile.setShader(new LinearGradient(0, 0, 0, n, 0xFFEFEFF2, 0xFFD2D3D8, Shader.TileMode.CLAMP));
        Rect sb = null;
        Drawable solid = null;
        if (d instanceof AdaptiveIconDrawable) {
            Drawable f0 = ((AdaptiveIconDrawable) d).getForeground();
            if (f0 != null) { sb = solidBox(f0, false); solid = f0; }
        } else { sb = solidBox(d, true); solid = d; }
        if (sb != null) {
            float sx = n / (float) sb.width(), sy = n / (float) sb.height();
            solid.setBounds((int) (-sb.left * sx), (int) (-sb.top * sy), (int) ((96 - sb.left) * sx), (int) ((96 - sb.top) * sy));
            solid.draw(c);
        } else if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            Drawable bg = a.getBackground(), fg = a.getForeground();
            int e = n / 4;
            if (cb("gtile", true) && light(bg)) c.drawRect(0, 0, n, n, tile);
            else if (bg != null) { bg.setBounds(-e, -e, n + e, n + e); bg.draw(c); }
            if (fg != null) { fg.setBounds(-e, -e, n + e, n + e); fg.draw(c); }
        } else {
            c.drawRect(0, 0, n, n, tile);
            d.setBounds(n * 14 / 100, n * 14 / 100, n * 86 / 100, n * 86 / 100);
            d.draw(c);
        }
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(dp(1) * 2.2f);
        rim.setMaskFilter(new BlurMaskFilter(dp(1) * 0.8f, BlurMaskFilter.Blur.NORMAL));
        rim.setShader(new LinearGradient(0, 0, 0, n,
                new int[]{(Math.min(255, 0x99 * ci("shine", 100) / 100) << 24) | 0xFFFFFF, (Math.min(255, 0x26 * ci("shine", 100) / 100) << 24) | 0xFFFFFF, 0x66000000}, null, Shader.TileMode.CLAMP));
        c.drawPath(shape, rim);
        c.restore();
        return new BitmapDrawable(getResources(), out);
    }
}
