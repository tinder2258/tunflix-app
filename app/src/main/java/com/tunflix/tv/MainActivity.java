package com.tunflix.tv;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.CookieManager;
import android.widget.FrameLayout;

public class MainActivity extends Activity {

    private WebView web;
    private FrameLayout root;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private String startUrl;
    private String siteHost;
    private boolean isTv;
    private final Handler handler = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        startUrl = getString(R.string.start_url);
        try { siteHost = Uri.parse(startUrl).getHost(); } catch (Exception e) { siteHost = ""; }
        UiModeManager um = (UiModeManager) getSystemService(UI_MODE_SERVICE);
        isTv = um != null && um.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " TunFlixApp" + (isTv ? " AndroidTV" : ""));

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        final SharedPreferences prefs = getSharedPreferences("tunflix", MODE_PRIVATE);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public void exit() { runOnUiThread(new Runnable() { public void run() { finish(); } }); }
            // حفظ ثابت (SharedPreferences) للتقدم في المشاهدة وغيرو
            @JavascriptInterface public String getPref(String k) { return prefs.getString(k, ""); }
            @JavascriptInterface public void setPref(String k, String v) { prefs.edit().putString(k, v).apply(); }
            // الهاتف: الشاشة تتقلب أفقي وقت المشغّل
            @JavascriptInterface public void setLandscape(final boolean on) {
                if (isTv) return;
                runOnUiThread(new Runnable() { public void run() {
                    setRequestedOrientation(on ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                } });
            }
        }, "AndroidApp");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!r.isForMainFrame()) return false;
                String host = r.getUrl().getHost();
                if (host != null && siteHost != null && host.equals(siteHost)) return false;
                // أي رابط خارجي (إعلان...): في التلفاز نمنعوه باش ما يتعطلش المشاهد، في الهاتف يتفتح في المتصفح
                if (!isTv) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) {}
                }
                return true;
            }
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    v.loadData("<html><body style='background:#000;color:#fff;font-family:sans-serif;text-align:center;padding-top:20vh'>"
                        + "<h2>لا يوجد اتصال بالإنترنت</h2><p>جاري إعادة المحاولة...</p></body></html>", "text/html; charset=utf-8", "UTF-8");
                    handler.postDelayed(new Runnable() { public void run() { web.loadUrl(startUrl); } }, 5000);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view; customCallback = cb;
                web.setVisibility(View.INVISIBLE);
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                if (!isTv) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                hideSystemUi();
            }
            @Override
            public void onHideCustomView() { leaveCustomView(); }
            @Override
            public Bitmap getDefaultVideoPoster() { return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); }
        });

        if (savedInstanceState != null) web.restoreState(savedInstanceState); else web.loadUrl(startUrl);
    }

    private void leaveCustomView() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCallback != null) { try { customCallback.onCustomViewHidden(); } catch (Exception ignored) {} customCallback = null; }
        web.setVisibility(View.VISIBLE);
        web.requestFocus();
        hideSystemUi();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi(); }

    @Override
    public void onBackPressed() {
        if (customView != null) { leaveCustomView(); return; }
        // نمرّرو زر الرجوع للموقع (هو اللي يسكّر المشغّل/التفاصيل/ويخرج بضغطتين)
        web.evaluateJavascript(
            "(function(){var e=new KeyboardEvent('keydown',{key:'Escape',bubbles:true,cancelable:true});"
            + "Object.defineProperty(e,'keyCode',{get:function(){return 27;}});document.dispatchEvent(e);})();", null);
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onPause() {
        // نخلّيو الموقع يسجّل وين وصلت في الفيديو قبل ما التطبيق يتسكّر
        try { web.evaluateJavascript("window.dispatchEvent(new Event('pagehide'));", null); } catch (Exception ignored) {}
        super.onPause(); web.onPause(); CookieManager.getInstance().flush();
    }
    @Override protected void onResume() { super.onResume(); web.onResume(); hideSystemUi(); }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); web.destroy(); super.onDestroy(); }
}
