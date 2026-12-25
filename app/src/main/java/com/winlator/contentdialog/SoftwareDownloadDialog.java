package com.winlator.contentdialog;

import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.core.AppUtils;
import com.winlator.core.FileUtils;
import com.winlator.core.ImageLoader;
import com.winlator.core.InstalledAppScanner;
import com.winlator.xenvironment.RootFS;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.Executors;

/**
 * 应用商店式界面：列出软件目录（图标方块、名称、分类、简介、安装按钮）。
 *
 * 目录来源优先级：远端目录（静态 JSON，从 GitHub/jsDelivr 拉）→ 本地缓存 → APK 内置 assets。
 * 打开时先用缓存/内置立刻显示，再后台拉远端，有变化就刷新列表并写入缓存。
 * 点「安装」→ Android 侧网络下载安装包到当前容器 C:/users/xuser/Downloads → WinHandler 在当前
 * Wine 会话里启动安装程序（.msi 走 msiexec）。APK 不预置任何安装包，不点不下载、不启动。
 */
public class SoftwareDownloadDialog extends ContentDialog {
    private static final String[] CATALOG_URLS = {
        "https://cdn.jsdelivr.net/gh/amelia4angela/winlator-app@zh-cn/app/src/main/assets/software_download.json",
        "https://raw.githubusercontent.com/amelia4angela/winlator-app/zh-cn/app/src/main/assets/software_download.json"
    };
    private static final String CACHE_FILE = "software_catalog.json";

    private final XServerDisplayActivity activity;
    private final LinearLayout listView;
    private String shownCatalog;
    private JSONArray catalog;
    private boolean installedMode = false;
    private TextView installedToggle;
    private int catalogVersion = -1;
    private int renderToken = 0;

    /** 目录文档：{"version": N, "apps": [...]}（旧版是裸数组，version 视为 0） */
    private static class Catalog {
        JSONArray items;
        int version;
    }

    public SoftwareDownloadDialog(final XServerDisplayActivity activity) {
        super(activity, R.layout.software_download_dialog);
        this.activity = activity;
        setTitle(R.string.software_store);
        setIcon(R.drawable.icon_install);
        findViewById(R.id.BTConfirm).setVisibility(View.GONE);

        listView = findViewById(R.id.LLSoftwareList);

        // 页签放到标题栏右侧空白处：已安装/商店 切换 + 导入
        LinearLayout titleBar = findViewById(R.id.LLTitleBar);
        if (titleBar != null && titleBar.getChildCount() > 0 && titleBar.getChildAt(0) instanceof LinearLayout) {
            LinearLayout titleRow = (LinearLayout)titleBar.getChildAt(0);
            View spacer = new View(activity);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
            titleRow.addView(spacer);

            installedToggle = makeTitleAction(activity.getString(R.string.store_tab_installed), (v) -> {
                installedMode = !installedMode;
                installedToggle.setText(installedMode ? R.string.store_tab_all : R.string.store_tab_installed);
                if (catalog != null) renderItems(catalog);
            });
            titleRow.addView(installedToggle);

            titleRow.addView(makeTitleAction(activity.getString(R.string.store_import), (v) -> {
                ContentDialog dialog = new ContentDialog(activity);
                dialog.setTitle(R.string.store_import);
                dialog.setMessage(R.string.store_import_help);
                dialog.setOnConfirmCallback(() -> {
                    dismiss();
                    activity.startImportPackage();
                });
                dialog.show();
            }));
        }

        Catalog cached = readCachedCatalog();
        Catalog asset = readAssetCatalog();
        if (cached == null || (asset != null && asset.version > cached.version)) cached = asset;
        if (cached != null) {
            catalogVersion = cached.version;
            renderItems(cached.items);
        }

        Executors.newSingleThreadExecutor().execute(() -> {
            final Catalog remote = fetchCatalog();
            if (remote == null) return;
            // CDN（jsDelivr）可能还在发旧版缓存：版本号不比当前新就直接忽略
            if (remote.version <= catalogVersion) return;
            writeCache(remote);
            activity.runOnUiThread(() -> {
                if (isShowing()) {
                    catalogVersion = remote.version;
                    renderItems(remote.items);
                }
            });
        });

        setOnShowListener((d) -> {
            Window window = getWindow();
            if (window != null) {
                android.util.DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
                window.setLayout((int)(metrics.widthPixels * 0.92f), (int)(metrics.heightPixels * 0.85f));
            }
        });
    }

