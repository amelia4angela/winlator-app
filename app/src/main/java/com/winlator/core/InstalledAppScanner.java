package com.winlator.core;

import java.io.File;
import java.util.ArrayList;

/**
 * 扫描容器 drive_c，找出「装了哪些软件」：
 * Program Files / Program Files (x86) / users/*​/AppData/Local/Programs / drive_c 顶层目录，
 * 一层层往下找（最多 3 级，比如 Tencent/WeChat），哪个目录里有 exe 就算一个软件；
 * 同时在目录（及下一级）里找卸载程序（名字带 unins / uninst）。
 * 纯文件系统扫描，不依赖商店目录，自己导入装的软件也能列出来。
 */
public class InstalledAppScanner {
    public static class App {
        public String name;
        public String dirRel;          // Program Files/Foo（相对 drive_c）
        public String exeRel;          // 主程序，可为 null
        public String uninstallerRel;  // 卸载程序，可为 null
    }

    private static final int MAX_DIRS = 6000;
    private static final String[] SKIP_NAMES = {
        "common files", "windowsapps", "modifiablewindowsapps", "internet explorer",
        "windows defender", "windows mail", "windows media player", "windows nt",
        "uninstall information", "reference assemblies", "dotnet", "microsoft",
        "temp", "packages", "wpsystem", "$recycle.bin", "system volume information",
        "programdata"
    };
    private static final String[] ROOT_SKIP = {
        "windows", "users", "program files", "program files (x86)", "programdata",
        "$recycle.bin", "system volume information"
    };

    public static ArrayList<App> scan(File driveC) {
        ArrayList<App> result = new ArrayList<>();
        if (driveC == null || !driveC.isDirectory()) return result;
        int[] budget = {MAX_DIRS};

        for (String rootName : new String[]{"Program Files", "Program Files (x86)"}) {
            File root = new File(driveC, rootName);
            if (root.isDirectory()) collect(root, 1, result, budget, driveC);
        }

        File users = new File(driveC, "users");
        if (users.isDirectory()) {
            for (File user : safeList(users)) {
                if (!user.isDirectory()) continue;
                File programs = new File(user, "AppData/Local/Programs");
                if (programs.isDirectory()) collect(programs, 1, result, budget, driveC);
            }
        }

        // drive_c 顶层（很多老软件默认装到 C:\Foo）
        for (File dir : safeList(driveC)) {
            if (!dir.isDirectory()) continue;
            if (isRootSkipped(dir.getName())) continue;
            if (budget[0]-- <= 0) break;
            String exe = findMainExe(dir);
            if (exe != null) result.add(build(dir, exe, driveC));
            else collect(dir, 1, result, budget, driveC);
        }
        return result;
    }

    private static void collect(File root, int level, ArrayList<App> result, int[] budget, File driveC) {
        for (File dir : safeList(root)) {
            if (!dir.isDirectory()) continue;
            if (isSkipped(dir.getName())) continue;
            if (budget[0]-- <= 0) return;
            String exe = findMainExe(dir);
            if (exe != null) {
                result.add(build(dir, exe, driveC));
                continue;
            }
            if (level < 3) collect(dir, level + 1, result, budget, driveC);
        }
    }

    private static App build(File dir, String exe, File driveC) {
        String root = driveC.getAbsolutePath();
        App app = new App();
        app.name = dir.getName();
        app.dirRel = rel(dir, root);
        app.exeRel = rel(new File(dir, exe), root);
        app.uninstallerRel = findUninstallerRel(dir, root);
        return app;
    }

    private static String rel(File file, String root) {
        String path = file.getAbsolutePath();
        if (path.startsWith(root)) {
            path = path.substring(root.length());
            while (path.startsWith("/")) path = path.substring(1);
        }
        return path;
    }

    private static File[] safeList(File dir) {
        File[] files = dir.listFiles();
        return files != null ? files : new File[0];
    }

    private static boolean isSkipped(String name) {
        String lower = name.toLowerCase();
        for (String skip : SKIP_NAMES) {
            if (lower.equals(skip)) return true;
        }
        return false;
    }

    private static boolean isRootSkipped(String name) {
        String lower = name.toLowerCase();
        for (String skip : ROOT_SKIP) {
            if (lower.equals(skip)) return true;
        }
        return false;
    }

    /** 目录里挑一个像主程序的 exe（排除 unins/uninst/setup 之类） */
    private static String findMainExe(File dir) {
        String[] names = dir.list();
        if (names == null) return null;
        String folder = dir.getName().toLowerCase();
        String best = null;
        int bestRank = 99;
        for (String name : names) {
            String lower = name.toLowerCase();
            if (!lower.endsWith(".exe")) continue;
            int rank = rankExe(lower, folder);
            if (rank < bestRank) {
                bestRank = rank;
                best = name;
            }
        }
        return best;
    }

    private static int rankExe(String lower, String folder) {
        if (lower.startsWith("unins") || lower.startsWith("uninst")) return 99;
        if (lower.startsWith("setup") || lower.startsWith("install") || lower.startsWith("vcredist")
                || lower.startsWith("dxsetup") || lower.startsWith("redist")) return 99;
        if (lower.contains("crash") || lower.contains("report") || lower.contains("update")
                || lower.contains("helper") || lower.contains("service") || lower.contains("updater")) return 5;
        String base = lower.substring(0, lower.length() - 4);
        if (base.equals(folder) || lower.startsWith(folder)) return 0;
        if (base.contains("launcher") || base.contains("main") || base.contains("start")) return 1;
        return 2;
    }

    private static String findUninstallerRel(File dir, String root) {
        String found = searchUninstaller(dir, 0);
        return found != null ? rel(new File(found), root) : null;
    }

    private static String searchUninstaller(File dir, int depth) {
        String[] names = dir.list();
        if (names != null) {
            for (String name : names) {
                String lower = name.toLowerCase();
                if (lower.contains("unins") || lower.contains("uninst") || lower.contains("卸载")) {
                    if (lower.endsWith(".exe") || lower.endsWith(".msi")) {
                        return new File(dir, name).getAbsolutePath();
                    }
                }
            }
        }
        if (depth >= 1) return null;
        String[] children = dir.list();
        if (children == null) return null;
        for (String child : children) {
            File sub = new File(dir, child);
            if (sub.isDirectory()) {
                String found = searchUninstaller(sub, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }
}
