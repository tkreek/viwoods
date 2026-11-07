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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Every launchable app as a plain text list, in the same Solitude styling. */
public class AppsActivity extends Activity {
    /** Not listed: Android's own Settings (Viwoods Settings is the one to use). */
    private static final Set<String> HIDDEN = Set.of("com.android.settings");
    /** Shorter names, by package. */
    private static final Map<String, String> NAMES = new HashMap<>();

    static {
        NAMES.put("de.doen1el.calibreWebCompanion", "calibre");
        NAMES.put("com.wisky.read", "library");      // the reader, "Learning" in the vendor's UI
    }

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
        apps.removeIf(ri -> getPackageName().equals(ri.activityInfo.packageName)
                || HIDDEN.contains(ri.activityInfo.packageName));
        Map<ResolveInfo, String> labels = new HashMap<>();
        for (ResolveInfo ri : apps) {
            String name = NAMES.get(ri.activityInfo.packageName);
            labels.put(ri, (name != null ? name : ri.loadLabel(pm).toString()).toLowerCase());
        }
        Collections.sort(apps, (a, b) -> labels.get(a).compareTo(labels.get(b)));
        for (ResolveInfo ri : apps) {
            TextView t = Theme.text(this, labels.get(ri), 24, Theme.FOREGROUND);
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
