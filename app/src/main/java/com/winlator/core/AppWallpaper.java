package com.winlator.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;

import java.io.File;

/**
 * 应用内壁纸（主界面背景）。图片存在应用私有目录 app_wallpaper.png，
 * 由「设置 → 应用壁纸 → 二次元壁纸」下载（走 AnimeWallpaper 的多图源兜底），
 * 未设置时清空背景、沿用主题色。
 */
public final class AppWallpaper {
    private static final String FILE_NAME = "app_wallpaper.png";

    public static File getFile(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    public static boolean apply(View container) {
        if (container == null) return false;
        Context context = container.getContext();
        File file = getFile(context);
        Bitmap bitmap = file.isFile() ? BitmapFactory.decodeFile(file.getPath()) : null;
        if (bitmap == null) {
            container.setBackground(null);
            return false;
        }
        container.setBackground(new BitmapDrawable(context.getResources(), bitmap));
        return true;
    }

    public static void clear(Context context) {
        File file = getFile(context);
        if (file.isFile()) file.delete();
    }
}
