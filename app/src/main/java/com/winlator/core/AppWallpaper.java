package com.winlator.core;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.ImageView;

import com.winlator.R;

import java.io.File;

/**
 * 应用内壁纸（主界面底图）。图片存在应用私有目录 app_wallpaper.png，
 * 由「设置 → 应用壁纸 → 二次元壁纸」下载（走 AnimeWallpaper 的多图源兜底）。
 * 底图铺在 MainActivity 的 WallpaperImage 上，上面盖一层 BlurView 做毛玻璃，
 * 列表/设置等内容的卡片叠在它之上；未设置时两者都隐藏、回落到主题色。
 */
public final class AppWallpaper {
    private static final String FILE_NAME = "app_wallpaper.png";

    public static File getFile(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    public static boolean applyTo(Activity activity) {
        if (activity == null) return false;
        ImageView imageView = activity.findViewById(R.id.WallpaperImage);
        View blurView = activity.findViewById(R.id.WallpaperBlur);
        if (imageView == null) return false;

        File file = getFile(activity);
        Bitmap bitmap = file.isFile() ? BitmapFactory.decodeFile(file.getPath()) : null;
        if (bitmap == null) {
            imageView.setImageDrawable(null);
            imageView.setVisibility(View.GONE);
            if (blurView != null) blurView.setVisibility(View.GONE);
            return false;
        }
        imageView.setImageBitmap(bitmap);
        imageView.setVisibility(View.VISIBLE);
        if (blurView != null) blurView.setVisibility(View.VISIBLE);
        return true;
    }

    public static void clear(Context context) {
        File file = getFile(context);
        if (file.isFile()) file.delete();
    }
}
