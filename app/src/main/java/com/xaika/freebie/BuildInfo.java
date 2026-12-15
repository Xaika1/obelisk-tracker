package com.xaika.freebie;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

final class BuildInfo {
    private BuildInfo() {
    }

    private static PackageInfo info(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    static long versionCode(Context ctx) {
        return info(ctx).getLongVersionCode();
    }

    static String versionName(Context ctx) {
        return info(ctx).versionName;
    }
}
