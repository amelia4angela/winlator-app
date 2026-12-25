package com.winlator;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.winlator.core.AnimeWallpaper;
import com.winlator.core.AppUtils;
import com.winlator.core.AppWallpaper;

/**
 * 主题页面（与设置同级）：外观（浅色/深色、对比度、强调色）+ 应用壁纸。
 * 所有选项改了立即保存并重启到本页，不再依赖设置页底部的「确认」。
 */
public class ThemeFragment extends Fragment {
    private static final int[] ACCENT_COLORS = {0xff4c9aff, 0xffa78bfa, 0xff34d399, 0xfffb923c, 0xfff472b6};

    private SharedPreferences preferences;
    private boolean initializing = true;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getActivity() instanceof AppCompatActivity) {
            ((AppCompatActivity)getActivity()).getSupportActionBar().setTitle(R.string.theme);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.theme_fragment, container, false);
        final Context context = getContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);

        final RadioGroup rgAppTheme = view.findViewById(R.id.RGAppTheme);
        final Spinner sContrast = view.findViewById(R.id.SContrast);
        final LinearLayout llAccentDots = view.findViewById(R.id.LLAccentDots);

        int appTheme = preferences.getInt("app_theme", SettingsFragment.APP_THEME_DARK);
        rgAppTheme.check(appTheme == SettingsFragment.APP_THEME_LIGHT ? R.id.RBLight : R.id.RBDark);
        sContrast.setSelection(Math.max(0, Math.min(2, preferences.getInt("app_contrast", 1))));
        buildAccentDots(context, llAccentDots, preferences.getInt("app_accent", 0));

        rgAppTheme.setOnCheckedChangeListener((group, checkedId) -> {
            if (initializing) return;
            preferences.edit().putInt("app_theme", checkedId == R.id.RBLight ? SettingsFragment.APP_THEME_LIGHT : SettingsFragment.APP_THEME_DARK).apply();
            applyAndRestart();
        });

        sContrast.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                if (initializing) return;
                if (preferences.getInt("app_contrast", 1) == position) return;
                preferences.edit().putInt("app_contrast", position).apply();
                applyAndRestart();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        final TextView tvWallpaperStatus = view.findViewById(R.id.TVWallpaperStatus);
        tvWallpaperStatus.setText(AppWallpaper.getFile(context).isFile() ? R.string.app_wallpaper_on : R.string.app_wallpaper_off);

        view.findViewById(R.id.BTAppWallpaperRandom).setOnClickListener((v) -> {
            AnimeWallpaper.download(getActivity(), AppWallpaper.getFile(context), (success) -> {
                if (success) {
                    AppWallpaper.applyTo(getActivity());
                    tvWallpaperStatus.setText(R.string.app_wallpaper_on);
                    AppUtils.showToast(context, R.string.anime_wallpaper_done);
                }
            });
        });

        view.findViewById(R.id.BTAppWallpaperClear).setOnClickListener((v) -> {
            AppWallpaper.clear(context);
            AppWallpaper.applyTo(getActivity());
            tvWallpaperStatus.setText(R.string.app_wallpaper_off);
        });

        final com.winlator.widget.SeekBar sbBlur = view.findViewById(R.id.SBWallpaperBlur);
        final com.winlator.widget.SeekBar sbDim = view.findViewById(R.id.SBWallpaperDim);
        sbBlur.setValue(preferences.getInt("wallpaper_blur", 10));
        sbDim.setValue(preferences.getInt("wallpaper_dim", 35));
        sbBlur.setOnValueChangeListener((sb, value) -> {
            preferences.edit().putInt("wallpaper_blur", Math.round(value)).apply();
            refreshBlur();
        });
        sbDim.setOnValueChangeListener((sb, value) -> {
            preferences.edit().putInt("wallpaper_dim", Math.round(value)).apply();
            refreshBlur();
        });

        initializing = false;
        return view;
    }

    private void buildAccentDots(final Context context, LinearLayout container, int selectedIndex) {
        final int size = (int)android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 34, context.getResources().getDisplayMetrics());
        final int margin = (int)android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 8, context.getResources().getDisplayMetrics());

        for (int i = 0; i < ACCENT_COLORS.length; i++) {
            final int index = i;
            View dot = new View(context);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            params.setMargins(0, 0, margin, 0);
            dot.setLayoutParams(params);

            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(ACCENT_COLORS[i]);
            if (i == selectedIndex) {
                shape.setStroke((int)android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, 3, context.getResources().getDisplayMetrics()), 0xffffffff);
            }
            dot.setBackground(shape);
            dot.setOnClickListener((v) -> {
                if (preferences.getInt("app_accent", 0) == index) return;
                preferences.edit().putInt("app_accent", index).apply();
                applyAndRestart();
            });
            container.addView(dot);
        }
    }

    private void refreshBlur() {
        if (getActivity() instanceof MainActivity) ((MainActivity)getActivity()).applyWallpaperBlurParams();
    }

    private void applyAndRestart() {
        Activity activity = getActivity();
        if (activity == null) return;
        Intent intent = activity.getIntent();
        intent.putExtra("selected_menu_item_id", R.id.menu_item_theme);
        activity.finish();
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
    }
}
