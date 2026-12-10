package app.t3standalone;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private WebView web;
    private TextView tv;
    private ScrollView sv;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean shown = false;
    private long readyAt = 0;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (Status.exit) {
                finishAndRemoveTask();
                return;
            }
            if (!shown) {
                boolean go = false;
                String extra = "";
                if (Status.ready) {
                    long now = System.currentTimeMillis();
                    if (readyAt == 0) readyAt = now;
                    if (Status.pairUrl != null || now - readyAt > 15000) {
                        go = true;
                    } else {
                        extra = "\nWaiting for the pairing link...";
                    }
                }
                if (go) {
                    shown = true;
                    sv.setVisibility(View.GONE);
                    web.setVisibility(View.VISIBLE);
                    String u = Status.pairUrl != null ? Status.pairUrl : ServerService.BASE;
                    web.loadUrl(u);
                } else {
                    String t = Status.tail() + extra;
                    if (Status.failed) t += "\n[Close the app and reopen it to retry]";
                    tv.setText(t);
                    sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
                }
            }
            h.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getResources().getColor(R.color.ic_launcher_background));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(48), dp(16), dp(16));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.splash_logo);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(96), dp(96));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(20);
        col.addView(logo, lp);

        tv = new TextView(this);
        tv.setTextColor(0xFFCCCCCC);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        tv.setText("Starting...");
        col.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sv = new ScrollView(this);
        sv.addView(col);

        web = new WebView(this);
        web.setVisibility(View.GONE);
        web.setBackgroundColor(getResources().getColor(R.color.ic_launcher_background));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new PiBridge(this, web), "T3Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                Uri u = Uri.parse(url);
                if ("127.0.0.1".equals(u.getHost())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {
                }
                return true;
            }

            // The web app's boot logo is /apple-touch-icon.png; serve our black T3 icon instead.
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                try {
                    Uri u = r.getUrl();
                    if ("127.0.0.1".equals(u.getHost()) && "/apple-touch-icon.png".equals(u.getPath())) {
                        return new WebResourceResponse("image/png", null, getAssets().open("t3-logo.png"));
                    }
                } catch (Exception ignored) {
                }
                return null;
            }
        });

        ViewGroup.LayoutParams mp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(sv, mp);
        root.addView(web, mp);
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        } else {
            startSvc();
        }
        h.post(poll);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        startSvc();
    }

    private void startSvc() {
        Intent i = new Intent(this, ServerService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    @Override
    public void onBackPressed() {
        if (shown && web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(poll);
        super.onDestroy();
    }
}
