package com.shine.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class Main extends Activity {
    static class App { String name, id, pkg; Intent open; Drawable icon; }
    final List<App> all = new ArrayList<>(), shown = new ArrayList<>(), homeApps = new ArrayList<>();
    LinearLayout home, drawer, dock;
    EditText search;
    BaseAdapter adapter, homeAdapter;
    TextView empty;
    float downY;

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    GradientDrawable pill(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(r));
        return g;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);

        home = column();
        home.setPadding(dp(16), dp(24), dp(16), dp(12));
        TextClock clock = new TextClock(this);
        clock.setFormat24Hour("HH:mm"); clock.setFormat12Hour("h:mm");
        clock.setTextSize(58); clock.setTextColor(0xFF2B95FF); clock.setGravity(Gravity.CENTER);
        home.addView(clock);
        TextClock date = new TextClock(this);
        date.setFormat24Hour("EEEE, d MMMM"); date.setFormat12Hour("EEEE, d MMMM");
        date.setTextSize(15); date.setTextColor(0xCCFFFFFF); date.setGravity(Gravity.CENTER);
        home.addView(date);

        TextView bar = label("Search apps");
        bar.setTextSize(15); bar.setTextColor(0xCCFFFFFF);
        bar.setBackground(pill(0x33FFFFFF, 26));
        bar.setPadding(dp(20), dp(14), dp(20), dp(14));
        bar.setGravity(Gravity.START);
        bar.setOnClickListener(v -> showDrawer(true));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(24); bp.bottomMargin = dp(16);
        home.addView(bar, bp);

        empty = label("Long-press an app in All apps to add it here");
        empty.setTextSize(13); empty.setTextColor(0x99FFFFFF);
        home.addView(empty);
        GridView hg = new GridView(this);
        hg.setNumColumns(4); hg.setVerticalSpacing(dp(14));
        homeAdapter = new BaseAdapter() {
            public int getCount() { return homeApps.size(); }
            public Object getItem(int i) { return homeApps.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) { return tile(homeApps.get(i), true); }
        };
        hg.setAdapter(homeAdapter);
        home.addView(hg, new LinearLayout.LayoutParams(-1, 0, 1));

        dock = new LinearLayout(this);
        dock.setBackground(pill(0x33FFFFFF, 30));
        dock.setPadding(dp(8), dp(8), dp(8), dp(4));
        LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(-1, -2);
        dp2.topMargin = dp(8);
        home.addView(dock, dp2);

        drawer = column();
        drawer.setBackgroundColor(0xF0101218);
        drawer.setPadding(dp(14), dp(12), dp(14), 0);
        search = new EditText(this);
        search.setHint("Search apps"); search.setSingleLine();
        search.setTextColor(Color.WHITE); search.setHintTextColor(0x88FFFFFF);
        search.setBackground(pill(0x26FFFFFF, 26));
        search.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.bottomMargin = dp(14);
        drawer.addView(search, sp);
        GridView grid = new GridView(this);
        grid.setNumColumns(4); grid.setVerticalSpacing(dp(14));
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) { return tile(shown.get(i), true); }
        };
        grid.setAdapter(adapter);
        drawer.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) { filter(); }
            public void afterTextChanged(Editable e) {}
        });

        root.addView(home); root.addView(drawer);
        setContentView(root);
        showDrawer(false);
    }

    @Override protected void onResume() { super.onResume(); load(); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); showDrawer(false); }
    @Override public void onBackPressed() { showDrawer(false); }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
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
        t.setText(s); t.setTextColor(Color.WHITE); t.setGravity(Gravity.CENTER);
        t.setTextSize(11); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    void showDrawer(boolean on) {
        drawer.setVisibility(on ? View.VISIBLE : View.GONE);
        home.setVisibility(on ? View.GONE : View.VISIBLE);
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
            a.icon = shine(r.loadIcon(pm));
            all.add(a);
        }
        all.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
        defaults();
        filter();
        refresh();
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
        for (App a : all) if (a.name.toLowerCase().contains(s)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    Set<String> get(String k) { return new HashSet<>(getPreferences(0).getStringSet(k, new HashSet<>())); }
    void put(String k, Set<String> s) { getPreferences(0).edit().putStringSet(k, s).apply(); }

    void refresh() {
        Set<String> h = get("home"), d = get("dock");
        homeApps.clear();
        dock.removeAllViews();
        for (App a : all) {
            if (h.contains(a.id)) homeApps.add(a);
            if (d.contains(a.id)) dock.addView(tile(a, false), new LinearLayout.LayoutParams(0, -2, 1));
        }
        homeAdapter.notifyDataSetChanged();
        empty.setVisibility(homeApps.isEmpty() ? View.VISIBLE : View.GONE);
    }

    View tile(App a, boolean named) {
        LinearLayout t = column();
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(2), 0, dp(4));
        ImageView i = new ImageView(this);
        i.setImageDrawable(a.icon);
        t.addView(i, new LinearLayout.LayoutParams(dp(54), dp(54)));
        if (named) {
            TextView l = label(a.name);
            l.setPadding(dp(2), dp(4), dp(2), 0);
            t.addView(l);
        }
        t.setOnClickListener(v -> startActivity(a.open));
        t.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setTitle(a.name)
                .setItems(new String[]{"Add to home", "Add to dock", "Remove"}, (dlg, w) -> {
                    Set<String> h = get("home"), k = get("dock");
                    if (w == 0) { h.add(a.id); k.remove(a.id); }
                    else if (w == 1) {
                        if (k.size() >= 4 && !k.contains(a.id)) { Toast.makeText(this, "Dock is full", Toast.LENGTH_SHORT).show(); return; }
                        k.add(a.id); h.remove(a.id);
                    } else { h.remove(a.id); k.remove(a.id); }
                    put("home", h); put("dock", k); refresh();
                }).show();
            return true;
        });
        return t;
    }

    Drawable shine(Drawable d) {
        int n = dp(58);
        Bitmap out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Path shape = new Path();
        for (int k = 0; k < 360; k++) {
            double t = Math.toRadians(k), cs = Math.cos(t), sn = Math.sin(t);
            float x = (float) (n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(cs), .62), cs)));
            float y = (float) (n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(sn), .62), sn)));
            if (k == 0) shape.moveTo(x, y); else shape.lineTo(x, y);
        }
        shape.close();
        c.save();
        c.clipPath(shape);
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            int e = n / 4;
            for (Drawable layer : new Drawable[]{a.getBackground(), a.getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(-e, -e, n + e, n + e);
                layer.draw(c);
            }
        } else {
            c.drawColor(0xFFE6E6E8);
            d.setBounds(n / 10, n / 10, n * 9 / 10, n * 9 / 10);
            d.draw(c);
        }
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(dp(1) * 1.2f);
        rim.setShader(new LinearGradient(0, 0, 0, n,
                new int[]{0x66FFFFFF, 0x08FFFFFF, 0x55000000}, null, Shader.TileMode.CLAMP));
        c.drawPath(shape, rim);
        c.restore();
        return new BitmapDrawable(getResources(), out);
    }
}
