package local.inkhome;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Collections;
import java.util.List;

/** Every launchable app as a plain text list, in the same Solitude styling. */
public class AppsActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setWindowAnimations(0);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Theme.BACKGROUND);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(this, 40);
        list.setPadding(pad, Theme.dp(this, 48), pad, pad);
        scroll.addView(list);

        TextView title = Theme.text(this, "apps", 18, Theme.ACCENT);
        title.setLetterSpacing(0.12f);
        title.setPadding(0, 0, 0, Theme.dp(this, 16));
        list.addView(title);

        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(q, 0);
        Collections.sort(apps, (a, b) -> a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString()));
        for (ResolveInfo ri : apps) {
            if (getPackageName().equals(ri.activityInfo.packageName)) {
                continue;
            }
            TextView t = Theme.text(this, ri.loadLabel(pm).toString().toLowerCase(), 24, Theme.FOREGROUND);
            int p = Theme.dp(this, 11);
            t.setPadding(0, p, 0, p);
            t.setOnClickListener(v -> {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(i);
                finish();
            });
            list.addView(t);
        }
        setContentView(scroll);
        Theme.lightStatusBar(getWindow());
    }
}
