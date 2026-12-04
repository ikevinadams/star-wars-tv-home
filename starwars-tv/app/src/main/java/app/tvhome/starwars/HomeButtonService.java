package app.tvhome.starwars;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * The optional Home button helper ("Make it your Home screen", step 2).
 *
 * Many TVs send the remote's Home button to their own home screen whatever the Home app is set to: Google TV, Xiaomi's
 * PatchWall, Fire TV and others. Once it's turned on in the TV's Settings > Accessibility, this brings Star Wars TV back
 * whenever one of the TV's other home screens comes to the front.
 *
 * It's told only which screen comes to the front, and only for those home screens (their packages are the only ones it
 * listens to). It can't read what's on the screen, never sees a key press, and does nothing else.
 */
public class HomeButtonService extends AccessibilityService {

    /** A vendor home may declare one of these instead of CATEGORY_HOME (Coocaa OS uses the last two). */
    private static final String[] HOME_CATEGORIES = {
            Intent.CATEGORY_HOME, "android.intent.category.HOME.CC", "android.intent.category.HOME.CC_MAIN" };

    /** The TV's other home screens: their activities, as the window events name them. */
    private final Set<String> homes = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long openedAt;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        PackageManager pm = getPackageManager();
        Set<String> packages = new HashSet<>();
        for (String category : HOME_CATEGORIES) {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo r : pm.queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS)) {
                ActivityInfo a = r.activityInfo;
                // not this app, and not Settings: its FallbackHome answers Home too, and Settings must stay usable
                if (a.packageName.equals(getPackageName()) || a.packageName.endsWith(".settings")) continue;
                homes.add(a.name);
                if (a.targetActivity != null) homes.add(a.targetActivity);   // a home declared on an activity-alias
                packages.add(a.packageName);
            }
        }
        if (packages.isEmpty()) packages.add(getPackageName());              // empty would mean every app
        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.packageNames = packages.toArray(new String[0]);
            setServiceInfo(info);
        }
        // Just after the TV starts, its own home screen may have come up before this helper was running.
        if (SystemClock.elapsedRealtime() < 2 * 60_000) open();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cls = event.getClassName();
        if (cls != null && homes.contains(cls.toString())) open();
    }

    /** Star Wars TV to the front, on the cockpit. */
    private void open() {
        long now = SystemClock.uptimeMillis();
        if (now - openedAt < 700) return;                                    // one Home press can bring several events
        openedAt = now;
        start();
        // Google TV's launcher can bring its home screen up again a moment later, before the cockpit has shown, with no
        // second event: if the cockpit never came to the front, try once more.
        handler.postDelayed(() -> { if (MainActivity.resumedAt < now && !MainActivity.inFront) start(); }, 1200);
    }

    private void start() {
        try {
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_HOME, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (RuntimeException ignored) {
        }
    }

    @Override public void onInterrupt() { }

    @Override public void onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy(); }

    /** Whether the person has turned the helper on in the TV's Accessibility settings. */
    static boolean isOn(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(on)) return false;
        ComponentName me = new ComponentName(c, HomeButtonService.class);
        for (String s : on.split(":")) if (me.equals(ComponentName.unflattenFromString(s))) return true;
        return false;
    }
}
