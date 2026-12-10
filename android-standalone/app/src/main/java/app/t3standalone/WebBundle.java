package app.t3standalone;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.GZIPInputStream;

/**
 * Applies standalone-input/t3-web.tgz (server and web UI) over the installed ones. Fonts and
 * wasm files are not in it: their names are content hashes and the install already has them.
 */
final class WebBundle {
    static void update(Context c, File files, File root) throws Exception {
        File bundle = new File(Environment.getExternalStorageDirectory(),
                "A-Projects/T3CodeAndroid/standalone-input/t3-web.tgz");
        if (!bundle.isFile()) return;
        String id = bundle.length() + "-" + bundle.lastModified();
        File server = new File(root, "opt/t3/apps/server");
        File mark = new File(server, ".web-id");
        if (mark.exists() && firstLine(mark).equals(id)) return;

        // Read it all first, so a half-downloaded file never touches the install.
        byte[] buf = new byte[65536];
        try (InputStream in = new GZIPInputStream(new FileInputStream(bundle))) {
            while (in.read(buf) > 0) {
                // The gzip checksum is verified at end of stream.
            }
        } catch (IOException e) {
            Status.add("t3-web.tgz is damaged, keeping the current version.");
            return;
        }

        Status.add("Updating T3 from standalone-input...");
        Process p = new ProcessBuilder("/system/bin/tar", "-x", "-C", server.getPath())
                .redirectErrorStream(true)
                .redirectOutput(new File(files, "update.log"))
                .start();
        try (InputStream in = new GZIPInputStream(new FileInputStream(bundle));
             OutputStream out = p.getOutputStream()) {
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        int rc = p.waitFor();
        if (rc != 0) throw new IllegalStateException("T3 update failed (tar " + rc + ")");
        try (OutputStream out = new FileOutputStream(mark)) {
            out.write(id.getBytes("UTF-8"));
        }
    }

    private static String firstLine(File f) throws IOException {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l = r.readLine();
            return l == null ? "" : l.trim();
        }
    }
}
