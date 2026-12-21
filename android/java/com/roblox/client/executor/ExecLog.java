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

    static void w(Context ctx, String msg) {
        if (ctx == null) return;
        try {
            File dir = ScriptStore.root(ctx);
            File f = new File(dir, "executor.log");
            String line = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date())
                    + " " + msg + "\n";
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write(line.getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
        }
    }

    static void w(Context ctx, String msg, Throwable t) {
        w(ctx, msg + ": " + t);
    }
}
