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
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {

    private WebView web;
    private FrameLayout root;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private String startUrl;
    private String siteHost;
    private boolean isTv;
    private final Handler handler = new Handler();

    // شاشة التحميل / مشكلة الإنترنت (من التطبيق نفسو، تخدم حتى بلا إنترنت)
    private LinearLayout overlay;
    private TextView message;
    private Button retry;
    private boolean failed;
    private long pausedAt;
    private static final long RELOAD_AFTER_MS = 30 * 60 * 1000;

    private final Runnable autoRetry = new Runnable() { public void run() { loadSite(); } };
    private final Runnable slowCheck = new Runnable() { public void run() {
        showProblem("الإنترنت بطيء برشا... استنى شوية ولا عاود المحاولة");
    } };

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
        buildOverlay();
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
            @SuppressWarnings("deprecation")
            public void onReceivedError(WebView v, int code, String description, String failingUrl) {
                onLoadFailed("مشكلة في الإنترنت. تأكد من الاتصال\nجاري إعادة المحاولة...");
            }
            @Override
            public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse response) {
                if (r.isForMainFrame()) onLoadFailed("الموقع ما يجاوبش توا\nجاري إعادة المحاولة...");
            }
            @Override
            public void onPageCommitVisible(WebView v, String url) { onLoaded(); }
            @Override
            public void onPageFinished(WebView v, String url) { onLoaded(); }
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

        loadSite();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void buildOverlay() {
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xFF000000);
        overlay.setClickable(true);
        overlay.setPadding(dp(24), dp(24), dp(24), dp(24));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        overlay.addView(logo, new LinearLayout.LayoutParams(dp(120), dp(120)));

        message = new TextView(this);
        message.setTextColor(0xFFFFFFFF);
        message.setTextSize(18);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, dp(24), 0, dp(24));
        overlay.addView(message);

        retry = new Button(this);
        retry.setText("إعادة المحاولة");
        retry.setTextColor(0xFFFFFFFF);
        retry.setTextSize(18);
        retry.setPadding(dp(32), dp(12), dp(32), dp(12));
        // أحمر، وإطار أبيض كي يتحدد بالريموت
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[] { android.R.attr.state_focused }, buttonShape(true));
        bg.addState(new int[0], buttonShape(false));
        retry.setBackground(bg);
        retry.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            message.setText("جاري التحميل...");
            loadSite();
        } });
        overlay.addView(retry, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        message.setText("جاري التحميل...");
        retry.setVisibility(View.GONE);
        root.addView(overlay, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private android.graphics.drawable.GradientDrawable buttonShape(boolean focused) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(0xFFE50914);
        d.setCornerRadius(dp(12));
        if (focused) d.setStroke(dp(3), 0xFFFFFFFF);
        return d;
    }

    /** يجيب آخر نسخة من الموقع (no-cache: أي تعديل في index.html يوصل وحدو) */
    private void loadSite() {
        handler.removeCallbacks(autoRetry);
        handler.removeCallbacks(slowCheck);
        failed = false;
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Cache-Control", "no-cache");
        web.loadUrl(startUrl, headers);
        handler.postDelayed(slowCheck, 15000);
    }

    private void showProblem(String text) {
        message.setText(text);
        overlay.setVisibility(View.VISIBLE);
        retry.setVisibility(View.VISIBLE);
        retry.requestFocus();
    }

    private void onLoadFailed(String text) {
        failed = true;
        handler.removeCallbacks(autoRetry);
        handler.removeCallbacks(slowCheck);
        leaveCustomView();
        showProblem(text);
        handler.postDelayed(autoRetry, 5000);
    }

    private void onLoaded() {
        if (failed) return;
        handler.removeCallbacks(slowCheck);
        if (overlay.getVisibility() != View.VISIBLE) return;
        overlay.setVisibility(View.GONE);
        web.requestFocus();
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
        if (overlay.getVisibility() == View.VISIBLE) { finish(); return; }
        // نمرّرو زر الرجوع للموقع (هو اللي يسكّر المشغّل/التفاصيل/ويخرج بضغطتين)
        web.evaluateJavascript(
            "(function(){var e=new KeyboardEvent('keydown',{key:'Escape',bubbles:true,cancelable:true});"
            + "Object.defineProperty(e,'keyCode',{get:function(){return 27;}});document.dispatchEvent(e);})();", null);
    }

    @Override protected void onPause() {
        // نخلّيو الموقع يسجّل وين وصلت في الفيديو قبل ما التطبيق يتسكّر
        try { web.evaluateJavascript("window.dispatchEvent(new Event('pagehide'));", null); } catch (Exception ignored) {}
        pausedAt = SystemClock.elapsedRealtime();
        super.onPause(); web.onPause(); CookieManager.getInstance().flush();
    }
    @Override protected void onResume() {
        super.onResume(); web.onResume(); hideSystemUi();
        // رجع بعد غيبة طويلة: نعاودو نحمّلو الموقع باش تجي آخر نسخة
        if (pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt > RELOAD_AFTER_MS) {
            leaveCustomView();
            message.setText("جاري التحميل...");
            retry.setVisibility(View.GONE);
            overlay.setVisibility(View.VISIBLE);
            loadSite();
        }
        pausedAt = 0;
    }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); web.destroy(); super.onDestroy(); }
}
