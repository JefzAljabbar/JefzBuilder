package com.jefz.builder;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity implements Builder.Log {
    static final int PICK = 1, SAVE = 2, CHOOSE = 3;
    static final String[] TABS = {"Beranda", "Hasil", "GitHub", "Upload", "Unduh"};
    static final int[] ICONS = {R.drawable.t_home, R.drawable.t_folder, R.drawable.t_cloud, R.drawable.t_up, R.drawable.t_down};
    static final int APP_ICON = android.R.drawable.ic_menu_manage;
    Ui ui; FrameLayout root; View home; LinearLayout page, tabs; int tab; Web web;
    final android.webkit.WebView[] webs = new android.webkit.WebView[2];
    List<Monitor.Item> remote; boolean scanning; String scanInfo = ""; TextView scanView;
    LinearLayout feed; boolean watching;
    TextView status, step, timer, mode, log; Ui.Wave wave; ScrollView logBox;
    File apk, pending, saving, installing; String openPkg;
    boolean running, resumed; long start, installStart;
    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable tick = new Runnable() {
        @Override public void run() { clock(); h.postDelayed(this, 1000); }
    };
    final Runnable colors = new Runnable() {
        @Override public void run() {
            Ui.tick(); paintAll(); h.postDelayed(this, 80);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        root = new FrameLayout(this);
        home = buildHome(); root.addView(home);
        web = new Web(this);
        LinearLayout frame = ui.column(); frame.setFitsSystemWindows(true);
        Ui.paint(frame, () -> frame.setBackgroundColor(Ui.color(Ui.BG)));
        frame.addView(root, new LinearLayout.LayoutParams(-1, 0, 1));
        frame.addView(buildTabs());
        setContentView(frame);
        channels();
        if (Watch.items == null) Watch.items = Snapshot.load(this, "items", tokens());
        remote = Snapshot.load(this, "remote", tokens());
        if (!token().isEmpty()) scan(); // siapkan tab GitHub di latar belakang
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9);
        select(0);
        if (Build.VERSION.SDK_INT < 30) requestStorage();
        fromNotification(getIntent());
    }

    void paintAll() {
        Ui.apply(getWindow().getDecorView());
        for (Dialog d : popups) Ui.apply(d.getWindow().getDecorView());
        getWindow().setStatusBarColor(Ui.color(Ui.BG)); getWindow().setNavigationBarColor(Ui.color(Ui.CARD));
        if (wave != null) wave.invalidate();
    }

    @Override protected void onResume() {
        super.onResume(); resumed = true; Watch.listener = () -> runOnUiThread(this::render); h.post(colors); render(); watch(); h.removeCallbacks(tick); h.post(tick);
        checkInstalled();
        if (tab == 1) { if (openPkg == null) showApps(); else showVersions(openPkg); }
        File f = pending; pending = null;
        if (f != null && getPackageManager().canRequestPackageInstalls() && conflict(f) == null) commit(f);
    }

    @Override protected void onPause() { resumed = false; Watch.listener = null; h.removeCallbacks(colors); h.removeCallbacks(tick); if (loop != null) loop.shutdown();
        if (Watch.busy > 0) startForegroundService(new Intent(this, BuildService.class));
        else if (!token().isEmpty()) Watch.schedule(this, Watch.SOON);
        super.onPause(); }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); fromNotification(i); }

    // ketuk notifikasi sukses -> langsung install (dijalankan lewat onResume)
    void fromNotification(Intent i) {
        String repo = i.getStringExtra("repo");
        if (repo == null) return;
        i.removeExtra("repo");
        select(0);
        if (Watch.items != null) for (Monitor.Item x : Watch.items) if (x.repo.equals(repo)) { open(x); break; }
    }

    // ---------- tampilan ----------
    View buildHome() {
        LinearLayout v = ui.column(); v.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(12));
        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView avatar = ui.text("J", 18, Ui.ON, true); avatar.setGravity(Gravity.CENTER); ui.shape(avatar, Ui.BOX, 24);
        head.addView(avatar, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        LinearLayout hello = ui.column(); hello.setPadding(ui.dp(12), 0, 0, 0);
        hello.addView(ui.text(new java.text.SimpleDateFormat("EEEE, d MMMM", new Locale("id")).format(new Date()), 12, Ui.MUTED, false));
        hello.addView(ui.text("JefzBuilder", 20, Ui.ON, true));
        head.addView(hello);
        v.addView(head);

        LinearLayout card = ui.card(Ui.BOX);
        status = ui.text("Memantau GitHub", 13, Ui.ON, false); card.addView(status);
        timer = ui.text("00:00", 44, Ui.ON, true); card.addView(timer);
        step = ui.text("Upload lewat tab Upload, hasilnya muncul di sini", 12, Ui.ON, false); step.setSingleLine(true); card.addView(step);
        wave = new Ui.Wave(this); card.addView(wave, new LinearLayout.LayoutParams(-1, ui.dp(26)));
        mode = ui.text("Otomatis tiap 30 detik saat dibuka", 12, Ui.ON, true); card.addView(mode);
        v.addView(card, ui.margin(16));

        LinearLayout actions = new LinearLayout(this);
        action(actions, "Install", R.drawable.t_down, Ui.BOX, Ui.ON, x -> {
            if (apk == null) Toast.makeText(this, "Belum ada APK", Toast.LENGTH_SHORT).show(); else install(apk);
        });
        action(actions, "Aplikasi", R.drawable.t_folder, Ui.CARD, Ui.ON, x -> select(1));
        action(actions, "Token", R.drawable.t_key, Ui.SOFT, Ui.ON, x -> askToken());
        v.addView(actions, ui.margin(16));
        v.addView(ui.pill("Cek sekarang", Ui.PRIMARY, Ui.WHITE, x -> manual()), ui.margin(12));

        v.addView(ui.text("Pantauan GitHub", 17, Ui.ON, true), ui.margin(16));
        logBox = new ScrollView(this); ui.shape(logBox, Ui.CARD, 24);
        log = ui.text("", 11, Ui.MUTED, false); log.setTypeface(Typeface.MONOSPACE);
        log.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)); log.setTextIsSelectable(true);
        LinearLayout body = ui.column(); feed = ui.column(); body.addView(feed); body.addView(log); logBox.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1); lp.topMargin = ui.dp(8);
        v.addView(logBox, lp);
        return v;
    }

    View action(LinearLayout row, String label, int icon, int bg, int fg, View.OnClickListener l) {
        LinearLayout v = ui.column(); v.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout box = new FrameLayout(this); ui.shape(box, bg, 22);
        box.addView(ui.icon(icon, fg), new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
        v.addView(box, new LinearLayout.LayoutParams(ui.dp(58), ui.dp(58)));
        TextView t = ui.text(label, 12, Ui.ON, false); t.setGravity(Gravity.CENTER); v.addView(t, ui.margin(6));
        box.setOnClickListener(l);
        row.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        return box;
    }

    View buildTabs() {
        tabs = new LinearLayout(this); tabs.setPadding(0, ui.dp(8), 0, ui.dp(8));
        Ui.paint(tabs, () -> tabs.setBackgroundColor(Ui.color(Ui.CARD)));
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            LinearLayout t = ui.column(); t.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout pill = new FrameLayout(this);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setCornerRadius(ui.dp(18));
            pill.setBackground(g);
            Ui.paint(pill, () -> g.setColor(tab == n ? Ui.color(Ui.BOX) : 0));
            pill.addView(ui.icon(ICONS[i], Ui.ON), new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
            t.addView(pill, new LinearLayout.LayoutParams(ui.dp(56), ui.dp(32)));
            t.addView(ui.text(TABS[i], 11, Ui.ON, true), new LinearLayout.LayoutParams(-2, -2));
            t.setOnClickListener(x -> select(n));
            tabs.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return tabs;
    }

    LinearLayout newPage(String title) {
        clearPage();
        page = ui.column(); page.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), 0);
        page.addView(ui.text(title, 26, Ui.ON, true));
        ScrollView s = new ScrollView(this);
        LinearLayout list = ui.column(); list.setPadding(0, 0, 0, ui.dp(16)); s.addView(list);
        page.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(page);
        return list;
    }

    View item(android.graphics.drawable.Drawable icon, String title, String sub, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14)); ui.shape(r, Ui.CARD, 24);
        FrameLayout box = new FrameLayout(this); ui.shape(box, Ui.BOX, 22);
        ImageView im = new ImageView(this);
        if (icon != null) im.setImageDrawable(icon); else im.setImageResource(APP_ICON);
        box.addView(im, new FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.CENTER));
        r.addView(box, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        LinearLayout t = ui.column(); t.setPadding(ui.dp(12), 0, 0, 0);
        t.addView(ui.text(title, 15, Ui.ON, true)); t.addView(ui.text(sub, 12, Ui.MUTED, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(l);
        return r;
    }

    void showApps() {
        openPkg = null;
        LinearLayout list = newPage("Aplikasi Saya");
        if (!Store.canRead(this)) list.addView(ui.pill("Izinkan akses Download/JefzBuilder", Ui.PRIMARY, Ui.WHITE, x -> requestStorage()), ui.margin(12));
        Map<String, List<File>> apps = Store.apps(this);
        if (apps.isEmpty()) list.addView(ui.text("Belum ada APK.", 14, Ui.MUTED, false), ui.margin(14));
        for (Map.Entry<String, List<File>> e : apps.entrySet()) {
            Store.Info i = Store.info(this, e.getValue().get(0));
            String label = i.label.equals("?") ? "APK tidak terbaca" : i.label;
            list.addView(item(i.icon, label, e.getValue().size() + " file APK", x -> showVersions(e.getKey())), ui.margin(10));
        }
    }

    void showVersions(String pkg) {
        List<File> vs = Store.apps(this).get(pkg);
        if (vs == null) { showApps(); return; }
        String label = Store.info(this, vs.get(0)).label;
        LinearLayout list = newPage(label.equals("?") ? "APK tidak terbaca" : label);
        openPkg = pkg;
        for (File f : vs) {
            Store.Info i = Store.info(this, f);
            String date = new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id")).format(new Date(f.lastModified()));
            String where = f.getPath().startsWith(Store.downloads().getPath()) ? "Download" : "Aplikasi";
            View card = item(i.icon, "v" + i.version + " (" + i.code + ")", f.getName() + "\n" + date + " • " + f.length() / 1024 + " KB • " + where, x ->
                pop(f.getName(), null, "Simpan ke...", (Runnable) () -> {
                    saving = f; startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(Store.MIME).putExtra(Intent.EXTRA_TITLE, f.getName()), SAVE);
                }));
            iconButton(card, R.drawable.t_down, Ui.PRIMARY, x -> install(f));
            iconButton(card, R.drawable.t_del, Ui.SOFT, x -> askDelete(f, pkg));
            list.addView(card, ui.margin(10));
        }
    }

    void askDelete(File f, String pkg) {
        pop("Hapus APK?", ui.text(f.getName() + " akan dihapus permanen, termasuk salinannya.", 13, Ui.MUTED, false), "Hapus", (Runnable) () -> {
            if (!Store.delete(this, f)) alert("Gagal menghapus", "Beri izin akses file, lalu coba lagi.");
            if (apk != null && !apk.exists()) apk = null;
            showVersions(pkg);
        }, "Batal", null);
    }

    void requestStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
        } else if (!Store.canRead(this)) requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"}, 10);
    }

    @Override public void onRequestPermissionsResult(int req, String[] p, int[] r) { if (req == 10 && tab == 1) showApps(); }

    void clearPage() {
        if (page != null) { root.removeView(page); page = null; }
        home.setVisibility(View.GONE);
        for (View w : webs) if (w != null) w.setVisibility(View.GONE);
    }

    void select(int n) {
        tab = n; openPkg = null; clearPage();
        if (n == 0) home.setVisibility(View.VISIBLE);
        else if (n == 1) showApps();
        else if (n == 2) showRemote();
        else {
            int w = n - 3;
            if (webs[w] == null) { webs[w] = web.create("https://" + Web.HOST + (w == 0 ? "/JefzUploader/" : "/JefzDownloader/")); root.addView(webs[w]); }
            webs[w].setVisibility(View.VISIBLE);
        }
        Ui.apply(tabs);
    }

    @Override public void onBackPressed() {
        if (tab >= 3 && webs[tab - 3].canGoBack()) webs[tab - 3].goBack();
        else if (openPkg != null) select(tab);
        else if (tab != 0) select(0);
        else if (running) moveTaskToBack(true);
        else super.onBackPressed();
    }

    // ---------- semua repo, dikelompokkan ----------
    static final String[] GROUPS = {"APK", "Halaman", "Lainnya"};
    int group;

    void showRemote() {
        openPkg = null;
        LinearLayout list = newPage("GitHub");
        LinearLayout bar = new LinearLayout(this);
        for (int g = 0; g < GROUPS.length; g++) {
            final int n = g;
            int count = 0;
            if (remote != null) for (Monitor.Item i : remote) if (in(i, n)) count++;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); lp.setMargins(ui.dp(3), 0, ui.dp(3), 0);
            bar.addView(ui.pill(GROUPS[n] + " " + count, group == n ? Ui.PRIMARY : Ui.CARD, group == n ? Ui.WHITE : Ui.ON, x -> { group = n; showRemote(); }), lp);
        }
        list.addView(bar, ui.margin(12));
        list.addView(ui.pill(scanning ? "Memuat..." : "Muat ulang", Ui.BOX, Ui.ON, x -> scan()), ui.margin(8));
        if (scanning) { scanView = ui.text(scanInfo, 13, Ui.MUTED, false); list.addView(scanView, ui.margin(10)); }
        if (remote == null) { if (!scanning) scan(); return; }
        List<Monitor.Item> found = new ArrayList<>();
        for (Monitor.Item i : remote) if (in(i, group)) found.add(i);
        found.sort((a, b) -> time(b).compareTo(time(a))); // terbaru di atas
        Map<String, List<Monitor.Item>> users = new LinkedHashMap<>();
        for (Monitor.Item i : found) users.computeIfAbsent(i.repo.substring(0, i.repo.indexOf('/')), k -> new ArrayList<>()).add(i);
        for (Map.Entry<String, List<Monitor.Item>> u : users.entrySet()) {
            LinearLayout card = ui.card(Ui.CARD); card.setPadding(0, ui.dp(16), 0, ui.dp(6));
            TextView name = ui.text(u.getKey(), 17, Ui.ON, true); name.setPadding(ui.dp(16), 0, ui.dp(16), 0);
            card.addView(name);
            for (Monitor.Item i : u.getValue()) {
                View line = new View(this); line.setBackgroundColor(0x1FFFFFFF);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ui.dp(1)); lp.setMargins(ui.dp(16), ui.dp(6), ui.dp(16), 0);
                card.addView(line, lp);
                card.addView(row(i, false, i.repo.substring(i.repo.indexOf('/') + 1)), ui.margin(0));
            }
            list.addView(card, ui.margin(10));
        }
        if (found.isEmpty()) list.addView(ui.text("Belum ada.", 14, Ui.MUTED, false), ui.margin(14));
    }

    boolean in(Monitor.Item i, int g) {
        if (g == 0) return !i.apks.isEmpty();
        if (g == 1) return !i.links.isEmpty();
        return i.apks.isEmpty() && i.links.isEmpty();
    }

    void scan() {
        if (token().isEmpty()) { askToken(); return; }
        if (scanning) return;
        scanning = true; scanInfo = "Menghubungi GitHub...";
        if (tab == 2) showRemote();
        new Thread(() -> {
            List<Monitor.Item> all = new ArrayList<>(); String failed = null;
            List<String> keys = tokens();
            for (int k = 0; k < keys.size(); k++) {
                String account = "Akun " + (k + 1) + "/" + keys.size() + " • ";
                Builder.Log info = s -> runOnUiThread(() -> { scanInfo = account + s; if (scanView != null) scanView.setText(scanInfo); });
                try { all.addAll(new Monitor(this, keys.get(k), info).latest(true)); } catch (Exception e) { failed = e.getMessage(); }
            }
            all.sort((a, b) -> b.pushed.compareTo(a.pushed));
            final String err = failed;
            runOnUiThread(() -> {
                scanning = false;
                if (!all.isEmpty() || err == null) { remote = all; Snapshot.save(this, "remote", all); }
                else if (remote == null) remote = new ArrayList<>();
                if (tab == 2) showRemote();
                if (err != null) alert("Gagal memuat", err);
            });
        }).start();
    }

    static String time(Monitor.Item i) { return i.done.isEmpty() ? i.pushed : i.done; }

    View row(Monitor.Item i, boolean download) { return row(i, download, i.repo); }

    View row(Monitor.Item i, boolean download, String title) {
        android.graphics.drawable.Drawable d = i.icon == null ? null : new android.graphics.drawable.BitmapDrawable(getResources(), i.icon);
        View card = item(d, title, i.text + "\n🕒 " + when(i.done.isEmpty() ? i.pushed : i.done) + (i.ver.isEmpty() ? "" : " • " + i.ver), x -> { if (i.busy) detail(i); else open(i); });
        if (download && !i.apks.isEmpty()) downButton(card, x -> { if (i.apks.size() == 1) fetch(i.apks.get(0), i); else open(i); });
        return card;
    }

    void fetch(Gh.Apk a, Monitor.Item i) { fetch(a, i.token, i.repo); }

    void fetch(Gh.Apk a, String key, String repo) {
        Dialog wait = pop("Mengunduh...", ui.text(a.name, 13, Ui.MUTED, false));
        wait.setCancelable(false);
        new Thread(() -> {
            File f = null; String error = null;
            try { f = new Gh(this, key, this).download(a); } catch (Exception e) { error = e.getMessage(); }
            final File out = f; final String err = error;
            if (out != null && repo != null) saveIcon(out, repo);
            runOnUiThread(() -> { wait.dismiss(); if (out != null) downloaded(out); else alert("Gagal mengunduh", err); });
        }).start();
    }

    // simpan ikon APK untuk kartu repo
    void saveIcon(File f, String repo) {
        android.graphics.drawable.Drawable d = Store.info(this, f).icon;
        if (d == null) return;
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(ui.dp(48), ui.dp(48), android.graphics.Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, b.getWidth(), b.getHeight()); d.draw(new android.graphics.Canvas(b));
        try (OutputStream o = new FileOutputStream(Monitor.iconFile(this, repo))) { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
        catch (IOException ignored) { }
        Monitor.cache.clear();
    }

    // APK masuk Hasil; selain APK langsung ke Download
    void downloaded(File f) {
        if (!f.getName().toLowerCase(Locale.US).endsWith(".apk")) {
            String saved = Store.save(this, f, "Download/JefzBuilder/GitHub", "application/octet-stream");
            Toast.makeText(this, saved != null ? "Tersimpan di " + saved : "Gagal menyimpan", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            File out = Store.add(this, f); // APK asli dari GitHub, tidak diubah
            String saved = Store.export(this, out);
            apk = out; step.setText(out.getName());
            if (saved != null) add("Tersimpan di " + saved);
            if (resumed) install(out);
        } catch (Exception e) { alert("Gagal menyimpan APK", String.valueOf(e.getMessage())); }
    }

    // ---------- pemantau ----------
    java.util.concurrent.ScheduledExecutorService loop;

    void watch() {
        if (token().isEmpty()) { step.setText("Isi token GitHub dulu"); return; }
        if (loop != null) loop.shutdown();
        loop = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
        loop.scheduleWithFixedDelay(() -> {
            try { Watch.step(this); } catch (Exception ignored) { }
            runOnUiThread(this::render);
        }, 0, 5, java.util.concurrent.TimeUnit.SECONDS);
    }

    // dipanggil tab Upload saat tulisan ke GitHub mulai & selesai
    void uploaded(String repo, boolean begin) {
        long now = System.currentTimeMillis();
        boolean start = Watch.expect < now + 50000;
        Watch.expect = now + 60000;
        Watch.upload(this, repo, begin);
        if (!begin) {
            Watch.dirty = true;
            h.postDelayed(() -> new Thread(() -> Watch.follow(this)).start(), 3100);
        }
        if (start)
            try { startForegroundService(new Intent(this, BuildService.class)); }
            catch (Exception e) { Watch.schedule(this, Watch.SOON); }
    }

    void manual() {
        if (token().isEmpty()) { askToken(); return; }
        step.setText("Memeriksa...");
        Monitor.cache.clear(); Watch.last = 0; watch();
    }

    static String when(String iso) {
        try { return new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id")).format(Date.from(java.time.Instant.parse(iso))); }
        catch (Exception e) { return "-"; }
    }

    // ---------- swipe antar halaman ----------
    float downX, downY; long downAt; boolean swiped;

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); downAt = e.getEventTime(); swiped = false; }
        if (swiped) return true;
        float dx = e.getX() - downX, dy = e.getY() - downY;
        if (act == MotionEvent.ACTION_MOVE && e.getPointerCount() == 1 && e.getEventTime() - downAt < 400
                && Math.abs(dx) > ui.dp(90) && Math.abs(dx) > 2 * Math.abs(dy)) {
            swiped = true;
            MotionEvent cancel = MotionEvent.obtain(e); cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel); cancel.recycle();
            swipe(dx < 0 ? 1 : -1);
            return true;
        }
        return super.dispatchTouchEvent(e);
    }

    void swipe(int d) {
        // di tab GitHub, geser grup dulu
        if (tab == 2 && group + d >= 0 && group + d < GROUPS.length) { group += d; showRemote(); return; }
        int n = tab + d;
        if (n >= 0 && n < TABS.length) select(n);
    }

    void render() {
        List<Monitor.Item> res = Watch.items; String err = Watch.error;
        if (res == null) { if (err != null) step.setText("Gagal cek: " + err); return; }
        sync(res);
        feed.removeAllViews(); boolean busy = false;
        String recent = java.time.Instant.now().minusSeconds(3600).toString();
        for (Monitor.Item i : res) {
            busy |= i.busy;
            if (i.busy || i.done.compareTo(recent) > 0) feed.addView(row(i, false), ui.margin(8));
        }
        if (feed.getChildCount() == 0) feed.addView(ui.text("Tidak ada proses. Daftar lengkap ada di tab GitHub.", 13, Ui.MUTED, false), ui.margin(12));
        wave.running(busy, busy ? 0 : 1);
        clock();
        step.setText((err == null ? "" : "Ada akun gagal dicek. ") + "Diperbarui " + new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()));
    }

    // tab GitHub ikut diperbarui dari hasil pemantauan
    void sync(List<Monitor.Item> res) {
        if (remote == null || scanning) return;
        boolean changed = false;
        for (Monitor.Item n : res)
            for (int k = 0; k < remote.size(); k++) {
                Monitor.Item o = remote.get(k);
                if (n.uploading || !o.repo.equals(n.repo) || !o.token.equals(n.token)) continue;
                if (!o.text.equals(n.text) || o.busy != n.busy || !o.pushed.equals(n.pushed)) changed = true;
                remote.set(k, n);
            }
        if (changed && tab == 2) showRemote();
    }

    void downButton(View card, View.OnClickListener l) { iconButton(card, R.drawable.t_down, Ui.PRIMARY, l); }

    void iconButton(View card, int icon, int color, View.OnClickListener l) {
        FrameLayout box = new FrameLayout(this); ui.shape(box, color, 22);
        box.addView(ui.icon(icon, Ui.WHITE), new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
        box.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)); lp.leftMargin = ui.dp(6);
        ((LinearLayout) card).addView(box, lp);
    }

    // progress rinci, diperbarui tiap 4 detik selama popup terbuka
    void detail(Monitor.Item i) {
        if (i.runId == 0) { open(i); return; }
        TextView t = ui.text("Memuat...", 13, Ui.ON, false);
        Dialog d = pop(i.repo, t, "Lihat di GitHub", (Runnable) () -> web.open(Uri.parse(i.url)), "Tutup", null);
        new Thread(() -> {
            Monitor m = new Monitor(this, i.token, this);
            while (d.isShowing()) {
                try { String s = m.steps(i.repo, i.runId); runOnUiThread(() -> t.setText(s)); } catch (Exception ignored) { }
                SystemClock.sleep(4000);
            }
        }).start();
    }

    // ---------- popup sesuai tema ----------
    final List<Dialog> popups = new ArrayList<>();

    // buttons: pasangan label, Runnable
    Dialog pop(String title, View body, Object... buttons) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout v = ui.card(Ui.CARD);
        if (title != null) v.addView(ui.text(title, 18, Ui.ON, true));
        LinearLayout list = ui.column();
        if (body != null) list.addView(body, ui.margin(10));
        for (int i = 0; i < buttons.length; i += 2) {
            Runnable r = (Runnable) buttons[i + 1];
            list.addView(ui.pill((String) buttons[i], Ui.BOX, Ui.ON, x -> { d.dismiss(); if (r != null) r.run(); }), ui.margin(8));
        }
        ScrollView s = new ScrollView(this); s.addView(list); v.addView(s);
        d.setContentView(v);
        d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        d.setOnDismissListener(x -> popups.remove(d));
        popups.add(d); d.show();
        d.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * .9f), -2);
        return d;
    }

    void open(Monitor.Item i) {
        List<Object> b = new ArrayList<>();
        for (String u : i.links.keySet()) { b.add("Buka " + u); b.add((Runnable) () -> web.open(Uri.parse(u))); }
        if (i.url != null) { b.add("Lihat di GitHub"); b.add((Runnable) () -> web.open(Uri.parse(i.url))); }
        LinearLayout files = ui.column();
        Dialog d = pop(i.repo, i.apks.isEmpty() ? null : files, b.toArray());
        for (Gh.Apk a : i.apks) {
            LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(ui.dp(16), ui.dp(12), ui.dp(12), ui.dp(12)); ui.shape(r, Ui.BOX, 24);
            LinearLayout t = ui.column();
            t.addView(ui.text(a.name, 14, Ui.ON, true));
            t.addView(ui.text(a.info + " • " + a.size / 1024 + " KB" + (a.date.isEmpty() ? "" : "\n" + when(a.date)), 12, Ui.MUTED, false));
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            downButton(r, x -> { d.dismiss(); fetch(a, i); });
            r.setOnClickListener(x -> { d.dismiss(); fetch(a, i); });
            files.addView(r, ui.margin(8));
        }
    }

    // ---------- status & notifikasi ----------
    static String span(long ms) { long s = Math.max(0, ms) / 1000; return String.format(Locale.US, "%02d:%02d", s / 60, s % 60); }

    // kartu atas: hitung mundur estimasi proses yang paling lama selesai
    void clock() {
        List<Monitor.Item> list = Watch.items;
        if (list == null) return;
        long now = System.currentTimeMillis(), longest = Long.MIN_VALUE;
        Monitor.Item run = null, last = null;
        for (Monitor.Item i : list) {
            if (i.busy) {
                long left = i.estimate > 0 ? i.began + i.estimate - now : Long.MIN_VALUE + 1;
                if (left > longest) { longest = left; run = i; }
            } else if (i.took > 0 && (last == null || i.done.compareTo(last.done) > 0)) last = i;
        }
        if (run == null) {
            timer.setText(last == null ? "00:00" : span(last.took));
            status.setText(last == null ? "Tidak ada proses" : "Durasi terakhir • " + last.repo);
            return;
        }
        long passed = now - run.began;
        boolean known = run.estimate > 0, late = known && passed > run.estimate;
        timer.setText(!known ? span(passed) : late ? "+" + span(passed - run.estimate) : span(run.estimate - passed));
        status.setText((!known ? "Berjalan (belum ada estimasi)" : late ? "Lebih lama dari biasanya" : "Perkiraan sisa waktu") + " • " + run.repo);
        wave.running(!known || late, known ? Math.min(.95f, (float) passed / run.estimate) : 0);
    }

    @Override public void add(String s) {
        runOnUiThread(() -> {
            if (s.startsWith("[")) progress(s.substring(s.indexOf(']') + 1).trim());
            if (s.startsWith("Mode:")) mode.setText(s);
            log.append(s + "\n"); logBox.post(() -> logBox.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override public void step(String s) { add("  • " + s); runOnUiThread(() -> progress(s)); }

    void progress(String s) { step.setText(s); }

    void channels() { Watch.channels(this); Watch.schedule(this, Watch.PERIODIC); }

    void alert(String title, String msg) { pop(title, ui.text(String.valueOf(msg), 13, Ui.MUTED, false), "OK", null); }

    String saved() { return getPreferences(MODE_PRIVATE).getString("token", "").trim(); }

    List<String> tokens() { return saved().isEmpty() ? new ArrayList<>() : Arrays.asList(saved().split("\\s+")); }

    String token() { return tokens().isEmpty() ? "" : tokens().get(0); }

    void askToken() {
        EditText e = new EditText(this);
        e.setHint("Satu token per baris"); e.setText(saved()); e.setMinLines(3);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setTextColor(Ui.color(Ui.ON)); e.setHintTextColor(Ui.color(Ui.MUTED));
        pop("Token GitHub (per akun)", e, "Simpan", (Runnable) () -> {
            getPreferences(MODE_PRIVATE).edit().putString("token", e.getText().toString().trim()).apply(); watch();
        }, "Batal", null);
    }

    // ---------- build ----------
    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == CHOOSE) { web.result(res, data); return; }
        if (res != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (req == SAVE && saving != null) {
            try (InputStream in = new FileInputStream(saving); OutputStream out = getContentResolver().openOutputStream(uri)) {
                Builder.copy(in, out); Toast.makeText(this, "Tersimpan", Toast.LENGTH_SHORT).show();
            } catch (Exception e) { alert("Gagal simpan", String.valueOf(e)); }
        }
    }

    // ---------- install ----------
    String conflict(File f) {
        PackageManager pm = getPackageManager();
        PackageInfo n = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        if (n == null) return null;
        try {
            PackageInfo o = pm.getPackageInfo(n.packageName, PackageManager.GET_SIGNATURES);
            if (n.versionCode < o.versionCode) return "Versi terpasang (" + o.versionCode + ") lebih tinggi dari hasil build (" + n.versionCode + ").";
            if (n.signatures != null && o.signatures != null && !Arrays.equals(n.signatures, o.signatures)) return "Tanda tangan aplikasi terpasang berbeda.";
        } catch (PackageManager.NameNotFoundException ignored) { }
        return null;
    }

    void askUninstall(File f, String why) {
        PackageInfo n = getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
        if (n == null) return;
        pop("Perlu uninstall versi lama", ui.text(why + "\n\nData aplikasi lama akan HILANG.", 13, Ui.MUTED, false),
                "Uninstall lalu install", (Runnable) () -> {
                    pending = f; startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + n.packageName)));
                }, "Batal", null);
    }

    void install(File f) {
        if (f == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            pending = f;
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        String why = conflict(f);
        if (why != null) askUninstall(f, why); else commit(f);
    }

    // pakai installer bawaan Android: konfirmasi, progres, lalu tombol Buka
    void commit(File f) {
        installing = f; installStart = System.currentTimeMillis();
        try {
            startActivity(new Intent(Intent.ACTION_INSTALL_PACKAGE).setData(ApkProvider.uri(f))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) { alert("Install gagal", String.valueOf(e)); }
    }

    void checkInstalled() {
        if (installing == null) return;
        PackageInfo n = getPackageManager().getPackageArchiveInfo(installing.getPath(), 0);
        if (n == null) return;
        try {
            if (getPackageManager().getPackageInfo(n.packageName, 0).lastUpdateTime >= installStart) {
                status.setText("Terpasang"); installing = null;
            }
        } catch (PackageManager.NameNotFoundException ignored) { }
    }
}
