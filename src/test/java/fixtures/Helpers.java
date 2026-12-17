package fixtures;

import android.os.Build;

/** Version checks that other classes call. */
public class Helpers {
    static final boolean IS_MODERN = Build.VERSION.SDK_INT >= 21;
    static boolean notFinal = Build.VERSION.SDK_INT >= 21;

    static boolean isModern() { return Build.VERSION.SDK_INT >= 21; }
    static boolean isOld() { return !isModern(); }
    static boolean isAtLeast(int level) { return Build.VERSION.SDK_INT >= level; }
    static int sdk() { return Build.VERSION.SDK_INT; }
    static boolean inRange() { return Build.VERSION.SDK_INT >= 16 && Build.VERSION.SDK_INT <= 20; }
    static boolean modernWithFeature(Object o) { return isModern() && o.equals("camera2"); }

    public static class Open {
        boolean isModern() { return Build.VERSION.SDK_INT >= 21; }
    }
}
