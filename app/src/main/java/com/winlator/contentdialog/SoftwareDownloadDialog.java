package com.winlator.contentdialog;

import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;
import com.winlator.xenvironment.RootFS;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.Executors;

/**
 * 应用商店式界面：列出 assets/software_download.json 里的软件（图标方块、名称、分类、简介、安装按钮）。
 * 点「安装」→ Android 侧网络下载安装包到当前容器 C:/users/xuser/Downloads → 通过 WinHandler 在
 * 当前 Wine 会话里启动安装程序（.msi 走 msiexec）。APK 不预置任何安装包，不点不下载、不启动。
 * 安装目录存在时按钮变成「重新安装」。
 */
public class SoftwareDownloadDialog extends ContentDialog {
    private final XServerDisplayActivity activity;

    public SoftwareDownloadDialog(final XServerDisplayActivity activity) {
        super(activity, R.layout.software_download_dialog);
        this.activity = activity;
        setTitle(R.string.software_store);
        setIcon(R.drawable.icon_install);
        findViewById(R.id.BTConfirm).setVisibility(View.GONE);

        final LinearLayout listView = findViewById(R.id.LLSoftwareList);

        try {
            JSONArray items = new JSONArray(FileUtils.readString(activity, "software_download.json"));
            for (int i = 0; i < items.length(); i++) {
                final JSONObject item = items.getJSONObject(i);
                View row = LayoutInflater.from(activity).inflate(R.layout.software_store_item, listView, false);

                TextView tvIcon = row.findViewById(R.id.TVIcon);
                TextView tvName = row.findViewById(R.id.TVName);
                TextView tvCategory = row.findViewById(R.id.TVCategory);
                TextView tvDesc = row.findViewById(R.id.TVDesc);

                String initial = item.optString("initial", "?");
                tvIcon.setText(initial.toUpperCase());
                GradientDrawable shape = new GradientDrawable();
                shape.setShape(GradientDrawable.RECTANGLE);
                shape.setCornerRadius(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10, activity.getResources().getDisplayMetrics()));
                shape.setColor(parseColor(item.optString("color", "#607d8b")));
                tvIcon.setBackground(shape);

                tvName.setText(item.optString("name"));
                tvCategory.setText(item.optString("category"));
                tvDesc.setText(item.optString("desc"));

                final Button actionButton = row.findViewById(R.id.BTAction);
                final ProgressBar progressBar = row.findViewById(R.id.PBProgress);
                actionButton.setText(isInstalled(item) ? R.string.store_reinstall : R.string.store_install);
                actionButton.setOnClickListener((v) -> startInstall(item, actionButton, progressBar));

                listView.addView(row);
            }
        }
        catch (Exception e) {
            AppUtils.showToast(activity, R.string.download_failed);
        }

        setOnShowListener((d) -> {
            Window window = getWindow();
            if (window != null) {
                int width = (int)(activity.getResources().getDisplayMetrics().widthPixels * 0.8f);
                window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        });
    }

    private static int parseColor(String color) {
        try {
            return android.graphics.Color.parseColor(color);
        }
        catch (Exception e) {
            return 0xff607d8b;
        }
    }

    private boolean isInstalled(JSONObject item) {
        String installPath = item.optString("installPath", "");
        if (installPath.isEmpty()) return false;
        File driveC = new File(activity.getContainer().getRootDir(), ".wine/drive_c");
        return new File(driveC, installPath).exists();
    }

    private void startInstall(final JSONObject item, final Button actionButton, final ProgressBar progressBar) {
        final String url = item.optString("url");
        final String fileName = item.optString("fileName");
        final String args = item.optString("args", "");
        final File downloadsDir = new File(activity.getContainer().getUserDir(), "Downloads");
        final File target = new File(downloadsDir, fileName);

        actionButton.setEnabled(false);
        actionButton.setText(R.string.store_downloading);
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);

