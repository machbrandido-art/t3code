package app.t3standalone;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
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

import java.util.ArrayList;

public class MainActivity extends Activity {
    private WebView web;
    private TextView tv;
    private ScrollView sv;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean shown = false;
    private long readyAt = 0;
    private static final int PICK_FILES = 2;
    private ValueCallback<Uri[]> fileCallback;

    // A WebView blocks navigator.clipboard.readText(), so the terminal paste fails.
    // This bridge gives the page native clipboard access; CLIP_JS swaps it in.
    private static final String CLIP_JS =
            "(function(){try{"
            + "if(!window.AndroidClip)return;"
            + "var c={"
            + "readText:function(){return Promise.resolve(window.AndroidClip.get());},"
            + "writeText:function(t){window.AndroidClip.set(String(t));return Promise.resolve();}"
            + "};"
            + "var nc=navigator.clipboard;"
            + "if(nc){"
            + "try{Object.defineProperty(nc,'readText',{value:c.readText,configurable:true,writable:true});}catch(e){}"
            + "try{Object.defineProperty(nc,'writeText',{value:c.writeText,configurable:true,writable:true});}catch(e){}"
            + "}else{"
            + "try{Object.defineProperty(navigator,'clipboard',{value:c,configurable:true});}catch(e){}"
            + "}"
            + "}catch(e){}})();";

    private class ClipBridge {
        @JavascriptInterface
        public String get() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData c = cm.getPrimaryClip();
                if (c == null || c.getItemCount() == 0) return "";
                CharSequence t = c.getItemAt(0).coerceToText(MainActivity.this);
                return t == null ? "" : t.toString();
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void set(final String s) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("T3", s == null ? "" : s));
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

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
        web.addJavascriptInterface(new ClipBridge(), "AndroidClip");
        // Without this a WebView ignores <input type="file">, so the attach button does nothing.
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                return pickFiles(callback, params);
            }
        });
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
            public void onPageStarted(WebView v, String url, Bitmap icon) {
                super.onPageStarted(v, url, icon);
                v.evaluateJavascript(CLIP_JS, null);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                v.evaluateJavascript(CLIP_JS, null);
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

    private boolean pickFiles(ValueCallback<Uri[]> callback, WebChromeClient.FileChooserParams params) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = callback;
        ArrayList<String> types = new ArrayList<>();
        boolean onlyMimeTypes = true;
        for (String accept : params.getAcceptTypes()) {
            for (String type : accept.split(",")) {
                if (type.contains("/")) types.add(type.trim());
                else if (!type.trim().isEmpty()) onlyMimeTypes = false;
            }
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        if (onlyMimeTypes && !types.isEmpty()) {
            i.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
        }
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,
                params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Choose files"), PICK_FILES);
        } catch (Exception e) {
            fileCallback = null;
            return false;
        }
        return true;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_FILES) {
            super.onActivityResult(request, result, data);
            return;
        }
        if (fileCallback == null) return;
        Uri[] picked = null;
        if (result == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null) {
                picked = new Uri[clip.getItemCount()];
                for (int n = 0; n < picked.length; n++) picked[n] = clip.getItemAt(n).getUri();
            } else if (data.getData() != null) {
                picked = new Uri[]{data.getData()};
            }
        }
        // The page waits for an answer even when the picker is cancelled.
        fileCallback.onReceiveValue(picked);
        fileCallback = null;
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
