package com.winlator.core;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.winlator.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Executors;

/**
 * 随机二次元壁纸（容器桌面壁纸的「用户壁纸」），图源与 Orbit 项目同一批国内直出端点：
 * loliapi.com/acg/pe/（大图竖屏优先）→ t.alcy.cc/mp/ → loliapi.com/acg/ → t.alcy.cc/pc/。
 * 下载后校验确实是图片再解码保存到 user-wallpaper，失败会按顺序试下一个源。
 */
public final class AnimeWallpaper {
    private static final String[] ENDPOINTS = {
        "https://www.loliapi.com/acg/pe/",
        "https://t.alcy.cc/mp/",
        "https://www.loliapi.com/acg/",
        "https://t.alcy.cc/pc/"
    };
    // 单张壁纸上限 30MB（4K webp 常见几 MB，给足余量但避免被极端文件打爆内存）
    private static final long MAX_BYTES = 30L * 1024 * 1024;

    public interface Callback {
        void onResult(boolean success);
    }

    public static void download(final Activity activity, final File output, final Callback callback) {
        final PreloaderDialog preloaderDialog = new PreloaderDialog(activity);
        preloaderDialog.show(R.string.anime_wallpaper_downloading);

        Executors.newSingleThreadExecutor().execute(() -> {
            boolean success = false;
            for (String endpoint : ENDPOINTS) {
                if (fetch(endpoint, output)) {
                    success = true;
                    break;
                }
            }
            final boolean result = success;
            activity.runOnUiThread(() -> {
                preloaderDialog.close();
                if (!result) AppUtils.showToast(activity, R.string.anime_wallpaper_failed);
                if (callback != null) callback.onResult(result);
            });
        });
    }

    private static boolean fetch(String endpoint, File output) {
        HttpURLConnection connection = null;
        File tempFile = new File(output.getParentFile(), "anime_wallpaper.tmp");
        try {
            connection = (HttpURLConnection)(new URL(endpoint)).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(25000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return false;

            String contentType = connection.getContentType();
            if (contentType != null && !contentType.toLowerCase().contains("image")) return false;

            long total = 0;
            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(tempFile)) {
                byte[] buffer = new byte[65536];
                int length;
                while ((length = in.read(buffer)) > 0) {
                    total += length;
                    if (total > MAX_BYTES) return false;
                    out.write(buffer, 0, length);
                }
            }

            Bitmap bitmap = BitmapFactory.decodeFile(tempFile.getPath());
            if (bitmap == null) return false;

            // 原图常见 2480x3508，直接存 PNG 又大又吃内存；按最长边 2000 缩一下（容器壁纸按屏幕尺寸重绘）
            int maxSide = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (maxSide > 2000) {
                float scale = 2000f / maxSide;
                int newWidth = Math.max(1, Math.round(bitmap.getWidth() * scale));
                int newHeight = Math.max(1, Math.round(bitmap.getHeight() * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true);
                if (scaled != bitmap) bitmap.recycle();
                bitmap = scaled;
            }
            return ImageUtils.save(bitmap, output, Bitmap.CompressFormat.PNG, 100);
        }
        catch (Exception e) {
            return false;
        }
        finally {
            tempFile.delete();
            if (connection != null) connection.disconnect();
        }
    }
}
