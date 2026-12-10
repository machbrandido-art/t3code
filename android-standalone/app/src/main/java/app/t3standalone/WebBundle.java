package app.t3standalone;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.zip.GZIPInputStream;

/**
 * Lays the web UI shipped in this APK over the installed one. Fonts and wasm files are not
 * shipped: their names are content hashes and the installed bundle already has them.
 */
final class WebBundle {
    static void update(Context c, File files, File root) throws Exception {
        String id = firstLine(c.getAssets().open("t3-web.id"));
        File server = new File(root, "opt/t3/apps/server");
        File mark = new File(server, ".web-id");
        if (mark.exists() && firstLine(new FileInputStream(mark)).equals(id)) return;

        Status.add("Updating T3 interface...");
        Process p = new ProcessBuilder("/system/bin/tar", "-x", "-C", server.getPath())
                .redirectErrorStream(true)
                .redirectOutput(new File(files, "update.log"))
                .start();
        try (InputStream in = new GZIPInputStream(c.getAssets().open("t3-web.tgz"));
             OutputStream out = p.getOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        int rc = p.waitFor();
        if (rc != 0) throw new IllegalStateException("T3 interface update failed (tar " + rc + ")");
        try (OutputStream out = new FileOutputStream(mark)) {
            out.write(id.getBytes("UTF-8"));
        }
    }

    private static String firstLine(InputStream in) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
            String l = r.readLine();
            return l == null ? "" : l.trim();
        }
    }
}
