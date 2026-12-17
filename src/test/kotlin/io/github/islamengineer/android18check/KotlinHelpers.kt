package fixtures

import android.hardware.Camera
import android.os.Build

val isModernTopLevel = Build.VERSION.SDK_INT >= 21

object KotlinHelpers {
    val isModern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
    val isModernGetter get() = Build.VERSION.SDK_INT >= 21
    fun isAtLeast(level: Int) = Build.VERSION.SDK_INT >= level
}

class WithCompanion {
    companion object {
        val isModern = Build.VERSION.SDK_INT >= 21
    }
}

class KotlinUsesHelpers {
    fun topLevel() { if (!isModernTopLevel) Camera.open() }
    fun property() { if (!KotlinHelpers.isModern) Camera.open() }
    fun getter() { if (!KotlinHelpers.isModernGetter) Camera.open() }
    fun argument() { if (!KotlinHelpers.isAtLeast(23)) Camera.open() }
    fun companion() { if (!WithCompanion.isModern) Camera.open() }
    fun runsOnModern() { if (KotlinHelpers.isModern) Camera.open() }
}
