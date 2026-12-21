package com.roblox.client.executor;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

// Ghi log chẩn đoán ra file để debug trên thiết bị:
//  - /sdcard/Executor/executor.log (nếu có quyền)
//  - Android/data/<package>/files/executor.log (không cần quyền)
final class ExecLog {
    private ExecLog() {}

    private static final java.util.ArrayDeque<String> RECENT = new java.util.ArrayDeque<>();
    private static final int RECENT_MAX = 120;

    static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String line : RECENT) sb.append(line).append('\n');
        return sb.toString();
    }

    static void w(Context ctx, String msg) {
        String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " " + msg;
        synchronized (ExecLog.class) {
            RECENT.addLast(line);
            while (RECENT.size() > RECENT_MAX) RECENT.removeFirst();
        }
        if (ctx == null) return;
        try {
            File dir = ScriptStore.root(ctx);
            File f = new File(dir, "executor.log");
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write((line + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
        }
    }

    static void w(Context ctx, String msg, Throwable t) {
        w(ctx, msg + ": " + t);
    }
}
