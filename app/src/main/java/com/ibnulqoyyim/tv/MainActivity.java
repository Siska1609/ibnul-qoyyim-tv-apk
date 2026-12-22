package com.ibnulqoyyim.tv;

import android.annotation.SuppressLint;
import android.content.ComponentCallbacks2;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.appcompat.app.AppCompatActivity;

public class MainActivity extends AppCompatActivity {

    private static final String TV_URL = "https://tv-masjid-ibnul-qoyyim.vercel.app/";
    private static final String OFFLINE_URL = "file:///android_asset/offline.html";
    private static final long RETRY_INTERVAL_MS = 15000L;
    private static final long MAINTENANCE_RELOAD_MS = 6L * 60L * 60L * 1000L; // 6 jam sekali

    private WebView webView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isOfflineShown = false;
    private boolean isDestroyedActivity = false;

    private final Runnable retryRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedActivity || webView == null || !isOfflineShown) return;
            webView.loadUrl(TV_URL);
            handler.postDelayed(this, RETRY_INTERVAL_MS);
        }
    };

    private final Runnable maintenanceReloadRunnable = new Runnable() {
        @Override
        public void run() {
            if (isDestroyedActivity || webView == null) return;
            if (!isOfflineShown) {
                webView.clearCache(false);
                webView.reload();
            }
            handler.postDelayed(this, MAINTENANCE_RELOAD_MS);
        }
    };

    private void scheduleRetry() {
        handler.removeCallbacks(retryRunnable);
        if (!isDestroyedActivity && isOfflineShown) {
            handler.postDelayed(retryRunnable, RETRY_INTERVAL_MS);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        hideSystemBars();

        webView = findViewById(R.id.tvWebView);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);

        // Matikan fitur yang tidak dipakai TV agar lebih ringan
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setGeolocationEnabled(false);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ws.setSafeBrowsingEnabled(false);
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (isDestroyedActivity || request == null || !request.isForMainFrame()) return;

                String failingUrl = request.getUrl() != null ? request.getUrl().toString() : "";
                if (failingUrl.startsWith(OFFLINE_URL)) return;

                if (!isOfflineShown) {
                    isOfflineShown = true;
                    view.loadUrl(OFFLINE_URL);
                    scheduleRetry();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && url.startsWith(TV_URL)) {
                    isOfflineShown = false;
                    handler.removeCallbacks(retryRunnable);
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (isDestroyedActivity) return true;
                // WebView yang crash tidak bisa dipakai ulang — hancurkan dan restart Activity
                destroyWebViewSafely();
                recreate();
                return true;
            }
        });

        webView.loadUrl(TV_URL);
        handler.postDelayed(maintenanceReloadRunnable, MAINTENANCE_RELOAD_MS);
    }

    private void hideSystemBars() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    private void destroyWebViewSafely() {
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) {
                parent.removeView(webView);
            }
            webView.destroy();
            webView = null;
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (webView != null && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            webView.clearCache(false);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && !isDestroyedActivity) {
            hideSystemBars();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(retryRunnable);
        if (webView != null) {
            webView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        hideSystemBars();
        scheduleRetry();
    }

    @Override
    protected void onDestroy() {
        isDestroyedActivity = true;
        handler.removeCallbacksAndMessages(null);
        destroyWebViewSafely();
        super.onDestroy();
    }
}