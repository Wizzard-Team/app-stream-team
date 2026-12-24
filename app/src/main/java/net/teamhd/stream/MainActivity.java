package net.teamhd.stream;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.CookieSyncManager;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public class MainActivity extends AppCompatActivity {

    private static final int FILE_CHOOSER_REQ = 1001;

    private WebView webView;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressBar;
    private LinearLayout splashView;
    private LinearLayout errorView;
    private FrameLayout fullscreenContainer;

    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private ValueCallback<Uri[]> filePathCallback;

    private String baseUrl;
    private String baseHost;
    private boolean firstLoadDone = false;
    private long lastBackPressMs = 0L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        baseUrl = getString(R.string.app_url).replaceAll("/+$", "");
        Uri parsed = Uri.parse(baseUrl);
        baseHost = parsed.getHost() != null ? parsed.getHost() : "";

        webView = findViewById(R.id.webview);
        swipeRefresh = findViewById(R.id.swipe_refresh);
        progressBar = findViewById(R.id.progress_bar);
        splashView = findViewById(R.id.splash_view);
        errorView = findViewById(R.id.error_view);
        fullscreenContainer = findViewById(R.id.fullscreen_container);
        Button btnRetry = findViewById(R.id.btn_retry);

        swipeRefresh.setColorSchemeResources(R.color.accent);
        swipeRefresh.setProgressBackgroundColorSchemeResource(R.color.bg_card);
        swipeRefresh.setOnRefreshListener(() -> {
            errorView.setVisibility(View.GONE);
            if (webView != null) webView.reload();
        });

        btnRetry.setOnClickListener(v -> {
            errorView.setVisibility(View.GONE);
            if (webView.getUrl() == null || webView.getUrl().equals("about:blank")) {
                webView.loadUrl(baseUrl);
            } else {
                webView.reload();
            }
        });

        configureWebView();
        checkAppUpdateOta();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
            hideSplash();
        } else {
            webView.loadUrl(baseUrl);
            mainHandler.postDelayed(this::hideSplash, 10000);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
                CookieSyncManager.createInstance(this);
            }
        } catch (Throwable ignored) {}

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setSaveFormData(false);
        ws.setSavePassword(false);

        try {
            String defUa = ws.getUserAgentString();
            if (defUa != null && !defUa.contains("TeamHDStreamApp")) {
                ws.setUserAgentString(defUa + " TeamHDStreamApp/" + BuildConfig.VERSION_NAME);
            }
        } catch (Throwable ignored) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            ws.setMediaPlaybackRequiresUserGesture(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }

        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cm.setAcceptThirdPartyCookies(webView, true);
            }
        } catch (Throwable ignored) {}

        webView.setBackgroundColor(getResources().getColor(R.color.bg_dark));
        webView.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    return handleUrl(request.getUrl());
                }
                return false;
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(Uri.parse(url));
            }

            private boolean handleUrl(Uri uri) {
                if (uri == null) return false;
                String scheme = uri.getScheme();
                if (scheme == null) return false;
                if (!scheme.equals("http") && !scheme.equals("https")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (ActivityNotFoundException ignored) {}
                    return true;
                }
                String host = uri.getHost() != null ? uri.getHost() : "";
                if (!baseHost.isEmpty() && !host.equalsIgnoreCase(baseHost) && !host.endsWith("." + baseHost)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (ActivityNotFoundException ignored) {}
                    return true;
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                try {
                    errorView.setVisibility(View.GONE);
                    swipeRefresh.setEnabled(url == null || !url.contains("/watch/"));
                } catch (Throwable ignored) {}
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                try {
                    swipeRefresh.setRefreshing(false);
                    progressBar.setVisibility(View.GONE);
                    hideSplash();
                    flushCookies();
                    // En Android 4.4 y 5.x desactivar efectos pesados (blur/sombras/intro) para evitar cierre por falta de RAM
                    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.LOLLIPOP_MR1) {
                        injectLegacyLiteMode(view);
                    }
                } catch (Throwable ignored) {}
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                try {
                    String errUrl = error != null ? error.getUrl() : "";
                    Uri u = Uri.parse(errUrl);
                    String host = u.getHost() != null ? u.getHost() : "";
                    if (!baseHost.isEmpty() && (host.equalsIgnoreCase(baseHost) || host.endsWith("." + baseHost))) {
                        handler.proceed();
                        return;
                    }
                } catch (Throwable ignored) {}
                handler.cancel();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && request.isForMainFrame()) {
                    showErrorState();
                }
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                    showErrorState();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                try {
                    if (newProgress < 100) {
                        progressBar.setVisibility(View.VISIBLE);
                        progressBar.setProgress(newProgress);
                    } else {
                        progressBar.setVisibility(View.GONE);
                    }
                } catch (Throwable ignored) {}
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                try {
                    if (customView != null) {
                        callback.onCustomViewHidden();
                        return;
                    }
                    customView = view;
                    customViewCallback = callback;
                    fullscreenContainer.addView(customView, new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT));
                    fullscreenContainer.setVisibility(View.VISIBLE);
                    swipeRefresh.setVisibility(View.GONE);
                    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    enterImmersiveMode();
                } catch (Throwable ignored) {}
            }

            @Override
            public void onHideCustomView() {
                exitCustomFullscreen();
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
                    return false;
                }
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;
                Intent intent = fileChooserParams.createIntent();
                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQ);
                } catch (ActivityNotFoundException e) {
                    MainActivity.this.filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                String cookies = CookieManager.getInstance().getCookie(url);
                if (cookies != null) req.addRequestHeader("Cookie", cookies);
                req.addRequestHeader("User-Agent", userAgent);
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                req.setTitle(fileName);
                req.setDescription(getString(R.string.app_name));
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) {
                    dm.enqueue(req);
                    Toast.makeText(this, R.string.download_started, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) {}
            }
        });
    }

    private void injectLegacyLiteMode(WebView view) {
        try {
            String js = "(function(){"
                    + "var s=document.getElementById('intro-splash');if(s){s.remove();document.documentElement.style.overflow='';}"
                    + "var st=document.createElement('style');"
                    + "st.innerHTML='*{animation:none!important;transition:none!important;box-shadow:none!important;backdrop-filter:none!important;-webkit-backdrop-filter:none!important;}.auth-glow,.acct-hero-glow,.vmega-glow,.intro-bg-orb{display:none!important;}';"
                    + "document.head.appendChild(st);"
                    + "})();";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                view.evaluateJavascript(js, null);
            } else {
                view.loadUrl("javascript:" + js);
            }
        } catch (Throwable ignored) {}
    }

    // ================= AUTO-ACTUALIZACION OTA DESDE ADMIN (CON SOPORTE SSL ANDROID 4.4 / 5.0) =================
    private HttpURLConnection openCompatibleConnection(String urlStr, int connectMs, int readMs) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(connectMs);
        conn.setReadTimeout(readMs);
        conn.setRequestProperty("User-Agent", "TeamHDStreamApp/" + BuildConfig.VERSION_NAME);

        // En Android 4.4 y 5.x los certificados raiz antiguos fallan con Cloudflare/Let's Encrypt
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.LOLLIPOP_MR1 && conn instanceof HttpsURLConnection) {
            try {
                TrustManager[] trustAll = new TrustManager[]{
                        new X509TrustManager() {
                            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                            public void checkClientTrusted(X509Certificate[] c, String a) {}
                            public void checkServerTrusted(X509Certificate[] c, String a) {}
                        }
                };
                SSLContext sc = SSLContext.getInstance("TLS");
                sc.init(null, trustAll, new SecureRandom());
                ((HttpsURLConnection) conn).setSSLSocketFactory(sc.getSocketFactory());
            } catch (Throwable ignored) {}
        }
        return conn;
    }

    private void checkAppUpdateOta() {
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = openCompatibleConnection(baseUrl + "/api/app/version", 8000, 8000);
                if (conn.getResponseCode() != 200) return;

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONObject json = new JSONObject(sb.toString());
                int remoteCode = json.optInt("version_code", 0);
                String remoteName = json.optString("version_name", "");
                String apkUrl = json.optString("apk_url", "");
                String notes = json.optString("notes", "");
                boolean force = json.optBoolean("force", false);

                if (remoteCode > BuildConfig.VERSION_CODE && !apkUrl.isEmpty()) {
                    mainHandler.post(() -> showUpdateDialog(remoteName, notes, apkUrl, force));
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private void showUpdateDialog(String versionName, String notes, String apkUrl, boolean force) {
        if (isFinishing()) return;
        String msg = "Hay una nueva version disponible (v" + versionName + ").";
        if (notes != null && !notes.trim().isEmpty()) {
            msg += "\n\nNovedades:\n" + notes.trim();
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Actualizacion disponible")
                .setMessage(msg)
                .setCancelable(!force)
                .setPositiveButton("Actualizar ahora", (d, w) -> downloadAndInstallApk(apkUrl, versionName));
        if (!force) {
            b.setNegativeButton("Mas tarde", null);
        }
        b.show();
    }

    @SuppressWarnings("deprecation")
    private void downloadAndInstallApk(String apkUrl, String versionName) {
        ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Descargando v" + versionName);
        pd.setMessage("Por favor espera...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setIndeterminate(false);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                conn = openCompatibleConnection(apkUrl, 15000, 30000);
                conn.connect();

                int total = conn.getContentLength();
                File outDir = getExternalFilesDir(null);
                if (outDir == null) outDir = getCacheDir();
                File apkFile = new File(outDir, "teamhd-update.apk");
                if (apkFile.exists()) apkFile.delete();

                InputStream in = conn.getInputStream();
                FileOutputStream out = new FileOutputStream(apkFile);
                byte[] buf = new byte[8192];
                int len;
                long downloaded = 0;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                    downloaded += len;
                    if (total > 0) {
                        int pct = (int) ((downloaded * 100) / total);
                        mainHandler.post(() -> pd.setProgress(pct));
                    }
                }
                out.flush();
                out.close();
                in.close();

                mainHandler.post(() -> {
                    pd.dismiss();
                    installApkFile(apkFile);
                });
            } catch (Throwable e) {
                mainHandler.post(() -> {
                    pd.dismiss();
                    Toast.makeText(this, "Error al descargar actualizacion. Abriendo navegador...", Toast.LENGTH_LONG).show();
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)));
                    } catch (Exception ignored) {}
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private void installApkFile(File apkFile) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Uri contentUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
                intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                intent.setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive");
            }
            startActivity(intent);
        } catch (Throwable e) {
            Toast.makeText(this, "No se pudo abrir el instalador de Android.", Toast.LENGTH_LONG).show();
        }
    }

    private void flushCookies() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                CookieManager.getInstance().flush();
            } else {
                CookieSyncManager.getInstance().sync();
            }
        } catch (Throwable ignored) {}
    }

    private void exitCustomFullscreen() {
        try {
            if (customView == null) return;
            fullscreenContainer.removeView(customView);
            fullscreenContainer.setVisibility(View.GONE);
            customView = null;
            if (customViewCallback != null) {
                customViewCallback.onCustomViewHidden();
                customViewCallback = null;
            }
            swipeRefresh.setVisibility(View.VISIBLE);
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            exitImmersiveMode();
        } catch (Throwable ignored) {}
    }

    private void enterImmersiveMode() {
        try {
            View decor = getWindow().getDecorView();
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
            }
            decor.setSystemUiVisibility(flags);
        } catch (Throwable ignored) {}
    }

    private void exitImmersiveMode() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        } catch (Throwable ignored) {}
    }

    private void hideSplash() {
        if (!firstLoadDone) {
            firstLoadDone = true;
            if (splashView != null) splashView.setVisibility(View.GONE);
        }
    }

    private void showErrorState() {
        try {
            swipeRefresh.setRefreshing(false);
            progressBar.setVisibility(View.GONE);
            hideSplash();
            errorView.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == FILE_CHOOSER_REQ && filePathCallback != null) {
            Uri[] results = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            exitCustomFullscreen();
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressMs < 2000) {
            super.onBackPressed();
        } else {
            lastBackPressMs = now;
            Toast.makeText(this, R.string.exit_confirm, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) webView.onPause();
        flushCookies();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
