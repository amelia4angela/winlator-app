package com.winlator.contentdialog;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.text.Html;
import android.text.method.LinkMovementMethod;
import android.view.View;
import android.widget.TextView;

import com.winlator.R;

public class AboutDialog extends ContentDialog {
    private static final String REPO_PROJECT = "https://github.com/amelia4angela/winlator";
    private static final String REPO_APP = "https://github.com/amelia4angela/winlator-app";
    private static final String REPO_ISSUES = "https://github.com/amelia4angela/winlator/issues";
    private static final String UPSTREAM = "https://github.com/brunodev85/winlator";

    public AboutDialog(Context context) {
        super(context, R.layout.about_dialog);
        findViewById(R.id.LLBottomBar).setVisibility(View.GONE);

        setLink(context, R.id.TVRepoProject, REPO_PROJECT);
        setLink(context, R.id.TVRepoApp, REPO_APP);
        setLink(context, R.id.TVRepoIssues, REPO_ISSUES);
        setLink(context, R.id.TVWebpage, UPSTREAM);

        try {
            final PackageInfo pInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            ((TextView)findViewById(R.id.TVAppVersion)).setText(context.getString(R.string.version)+" "+pInfo.versionName);
        }
        catch (PackageManager.NameNotFoundException e) {
            ((TextView)findViewById(R.id.TVAppVersion)).setText("");
        }

        String creditsAndThirdPartyAppsHTML = String.join("<br />",
            context.getString(R.string.about_credits_upstream),
            "GLIBC Patches by (<a href=\"https://github.com/termux-pacman/glibc-packages\">Termux Pacman</a>)",
            "Wine (<a href=\"https://www.winehq.org\">winehq.org</a>)",
            "Box86/Box64 by <a href=\"https://github.com/ptitSeb\">ptitseb</a>",
            "Mesa (Turnip/Zink/VirGL) (<a href=\"https://www.mesa3d.org\">mesa3d.org</a>)",
            "DXVK (<a href=\"https://github.com/doitsujin/dxvk\">github.com/doitsujin/dxvk</a>)",
            "VKD3D (<a href=\"https://gitlab.winehq.org/wine/vkd3d\">gitlab.winehq.org/wine/vkd3d</a>)",
            "CNC DDraw (<a href=\"https://github.com/FunkyFr3sh/cnc-ddraw\">github.com/FunkyFr3sh/cnc-ddraw</a>)"
        );

        TextView tvCreditsAndThirdPartyApps = findViewById(R.id.TVCreditsAndThirdPartyApps);
        tvCreditsAndThirdPartyApps.setText(Html.fromHtml(creditsAndThirdPartyAppsHTML, Html.FROM_HTML_MODE_LEGACY));
        tvCreditsAndThirdPartyApps.setMovementMethod(LinkMovementMethod.getInstance());
    }

    private void setLink(Context context, int viewId, String url) {
        TextView tv = findViewById(viewId);
        String label = url.replace("https://", "");
        tv.setText(Html.fromHtml("<a href=\""+url+"\">"+label+"</a>", Html.FROM_HTML_MODE_LEGACY));
        tv.setMovementMethod(LinkMovementMethod.getInstance());
    }
}
