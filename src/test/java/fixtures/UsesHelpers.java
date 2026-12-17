package fixtures;

import android.hardware.Camera;

/** Camera1 behind helpers. The first group never runs on Android 18, the second can. */
public class UsesHelpers {
    void method() { if (!Helpers.isModern()) Camera.open(); }
    void nested() { if (Helpers.isOld()) Camera.open(); }
    void constant() { if (!Helpers.IS_MODERN) Camera.open(); }
    void argument() { if (Helpers.isAtLeast(21)) return; Camera.open(); }
    void number() { if (Helpers.sdk() < 21) Camera.open(); }
    void range() { if (Helpers.inRange()) Camera.open(); }

    void runsOnModern() { if (Helpers.isModern()) Camera.open(); }
    void bugFlag() { if (!Helpers.notFinal) Camera.open(); }
    void unknownLevel(int level) { if (!Helpers.isAtLeast(level)) Camera.open(); }
    void partlyUnknown(Object o) { if (!Helpers.modernWithFeature(o)) Camera.open(); }
    void overridable(Helpers.Open o) { if (!o.isModern()) Camera.open(); }
    void joined(boolean force) { if (force ? true : Helpers.isOld()) Camera.open(); }
}