    private TextView makeTitleAction(String text, View.OnClickListener listener) {
        final int dp = (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, activity.getResources().getDisplayMetrics());
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(AppUtils.getThemeColor(activity, R.attr.colorAccent));
        tv.setPadding(dp * 8, dp * 6, dp * 8, dp * 6);
        tv.setClickable(true);
        TypedValue outValue = new TypedValue();
        if (activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)) {
            tv.setBackgroundResource(outValue.resourceId);
        }
        tv.setOnClickListener(listener);
        return tv;
    }

    private void renderItems(JSONArray items) {
        listView.removeAllViews();
        final int token = ++renderToken;
        catalog = items;
        shownCatalog = items.toString();

        String currentCategory = null;
        final int dp = (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, activity.getResources().getDisplayMetrics());

        for (int i = 0; i < items.length(); i++) {
            final JSONObject item = items.optJSONObject(i);
            if (item == null || item.optString("name").isEmpty() || item.optString("url").isEmpty()) continue;

            if (installedMode && !isInstalled(item)) continue;

            // 分类小标题：同一分类只出现一次（已安装模式下不显示）
            String category = item.optString("category");
            if (!installedMode && !category.isEmpty() && !category.equals(currentCategory)) {
                currentCategory = category;
                TextView header = new TextView(activity);
                header.setText(category);
                header.setTextSize(13);
                header.setTextColor(0xff8a8a8a);
                header.setPadding(dp * 2, dp * 10, 0, dp * 2);
                listView.addView(header);
            }

            View row = LayoutInflater.from(activity).inflate(R.layout.software_store_item, listView, false);

            TextView tvIcon = row.findViewById(R.id.TVIcon);
            TextView tvName = row.findViewById(R.id.TVName);
            TextView tvCategory = row.findViewById(R.id.TVCategory);
            TextView tvDesc = row.findViewById(R.id.TVDesc);

            tvIcon.setText(item.optString("initial", "?").toUpperCase());
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.RECTANGLE);
            shape.setCornerRadius(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10, activity.getResources().getDisplayMetrics()));
            shape.setColor(parseColor(item.optString("color", "#607d8b")));
            tvIcon.setBackground(shape);

            tvName.setText(item.optString("name"));
            tvCategory.setText("");

            final String iconUrl = item.optString("icon", "");
            if (!iconUrl.isEmpty()) {
                final ImageView ivIcon = row.findViewById(R.id.IVIcon);
                ImageLoader.load(iconUrl, activity, (bitmap) -> {
                    if (bitmap != null) {
                        ivIcon.setImageBitmap(bitmap);
                        ivIcon.setVisibility(View.VISIBLE);
                        tvIcon.setVisibility(View.INVISIBLE);
                    }
                });
            }
            tvDesc.setText(installedMode ? item.optString("installPath") : item.optString("desc"));

            final Button actionButton = row.findViewById(R.id.BTAction);
            final ProgressBar progressBar = row.findViewById(R.id.PBProgress);
            if (installedMode) {
                actionButton.setText(R.string.store_uninstall);
                actionButton.setOnClickListener((v) -> uninstall(item));
            }
            else {
                actionButton.setText(isInstalled(item) ? R.string.store_reinstall : R.string.store_install);
                actionButton.setOnClickListener((v) -> startInstall(item, actionButton, progressBar));
            }

            listView.addView(row);
        }

        if (installedMode) appendScannedApps(token, dp);
    }

    private static String installDirRel(String installPath) {
        if (installPath == null || installPath.isEmpty()) return null;
        int slash = installPath.lastIndexOf('/');
        return slash > 0 ? installPath.substring(0, slash) : null;
    }

    /** 已安装模式：后台扫 drive_c，把不在商店目录里的软件也列出来（导入装的、自己装的） */
    private void appendScannedApps(final int token, final int dp) {
        final HashSet<String> knownDirs = new HashSet<>();
        if (catalog != null) {
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject item = catalog.optJSONObject(i);
                if (item == null) continue;
                String dir = installDirRel(item.optString("installPath", ""));
                if (dir != null) knownDirs.add(dir.toLowerCase());
            }
        }

        final TextView scanning = new TextView(activity);
        scanning.setText(R.string.store_scanning);
        scanning.setTextSize(12);
        scanning.setTextColor(0xff8a8a8a);
        scanning.setPadding(dp * 2, dp * 10, 0, dp * 2);
        listView.addView(scanning);

        Executors.newSingleThreadExecutor().execute(() -> {
            final ArrayList<InstalledAppScanner.App> apps = InstalledAppScanner.scan(driveC());
            activity.runOnUiThread(() -> {
                if (token != renderToken || !isShowing()) return;
                listView.removeView(scanning);
                for (InstalledAppScanner.App app : apps) {
                    if (knownDirs.contains(app.dirRel.toLowerCase())) continue;
                    addScannedRow(app);
                }
                if (listView.getChildCount() == 0) {
                    TextView empty = new TextView(activity);
                    empty.setText(R.string.store_installed_empty);
                    empty.setTextColor(0xff8a8a8a);
                    empty.setTextSize(13);
                    empty.setPadding(dp * 2, dp * 12, 0, 0);
                    listView.addView(empty);
                }
            });
        });
    }

    private void addScannedRow(final InstalledAppScanner.App app) {
        View row = LayoutInflater.from(activity).inflate(R.layout.software_store_item, listView, false);

        TextView tvIcon = row.findViewById(R.id.TVIcon);
        TextView tvName = row.findViewById(R.id.TVName);
        TextView tvCategory = row.findViewById(R.id.TVCategory);
        TextView tvDesc = row.findViewById(R.id.TVDesc);

        String letter = app.name.isEmpty() ? "?" : app.name.substring(0, 1).toUpperCase();
        tvIcon.setText(letter);
        int[] palette = {0xff5b8def, 0xff3d6fd6, 0xff00a870, 0xffe2762c, 0xff8e5bd8, 0xffd84f6a, 0xff20a4b8, 0xff607d8b};
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10, activity.getResources().getDisplayMetrics()));
        shape.setColor(palette[Math.abs(app.name.hashCode()) % palette.length]);
        tvIcon.setBackground(shape);

        tvName.setText(app.name);
        tvCategory.setText("");
        tvDesc.setText(app.dirRel);

        Button actionButton = row.findViewById(R.id.BTAction);
        actionButton.setText(R.string.store_uninstall);
        actionButton.setOnClickListener((v) -> uninstallScanned(app));

        listView.addView(row);
    }

    private void uninstallScanned(final InstalledAppScanner.App app) {
        ContentDialog.confirm(activity, R.string.store_uninstall_confirm, () -> {
            if (app.uninstallerRel != null) {
                activity.getWinHandler().exec("C:\\" + app.uninstallerRel.replace('/', '\\'), "");
                AppUtils.showToast(activity, R.string.store_uninstall_started);
                return;
            }
            ContentDialog.confirm(activity, R.string.store_uninstall_delete_dir, () -> {
                File dir = new File(driveC(), app.dirRel);
                if (dir.isDirectory() && FileUtils.delete(dir)) {
                    AppUtils.showToast(activity, R.string.store_uninstall_deleted);
                }
                else {
                    AppUtils.showToast(activity, R.string.store_uninstall_not_found);
                }
                if (installedMode && catalog != null) renderItems(catalog);
            });
        });
    }

    private File driveC() {
        return new File(activity.getContainer().getRootDir(), ".wine/drive_c");
    }

    /** 在安装目录里找卸载程序（unins000.exe / Uninstall.exe / uninst.exe，含一级子目录） */
    private String findUninstaller(String installPath) {
        if (installPath == null || installPath.isEmpty()) return null;
        File driveC = driveC();
        File target = new File(driveC, installPath);
        File dir = target.isDirectory() ? target : target.getParentFile();
        if (dir == null || !dir.isDirectory()) return null;

        String[] names = {"unins000.exe", "unins001.exe", "Uninstall.exe", "uninstall.exe", "uninst.exe"};
        String found = searchUninstaller(dir, names, 0);
        if (found == null) return null;
        String root = driveC.getAbsolutePath();
        String abs = found.substring(root.length() + 1).replace('/', '\\');
        return "C:\\" + abs;
    }

    private static String searchUninstaller(File dir, String[] names, int depth) {
        for (String name : names) {
            File f = new File(dir, name);
            if (f.isFile()) return f.getAbsolutePath();
        }
        // 名字里带 unins / uninst / 卸载 的都算（wpsuninst.exe、uninstall_x64.exe 等）
        File[] all = dir.listFiles();
        if (all != null) {
            for (File f : all) {
                if (!f.isFile()) continue;
                String n = f.getName().toLowerCase();
                if ((n.endsWith(".exe") || n.endsWith(".msi")) && (n.contains("unins") || n.contains("uninst") || n.contains("卸载"))) {
                    return f.getAbsolutePath();
                }
            }
        }
        if (depth >= 1) return null;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    String found = searchUninstaller(child, names, depth + 1);
                    if (found != null) return found;
                }
            }
        }
        return null;
    }

    private void uninstall(final JSONObject item) {
        final String installPath = item.optString("installPath", "");
        ContentDialog.confirm(activity, R.string.store_uninstall_confirm, () -> {
            String uninstaller = findUninstaller(installPath);
            if (uninstaller != null) {
                activity.getWinHandler().exec(uninstaller, "");
                AppUtils.showToast(activity, R.string.store_uninstall_started);
                return;
            }
            // 找不到卸载程序：退回到直接删除安装目录
            ContentDialog.confirm(activity, R.string.store_uninstall_delete_dir, () -> {
                File target = new File(driveC(), installPath);
                File dir = target.isDirectory() ? target : target.getParentFile();
                if (dir != null && dir.isDirectory() && FileUtils.delete(dir)) {
                    AppUtils.showToast(activity, R.string.store_uninstall_deleted);
                }
                else {
                    AppUtils.showToast(activity, R.string.store_uninstall_not_found);
                }
                if (catalog != null) renderItems(catalog);
            });
        });
    }

    private static Catalog parseCatalog(String text) {
        try {
            text = text.trim();
            Catalog catalog = new Catalog();
            if (text.startsWith("[")) {
                catalog.items = new JSONArray(text);
                catalog.version = 0;
            }
            else {
                JSONObject object = new JSONObject(text);
                catalog.items = object.optJSONArray("apps");
                catalog.version = object.optInt("version", 0);
            }
            return catalog.items != null && catalog.items.length() > 0 ? catalog : null;
        }
        catch (Exception e) {
            return null;
        }
    }

    private Catalog readAssetCatalog() {
        try {
            return parseCatalog(FileUtils.readString(activity, "software_download.json"));
        }
        catch (Exception e) {
            return null;
        }
    }

    private File cacheFile() {
        return new File(activity.getCacheDir(), CACHE_FILE);
    }

    private Catalog readCachedCatalog() {
        try {
            File file = cacheFile();
            if (!file.isFile()) return null;
            return parseCatalog(FileUtils.readString(file));
        }
        catch (Exception e) {
            return null;
        }
    }

    private void writeCache(Catalog catalog) {
        try {
            JSONObject object = new JSONObject();
            object.put("version", catalog.version);
            object.put("apps", catalog.items);
            FileOutputStream out = new FileOutputStream(cacheFile());
            try {
                out.write(object.toString().getBytes("UTF-8"));
            }
            finally {
                out.close();
            }
        }
        catch (Exception e) {
            // 缓存写失败不影响使用，下次继续用内置/上次缓存
        }
    }

    private Catalog fetchCatalog() {
        for (String url : CATALOG_URLS) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection)(new URL(url)).openConnection();
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(8000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Winlator-zh-CN");
                if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) continue;

                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                try (InputStream in = connection.getInputStream()) {
                    byte[] chunk = new byte[8192];
                    int length;
                    while (buffer.size() < 524288 && (length = in.read(chunk)) > 0) buffer.write(chunk, 0, length);
                }
                Catalog catalog = parseCatalog(buffer.toString("UTF-8"));
                if (catalog != null) return catalog;
            }
            catch (Exception e) {
                // 试下一个源
            }
            finally {
                if (connection != null) connection.disconnect();
            }
        }
        return null;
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
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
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

    /** 下完检查文件头：PE (MZ)、MSI (D0CF11E0) 或 ZIP (PK)，防止把 HTML 错误页当安装包 */
    private static boolean looksLikeInstaller(File file) {
        try {
            try (InputStream in = new java.io.FileInputStream(file)) {
                byte[] head = new byte[4];
                if (in.read(head) < 2) return false;
                if (head[0] == 'M' && head[1] == 'Z') return true;
                if ((head[0] & 0xff) == 0xD0 && (head[1] & 0xff) == 0xCF && (head[2] & 0xff) == 0x11 && (head[3] & 0xff) == 0xE0) return true;
                if (head[0] == 'P' && head[1] == 'K') return true;
                return false;
            }
        }
        catch (Exception e) {
            return false;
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

                    if (target.length() == 0 || !looksLikeInstaller(target)) {
                        target.delete();
                        return false;
                    }
                    return true;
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
