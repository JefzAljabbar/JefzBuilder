package com.jefz.builder;

import android.app.*;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;

public class MainActivity extends Activity {
    static final int PICK = 1, SAVE = 2, PICK_ONLINE = 3;
    static final String ACT = "com.jefz.builder.INSTALL";
    TextView log; ScrollView scroll; Button bOnline, bBuild, bInstall, bSave; File apk;

    final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (st == PackageInstaller.STATUS_SUCCESS) add("Terpasang.");
            else add("Install gagal: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setPadding(p, p, p, p); root.setFitsSystemWindows(true);
        TextView title = new TextView(this); title.setText("JefzBuilder"); title.setTextSize(24); root.addView(title);
        btn(root, "TOKEN GITHUB", v -> askToken());
        bOnline = btn(root, "BUILD ONLINE (Kotlin/Java)", v -> { if (token().isEmpty()) askToken(); else pick(PICK_ONLINE); });
        bBuild = btn(root, "BUILD OFFLINE (Java)", v -> pick(PICK));
        bInstall = btn(root, "INSTALL APK", v -> install());
        bSave = btn(root, "SIMPAN APK", v -> startActivityForResult(
                new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/vnd.android.package-archive").putExtra(Intent.EXTRA_TITLE, apk.getName()), SAVE));
        bInstall.setEnabled(false); bSave.setEnabled(false);
        scroll = new ScrollView(this);
        log = new TextView(this); log.setTextSize(12); log.setTypeface(android.graphics.Typeface.MONOSPACE); log.setTextIsSelectable(true);
        scroll.addView(log); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, new IntentFilter(ACT), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(rx, new IntentFilter(ACT));
    }

    @Override protected void onDestroy() { unregisterReceiver(rx); super.onDestroy(); }

    void pick(int req) {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), req);
    }

    String token() { return getPreferences(MODE_PRIVATE).getString("token", ""); }

    void askToken() {
        EditText e = new EditText(this);
        e.setHint("ghp_..."); e.setText(token());
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle("Token GitHub (repo + workflow)").setView(e)
                .setPositiveButton("Simpan", (d, w) -> getPreferences(MODE_PRIVATE).edit().putString("token", e.getText().toString().trim()).apply())
                .setNegativeButton("Batal", null).show();
    }

    Button btn(LinearLayout root, String text, View.OnClickListener l) {
        Button x = new Button(this); x.setText(text); x.setOnClickListener(l); root.addView(x); return x;
    }

    void add(String s) { runOnUiThread(() -> { log.append(s + "\n"); scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }); }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (res != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (req == PICK || req == PICK_ONLINE) build(uri, req == PICK_ONLINE);
        else if (req == SAVE) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = getContentResolver().openOutputStream(uri)) {
                Builder.copy(in, out); add("APK tersimpan.");
            } catch (Exception e) { add("Gagal simpan: " + e); }
        }
    }

    void build(Uri uri, boolean online) {
        log.setText(""); apk = null;
        bOnline.setEnabled(false); bBuild.setEnabled(false); bInstall.setEnabled(false); bSave.setEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(null, () -> {
            File out = null;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                long t = System.currentTimeMillis();
                out = online ? new Cloud(this, token(), this::add).build(in) : new Builder(this, this::add).build(in);
                add("BUILD SUKSES (" + (System.currentTimeMillis() - t) / 1000 + " dtk)");
            } catch (Throwable e) { add("BUILD GAGAL: " + e.getMessage()); }
            final File f = out;
            runOnUiThread(() -> {
                apk = f; bOnline.setEnabled(true); bBuild.setEnabled(true); bInstall.setEnabled(f != null); bSave.setEnabled(f != null);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }, "build", 8L * 1024 * 1024).start();
    }

    void install() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            add("Aktifkan izin install, lalu tekan INSTALL lagi.");
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            int id = pi.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app.apk", 0, apk.length())) {
                    Builder.copy(in, out); s.fsync(out);
                }
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getBroadcast(this, id, new Intent(ACT).setPackage(getPackageName()), flags).getIntentSender());
            }
        } catch (Exception e) { add("Install gagal: " + e); }
    }
}