        Executors.newSingleThreadExecutor().execute(() -> {
            final String jsonPath = item.optString("jsonPath", "data.downloadUrl");
            final boolean success = download(url, target, jsonPath, (percent) -> activity.runOnUiThread(() -> {
                progressBar.setProgress(percent);
                actionButton.setText(activity.getString(R.string.store_downloading_percent, percent));
            }));

            activity.runOnUiThread(() -> {
                progressBar.setVisibility(View.GONE);
                actionButton.setEnabled(true);
                if (!success) {
                    actionButton.setText(R.string.store_install);
                    AppUtils.showToast(activity, R.string.download_failed);
                    return;
                }

                final String winPath = "C:\\users\\" + RootFS.USER + "\\Downloads\\" + fileName;
                if (fileName.toLowerCase().endsWith(".msi")) {
                    activity.getWinHandler().exec("msiexec", "/i \"" + winPath + "\"" + (args.isEmpty() ? "" : " " + args));
                }
                else {
                    activity.getWinHandler().exec(winPath, args.isEmpty() ? null : args);
                }
                actionButton.setText(isInstalled(item) ? R.string.store_reinstall : R.string.store_install);
                AppUtils.showToast(activity, R.string.download_complete_launching);
            });
        });
    }

    private interface ProgressCallback {
        void onProgress(int percent);
    }

    private static String readSmall(InputStream in) {
        try {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int length;
            while (buffer.size() < 16384 && (length = in.read(chunk)) > 0) buffer.write(chunk, 0, length);
            return buffer.toString("UTF-8");
        }
        catch (Exception e) {
            return "";
        }
    }

    private static String resolveJsonPath(String body, String jsonPath) {
        try {
            Object current = new JSONObject(body);
            for (String key : jsonPath.split("\\.")) {
                if (!(current instanceof JSONObject)) return "";
                current = ((JSONObject)current).opt(key);
            }
            return current instanceof String ? (String)current : "";
        }
        catch (Exception e) {
            return "";
        }
    }

    private static boolean download(String url, File target, String jsonPath, ProgressCallback callback) {
        try {
            target.getParentFile().mkdirs();
            String current = url;
            for (int redirects = 0; redirects < 6; redirects++) {
                HttpURLConnection connection = (HttpURLConnection)(new URL(current)).openConnection();
                try {
                    connection.setConnectTimeout(20000);
                    connection.setReadTimeout(30000);
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
                    int status = connection.getResponseCode();
                    if (status == HttpURLConnection.HTTP_MOVED_PERM || status == HttpURLConnection.HTTP_MOVED_TEMP ||
                        status == HttpURLConnection.HTTP_SEE_OTHER || status == 307 || status == 308) {
                        String location = connection.getHeaderField("Location");
                        if (location == null) return false;
                        current = location.startsWith("http") ? location : new URL(new URL(current), location).toString();
                        continue;
                    }
                    if (status != HttpURLConnection.HTTP_OK) return false;

                    // 有些官方下载地址返回的是 JSON（带当前版本的真实下载链接），按 jsonPath 取出来继续
                    String contentType = connection.getContentType();
                    if (contentType != null && contentType.toLowerCase().contains("json")) {
                        String body = readSmall(connection.getInputStream());
                        String resolved = resolveJsonPath(body, jsonPath);
                        if (resolved.isEmpty()) return false;
                        current = resolved.startsWith("http") ? resolved : new URL(new URL(current), resolved).toString();
                        continue;
                    }

                    final long total = connection.getContentLengthLong();
                    long downloaded = 0;
                    int lastPercent = -1;

                    try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[65536];
                        int length;
                        while ((length = in.read(buffer)) > 0) {
                            out.write(buffer, 0, length);
                            downloaded += length;
                            if (total > 0 && callback != null) {
                                int percent = (int)(downloaded * 100 / total);
                                if (percent != lastPercent) {
                                    lastPercent = percent;
                                    callback.onProgress(percent);
                                }
                            }
                        }
                    }
                    return target.length() > 0;
                }
                finally {
                    connection.disconnect();
                }
            }
            return false;
        }
        catch (Exception e) {
            target.delete();
            return false;
        }
    }
}
