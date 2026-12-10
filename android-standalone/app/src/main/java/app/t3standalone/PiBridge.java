package app.t3standalone;

import android.app.Activity;
import android.app.AlertDialog;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Lets the web UI add an OpenAI-compatible provider to Pi's models.json. */
public class PiBridge {
    private final Activity activity;
    private final WebView web;

    PiBridge(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
    }

    @JavascriptInterface
    public void addProvider(final String json) {
        activity.runOnUiThread(() -> {
            try {
                final JSONObject in = new JSONObject(json);
                final String id = in.getString("id");
                final String url = in.getString("baseUrl");
                final String key = in.getString("apiKey");
                if (!id.matches("[A-Za-z0-9_.-]{1,64}")) {
                    reply("Name: letters, digits, '-', '_' or '.' only.");
                    return;
                }
                if (!url.startsWith("https://") && !url.startsWith("http://")) {
                    reply("Base URL must start with http:// or https://");
                    return;
                }
                // Pi runs keys starting with "!" as shell commands.
                if (key.startsWith("!")) {
                    reply("Invalid API key.");
                    return;
                }
                new AlertDialog.Builder(activity)
                        .setTitle("Save Pi provider?")
                        .setMessage(id + "\n" + url)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Save", (d, w) -> save(in))
                        .show();
            } catch (Exception e) {
                reply("Error: " + e.getMessage());
            }
        });
    }

    private void save(JSONObject in) {
        try {
            File root = new File(activity.getFilesDir(), "alpine/root");
            File file = new File(root, ".pi/agent/models.json");
            file.getParentFile().mkdirs();
            JSONObject config = new JSONObject();
            if (file.exists()) {
                String old = read(file);
                config = new JSONObject(old);
                write(new File(file.getPath() + ".bak"), old);
            }
            JSONObject providers = config.optJSONObject("providers");
            if (providers == null) providers = new JSONObject();
            String id = in.getString("id");
            JSONObject p = providers.optJSONObject(id);
            if (p == null) p = new JSONObject();
            p.put("baseUrl", in.getString("baseUrl"));
            p.put("api", "openai-completions");
            p.put("apiKey", in.getString("apiKey"));
            JSONArray list = p.optJSONArray("models");
            if (list == null) list = new JSONArray();
            JSONArray add = in.getJSONArray("models");
            for (int i = 0; i < add.length(); i++) {
                String model = add.getString(i);
                boolean found = false;
                for (int k = 0; k < list.length(); k++) {
                    if (model.equals(list.getJSONObject(k).optString("id"))) found = true;
                }
                if (!found) list.put(new JSONObject().put("id", model));
            }
            p.put("models", list);
            providers.put(id, p);
            config.put("providers", providers);
            write(file, config.toString(2));
            reply("Saved. Refresh providers or restart the app to see the models.");
        } catch (Exception e) {
            reply("Error: " + e.getMessage());
        }
    }

    private void reply(String message) {
        web.evaluateJavascript("window.dispatchEvent(new CustomEvent('t3-pi-provider',{detail:{message:"
                + JSONObject.quote(message) + "}}))", null);
    }

    private static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void write(File f, String s) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes("UTF-8"));
        }
    }
}
