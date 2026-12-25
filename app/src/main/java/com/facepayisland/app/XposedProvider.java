package com.facepayisland.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

import com.facepayisland.BuildConfig;

import io.github.libxposed.service.IXposedService;

/**
 * libxposed API 102 服务发现 Provider（authority = com.facepayisland.XposedService）。
 * LSPosed 启动时调用 call("SendBinder", null, extras) 推送 IXposedService binder。
 * 安全约束：严格校验 callingUid 仅允许 root(0) / system_server(1000) / 本应用自身。
 */
public final class XposedProvider extends ContentProvider {

    private static final String TAG = BuildConfig.DEBUG ? "FacePayProvider" : "System";

    @Override
    public boolean onCreate() {
        return true;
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

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        int callingUid = Binder.getCallingUid();
        if (callingUid != 0 && callingUid != 1000 && callingUid != Process.myUid()) {
            Log.w(TAG, "XposedProvider reject caller uid=" + callingUid);
            return null;
        }
        if (IXposedService.SEND_BINDER.equals(method) && extras != null) {
            IBinder binder = extras.getBinder("binder");
            if (binder != null) {
                Log.i(TAG, "XposedProvider received IXposedService binder");
                XposedServiceHolder.onBinder(binder);
            }
            return new Bundle();
        }
        return null;
    }
}
