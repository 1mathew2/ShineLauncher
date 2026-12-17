package com.shine.launcher;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class Main extends Activity {
    static class App { String name, id; Intent open; Drawable icon; }
    final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
    LinearLayout home, drawer, dock;
    EditText search;
    BaseAdapter adapter;
    float downY;

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);

        home = column();
        TextClock clock = new TextClock(this);
        clock.setTextSize(64); clock.setTextColor(0xFF168BFF); clock.setGravity(Gravity.CENTER);
        home.addView(clock);
        home.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        TextView hint = label("Swipe up or tap for all apps");
        hint.setPadding(0, dp(16), 0, dp(16));
        hint.setOnClickListener(v -> showDrawer(true));
        home.addView(hint);
        dock = new LinearLayout(this);
        home.addView(dock);

        drawer = column();
        drawer.setBackgroundColor(0xEE14161C);
        search = new EditText(this);
        search.setHint("Search"); search.setSingleLine();
        search.setTextColor(Color.WHITE); search.setHintTextColor(Color.GRAY);
        drawer.addView(search);
        GridView grid = new GridView(this);
        grid.setNumColumns(4); grid.setVerticalSpacing(dp(18));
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
                && downY - e.getY() > dp(80)) { showDrawer(true); return true; }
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
        t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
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
            a.name = r.loadLabel(pm).toString();
            a.open = new Intent(q).setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.icon = shine(r.loadIcon(pm));
            all.add(a);
        }
        all.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
        filter();
        fillDock();
    }

    void filter() {
        String s = search.getText().toString().toLowerCase();
        shown.clear();
        for (App a : all) if (a.name.toLowerCase().contains(s)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    Set<String> pins() {
        return new HashSet<>(getPreferences(0).getStringSet("dock", new HashSet<>()));
    }

    void fillDock() {
        dock.removeAllViews();
        Set<String> p = pins();
        for (App a : all)
            if (p.contains(a.id)) dock.addView(tile(a, false), new LinearLayout.LayoutParams(0, -2, 1));
    }

    View tile(App a, boolean named) {
        LinearLayout t = column();
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(4), 0, dp(8));
        ImageView i = new ImageView(this);
        i.setImageDrawable(a.icon);
        t.addView(i, new LinearLayout.LayoutParams(dp(58), dp(58)));
        if (named) t.addView(label(a.name));
        t.setOnClickListener(v -> startActivity(a.open));
        t.setOnLongClickListener(v -> {
            Set<String> p = pins();
            boolean removed = p.remove(a.id);
            if (!removed && p.size() >= 4) { toast("Dock is full"); return true; }
            if (!removed) p.add(a.id);
            getPreferences(0).edit().putStringSet("dock", p).apply();
            fillDock();
            toast(removed ? "Removed from dock" : "Added to dock");
            return true;
        });
        return t;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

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
        rim.setStrokeWidth(dp(2));
        rim.setShader(new LinearGradient(0, 0, 0, n,
                new int[]{0x99FFFFFF, 0x10FFFFFF, 0x66000000}, null, Shader.TileMode.CLAMP));
        c.drawPath(shape, rim);
        c.restore();
        return new BitmapDrawable(getResources(), out);
    }
}
