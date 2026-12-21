package com.roblox.client.executor;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

// Tự chạy khi app khởi động: ContentProvider được tạo trước Application.onCreate,
// sau đó đăng ký gắn menu vào Activity của Roblox (kiểu Delta).
public class ExecutorInitProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        try {
            Context ctx = getContext();
            ExecLog.w(ctx, "provider start");
            if (ctx instanceof Application) {
                ((Application) ctx).registerActivityLifecycleCallbacks(new MenuAttacher());
            }
        } catch (Throwable t) {
            ExecLog.w(getContext(), "provider fail", t);
        }
        return false;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
