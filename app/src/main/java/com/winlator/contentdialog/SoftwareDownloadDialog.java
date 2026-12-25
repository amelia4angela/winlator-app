package com.winlator.contentdialog;

import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;
import com.winlator.core.PreloaderDialog;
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
 * 常用软件按需下载：列出 assets/software_download.json 里的条目，点一下就用 Android 侧网络
 * 下载安装包到当前容器的 C:/users/xuser/Downloads，再通过 WinHandler 在 Wine 会话里启动安装程序。
 * 不预置任何二进制到 APK（APK 不变大），不装就不下载、不启动。
 */
public class SoftwareDownloadDialog extends ContentDialog {
    private final XServerDisplayActivity activity;

    public SoftwareDownloadDialog(final XServerDisplayActivity activity) {
        super(activity, R.layout.software_download_dialog);
        this.activity = activity;
        setTitle(R.string.software_download);
        setIcon(R.drawable.icon_install);
        findViewById(R.id.BTConfirm).setVisibility(View.GONE);

        final LinearLayout listView = findViewById(R.id.LLSoftwareList);

        try {
            JSONArray items = new JSONArray(FileUtils.readString(activity, "software_download.json"));
            for (int i = 0; i < items.length(); i++) {
                final JSONObject item = items.getJSONObject(i);
                Button button = new Button(activity);
                button.setText(item.getString("name"));
                button.setAllCaps(false);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.setMargins(0, 0, 0, (int)android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 6, activity.getResources().getDisplayMetrics()));
                button.setLayoutParams(params);
                button.setOnClickListener((v) -> {
                    ContentDialog.confirm(activity, R.string.confirm_download_software, () -> {
                        dismiss();
                        downloadAndInstall(item);
                    });
                });
                listView.addView(button);
            }
        }
        catch (Exception e) {
            AppUtils.showToast(activity, R.string.download_failed);
        }
    }

    private void downloadAndInstall(final JSONObject item) {
        final String url = item.optString("url");
        final String fileName = item.optString("fileName");
        final String args = item.optString("args", "");
        final File downloadsDir = new File(activity.getContainer().getUserDir(), "Downloads");
        final File target = new File(downloadsDir, fileName);

        final PreloaderDialog preloaderDialog = new PreloaderDialog(activity);
        preloaderDialog.show(R.string.downloading_software);

        Executors.newSingleThreadExecutor().execute(() -> {
            final boolean success = download(url, target);
            activity.runOnUiThread(() -> {
                preloaderDialog.close();
                if (!success) {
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
                AppUtils.showToast(activity, R.string.download_complete_launching);
            });
        });
    }

    private static boolean download(String url, File target) {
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

                    try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[65536];
                        int length;
                        while ((length = in.read(buffer)) > 0) out.write(buffer, 0, length);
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
