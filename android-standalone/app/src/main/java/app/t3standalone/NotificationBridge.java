package app.t3standalone;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONObject;

// A WebView has no window.Notification; JS below provides one backed by Android notifications.
public class NotificationBridge {
    private static final String CH_SOUND = "t3_threads_sound";
    private static final String CH_SILENT = "t3_threads_silent";
    private static final String EXTRA_TAG = "t3_notification_tag";
    private static final int ID = 100;

    static final String JS =
            "(function(){try{"
            + "if(!window.AndroidNotify||window.__t3NotifyClick)return;"
            + "var live={},seq=0;"
            + "function N(title,o){o=o||{};"
            + "this.title=String(title);this.body=o.body?String(o.body):'';"
            + "this.tag=o.tag?String(o.tag):'t3-'+Date.now()+'-'+(++seq);"
            + "this.silent=!!o.silent;this.data=o.data;"
            + "this.onclick=null;this.onclose=null;this.onshow=null;this.onerror=null;this._l={};"
            + "live[this.tag]=this;"
            + "window.AndroidNotify.show(this.tag,this.title,this.body,this.silent);}"
            + "N.prototype.addEventListener=function(t,f){(this._l[t]=this._l[t]||[]).push(f);};"
            + "N.prototype.removeEventListener=function(t,f){this._l[t]=(this._l[t]||[]).filter(function(x){return x!==f;});};"
            + "N.prototype.dispatchEvent=function(e){var s=this,h=s['on'+e.type];"
            + "if(h)h.call(s,e);(s._l[e.type]||[]).forEach(function(f){f.call(s,e);});return true;};"
            + "N.prototype.close=function(){if(live[this.tag]!==this)return;delete live[this.tag];"
            + "window.AndroidNotify.close(this.tag);this.dispatchEvent(new Event('close'));};"
            + "Object.defineProperty(N,'permission',{get:function(){return window.AndroidNotify.permission();}});"
            + "N.requestPermission=function(cb){var p=window.AndroidNotify.permission();if(cb)cb(p);return Promise.resolve(p);};"
            + "window.Notification=N;"
            + "window.__t3NotifyClick=function(tag){var n=live[tag];if(n)n.dispatchEvent(new Event('click'));};"
            + "}catch(e){}})();";

    private final Activity activity;
    private final NotificationManager nm;
    private final Bitmap logo;

    NotificationBridge(Activity activity) {
        this.activity = activity;
        this.logo = BitmapFactory.decodeResource(activity.getResources(), R.drawable.splash_logo);
        this.nm = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(
                    CH_SOUND, "Threads", NotificationManager.IMPORTANCE_HIGH));
            NotificationChannel quiet = new NotificationChannel(
                    CH_SILENT, "Threads (silent)", NotificationManager.IMPORTANCE_HIGH);
            quiet.setSound(null, null);
            nm.createNotificationChannel(quiet);
        }
    }

    // Maps the web app's titles to short ones that say what happened.
    private static String headline(String title) {
        switch (title) {
            case "Thread completed":
                return "\u2705 Task completed";
            case "Thread failed":
                return "\u274C Task failed";
            case "Approval needed":
                return "\u270B Needs your approval";
            case "Input needed":
                return "\u2753 Has a question for you";
            case "Usage limit reached":
                return "\u23F3 Usage limit reached";
            case "Guest request":
                return "\uD83D\uDC4B Guest request";
            default:
                return title;
        }
    }

    @JavascriptInterface
    public String permission() {
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return "denied";
        return "granted";
    }

    @JavascriptInterface
    public void show(String tag, String title, String body, boolean silent) {
        try {
            Intent i = new Intent(activity, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra(EXTRA_TAG, tag);
            PendingIntent open = PendingIntent.getActivity(
                    activity, tag.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(activity, silent ? CH_SILENT : CH_SOUND);
            } else {
                b = new Notification.Builder(activity);
                b.setPriority(Notification.PRIORITY_HIGH);
                b.setDefaults(silent ? Notification.DEFAULT_VIBRATE : Notification.DEFAULT_ALL);
            }
            b.setSmallIcon(R.drawable.ic_stat_t3)
                    .setLargeIcon(logo)
                    .setContentTitle(headline(title))
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle().bigText(body))
                    .setContentIntent(open)
                    .setAutoCancel(true);
            nm.notify(tag, ID, b.build());
        } catch (Exception ignored) {
        }
    }

    @JavascriptInterface
    public void close(String tag) {
        nm.cancel(tag, ID);
    }

    static void handleClick(WebView web, Intent intent) {
        String tag = intent == null ? null : intent.getStringExtra(EXTRA_TAG);
        if (tag == null || web == null) return;
        web.evaluateJavascript("window.__t3NotifyClick&&window.__t3NotifyClick("
                + JSONObject.quote(tag) + ")", null);
    }
}
