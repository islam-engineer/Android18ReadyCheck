package io.github.islamengineer.android18check

enum class Scope(val label: String) {
    ALL_APPS("all apps on Android 18"),
    TARGET_38("apps that target API 38"),
}

/** [FOUND] is the exact call Android 18 changes. [REVIEW] is a pattern that a person has to confirm. */
enum class Level { FOUND, REVIEW }

enum class Rule(
    val title: String,
    val scope: Scope,
    val what: String,
    val fix: String,
    val docs: String = "https://developer.android.com/about/versions/18/features-and-changes",
) {
    MESSAGE_QUEUE(
        "MessageQueue reflection",
        Scope.ALL_APPS,
        "MessageQueue is lock-free for every app. Its private field mMessages is always null.",
        "Update the library, or stop reading MessageQueue's private members. Espresso needs 3.7.0+ and Robolectric 4.17+.",
        "https://developer.android.com/about/versions/17/changes/messagequeue",
    ),
    CAMERA1(
        "Camera1",
        Scope.TARGET_38,
        "Camera.open() is expected to throw a RuntimeException, and getNumberOfCameras() to return 0.",
        "Move to CameraX or Camera2, or update the library to a version that did.",
    ),
    VALUE_LOCK(
        "Lock on a value-based class",
        Scope.TARGET_38,
        "synchronized on a value-based object such as an Integer or Boolean throws an exception.",
        "Lock on a separate object: val lock = Any().",
    ),
    URI_GRANT(
        "Share or capture without a URI grant",
        Scope.TARGET_38,
        "The system no longer grants access to the content URI in share and capture intents. Beta 1 does not enforce this yet.",
        "Add FLAG_GRANT_READ_URI_PERMISSION, and FLAG_GRANT_WRITE_URI_PERMISSION for capture intents.",
    ),
    WEBVIEW_CONTENT(
        "content:// in WebView",
        Scope.TARGET_38,
        "WebView blocks content:// URLs by default.",
        "Call settings.setAllowContentAccess(true) if the page really needs content:// URLs.",
    ),
}

data class Finding(
    val rule: Rule,
    val level: Level,
    val className: String,
    val method: String,
    val line: Int?,
    val detail: String,
) {
    val location: String get() = "$className.$method" + (line?.let { ":$it" } ?: "")
}

/** One library, or the app's own code. */
data class ComponentResult(
    val name: String,
    val isApp: Boolean,
    val findings: List<Finding>,
    val classes: Int,
    val unreadable: Int,
    /** Findings in classes the user chose to ignore. The report still lists them. */
    val ignored: List<Finding> = emptyList(),
)
