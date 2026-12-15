package fixtures;

import android.hardware.Camera;
import android.os.Build;

/** Old calls behind version checks. Only the ones that can run on Android 18 count. */
public class VersionChecks {
    void onlyOld() { if (Build.VERSION.SDK_INT < 21) Camera.open(); }
    int earlyReturn() { if (Build.VERSION.SDK_INT >= 21) return 1; return Camera.getNumberOfCameras(); }
    void reversed() { if (21 > Build.VERSION.SDK_INT) Camera.open(); }
    void oldWithCatch() { if (Build.VERSION.SDK_INT < 21) { try { Camera.open(); } catch (Exception e) { Camera.open(); } } }

    void stillRuns() { if (Build.VERSION.SDK_INT >= 21) Camera.open(); }
    void otherCheck(int n) { if (n < 21) Camera.open(); }
    void inCatch() { try { hashCode(); } catch (Exception e) { Camera.open(); } }
}
