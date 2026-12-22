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
    static final String[] TABS = {"🔨\nBuild", "📁\nHasil", "🐙\nGitHub", "⬆\nUpload", "⬇\nUnduh"};
    static final String ACT = "com.jefz.builder.INSTALL";
    Ui ui; FrameLayout root; LinearLayout tabs; int tab; Web web;
    final android.webkit.WebView[] webs = new android.webkit.WebView[2];
    Map<String, List<Gh.Apk>> remote; boolean scanning; TextView scanText; int skipped; View home; LinearLayout page;
    TextView status, step, timer, log; ProgressBar bar; ScrollView logBox; Button bImport, bInstall;
    File apk, pending, saving, installing; String openPkg;
    boolean running, resumed; long start;
    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable tick = new Runnable() {
        @Override public void run() { if (!running) return; timer.setText(time()); h.postDelayed(this, 500); }
    };

    final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (st == PackageInstaller.STATUS_SUCCESS) { add("Terpasang."); state("Terpasang", Ui.GREEN); }
            else if (st != PackageInstaller.STATUS_FAILURE_ABORTED) {
                add("Install gagal: " + msg);
                if (msg != null && (msg.contains("DOWNGRADE") || msg.contains("UPDATE_INCOMPATIBLE"))) askUninstall(installing, msg);
                else alert("Install gagal", String.valueOf(msg));
            }
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this);
        getWindow().setStatusBarColor(Ui.BG); getWindow().setNavigationBarColor(Ui.BG);
        root = new FrameLayout(this); root.setBackgroundColor(Ui.BG); root.setFitsSystemWindows(true);
        home = buildHome(); root.addView(home);
        web = new Web(this);
        LinearLayout frame = ui.column(); frame.setBackgroundColor(Ui.BG); frame.setFitsSystemWindows(true);
        root.setFitsSystemWindows(false);
        frame.addView(root, new LinearLayout.LayoutParams(-1, 0, 1));
        tabs = new LinearLayout(this); tabs.setBackgroundColor(Ui.CARD);
        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            TextView t = ui.text(TABS[i], 12, Ui.MUTED, true);
            t.setGravity(Gravity.CENTER); t.setPadding(0, ui.dp(8), 0, ui.dp(8));
            t.setOnClickListener(x -> select(n));
            tabs.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        frame.addView(tabs);
        setContentView(frame);
        select(0);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, new IntentFilter(ACT), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(rx, new IntentFilter(ACT));
    }

    @Override protected void onDestroy() { unregisterReceiver(rx); super.onDestroy(); }

    // lanjutkan install setelah kembali dari izin / uninstall
    @Override protected void onResume() {
        super.onResume(); resumed = true;
        File f = pending; pending = null;
        if (f != null && getPackageManager().canRequestPackageInstalls() && conflict(f) == null) commit(f);
    }

    @Override protected void onPause() { resumed = false; super.onPause(); }

    // ---------- tampilan ----------
    View buildHome() {
        LinearLayout v = ui.column(); v.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18));
        LinearLayout head = ui.card(ui.gradient(0xFF6D28D9, 0xFF0EA5E9, 22));
        head.addView(ui.text("JefzBuilder", 28, -1, true));
        head.addView(ui.text("Import ZIP, tunggu, install.", 14, 0xDDFFFFFF, false));
        v.addView(head, ui.margin(0));

        LinearLayout card = ui.card(ui.round(Ui.CARD, 18));
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        status = ui.text("Siap", 18, -1, true);
        timer = ui.text("00:00", 26, Ui.CYAN, true); timer.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        row.addView(status, new LinearLayout.LayoutParams(0, -2, 1)); row.addView(timer);
        card.addView(row);
        step = ui.text("Pilih ZIP proyek untuk mulai", 13, Ui.MUTED, false); card.addView(step);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true); bar.setVisibility(View.INVISIBLE); card.addView(bar);
        v.addView(card, ui.margin(14));

        bImport = ui.button("IMPORT ZIP", ui.gradient(0xFF7C3AED, 0xFF2563EB, 16), x -> startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK));
        v.addView(bImport, ui.margin(14));
        bInstall = ui.button("INSTALL APK", ui.gradient(0xFF059669, 0xFF10B981, 16), x -> install(apk));
        bInstall.setVisibility(View.GONE); v.addView(bInstall, ui.margin(10));

        logBox = new ScrollView(this); logBox.setBackground(ui.round(0xFF070B16, 14));
        log = ui.text("", 11, 0xFF9FB3C8, false); log.setTypeface(Typeface.MONOSPACE);
        log.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12)); log.setTextIsSelectable(true);
        logBox.addView(log);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1); lp.topMargin = ui.dp(14);
        v.addView(logBox, lp);

        v.addView(ui.button("TOKEN GITHUB", ui.round(Ui.CARD, 14), x -> askToken()), ui.margin(12));
        return v;
    }

    LinearLayout newPage(String title) {
        clearPage();
        page = ui.column(); page.setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18));
        page.addView(ui.text(title, 24, -1, true));
        ScrollView s = new ScrollView(this);
        LinearLayout list = ui.column(); s.addView(list);
        page.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(page);
        return list;
    }

    View item(android.graphics.drawable.Drawable icon, String title, String sub, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14)); r.setBackground(ui.ripple(ui.round(Ui.CARD, 16)));
        ImageView im = new ImageView(this); im.setImageDrawable(icon);
        r.addView(im, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        LinearLayout t = ui.column(); t.setPadding(ui.dp(12), 0, 0, 0);
        t.addView(ui.text(title, 16, -1, true)); t.addView(ui.text(sub, 12, Ui.MUTED, false));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(l);
        return r;
    }

    void showApps() {
        openPkg = null;
        LinearLayout list = newPage("Aplikasi Saya");
        List<File> apps = Store.apps(this);
        if (apps.isEmpty()) list.addView(ui.text("Belum ada aplikasi yang berhasil di-build.", 14, Ui.MUTED, false), ui.margin(14));
        for (File dir : apps) {
            List<File> vs = Store.versions(dir);
            Store.Info i = Store.info(this, vs.get(0));
            list.addView(item(i.icon, "📁 " + i.label, dir.getName() + " • " + vs.size() + " versi", x -> showVersions(dir)), ui.margin(10));
        }
    }

    void showVersions(File dir) {
        openPkg = dir.getName();
        List<File> vs = Store.versions(dir);
        if (vs.isEmpty()) { showApps(); return; }
        LinearLayout list = newPage(Store.info(this, vs.get(0)).label);
        for (File f : vs) {
            Store.Info i = Store.info(this, f);
            String date = new java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", new Locale("id")).format(new Date(f.lastModified()));
            list.addView(item(i.icon, "v" + i.version + " (" + i.code + ")", date + " • " + f.length() / 1024 + " KB", x ->
                new AlertDialog.Builder(this).setTitle("v" + i.version).setItems(new String[]{"Install", "Simpan ke...", "Hapus"}, (d, w) -> {
                    if (w == 0) install(f);
                    else if (w == 1) { saving = f; startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(Store.MIME).putExtra(Intent.EXTRA_TITLE, f.getName()), SAVE); }
                    else {
                        f.delete(); if (f.equals(apk)) { apk = null; bInstall.setVisibility(View.GONE); }
                        if (Store.versions(dir).isEmpty()) dir.delete();
                        showVersions(dir);
                    }
                }).show()), ui.margin(10));
        }
    }

    void clearPage() {
        if (page != null) { root.removeView(page); page = null; }
        home.setVisibility(View.GONE);
        for (View w : webs) if (w != null) w.setVisibility(View.GONE);
    }

    void select(int n) {
        tab = n; openPkg = null; clearPage();
        for (int i = 0; i < tabs.getChildCount(); i++) ((TextView) tabs.getChildAt(i)).setTextColor(i == n ? Ui.CYAN : Ui.MUTED);
        if (n == 0) home.setVisibility(View.VISIBLE);
        else if (n == 1) showApps();
        else if (n == 2) showRemote();
        else {
            int w = n - 3;
            if (webs[w] == null) { webs[w] = web.create("https://" + Web.HOST + (w == 0 ? "/JefzUploader/" : "/JefzDownloader/")); root.addView(webs[w]); }
            webs[w].setVisibility(View.VISIBLE);
        }
    }

    @Override public void onBackPressed() {
        if (tab >= 3 && webs[tab - 3].canGoBack()) webs[tab - 3].goBack();
        else if (openPkg != null) select(tab);
        else if (tab != 0) select(0);
        else super.onBackPressed();
    }

    // ---------- APK dari semua repo ----------
    void showRemote() {
        openPkg = null;
        LinearLayout list = newPage("APK di GitHub");
        list.addView(ui.button("MUAT ULANG", ui.gradient(0xFF7C3AED, 0xFF2563EB, 14), x -> scan()), ui.margin(12));
        scanText = ui.text(scanning ? "Memeriksa repo..." : "", 13, Ui.MUTED, false); list.addView(scanText, ui.margin(8));
        if (remote == null) { if (!scanning) scan(); return; }
        if (skipped > 0) scanText.setText("Sebagian data tidak terbaca. Token perlu izin Contents dan Actions.");
        else if (remote.isEmpty()) scanText.setText("Tidak ada APK di repo.");
        for (Map.Entry<String, List<Gh.Apk>> e : remote.entrySet())
            list.addView(item(getDrawable(R.drawable.ic), "📁 " + e.getKey(), e.getValue().size() + " APK / artifact",
                    x -> showRepo(e.getKey(), e.getValue())), ui.margin(10));
    }

    void showRepo(String repo, List<Gh.Apk> apks) {
        openPkg = repo;
        LinearLayout list = newPage(repo);
        for (Gh.Apk a : apks) {
            String sub = a.info + (a.date.length() >= 10 ? " • " + a.date.substring(0, 10) : "") + " • " + a.size / 1024 + " KB";
            list.addView(item(getDrawable(R.drawable.ic), a.name, sub, x -> fetch(a)), ui.margin(10));
        }
    }

    void scan() {
        if (token().isEmpty()) { askToken(); return; }
        if (scanning) return;
        scanning = true; scanText.setText("Memeriksa repo...");
        new Thread(() -> {
            Map<String, List<Gh.Apk>> m = null; String error = null;
            Gh g = new Gh(this, token(), s -> runOnUiThread(() -> scanText.setText(s)));
            try { m = g.scan(); } catch (Exception e) { error = e.getMessage(); }
            final Map<String, List<Gh.Apk>> res = m; final String err = error;
            runOnUiThread(() -> {
                scanning = false;
                if (res != null) { remote = res; skipped = g.skipped; if (tab == 2 && openPkg == null) showRemote(); }
                else { scanText.setText(""); alert("Gagal memuat", err); }
            });
        }).start();
    }

    void fetch(Gh.Apk a) {
        AlertDialog wait = new AlertDialog.Builder(this).setMessage("Mengunduh " + a.name + "...").setCancelable(false).show();
        new Thread(() -> {
            File f = null; String error = null;
            try { f = new Gh(this, token(), this).download(a); } catch (Exception e) { error = e.getMessage(); }
            final File out = f; final String err = error;
            runOnUiThread(() -> { wait.dismiss(); if (out != null) downloaded(out); else alert("Gagal mengunduh", err); });
        }).start();
    }

    // simpan ke Download, bila APK langsung tawarkan install
    void downloaded(File f) {
        boolean isApk = f.getName().toLowerCase(Locale.US).endsWith(".apk");
        String saved = Store.save(this, f, "Download/JefzBuilder/GitHub", isApk ? Store.MIME : "application/octet-stream");
        Toast.makeText(this, saved != null ? "Tersimpan di " + saved : "Unduhan selesai", Toast.LENGTH_LONG).show();
        if (isApk && resumed) install(f);
    }

    // ---------- status ----------
    String time() { long s = (SystemClock.elapsedRealtime() - start) / 1000; return String.format(Locale.US, "%02d:%02d", s / 60, s % 60); }

    void state(String s, int color) { status.setText(s); status.setTextColor(color); }

    @Override public void add(String s) {
        runOnUiThread(() -> {
            if (s.startsWith("[")) step.setText(s.substring(s.indexOf(']') + 1).trim());
            log.append(s + "\n"); logBox.post(() -> logBox.fullScroll(View.FOCUS_DOWN));
        });
    }

    @Override public void step(String s) { add("  • " + s); runOnUiThread(() -> step.setText(s)); }

    void alert(String title, String msg) { new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show(); }

    String token() { return getPreferences(MODE_PRIVATE).getString("token", ""); }

    void askToken() {
        EditText e = new EditText(this);
        e.setHint("ghp_..."); e.setText(token());
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle("Token GitHub").setView(e)
                .setPositiveButton("Simpan", (d, w) -> getPreferences(MODE_PRIVATE).edit().putString("token", e.getText().toString().trim()).apply())
                .setNegativeButton("Batal", null).show();
    }

    // ---------- build ----------
    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == CHOOSE) { web.result(res, data); return; }
        if (res != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (req == PICK) build(uri);
        else if (req == SAVE && saving != null) {
            try (InputStream in = new FileInputStream(saving); OutputStream out = getContentResolver().openOutputStream(uri)) {
                Builder.copy(in, out); Toast.makeText(this, "Tersimpan", Toast.LENGTH_SHORT).show();
            } catch (Exception e) { alert("Gagal simpan", String.valueOf(e)); }
        }
    }

    void build(Uri uri) {
        log.setText(""); apk = null; running = true; start = SystemClock.elapsedRealtime();
        bImport.setEnabled(false); bImport.setAlpha(.4f); bInstall.setVisibility(View.GONE); bar.setVisibility(View.VISIBLE);
        state("Membangun...", Ui.CYAN); step.setText("Membaca ZIP"); h.post(tick);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(null, () -> {
            File out = null; String error = null;
            try {
                File zip = new File(getCacheDir(), "input.zip");
                try (InputStream in = getContentResolver().openInputStream(uri); OutputStream o = new FileOutputStream(zip)) { Builder.copy(in, o); }
                out = Store.add(this, compile(zip));
                String saved = Store.export(this, out);
                if (saved != null) add("Salinan: " + saved);
            } catch (Throwable e) { error = String.valueOf(e.getMessage()); add("BUILD GAGAL: " + error); }
            final File f = out; final String err = error;
            runOnUiThread(() -> {
                running = false; apk = f; timer.setText(time());
                bImport.setEnabled(true); bImport.setAlpha(1); bar.setVisibility(View.INVISIBLE);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (f == null) { state("Build gagal", Ui.RED); step.setText("Lihat detail di log"); return; }
                state("Build sukses", Ui.GREEN); step.setText(f.getName()); bInstall.setVisibility(View.VISIBLE);
                if (resumed) install(f);
            });
        }, "build", 8L * 1024 * 1024).start();
    }

    // otomatis: offline bila proyek sederhana, selain itu GitHub
    File compile(File zip) throws Exception {
        String why = Builder.needsCloud(this, zip);
        if (why == null) {
            add("Mode: OFFLINE");
            try (InputStream in = new FileInputStream(zip)) { return new Builder(this, this).build(in); }
            catch (Throwable e) {
                if (token().isEmpty()) throw new Exception(e.getMessage());
                add("Offline gagal, pindah ke online:\n" + e.getMessage());
            }
        } else add("Mode: ONLINE (" + why + ")");
        if (token().isEmpty()) { runOnUiThread(this::askToken); throw new Exception("Isi token GitHub dulu, lalu import lagi"); }
        File raw;
        try (InputStream in = new FileInputStream(zip)) { raw = new Cloud(this, token(), this).build(in); }
        // tanda tangan disamakan dengan build offline agar bisa saling menimpa
        step("Tanda tangan APK");
        PackageInfo p = getPackageManager().getPackageArchiveInfo(raw.getPath(), 0);
        if (p == null) throw new Exception("APK hasil download rusak");
        File signed = new File(getCacheDir(), "signed.apk");
        new Builder(this, this).sign(raw, signed, p.applicationInfo.minSdkVersion);
        return signed;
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
        if (f == null) return;
        PackageInfo n = getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
        if (n == null) return;
        new AlertDialog.Builder(this).setTitle("Perlu uninstall versi lama").setMessage(why + "\n\nData aplikasi lama akan HILANG.")
                .setPositiveButton("Uninstall lalu install", (d, w) -> {
                    pending = f; startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + n.packageName)));
                }).setNegativeButton("Batal", null).show();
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

    void commit(File f) {
        installing = f;
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            int id = pi.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("app.apk", 0, f.length())) {
                    Builder.copy(in, out); s.fsync(out);
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getBroadcast(this, id, new Intent(ACT).setPackage(getPackageName()), flags).getIntentSender());
            }
        } catch (Exception e) { alert("Install gagal", String.valueOf(e)); }
    }
}
