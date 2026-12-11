package ar.com.miniencanto.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

// La app es una página web (assets/web) dentro de un WebView; esta clase le da acceso al celular.
public class MainActivity extends Activity {
    static final String ORIGIN = "https://appassets.androidplatform.net";
    static final int REQ_FILE = 1, REQ_SAVE = 2, REQ_CAM = 3, REQ_NOTIF = 4;

    WebView web;
    ValueCallback<Uri[]> fileCb;
    PermissionRequest pendingCam;
    byte[] pendingSave;
    final Handler ui = new Handler(Looper.getMainLooper());
    Dialog storeDialog;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Avisos.canal(this);
        Avisos.programar(this);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0A0A0B"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (u.toString().startsWith(ORIGIN)) return false;
                abrirFuera(u.toString());
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "Elegí un archivo"), REQ_FILE); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                ui.post(() -> {
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) r.grant(r.getResources());
                    else { pendingCam = r; requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM); }
                });
            }
        });
        web.addJavascriptInterface(new Puente(), "MiniNative");
        setContentView(web);
        web.loadUrl(ORIGIN + "/assets/web/index.html");
    }

    void abrirFuera(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Toast.makeText(this, "No pude abrir el enlace", Toast.LENGTH_SHORT).show(); }
    }

    void js(String code) { ui.post(() -> web.evaluateJavascript(code, null)); }

    @Override
    public void onBackPressed() {
        if (storeDialog != null && storeDialog.isShowing()) { storeDialog.dismiss(); return; }
        web.evaluateJavascript("(window.__native && window.__native.back) ? window.__native.back() : false", v -> {
            if (!"true".equals(v)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            Uri u = res == RESULT_OK && data != null ? data.getData() : null;
            fileCb.onReceiveValue(u != null ? new Uri[]{u} : null);
            fileCb = null;
        } else if (req == REQ_SAVE) {
            if (res == RESULT_OK && data != null && data.getData() != null && pendingSave != null) {
                try (OutputStream o = getContentResolver().openOutputStream(data.getData())) {
                    o.write(pendingSave);
                    Toast.makeText(this, "Archivo guardado", Toast.LENGTH_SHORT).show();
                } catch (Exception e) { Toast.makeText(this, "No se pudo guardar", Toast.LENGTH_SHORT).show(); }
            }
            pendingSave = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {
        if (req == REQ_CAM && pendingCam != null) {
            if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) pendingCam.grant(pendingCam.getResources());
            else pendingCam.deny();
            pendingCam = null;
        }
    }

    // ---------- tienda dentro de la app ----------
    @SuppressLint("SetJavaScriptEnabled")
    void abrirTienda(String url, boolean compu) {
        storeDialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar_Fullscreen);
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        if (compu) {
            s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36");
            s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
            s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
        }
        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.startsWith("http")) return false;
                abrirFuera(u); return true;
            }
        });
        storeDialog.setContentView(w, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        storeDialog.setOnKeyListener((d, code, ev) -> {
            if (code == android.view.KeyEvent.KEYCODE_BACK && ev.getAction() == android.view.KeyEvent.ACTION_UP) {
                if (w.canGoBack()) w.goBack(); else d.dismiss();
                return true;
            }
            return false;
        });
        storeDialog.setOnDismissListener(d -> w.destroy());
        storeDialog.show();
        w.loadUrl(url);
    }

    // ---------- actualizaciones ----------
    void instalarActualizacion(String url, String ver) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            js("window.__native.onUpdate({state:'permission'})");
            try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
            return;
        }
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "actualizaciones");
                dir.mkdirs();
                for (File f : dir.listFiles()) f.delete();
                File apk = new File(dir, "MiniEncanto-" + ver + ".apk");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000); c.setReadTimeout(60000);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) { // GitHub redirige a otro servidor
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    c = (HttpURLConnection) new URL(loc).openConnection();
                    code = c.getResponseCode();
                }
                if (code != 200) throw new Exception("GitHub respondió " + code);
                long total = c.getContentLengthLong(), done = 0;
                int last = -1;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n); done += n;
                        int pct = total > 0 ? (int) (done * 100 / total) : 0;
                        if (pct != last) { last = pct; js("window.__native.onUpdate({state:'progress',pct:" + pct + "})"); }
                    }
                }
                js("window.__native.onUpdate({state:'ready'})");
                Uri u = FileProvider.getUriForFile(this, getPackageName() + ".archivos", apk);
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(u, "application/vnd.android.package-archive");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                ui.post(() -> startActivity(i));
            } catch (Exception e) {
                js("window.__native.onUpdate({state:'error',msg:" + JSONObject.quote("No se pudo descargar: " + e.getMessage()) + "})");
            }
        }).start();
    }

    // ---------- lo que la página puede pedirle al celular ----------
    class Puente {
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME; }
        @JavascriptInterface public String repo() { return BuildConfig.REPO; }
        @JavascriptInterface public void ready() { }
        @JavascriptInterface public void openUrl(String u) { ui.post(() -> abrirFuera(u)); }
        @JavascriptInterface public void openStore(String u, boolean compu) { ui.post(() -> abrirTienda(u, compu)); }
        @JavascriptInterface public void copy(String t) {
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Mini Encanto", t));
            });
        }
        @JavascriptInterface public void vibrate(int ms) {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(Math.max(1, ms), VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        }
        @JavascriptInterface public void setDark(boolean dark) {
            ui.post(() -> {
                Window w = getWindow();
                w.setNavigationBarColor(Color.parseColor(dark ? "#141417" : "#FFFFFF"));
                if (Build.VERSION.SDK_INT >= 26) {
                    View d = w.getDecorView();
                    int f = d.getSystemUiVisibility();
                    f = dark ? (f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                    d.setSystemUiVisibility(f);
                }
            });
        }
        @JavascriptInterface public String deviceName() {
            String m = Build.MODEL == null ? "" : Build.MODEL;
            return m.isEmpty() ? "Celular" : "Celular " + m;
        }
        @JavascriptInterface public void saveFile(String name, String mime, String b64) {
            pendingSave = Base64.decode(b64, Base64.DEFAULT);
            ui.post(() -> {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(mime);
                i.putExtra(Intent.EXTRA_TITLE, name);
                try { startActivityForResult(i, REQ_SAVE); } catch (Exception e) { Toast.makeText(MainActivity.this, "No se pudo guardar", Toast.LENGTH_SHORT).show(); }
            });
        }
        @JavascriptInterface public void installUpdate(String url, String ver) { ui.post(() -> instalarActualizacion(url, ver)); }
        @JavascriptInterface public void notify(String title, String body) { Avisos.mostrar(MainActivity.this, title, body); }
        @JavascriptInterface public void askNotifPermission() {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                ui.post(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF));
        }
        // Datos para el aviso en segundo plano (cada ~15 minutos, con la app cerrada)
        @JavascriptInterface public void setSyncInfo(String json) { Avisos.guardarInfo(MainActivity.this, json); }
        @JavascriptInterface public double seen() { return Avisos.visto(MainActivity.this); }
        // Busca la última versión sin usar la API de GitHub (que tiene límite de consultas por wifi)
        @JavascriptInterface public void checkLatest() {
            new Thread(() -> {
                JSONObject o = new JSONObject();
                try {
                    String repo = BuildConfig.REPO;
                    HttpURLConnection c = (HttpURLConnection) new URL("https://github.com/" + repo + "/releases/latest").openConnection();
                    c.setInstanceFollowRedirects(false); c.setConnectTimeout(15000); c.setReadTimeout(15000);
                    c.getResponseCode();
                    String loc = c.getHeaderField("Location"); c.disconnect();
                    if (loc == null || !loc.contains("/releases/tag/")) throw new Exception("sin versiones");
                    String tag = Uri.decode(loc.substring(loc.lastIndexOf("/releases/tag/") + 14));
                    String apk = "https://github.com/" + repo + "/releases/download/" + tag + "/MiniEncanto.apk";
                    HttpURLConnection h = (HttpURLConnection) new URL(apk).openConnection();
                    h.setRequestMethod("HEAD"); h.setInstanceFollowRedirects(false); h.setConnectTimeout(15000); h.setReadTimeout(15000);
                    int code = h.getResponseCode(); h.disconnect();
                    o.put("tag", tag);
                    o.put("apk", code >= 300 && code < 400 || code == 200 ? apk : "");
                } catch (Exception e) {
                    try { o.put("error", String.valueOf(e.getMessage())); } catch (Exception ignored) { }
                }
                js("window.__native.onLatest(" + JSONObject.quote(o.toString()) + ")");
            }).start();
        }
    }
}
