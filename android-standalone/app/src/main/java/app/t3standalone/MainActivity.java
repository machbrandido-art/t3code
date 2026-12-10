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

import java.io.ByteArrayInputStream;

public class MainActivity extends Activity {
    // White T3 on a black rounded square. Replaces the web app's boot logo (/apple-touch-icon.png).
    private static final String T3_SVG =
            "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'>"
            + "<rect width='24' height='24' rx='5.5' fill='#000'/>"
            + "<g transform='translate(2.4 2.4) scale(0.8)' fill='none' stroke='#fff' stroke-width='2.4'"
            + " stroke-linecap='round' stroke-linejoin='round'>"
            + "<path d='M2.5,5.5H11.5M7,5.5V19'/>"
            + "<path d='M13.5,5.5H20.5L16.8,10.8C19.6,10.8 21.3,12.6 21.3,14.9C21.3,17.4 19.4,19 16.9,19C15.2,19 14,18.4 13.2,17.4'/>"
            + "</g></svg>";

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

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                try {
                    Uri u = r.getUrl();
                    if ("127.0.0.1".equals(u.getHost()) && "/apple-touch-icon.png".equals(u.getPath())) {
                        return new WebResourceResponse("image/svg+xml", "UTF-8",
                                new ByteArrayInputStream(T3_SVG.getBytes("UTF-8")));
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
