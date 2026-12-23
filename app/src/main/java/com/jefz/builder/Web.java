package com.jefz.builder;

import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import android.util.SparseArray;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;

// tab web JefzUploader / JefzDownloader
class Web {
    static final String HOST = "jefzaljabbar.github.io";
    // tangkap unduhan blob:/data: lalu kirim ke aplikasi
    static final String HOOK = "(function(){if(window.__jz)return;window.__jz=1;var m={},c=URL.createObjectURL;"
            + "URL.createObjectURL=function(b){var u=c.call(URL,b);m[u]=b;return u};"
            + "function save(a){var h=a.href||'';if(h.indexOf('blob:')!==0&&h.indexOf('data:')!==0)return false;"
            + "var n=a.getAttribute('download')||'unduhan',p=m[h]?Promise.resolve(m[h]):fetch(h).then(function(r){return r.blob()});"
            + "p.then(async function(b){var id=JefzApp.begin(n);for(var i=0;i<b.size;i+=393216){"
            + "var s=await new Promise(function(ok){var f=new FileReader();f.onload=function(){ok(f.result.split(',')[1]||'')};f.readAsDataURL(b.slice(i,i+393216))});"
            + "JefzApp.chunk(id,s)}JefzApp.end(id)});return true}"
            + "var P=HTMLAnchorElement.prototype,k=P.click,d=P.dispatchEvent;"
            + "P.click=function(){if(!save(this))k.call(this)};"
            + "P.dispatchEvent=function(e){if(e.type==='click'&&save(this))return true;return d.call(this,e)};"
            + "document.addEventListener('click',function(e){var a=e.target.closest&&e.target.closest('a');if(a&&save(a))e.preventDefault()},true);"
            // lapor ke aplikasi begitu ada upload sukses ke GitHub
            + "var F=window.fetch,W=function(m,u){return /^(POST|PUT|PATCH|DELETE)$/i.test(m||'GET')&&/api\\.github\\.com\\/(repos|user\\/repos)/.test(u)};"
            + "window.fetch=function(i,o){var m=(o&&o.method)||(i&&i.method),u=String((i&&i.url)||i);return F.apply(window,arguments).then(function(r){if(r.ok&&W(m,u))JefzApp.uploaded();return r})};"
            + "var X=XMLHttpRequest.prototype,O=X.open;X.open=function(m,u){if(W(m,String(u)))this.addEventListener('load',function(){if(this.status<300)JefzApp.uploaded()});return O.apply(this,arguments)}})()";

    final MainActivity a; ValueCallback<Uri[]> chooser;
    final SparseArray<File> files = new SparseArray<>(); int next;
    Web(MainActivity a) { this.a = a; }

    WebView create(String url) {
        WebView w = new WebView(a);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        w.setBackgroundColor(Ui.color(Ui.BG));
        if (android.os.Build.VERSION.SDK_INT >= 33) s.setAlgorithmicDarkeningAllowed(true);
        w.addJavascriptInterface(this, "JefzApp");
        w.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                open(r.getUrl()); // link luar dibuka di browser
                return true;
            }
            @Override public void onPageFinished(WebView v, String u) { v.evaluateJavascript(HOOK, null); }
        });
        w.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = cb;
                a.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE), MainActivity.CHOOSE);
                return true;
            }
            @Override public boolean onJsConfirm(WebView v, String u, String msg, JsResult r) { return false; }
        });
        w.setDownloadListener((u, agent, disposition, mime, len) -> { if (u.startsWith("http")) open(Uri.parse(u)); });
        w.loadUrl(url);
        return w;
    }

    void open(Uri u) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, u)); }
        catch (Exception e) { Toast.makeText(a, "Tidak ada browser", Toast.LENGTH_SHORT).show(); }
    }

    void result(int res, Intent data) {
        if (chooser == null) return;
        Uri[] out = null;
        if (res == MainActivity.RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                out = new Uri[data.getClipData().getItemCount()];
                for (int i = 0; i < out.length; i++) out[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) out = new Uri[]{data.getData()};
        }
        chooser.onReceiveValue(out); chooser = null;
    }

    @JavascriptInterface public void uploaded() { a.runOnUiThread(a::uploaded); }

    @JavascriptInterface public synchronized int begin(String name) {
        File dir = new File(a.getCacheDir(), "web/" + (++next));
        Builder.delete(dir); dir.mkdirs();
        files.put(next, new File(dir, Store.safe(new File(name).getName())));
        return next;
    }

    @JavascriptInterface public synchronized void chunk(int id, String b64) {
        try (OutputStream o = new FileOutputStream(files.get(id), true)) { o.write(Base64.decode(b64, Base64.DEFAULT)); }
        catch (Exception e) { files.get(id).delete(); }
    }

    @JavascriptInterface public synchronized void end(int id) {
        File f = files.get(id);
        a.runOnUiThread(() -> a.downloaded(f));
    }
}
