package app.t3standalone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

public class ServerService extends Service {
    static final int PORT = 3773;
    static final String BASE = "http://127.0.0.1:" + PORT;
    static final String ACTION_STOP = "app.t3standalone.STOP_ALL";
    private static final int NOTIF_ID = 1;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final String[] ROOTFS_URLS = {
        "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/armv7/alpine-minirootfs-3.25.0-armv7.tar.gz",
        "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/armv7/alpine-minirootfs-3.25.0-armv7.tar.gz"
    };

    private PowerManager.WakeLock wl;
    private volatile Process server;
    private volatile boolean stopping = false;
    private final List<Process> procs = Collections.synchronizedList(new ArrayList<Process>());
    private Bitmap largeIcon;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        if (i != null && ACTION_STOP.equals(i.getAction())) {
            stopAll();
            return START_NOT_STICKY;
        }
        if (stopping) return START_NOT_STICKY;
        startFg("Preparing...");
        if (RUNNING.compareAndSet(false, true)) {
            Status.reset();
            new Thread(this::pipeline, "t3-pipeline").start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Process p = server;
        if (p != null) p.destroy();
        if (wl != null && wl.isHeld()) wl.release();
        RUNNING.set(false);
        super.onDestroy();
    }

    private void startFg(String text) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("t3", "T3 server", NotificationManager.IMPORTANCE_LOW));
        }
        startForeground(NOTIF_ID, buildNotif(text));
        if (wl == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "t3:server");
            wl.acquire();
        }
    }

    private Notification buildNotif(String text) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, "t3");
        } else {
            b = new Notification.Builder(this);
            b.setPriority(Notification.PRIORITY_LOW);
        }
        int flag = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), flag);
        Intent si = new Intent(this, ServerService.class);
        si.setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(this, 1, si, flag | PendingIntent.FLAG_UPDATE_CURRENT);
        if (largeIcon == null) {
            try {
                Bitmap raw = BitmapFactory.decodeResource(getResources(), R.drawable.splash_logo);
                if (raw != null) largeIcon = Bitmap.createScaledBitmap(raw, 160, 160, true);
            } catch (Throwable ignored) {
            }
        }
        b.setContentTitle("T3 Code")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text + "\nTap to open. \"Stop all\" shuts down the server and every background process."))
                .setSmallIcon(R.drawable.ic_stat_t3)
                .setContentIntent(open)
                .setShowWhen(false)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop all", stop);
        if (largeIcon != null) b.setLargeIcon(largeIcon);
        return b.build();
    }

    private void updateNotif(String text) {
        if (stopping) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildNotif(text));
        } catch (Throwable ignored) {
        }
    }

    private void stopAll() {
        if (stopping) return;
        stopping = true;
        Status.exit = true;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "t3") : new Notification.Builder(this);
            b.setContentTitle("T3 Code").setContentText("Stopping everything...")
                    .setSmallIcon(R.drawable.ic_stat_t3).setShowWhen(false).setOngoing(true);
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable ignored) {
        }
        new Thread(() -> {
            try {
                killAll();
            } catch (Throwable ignored) {
            }
            RUNNING.set(false);
            try {
                stopForeground(true);
            } catch (Throwable ignored) {
            }
            stopSelf();
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> android.os.Process.killProcess(android.os.Process.myPid()), 1500);
        }, "t3-stop").start();
    }

    private void killAll() throws Exception {
        List<Process> copy;
        synchronized (procs) {
            copy = new ArrayList<>(procs);
        }
        for (Process p : copy) {
            try {
                p.destroy();
            } catch (Throwable ignored) {
            }
        }
        for (int n = 0; n < 30; n++) {
            boolean any = false;
            for (Process p : copy) if (alive(p)) any = true;
            if (!any) break;
            Thread.sleep(100);
        }
        String script = "me=" + android.os.Process.myPid()
                + "; for d in /proc/[0-9]*; do p=${d#/proc/}; [ \"$p\" = \"$me\" ] && continue;"
                + " [ \"$p\" = \"$$\" ] && continue; [ -O \"$d\" ] && kill -9 \"$p\" 2>/dev/null; done; true";
        Process s = new ProcessBuilder("/system/bin/sh", "-c", script).redirectErrorStream(true).start();
        s.waitFor();
    }

    private void pipeline() {
        try {
            File files = getFilesDir();
            File usr = new File(files, "usr");
            File root = new File(files, "alpine");

            Status.add("Preparing runtime...");
            updateNotif("Preparing runtime...");
            copyUsr(usr);
            ensureRootfs(files, root);
            prepare(files, root);

            File marker = new File(root, "root/.provisioned");
            if (!marker.exists()) {
                Status.add("First-time setup (several minutes, keep the app open)...");
                updateNotif("First-time setup (several minutes)...");
                copyScript("provision.sh", root);
                Process p = spawn(files, usr, root, "/root/provision.sh");
                int rc = pumpAndWait(p, new File(files, "provision.log"), false);
                if (stopping) return;
                if (rc != 0 || !marker.exists()) {
                    fail("Setup failed (code " + rc + "). Last lines are above.");
                    return;
                }
            }

            WebBundle.update(this, files, root);
            copyScript("start.sh", root);
            Status.add("Starting T3 server...");
            updateNotif("Starting T3 server...");
            server = spawn(files, usr, root, "/root/start.sh");
            final Process sp = server;
            final File slog = new File(files, "server.log");
            new Thread(() -> {
                try {
                    pumpAndWait(sp, slog, true);
                } catch (Exception ignored) {
                }
            }, "t3-server-log").start();

            long end = System.currentTimeMillis() + 15 * 60 * 1000L;
            while (System.currentTimeMillis() < end) {
                if (stopping) return;
                if (!alive(sp)) {
                    fail("Server stopped unexpectedly.");
                    return;
                }
                if (httpUp()) {
                    Status.add("Server is up.");
                    Status.ready = true;
                    updateNotif("Server running on 127.0.0.1:" + PORT);
                    return;
                }
                Thread.sleep(1500);
            }
            fail("Server did not start in time.");
        } catch (Throwable t) {
            if (!stopping) fail("Error: " + t);
        }
    }

    private void fail(String msg) {
        if (stopping) return;
        Status.add(msg);
        Status.failed = true;
        Process p = server;
        if (p != null) p.destroy();
        RUNNING.set(false);
        stopSelf();
    }

    private static boolean alive(Process p) {
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    private static boolean httpUp() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(BASE).openConnection();
            c.setConnectTimeout(1500);
            c.setReadTimeout(2500);
            int code = c.getResponseCode();
            c.disconnect();
            return code == 200;
        } catch (Exception e) {
            return false;
        }
    }

    private int pumpAndWait(Process p, File log, boolean detect) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
             FileWriter w = new FileWriter(log, true)) {
            String l;
            while ((l = r.readLine()) != null) {
                w.write(l + "\n");
                w.flush();
                Status.add(l);
                if (detect) detectPair(l);
            }
        }
        return p.waitFor();
    }

    private static void detectPair(String l) {
        int i = l.indexOf("/pair#token=");
        if (i < 0) return;
        int s = l.lastIndexOf("http", i);
        if (s < 0) return;
        String u = l.substring(s).trim();
        int sp = u.indexOf(' ');
        if (sp > 0) u = u.substring(0, sp);
        Status.pairUrl = u;
    }

    private Process spawn(File files, File usr, File root, String script) throws IOException {
        File sd = new File(files, "sysdata");
        List<String> c = new ArrayList<>();
        c.add(new File(usr, "bin/proot").getPath());
        c.add("--kill-on-exit");
        c.add("--link2symlink");
        c.add("--sysvipc");
        c.add("--kernel-release=6.17.0-PRoot-Distro");
        c.add("-L");
        c.add("--change-id=0:0");
        c.add("--rootfs=" + root.getPath());
        c.add("--cwd=/root");
        c.add("--bind=/dev");
        c.add("--bind=/proc");
        c.add("--bind=/sys");
        c.add("--bind=/dev/urandom:/dev/random");
        c.add("--bind=" + new File(sd, "sys_empty").getPath() + ":/sys/fs/selinux");
        c.add("--bind=" + new File(sd, "loadavg").getPath() + ":/proc/loadavg");
        c.add("--bind=" + new File(sd, "stat").getPath() + ":/proc/stat");
        c.add("--bind=" + new File(sd, "uptime").getPath() + ":/proc/uptime");
        c.add("--bind=" + new File(sd, "version").getPath() + ":/proc/version");
        c.add("--bind=" + new File(files, "shm").getPath() + ":/dev/shm");
        c.add("--bind=/storage/emulated/0:/sdcard");
        c.add("/usr/bin/env");
        c.add("-i");
        c.add("HOME=/root");
        c.add("TERM=xterm-256color");
        c.add("LANG=C.UTF-8");
        c.add("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        c.add("/bin/sh");
        c.add(script);

        ProcessBuilder pb = new ProcessBuilder(c);
        pb.redirectErrorStream(true);
        pb.directory(files);
        Map<String, String> e = pb.environment();
        e.clear();
        e.put("PATH", "/system/bin");
        e.put("HOME", files.getPath());
        e.put("TMPDIR", new File(files, "tmp").getPath());
        e.put("PROOT_TMP_DIR", new File(files, "tmp").getPath());
        e.put("PROOT_LOADER", new File(usr, "libexec/proot/loader").getPath());
        e.put("PROOT_L2S_DIR", new File(root, ".l2s").getPath());
        e.put("LD_LIBRARY_PATH", new File(usr, "lib").getPath());
        Process started = pb.start();
        procs.add(started);
        return started;
    }

    private void copyUsr(File usr) throws IOException {
        int ver = 0;
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception ignored) {
        }
        File mark = new File(usr, ".ver");
        if (mark.exists() && read(mark).equals(String.valueOf(ver)) && new File(usr, "bin/proot").exists()) return;
        copyTree(getAssets(), "usr", usr);
        write(mark, String.valueOf(ver));
    }

    private static void copyTree(AssetManager am, String path, File dest) throws IOException {
        String[] list = am.list(path);
        if (list != null && list.length > 0) {
            dest.mkdirs();
            for (String n : list) copyTree(am, path + "/" + n, new File(dest, n));
        } else {
            copyFile(am.open(path), dest);
            dest.setExecutable(true, false);
            dest.setReadable(true, false);
        }
    }

    private void copyScript(String name, File root) throws IOException {
        File d = new File(root, "root/" + name);
        copyFile(getAssets().open("scripts/" + name), d);
        d.setExecutable(true, false);
        d.setReadable(true, false);
    }

    private void ensureRootfs(File files, File root) throws Exception {
        if (new File(root, "lib/ld-musl-armhf.so.1").exists()) return;
        File tgz = new File(files, "alpine.tar.gz");
        boolean ok = false;
        for (String u : ROOTFS_URLS) {
            try {
                Status.add("Downloading Alpine Linux...");
                download(u, tgz);
                ok = true;
                break;
            } catch (Exception e) {
                Status.add("Download failed: " + e.getMessage());
            }
        }
        if (!ok) throw new IOException("Could not download Alpine");

        Status.add("Extracting Alpine...");
        new ProcessBuilder("/system/bin/rm", "-rf", root.getPath()).start().waitFor();
        root.mkdirs();
        if (!new File("/system/bin/tar").exists()) throw new IOException("/system/bin/tar not found");
        final Process p = new ProcessBuilder("/system/bin/tar", "-x", "-C", root.getPath())
                .redirectErrorStream(true).start();
        final StringBuilder out = new StringBuilder();
        Thread rd = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) {
                    if (out.length() < 3000) out.append(l).append('\n');
                }
            } catch (IOException ignored) {
            }
        });
        rd.start();
        try (InputStream in = new GZIPInputStream(new BufferedInputStream(new FileInputStream(tgz)));
             OutputStream os = p.getOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        p.waitFor();
        rd.join(3000);
        if (!new File(root, "lib/ld-musl-armhf.so.1").exists()) {
            throw new IOException("Extract failed: " + out);
        }
        tgz.delete();
    }

    private void prepare(File files, File root) throws IOException {
        String[] dirs = {"dev", "proc", "sys", "tmp", "root", "opt", "sdcard", "sys/fs/selinux", ".l2s", "etc"};
        for (String d : dirs) new File(root, d).mkdirs();
        new File(files, "tmp").mkdirs();
        new File(files, "shm").mkdirs();
        File sd = new File(files, "sysdata");
        new File(sd, "sys_empty").mkdirs();
        write(new File(sd, "loadavg"), "0.12 0.07 0.02 2/165 765\n");
        write(new File(sd, "stat"),
                "cpu  1957 0 2877 93280 262 342 254 87 0 0\n"
                + "cpu0 1957 0 2877 93280 262 342 254 87 0 0\n"
                + "intr 0\nctxt 0\nbtime 1700000000\nprocesses 1\nprocs_running 1\nprocs_blocked 0\n"
                + "softirq 0 0 0 0 0 0 0 0 0 0 0\n");
        write(new File(sd, "uptime"), "1234.56 4567.89\n");
        write(new File(sd, "version"),
                "Linux version 6.17.0-PRoot-Distro (proot@localhost) (gcc 14.2) #1 SMP PREEMPT_DYNAMIC Fri, 10 Oct 2025 00:00:00 +0000\n");
        write(new File(root, "etc/resolv.conf"), "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
    }

    private static void download(String u, File dest) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        copyFile(c.getInputStream(), dest);
    }

    static void copyFile(InputStream in, File dest) throws IOException {
        File parent = dest.getParentFile();
        if (parent != null) parent.mkdirs();
        if (dest.exists()) dest.delete();
        try (InputStream i = in; OutputStream o = new FileOutputStream(dest)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
        }
    }

    private static void write(File f, String s) throws IOException {
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        try (FileWriter w = new FileWriter(f)) {
            w.write(s);
        }
    }

    private static String read(File f) throws IOException {
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String l = r.readLine();
            return l == null ? "" : l.trim();
        }
    }
}
