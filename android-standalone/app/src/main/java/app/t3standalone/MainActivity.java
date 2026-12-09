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
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private WebView web;
    private TextView tv;
    private ScrollView sv;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean shown = false;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (Status.ready && !shown) {
                shown = true;
                sv.setVisibility(View.GONE);
                web.setVisibility(View.VISIBLE);
                String u = Status.pairUrl != null ? Status.pairUrl : ServerService.BASE;
                web.loadUrl(u);
            } else if (!shown) {
                String t = Status.tail();
                if (Status.failed) t += "\n[Close the app and reopen it to retry]";
                tv.setText(t);
                sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
            }
            h.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0A0A0A);

        tv = new TextView(this);
        tv.setTextColor(0xFFCCCCCC);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        tv.setPadding(24, 64, 24, 24);
        tv.setText("Starting...");
        sv = new ScrollView(this);
        sv.addView(tv);

        web = new WebView(this);
        web.setVisibility(View.GONE);
        web.setBackgroundColor(0xFF0A0A0A);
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
