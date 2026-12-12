package app.t3standalone;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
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

import java.io.File;
import java.io.FileOutputStream;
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

    // Keyboard probe: records focus/blur/resize/removal events and the state of the focused
    // element into DBG_PATH so we can see what closes the soft keyboard.
    private static final String DBG_PATH = "/sdcard/A-Projects/T3CodeAndroid/keyboard-debug.log";
    private final Object dbgLock = new Object();

    private static final String DBG_JS =
            "(function(){try{"
            + "if(!window.AndroidDbg)return;"
            + "function L(m){try{window.AndroidDbg.log(m);}catch(e){}}"
            + "function d(e){if(!e)return 'null';var c='';try{c=(e.className&&e.className.toString)?e.className.toString().slice(0,30):'';}catch(x){}return (e.tagName||'?')+(e.id?'#'+e.id:'')+(c?'.'+c:'');}"
            + "if(!window.__t3dbg){window.__t3dbg=1;"
            + "var ob=HTMLElement.prototype.blur;"
            + "HTMLElement.prototype.blur=function(){var s='';try{s=String(new Error().stack||'').split(String.fromCharCode(10)).slice(2,5).join(' | ');}catch(x){}L('blur() on '+d(this)+' @ '+s);return ob.apply(this,arguments);};"
            + "document.addEventListener('focusin',function(e){window.__t3last=e.target;L('focusin '+d(e.target));},true);"
            + "document.addEventListener('focusout',function(e){L('focusout '+d(e.target)+' to '+d(e.relatedTarget));},true);"
            + "window.addEventListener('resize',function(){L('resize '+innerWidth+'x'+innerHeight+' active='+d(document.activeElement));});"
            + "if(window.visualViewport)window.visualViewport.addEventListener('resize',function(){L('vv '+Math.round(window.visualViewport.height));});"
            + "window.addEventListener('pagehide',function(){L('pagehide');});"
            + "var sig='';setInterval(function(){try{var a=document.activeElement;var s=d(a)+' ro='+(a&&a.readOnly)+' dis='+(a&&a.disabled)+' im='+((a&&a.getAttribute)?a.getAttribute('inputmode'):'')+' ce='+(a&&a.isContentEditable)+' conn='+(a&&a.isConnected)+' hf='+document.hasFocus();if(s!==sig){sig=s;L('act '+s);}}catch(e){}},250);"
            + "L('probe on '+location.href);}"
            + "if(!window.__t3mo&&document.documentElement){window.__t3mo=1;"
            + "new MutationObserver(function(){var l=window.__t3last;if(l&&!l.isConnected){L('focused element removed '+d(l));window.__t3last=null;}}).observe(document.documentElement,{childList:true,subtree:true});}"
            + "}catch(e){}})();";

    private void dbg(String m) {
        synchronized (dbgLock) {
            try {
                File f = new File(DBG_PATH);
                File d = f.getParentFile();
                if (d != null && !d.exists()) d.mkdirs();
                if (f.length() > 200000) f.delete();
                FileOutputStream o = new FileOutputStream(f, true);
                o.write((String.valueOf(System.currentTimeMillis() % 1000000) + " " + m + "\n").getBytes("UTF-8"));
                o.close();
            } catch (Exception ignored) {
            }
        }
    }

    private class DbgBridge {
        @JavascriptInterface
        public void log(String m) {
            dbg("js " + m);
        }
    }

    // WebView subclass that reports every time the soft keyboard (re)connects to the page.
    private class DbgWebView extends WebView {
        private boolean lastEditor = false;

        DbgWebView(Context c) {
            super(c);
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo o) {
            InputConnection ic = super.onCreateInputConnection(o);
            dbg("IC create inputType=0x" + Integer.toHexString(o.inputType)
                    + " imeOptions=0x" + Integer.toHexString(o.imeOptions) + " ic=" + (ic != null));
            return ic;
        }

        @Override
        public boolean onCheckIsTextEditor() {
            boolean r = super.onCheckIsTextEditor();
            if (r != lastEditor) {
                lastEditor = r;
                dbg("textEditor=" + r);
            }
            return r;
        }
    }

    private boolean lastIme = false;
    private final Runnable imeWatch = new Runnable() {
        @Override
        public void run() {
            if (Build.VERSION.SDK_INT >= 30 && web != null) {
                WindowInsets wi = web.getRootWindowInsets();
                boolean v = wi != null && wi.isVisible(WindowInsets.Type.ime());
                if (v != lastIme) {
                    lastIme = v;
                    dbg("IME visible=" + v + " webFocus=" + web.hasFocus() + " winFocus=" + hasWindowFocus());
                }
            }
            h.postDelayed(this, 150);
        }
    };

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
                    web.requestFocus();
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
        try {
            new File(DBG_PATH).delete();
        } catch (Exception ignored) {
        }
        dbg("=== onCreate sdk=" + Build.VERSION.SDK_INT + " ===");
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

        web = new DbgWebView(this);
        web.setVisibility(View.GONE);
        web.setBackgroundColor(getResources().getColor(R.color.ic_launcher_background));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new ClipBridge(), "AndroidClip");
        web.addJavascriptInterface(new NotificationBridge(this), "AndroidNotify");
        web.addJavascriptInterface(new DbgBridge(), "AndroidDbg");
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
                dbg("page started " + url);
                v.evaluateJavascript(CLIP_JS, null);
                v.evaluateJavascript(NotificationBridge.JS, null);
                v.evaluateJavascript(DBG_JS, null);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                v.evaluateJavascript(CLIP_JS, null);
                v.evaluateJavascript(NotificationBridge.JS, null);
                v.evaluateJavascript(DBG_JS, null);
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

        final FrameLayout rootRef = root;
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            private int last = -1;

            @Override
            public void onGlobalLayout() {
                Rect r = new Rect();
                rootRef.getWindowVisibleDisplayFrame(r);
                int hgt = r.height();
                if (hgt != last) {
                    last = hgt;
                    dbg("layout visible=" + hgt + " web=" + web.getWidth() + "x" + web.getHeight()
                            + " webFocus=" + web.hasFocus());
                }
            }
        });

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        } else {
            startSvc();
        }
        h.post(poll);
        h.post(imeWatch);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        dbg("window focus " + hasFocus);
    }

    @Override
    protected void onPause() {
        super.onPause();
        dbg("onPause");
    }

    @Override
    protected void onResume() {
        super.onResume();
        dbg("onResume");
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        dbg("configChanged orientation=" + c.orientation + " keyboardHidden=" + c.keyboardHidden);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) dbg("touch DOWN");
        return super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE
                || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_TAB) {
            dbg("key " + k + " action=" + e.getAction());
        }
        return super.dispatchKeyEvent(e);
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
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        NotificationBridge.handleClick(web, intent);
    }

    @Override
    public void onBackPressed() {
        if (shown && web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(poll);
        h.removeCallbacks(imeWatch);
        super.onDestroy();
    }
}
