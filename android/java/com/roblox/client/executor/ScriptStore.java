package com.roblox.client.executor;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Quản lý thư mục script của executor (kiểu DeltaX):
//  - có quyền all-files: /sdcard/Executor/...
//  - không có: Android/data/<package>/files/Executor/...
public final class ScriptStore {
    private ScriptStore() {}

    public static File root(Context ctx) {
        File top = new File(Environment.getExternalStorageDirectory(), "Executor");
        try {
            if (top.isDirectory() || top.mkdir() || top.canWrite()) return top;
        } catch (SecurityException ignored) {
        }
        File fallback = new File(ctx.getExternalFilesDir(null), "Executor");
        fallback.mkdirs();
        return fallback;
    }

    public static File scriptsDir(Context ctx) {
        File d = new File(root(ctx), "scripts");
        d.mkdirs();
        return d;
    }

    public static File autoexecDir(Context ctx) {
        File d = new File(root(ctx), "autoexec");
        d.mkdirs();
        return d;
    }

    public static List<File> list(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return out;
        Arrays.sort(files);
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".lua")) out.add(f);
        }
        return out;
    }

    public static String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0, n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) off += n;
            return new String(buf, 0, off, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public static File save(Context ctx, String name, String content) {
        String file = name.endsWith(".lua") ? name : name + ".lua";
        File f = new File(scriptsDir(ctx), file);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
        return f;
    }

    public static void delete(File f) {
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
