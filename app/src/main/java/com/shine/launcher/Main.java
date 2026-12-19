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

    int ICON, PAD;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ICON = (int) (getResources().getDisplayMetrics().widthPixels * 0.16f);
        PAD = ICON / 12;
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);

        home = column();
        home.setPadding(dp(14), dp(14), dp(14), dp(10));
        TextView bar = label("Search");
        bar.setTextSize(16); bar.setTextColor(0xAAFFFFFF);
        bar.setBackground(pill(0xAA3A3A3E, 40));
        bar.setPadding(dp(24), dp(16), dp(24), dp(16));
        bar.setGravity(Gravity.START);
        bar.setOnClickListener(v -> showDrawer(true));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.setMargins(dp(8), dp(4), dp(8), dp(20));
        home.addView(bar, bp);

        empty = label("Long-press an app in All apps to add it here");
        empty.setTextSize(13); empty.setTextColor(0x99FFFFFF);
        home.addView(empty);
        GridView hg = new GridView(this);
        hg.setNumColumns(4); hg.setVerticalSpacing(dp(20));
        homeAdapter = new BaseAdapter() {
            public int getCount() { return homeApps.size(); }
            public Object getItem(int i) { return homeApps.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) { return tile(homeApps.get(i), true); }
        };
        hg.setAdapter(homeAdapter);
        home.addView(hg, new LinearLayout.LayoutParams(-1, 0, 1));

        dock = new LinearLayout(this);
        dock.setPadding(0, dp(8), 0, dp(4));
        home.addView(dock, new LinearLayout.LayoutParams(-1, -2));

        drawer = column();
        drawer.setBackgroundColor(0xFF16171B);
        drawer.setPadding(dp(14), dp(24), dp(14), dp(10));
        GridView grid = new GridView(this);
        grid.setNumColumns(4); grid.setVerticalSpacing(dp(20));
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) { return tile(shown.get(i), true); }
        };
        grid.setAdapter(adapter);
        drawer.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        search = new EditText(this);
        search.setHint("Search"); search.setSingleLine();
        search.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        search.setTextSize(18);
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
        t.setTextSize(13); t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    void showDrawer(boolean on) {
        home.setVisibility(on ? View.GONE : View.VISIBLE);
        drawer.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            drawer.setAlpha(0f); drawer.setTranslationY(dp(60));
            drawer.animate().alpha(1f).translationY(0).setDuration(220).start();
        }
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
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        i.setImageDrawable(a.icon);
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 2 * PAD));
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

    boolean light(Drawable bg) {
        if (bg == null) return false;
        Bitmap b = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        bg.setBounds(0, 0, 8, 8);
        bg.draw(new Canvas(b));
        int p = b.getPixel(4, 4);
        double lum = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p);
        return Color.alpha(p) > 200 && lum > 235;
    }

    Drawable shine(Drawable d) {
        int n = ICON, pad = PAD, tot = n + 2 * pad;
        Bitmap out = Bitmap.createBitmap(tot, tot, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.translate(pad, pad);
        Path shape = new Path();
        for (int k = 0; k < 360; k++) {
            double t = Math.toRadians(k), cs = Math.cos(t), sn = Math.sin(t);
            float x = (float) (n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(cs), .62), cs)));
            float y = (float) (n / 2.0 * (1 + Math.copySign(Math.pow(Math.abs(sn), .62), sn)));
            if (k == 0) shape.moveTo(x, y); else shape.lineTo(x, y);
        }
        shape.close();
        Paint sh = new Paint(Paint.ANTI_ALIAS_FLAG);
        sh.setColor(0xFF000000);
        sh.setShadowLayer(pad * 0.8f, 0, pad * 0.4f, 0x66000000);
        c.drawPath(shape, sh);
        c.save();
        c.clipPath(shape);
        Paint tile = new Paint();
        tile.setShader(new LinearGradient(0, 0, 0, n, 0xFFEFEFF2, 0xFFD2D3D8, Shader.TileMode.CLAMP));
        if (d instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            Drawable bg = a.getBackground(), fg = a.getForeground();
            int e = n / 4;
            if (light(bg)) c.drawRect(0, 0, n, n, tile);
            else if (bg != null) { bg.setBounds(-e, -e, n + e, n + e); bg.draw(c); }
            if (fg != null) { fg.setBounds(-e, -e, n + e, n + e); fg.draw(c); }
        } else {
            c.drawRect(0, 0, n, n, tile);
            d.setBounds(n * 14 / 100, n * 14 / 100, n * 86 / 100, n * 86 / 100);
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
