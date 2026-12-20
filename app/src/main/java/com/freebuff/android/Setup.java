package com.freebuff.android;

import android.content.Context;
import android.content.res.AssetManager;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** First-run setup: unpack proot + Debian arm64 rootfs (with Freebuff, git, bash, ripgrep). */
class Setup {
    interface Progress { void say(String msg); }

    private static final String VERSION = "1"; // bump to force re-extract
    private final Context ctx;
    private final File files;

    Setup(Context c) { ctx = c; files = c.getFilesDir(); }

    File prootDir() { return new File(files, "proot"); }
    File prootBin() { return new File(prootDir(), "bin/proot"); }
    File rootfs() { return new File(files, "rootfs"); }
    File homeDir() { File h = new File(files, "home"); h.mkdirs(); return h; }
    File tmpDir() { File t = new File(files, "tmp"); t.mkdirs(); return t; }

    void run(Progress p) throws IOException {
        File marker = new File(files, ".installed-" + VERSION);
        if (marker.exists()) return;

        p.say("First launch: installing proot...");
        copyAssetDir("proot", prootDir());
        chmodTree(prootDir());

        File rf = rootfs();
        if (rf.exists()) { p.say("Cleaning old install..."); deleteTree(rf); }
        rf.mkdirs();

        p.say("First launch (one time, a few minutes): unpacking Linux + Freebuff...");
        AssetManager am = ctx.getAssets();
        try (InputStream in = new BufferedInputStream(am.open("rootfs.tar.xz"), 1 << 20);
             XZInputStream xz = new XZInputStream(in);
             TarArchiveInputStream tar = new TarArchiveInputStream(xz)) {
            TarArchiveEntry e;
            long n = 0;
            List<TarArchiveEntry> hardlinks = new ArrayList<>();
            while ((e = tar.getNextTarEntry()) != null) {
                String name = e.getName();
                while (name.startsWith("./")) name = name.substring(2);
                if (name.isEmpty() || name.equals(".")) continue;
                File out = new File(rf, name);
                if (e.isDirectory()) {
                    out.mkdirs();
                    out.setReadable(true, true); out.setWritable(true, true); out.setExecutable(true, true);
                } else if (e.isSymbolicLink()) {
                    out.getParentFile().mkdirs();
                    try { Files.deleteIfExists(out.toPath()); } catch (Exception ignore) {}
                    Files.createSymbolicLink(out.toPath(), new File(e.getLinkName()).toPath());
                } else if (e.isLink()) {
                    hardlinks.add(e);
                } else if (e.isFile()) {
                    out.getParentFile().mkdirs();
                    try (OutputStream os = new FileOutputStream(out)) {
                        byte[] buf = new byte[1 << 16]; int r;
                        while ((r = tar.read(buf)) > 0) os.write(buf, 0, r);
                    }
                    out.setReadable(true, true); out.setWritable(true, true);
                    if ((e.getMode() & 0111) != 0) out.setExecutable(true, true);
                }
                if ((++n % 2000) == 0) p.say("Unpacking... " + n + " files");
            }
            for (TarArchiveEntry h : hardlinks) {
                String name = h.getName(); while (name.startsWith("./")) name = name.substring(2);
                String tgt = h.getLinkName(); while (tgt.startsWith("./")) tgt = tgt.substring(2);
                File src = new File(rf, tgt), dst = new File(rf, name);
                dst.getParentFile().mkdirs();
                if (src.exists()) {
                    Files.copy(src.toPath(), dst.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    if (src.canExecute()) dst.setExecutable(true, true);
                }
            }
        }

        p.say("Finishing setup...");
        new File(rf, "root/projects").mkdirs();
        new File(rf, "tmp").mkdirs();
        new File(rf, "tmp").setWritable(true, false);
        write(new File(rf, "etc/resolv.conf"), "nameserver 8.8.8.8\nnameserver 1.1.1.1\n");
        write(new File(rf, "etc/hosts"), "127.0.0.1 localhost\n::1 localhost\n");
        new File(rf, "etc").mkdirs();
        tmpDir();
        new File(files, "proot-tmp").mkdirs();
        write(marker, "ok");
    }

    List<String> prootArgs() {
        List<String> a = new ArrayList<>();
        a.add("proot");
        a.add("--kill-on-exit");
        a.add("--link2symlink");
        a.add("-0");
        a.add("-r"); a.add(rootfs().getAbsolutePath());
        a.add("-b"); a.add("/dev");
        a.add("-b"); a.add("/proc");
        a.add("-b"); a.add("/sys");
        if (new File("/sdcard").exists()) { a.add("-b"); a.add("/sdcard:/sdcard"); }
        if (new File("/storage").exists()) { a.add("-b"); a.add("/storage:/storage"); }
        a.add("-w"); a.add("/root/projects");
        a.add("/usr/bin/env"); a.add("-i");
        a.add("HOME=/root");
        a.add("TERM=xterm-256color");
        a.add("COLORTERM=truecolor");
        a.add("LANG=C.UTF-8");
        a.add("TMPDIR=/tmp");
        a.add("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        a.add("/bin/bash"); a.add("-lc");
        a.add("freebuff; exec bash -l");
        return a;
    }

    List<String> prootEnv() {
        List<String> e = new ArrayList<>();
        e.add("PROOT_TMP_DIR=" + new File(files, "proot-tmp").getAbsolutePath());
        e.add("PROOT_LOADER=" + new File(prootDir(), "libexec/proot/loader").getAbsolutePath());
        e.add("LD_LIBRARY_PATH=" + new File(prootDir(), "lib").getAbsolutePath());
        e.add("PROOT_NO_SECCOMP=1");
        e.add("TMPDIR=" + tmpDir().getAbsolutePath());
        e.add("PATH=/system/bin");
        return e;
    }

    // ---- helpers ----
    private void copyAssetDir(String assetPath, File dest) throws IOException {
        AssetManager am = ctx.getAssets();
        String[] kids = am.list(assetPath);
        if (kids == null || kids.length == 0) {
            dest.getParentFile().mkdirs();
            try (InputStream in = am.open(assetPath); OutputStream os = new FileOutputStream(dest)) {
                byte[] buf = new byte[1 << 16]; int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
            return;
        }
        dest.mkdirs();
        for (String k : kids) copyAssetDir(assetPath + "/" + k, new File(dest, k));
    }

    private void chmodTree(File f) {
        f.setReadable(true, false); f.setExecutable(true, false);
        File[] k = f.listFiles();
        if (k != null) for (File c : k) chmodTree(c);
    }

    private void deleteTree(File f) {
        try {
            if (Files.isSymbolicLink(f.toPath())) { f.delete(); return; }
        } catch (Exception ignore) {}
        File[] k = f.listFiles();
        if (k != null) { f.setWritable(true, true); f.setExecutable(true, true); for (File c : k) deleteTree(c); }
        f.delete();
    }

    private void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        try (OutputStream os = new FileOutputStream(f)) { os.write(s.getBytes()); }
    }
}
