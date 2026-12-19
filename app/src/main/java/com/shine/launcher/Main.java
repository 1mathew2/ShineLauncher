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
    static class Folder { String name; List<String> ids = new ArrayList<>(); }
    final List<Object> homeItems = new ArrayList<>();
    LinearLayout strip, dots;
    FrameLayout root, folderLayer;
    HorizontalScrollView pager;
    int PAGE_W, startPage;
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
        ICON = (int) (getResources().getDisplayMetrics().widthPixels * 0.16f);
        PAD = ICON / 12;
        root = new FrameLayout(this);
        PAGE_W = getResources().getDisplayMetrics().widthPixels - dp(28);
        root.setFitsSystemWindows(true);

        home = column();
        home.setPadding(dp(14), dp(14), dp(14), dp(10));
        TextView bar = label("Search");
        bar.setTextSize(15); bar.setElevation(dp(6)); bar.setTextColor(0xAAFFFFFF);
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
            public int getCount() { return homeItems.size(); }
            public Object getItem(int i) { return homeItems.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup p) {
                Object o = homeItems.get(i);
                return o instanceof App ? tile((App) o, true) : folderTile((Folder) o);
            }
        };
        hg.setAdapter(homeAdapter);
        home.addView(hg, new LinearLayout.LayoutParams(-1, 0, 1));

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
        pager = new HorizontalScrollView(this);
        pager.setHorizontalScrollBarEnabled(false);
        pager.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pager.setFillViewport(true);
        strip = new LinearLayout(this);
        pager.addView(strip, new FrameLayout.LayoutParams(-2, -1));
        pager.setOnTouchListener((v, e) -> {
            int act = e.getAction();
            if (act == MotionEvent.ACTION_DOWN) {
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                startPage = Math.round(pager.getScrollX() / (float) PAGE_W);
            }
            if (vt != null) vt.addMovement(e);
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                float vx = 0;
                if (vt != null) { vt.computeCurrentVelocity(1000); vx = vt.getXVelocity(); vt.recycle(); vt = null; }
                final float fv = vx;
                pager.post(() -> snap(fv));
            }
            return false;
        });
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
        setContentView(root);
        showDrawer(false);
    }

    @Override protected void onResume() { super.onResume(); load(); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); closeFolder(); showDrawer(false); }
    @Override public void onBackPressed() { if (folderLayer != null) closeFolder(); else showDrawer(false); }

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
        t.setTextSize(12); t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL)); t.setSingleLine(); t.setEllipsize(TextUtils.TruncateAt.END);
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
            a.icon = shine(raw(pm, r));
            all.add(a);
        }
        all.sort((x, y) -> x.name.compareToIgnoreCase(y.name));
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

    void record(App a) {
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
        recentCard.setVisibility(n > 0 && search.getText().length() == 0 ? View.VISIBLE : View.GONE);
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
        buildPages();
        fillRecents();
    }

    Set<String> get(String k) { return new HashSet<>(getPreferences(0).getStringSet(k, new HashSet<>())); }
    void put(String k, Set<String> s) { getPreferences(0).edit().putStringSet(k, s).apply(); }

    void refresh() {
        Set<String> h = get("home"), d = get("dock");
        homeApps.clear(); homeItems.clear();
        dock.removeAllViews();
        homeItems.addAll(folders());
        for (App a : all) {
            if (h.contains(a.id)) { homeApps.add(a); homeItems.add(a); }
            if (d.contains(a.id)) dock.addView(tile(a, false), new LinearLayout.LayoutParams(0, -2, 1));
        }
        homeAdapter.notifyDataSetChanged();
        empty.setVisibility(homeItems.isEmpty() ? View.VISIBLE : View.GONE);
    }

    void snap(float vx) {
        float delta = pager.getScrollX() - startPage * (float) PAGE_W;
        int t = startPage;
        if (vx < -300 || delta > PAGE_W * 0.12f) t = startPage + 1;
        else if (vx > 300 || delta < -PAGE_W * 0.12f) t = startPage - 1;
        t = Math.max(0, Math.min(t, strip.getChildCount() - 1));
        pager.smoothScrollTo(t * PAGE_W, 0);
    }

    void updateDots() {
        int p = Math.round(pager.getScrollX() / (float) PAGE_W);
        for (int i = 0; i < dots.getChildCount(); i++)
            dots.getChildAt(i).setBackground(pill(i == p ? 0xFFFFFFFF : 0x55FFFFFF, 20));
    }

    void buildPages() {
        strip.removeAllViews(); dots.removeAllViews();
        int per = 20, pages = Math.max(1, (shown.size() + per - 1) / per);
        for (int p = 0; p < pages; p++) {
            GridLayout g = new GridLayout(this);
            g.setColumnCount(4); g.setRowCount(5);
            for (int i = 0; i < per && p * per + i < shown.size(); i++) {
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                        GridLayout.spec(i / 4, GridLayout.FILL, 1f), GridLayout.spec(i % 4, GridLayout.FILL, 1f));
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
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        i.setImageDrawable(folderIcon(f));
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 3 * PAD));
        TextView l = label(f.name);
        l.setPadding(dp(2), dp(4), dp(2), 0);
        t.addView(l);
        t.setOnClickListener(v -> openFolder(f));
        t.setOnLongClickListener(v -> {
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
        title.setPadding(0, dp(48), 0, dp(40));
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
    }

    View tile(App a, boolean named) {
        LinearLayout t = column();
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(2));
        ImageView i = new ImageView(this);
        i.setImageDrawable(a.icon);
        t.addView(i, new LinearLayout.LayoutParams(ICON + 2 * PAD, ICON + 3 * PAD));
        if (named) {
            TextView l = label(a.name);
            l.setPadding(dp(2), dp(4), dp(2), 0);
            t.addView(l);
        }
        t.setOnClickListener(v -> { record(a); startActivity(a.open); });
        t.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setTitle(a.name)
                .setItems(new String[]{"Add to home", "Add to dock", "Add to folder", "Remove"}, (dlg, w) -> {
                    if (w == 2) { chooseFolder(a); return; }
                    unfolder(a);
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
        Bitmap out = Bitmap.createBitmap(tot, n + 3 * pad, Bitmap.Config.ARGB_8888);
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
        sh.setShadowLayer(pad * 0.9f, 0, pad * 0.55f, 0x88000000);
        c.drawPath(shape, sh);
        Paint ed = new Paint(Paint.ANTI_ALIAS_FLAG);
        ed.setColor(0x66000000);
        c.save(); c.translate(0, pad * 0.3f); c.drawPath(shape, ed); c.restore();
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
        rim.setStrokeWidth(dp(1) * 1.6f);
        rim.setShader(new LinearGradient(0, 0, 0, n,
                new int[]{0xAAFFFFFF, 0x22FFFFFF, 0x66000000}, null, Shader.TileMode.CLAMP));
        c.drawPath(shape, rim);
        c.restore();
        return new BitmapDrawable(getResources(), out);
    }
}
