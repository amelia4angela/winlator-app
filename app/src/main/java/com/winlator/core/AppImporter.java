package com.winlator.core;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 「导入安装包」：从手机存储选一个 exe / msi / zip，拷进容器 C:/Downloads，
 * zip 会自动解压到同名目录（先按 UTF-8 读，乱码改用 GBK），然后列出里面的安装程序给用户选。
 * 单文件 exe/msi 直接跑。所有路径都过 canonical 校验，防止 zip 逃逸。
 */
public final class AppImporter {
    public interface Callback {
        void onDone(boolean success, List<String> installerPaths);
    }

    private static final int MAX_EXES = 20;

    public static void importPackage(Context context, Uri uri, File driveC, Callback callback) {
        try {
            File downloads = new File(driveC, "Downloads");
            if (!downloads.isDirectory() && !downloads.mkdirs()) {
                callback.onDone(false, null);
                return;
            }

            String displayName = queryDisplayName(context, uri);
            if (displayName == null || displayName.isEmpty()) displayName = "imported.bin";
            File target = uniqueFile(downloads, displayName);

            try (InputStream in = context.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(target)) {
                if (in == null) {
                    callback.onDone(false, null);
                    return;
                }
                byte[] buffer = new byte[65536];
                int length;
                while ((length = in.read(buffer)) > 0) out.write(buffer, 0, length);
            }

            String lower = target.getName().toLowerCase();
            String root = driveC.getAbsolutePath();

            if (lower.endsWith(".zip")) {
                File extractDir = new File(downloads, target.getName().substring(0, target.getName().length() - 4));
                extractDir.mkdirs();
                extractZip(target, extractDir);
                List<String> installers = findInstallers(extractDir, root, 0, new ArrayList<>());
                callback.onDone(!installers.isEmpty(), installers);
            }
            else if (lower.endsWith(".exe") || lower.endsWith(".msi")) {
                List<String> installers = new ArrayList<>();
                installers.add("C:\\" + target.getAbsolutePath().substring(root.length() + 1).replace('/', '\\'));
                callback.onDone(true, installers);
            }
            else {
                callback.onDone(false, null);
            }
        }
        catch (Exception e) {
            callback.onDone(false, null);
        }
    }

    private static String queryDisplayName(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        }
        catch (Exception ignored) {
        }
        String path = uri.getLastPathSegment();
        if (path == null) return null;
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private static File uniqueFile(File dir, String name) {
        File file = new File(dir, name);
        if (!file.exists()) return file;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            file = new File(dir, base + " (" + i + ")" + ext);
            if (!file.exists()) return file;
        }
        return new File(dir, base + "-" + System.currentTimeMillis() + ext);
    }

    private static void extractZip(File zipFile, File destDir) throws IOException {
        try {
            doExtract(zipFile, destDir, null);
        }
        catch (Exception e) {
            // 文件名不是 UTF-8（中文 zip 常见 GBK），重试一次
            clearDir(destDir);
            doExtract(zipFile, destDir, Charset.forName("GBK"));
        }
    }

    private static void doExtract(File zipFile, File destDir, Charset charset) throws IOException {
        String destRoot = destDir.getCanonicalPath();
        try (ZipFile zip = charset == null ? new ZipFile(zipFile) : new ZipFile(zipFile, charset)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                File outFile = new File(destDir, entry.getName());
                String canonical = outFile.getCanonicalPath();
                if (!canonical.equals(destRoot) && !canonical.startsWith(destRoot + File.separator)) continue;
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                    continue;
                }
                File parent = outFile.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = zip.getInputStream(entry); FileOutputStream out = new FileOutputStream(outFile)) {
                    byte[] buffer = new byte[65536];
                    int length;
                    while ((length = in.read(buffer)) > 0) out.write(buffer, 0, length);
                }
            }
        }
    }

    private static void clearDir(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) clearDir(child);
            child.delete();
        }
    }

    private static List<String> findInstallers(File dir, String driveCRoot, int depth, List<String> found) {
        if (found.size() >= MAX_EXES) return found;
        File[] children = dir.listFiles();
        if (children == null) return found;
        // 优先 setup/install 名字排前面
        List<File> exes = new ArrayList<>();
        for (File child : children) {
            if (child.isFile()) {
                String name = child.getName().toLowerCase();
                if (name.endsWith(".exe") || name.endsWith(".msi")) exes.add(child);
            }
        }
        java.util.Collections.sort(exes, (a, b) -> {
            int pa = installerRank(a.getName());
            int pb = installerRank(b.getName());
            return pa != pb ? Integer.compare(pa, pb) : a.getName().compareToIgnoreCase(b.getName());
        });
        for (File exe : exes) {
            if (found.size() >= MAX_EXES) return found;
            found.add("C:\\" + exe.getAbsolutePath().substring(driveCRoot.length() + 1).replace('/', '\\'));
        }
        if (depth >= 2) return found;
        for (File child : children) {
            if (child.isDirectory()) findInstallers(child, driveCRoot, depth + 1, found);
        }
        return found;
    }

    private static int installerRank(String name) {
        String lower = name.toLowerCase();
        if (lower.startsWith("setup") || lower.contains("setup")) return 0;
        if (lower.startsWith("install") || lower.contains("install")) return 1;
        return 2;
    }
}
