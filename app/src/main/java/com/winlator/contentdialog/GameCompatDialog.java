package com.winlator.contentdialog;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.winlator.R;
import com.winlator.core.AppUtils;
import com.winlator.core.ImageLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.concurrent.Executors;

/**
 * 游戏兼容性查询：数据来自 GameNative 的公开遥测名单
 * （GameNative/gamenative-compat 的 data/worklist.json，每日重建，统计口径 Adreno + Turnip）。
 * 打开时先读本地缓存，再后台拉远端更新；首次使用需要联网一次。
 */
public class GameCompatDialog extends ContentDialog {
    private static final String WORKLIST_URL = "https://cdn.jsdelivr.net/gh/GameNative/gamenative-compat@main/data/worklist.json";
    private static final String CACHE_FILE = "game_compat.json";

    private final Context context;
    private final EditText etQuery;
    private final TextView tvStatus;
    private final LinearLayout listView;
    private JSONArray games;
    private boolean loading = false;

    public GameCompatDialog(final Context context) {
        super(context, R.layout.game_compat_dialog);
        this.context = context;
        setTitle(R.string.game_compat);
        setIcon(R.drawable.icon_help);
        findViewById(R.id.BTConfirm).setVisibility(View.GONE);

        etQuery = findViewById(R.id.ETQuery);
        tvStatus = findViewById(R.id.TVStatus);
        listView = findViewById(R.id.LLCompatList);

        JSONArray cached = readCache();
        if (cached != null) {
            games = cached;
            render("");
        }
        else {
            tvStatus.setText(R.string.game_compat_loading);
        }

        etQuery.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                render(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        fetchRemote();

        setOnShowListener((d) -> {
            Window window = getWindow();
            if (window != null) {
                android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
                window.setLayout((int)(metrics.widthPixels * 0.92f), (int)(metrics.heightPixels * 0.85f));
            }
        });
    }

    private void fetchRemote() {
        if (loading) return;
        loading = true;
        tvStatus.setText(R.string.game_compat_loading);

        Executors.newSingleThreadExecutor().execute(() -> {
            JSONArray compact = downloadWorklist();
            loading = false;
            if (compact == null) {
                if (games == null) tvStatus.setText(R.string.game_compat_load_failed);
                return;
            }
            writeCache(compact);
            games = compact;
            if (context instanceof android.app.Activity) {
                ((android.app.Activity)context).runOnUiThread(() -> {
                    if (isShowing()) render(etQuery.getText().toString());
                });
            }
        });
    }

    private JSONArray downloadWorklist() {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection)(new URL(WORKLIST_URL)).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Winlator-zh-CN");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;

            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] chunk = new byte[16384];
                int length;
                while ((length = in.read(chunk)) > 0) buffer.write(chunk, 0, length);
            }
            JSONArray source = new JSONObject(buffer.toString("UTF-8")).optJSONArray("games");
            if (source == null) return null;

            JSONArray compact = new JSONArray();
            for (int i = 0; i < source.length(); i++) {
                JSONObject item = source.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name");
                if (name.isEmpty()) continue;
                JSONObject row = new JSONObject();
                row.put("n", name);
                row.put("v", item.optString("verdict"));
                row.put("t", item.optInt("ratings"));
                row.put("s", item.optInt("one_star_pct", -1));
                row.put("r", item.optInt("users_rendered_pct", -1));
                row.put("q", item.optString("top_reason", ""));
                row.put("a", item.optString("app_id", ""));
                compact.put(row);
            }
            return compact.length() > 0 ? compact : null;
        }
        catch (Exception e) {
            return null;
        }
        finally {
            if (connection != null) connection.disconnect();
        }
    }

    private File cacheFile() {
        return new File(context.getCacheDir(), CACHE_FILE);
    }

    private JSONArray readCache() {
        try {
            File file = cacheFile();
            if (!file.isFile()) return null;
            JSONArray items = new JSONArray(com.winlator.core.FileUtils.readString(file));
            return items.length() > 0 ? items : null;
        }
        catch (Exception e) {
            return null;
        }
    }

    private void writeCache(JSONArray items) {
        try (FileOutputStream out = new FileOutputStream(cacheFile())) {
            out.write(items.toString().getBytes("UTF-8"));
        }
        catch (Exception e) {
            // 缓存写失败不影响使用
        }
    }

    private void render(String query) {
        if (games == null) return;

        listView.removeAllViews();
        String needle = query == null ? "" : query.trim().toLowerCase();

        ArrayList<JSONObject> matched = new ArrayList<>();
        for (int i = 0; i < games.length(); i++) {
            JSONObject item = games.optJSONObject(i);
            if (item == null) continue;
            if (needle.isEmpty() || item.optString("n").toLowerCase().contains(needle)) matched.add(item);
        }
        Collections.sort(matched, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Integer.compare(b.optInt("t"), a.optInt("t"));
            }
        });

        final int limit = needle.isEmpty() ? 40 : 60;
        for (int i = 0; i < Math.min(limit, matched.size()); i++) {
            JSONObject item = matched.get(i);

            View row = LayoutInflater.from(context).inflate(R.layout.game_compat_item, listView, false);
            TextView tvName = row.findViewById(R.id.TVName);
            TextView tvVerdict = row.findViewById(R.id.TVVerdict);
            TextView tvStats = row.findViewById(R.id.TVStats);
            ImageView ivIcon = row.findViewById(R.id.IVIcon);

            tvName.setText(item.optString("n"));

            String steamId = item.optString("a", "");
            if (steamId.startsWith("STEAM_")) {
                String appId = steamId.substring(6);
                if (appId.matches("[0-9]+")) {
                    ImageLoader.load(ivIcon, "https://cdn.cloudflare.steamstatic.com/steam/apps/"+appId+"/header.jpg");
                }
            }

            String verdict = item.optString("v");
            tvVerdict.setText(verdictLabel(verdict));
            tvVerdict.setTextColor(0xff000000 | verdictColor(verdict));

            StringBuilder stats = new StringBuilder();
            stats.append("评分 ").append(item.optInt("t"));
            int oneStar = item.optInt("s", -1);
            if (oneStar >= 0) stats.append(" · 一星 ").append(oneStar).append('%');
            int rendered = item.optInt("r", -1);
            if (rendered >= 0) stats.append(" · 渲染 ").append(rendered).append('%');
            String reason = reasonLabel(item.optString("q"));
            if (!reason.isEmpty()) stats.append(" · 常见问题：").append(reason);
            tvStats.setText(stats.toString());

            listView.addView(row);
        }

        String status = context.getString(R.string.game_compat_status, matched.size(), games.length());
        if (matched.isEmpty()) status = context.getString(R.string.game_compat_no_match);
        tvStatus.setText(status);
    }

    private String verdictLabel(String verdict) {
        switch (verdict) {
            case "WORKS": return context.getString(R.string.game_compat_works);
            case "MIXED": return context.getString(R.string.game_compat_mixed);
            case "FIRST_RUN_FRICTION": return context.getString(R.string.game_compat_friction);
            case "LIKELY_BROKEN": return context.getString(R.string.game_compat_likely_broken);
            case "BROKEN": return context.getString(R.string.game_compat_broken);
            case "FIX_PENDING": return context.getString(R.string.game_compat_fix_pending);
            default: return verdict;
        }
    }

    private static int verdictColor(String verdict) {
        switch (verdict) {
            case "WORKS": return 0x4caf50;
            case "MIXED": return 0xffb300;
            case "FIRST_RUN_FRICTION": return 0xff9800;
            case "LIKELY_BROKEN": return 0xf44336;
            case "BROKEN": return 0xd32f2f;
            case "FIX_PENDING": return 0x9c27b0;
            default: return 0x9e9e9e;
        }
    }

    private String reasonLabel(String reason) {
        switch (reason) {
            case "does_not_open": return "打不开";
            case "no_graphics": return "黑屏/无画面";
            case "graphics_glitches": return "画面异常";
            case "controller_issues": return "手柄问题";
            case "directx_error": return "DirectX 错误";
            case "audio_glitches": return "声音异常";
            default: return "";
        }
    }
}
