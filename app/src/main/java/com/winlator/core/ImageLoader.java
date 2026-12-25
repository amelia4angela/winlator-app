package com.winlator.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 极简远程图标加载器：内存 LRU + 磁盘缓存（cacheDir/imgcache），
 * 用于游戏图标（Steam CDN）与软件商店图标（各官网 favicon / touch icon）。
 * 加载失败 / 无 URL 时不做任何事，调用方自己显示占位（首字母色块）。
 */
public final class ImageLoader {
    private static final LruCache<String, Bitmap> memoryCache = new LruCache<String, Bitmap>(8 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private static final ExecutorService pool = Executors.newFixedThreadPool(3);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onLoaded(Bitmap bitmap);   // bitmap 为 null 表示失败
    }

    public static void load(final ImageView target, final String url) {
        load(url, target.getContext(), (bitmap) -> {
            if (target.getTag() != null && !target.getTag().equals(url)) return;
            if (bitmap != null) target.setImageBitmap(bitmap);
        });
    }

    public static void load(final String url, final Context context, final Callback callback) {
        if (url == null || url.isEmpty()) return;
        Bitmap cached = memoryCache.get(url);
        if (cached != null) {
            callback.onLoaded(cached);
            return;
        }
        pool.execute(() -> {
            Bitmap bitmap = download(url, context);
            if (bitmap != null) memoryCache.put(url, bitmap);
            mainHandler.post(() -> callback.onLoaded(bitmap));
        });
    }

    private static Bitmap download(String url, Context context) {
        File cacheDir = new File(context.getCacheDir(), "imgcache");
        if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) return null;
        File cachedFile = new File(cacheDir, Integer.toHexString(url.hashCode()) + ".img");
        if (cachedFile.isFile()) {
            Bitmap bitmap = BitmapFactory.decodeFile(cachedFile.getPath());
            if (bitmap != null) return bitmap;
            cachedFile.delete();
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection)(new URL(url)).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;

            String contentType = connection.getContentType();
            if (contentType != null && !contentType.toLowerCase().contains("image")) return null;

            try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(cachedFile)) {
                byte[] buffer = new byte[16384];
                int length;
                long total = 0;
                while ((length = in.read(buffer)) > 0) {
                    total += length;
                    if (total > 4 * 1024 * 1024) {
                        cachedFile.delete();
                        return null;
                    }
                    out.write(buffer, 0, length);
                }
            }
            Bitmap bitmap = BitmapFactory.decodeFile(cachedFile.getPath());
            if (bitmap == null) cachedFile.delete();
            return bitmap;
        }
        catch (Exception e) {
            cachedFile.delete();
            return null;
        }
        finally {
            if (connection != null) connection.disconnect();
        }
    }
}
