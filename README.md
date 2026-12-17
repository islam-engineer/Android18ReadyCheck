# Android 18 Ready Check

**A Gradle plugin that finds code Android 18 (API 38) breaks, in your app and in every SDK inside it.**

You can search your own code for old APIs. You can't easily search the ad, analytics and camera SDKs you ship.
This plugin reads the compiled classes of your release build and all its libraries, and tells you which library
has the problem, where it is and how to fix it.

```
./gradlew android18Check
```

![Terminal output: an Integer lock found in the app, and two Camera1 calls found in the ZXing library, each with class, line and fix](docs/images/terminal.png)

It also writes an HTML report to `build/reports/android18check/`:

<p align="center">
  <img src="docs/images/report.png" alt="HTML report: the five checks with their counts, then each library with its findings and how to fix them" width="640">
</p>

## What it checks

| Check | Affects | What Android 18 changes |
|---|---|---|
| MessageQueue reflection | All apps | The private field `mMessages` is always null |
| Camera1 | Apps that target API 38 | `Camera.open()` is expected to throw |
| Lock on a value-based class | Apps that target API 38 | `synchronized` on an `Integer`, `Boolean`, `Optional`… throws |
| Share or capture without a URI grant | Apps that target API 38 | The system stops granting access to the URI (not enforced in Beta 1) |
| `content://` in WebView | Apps that target API 38 | Blocked by default |

The rules come from Google's [Android 18 changes](https://developer.android.com/about/versions/18/features-and-changes)
and [MessageQueue](https://developer.android.com/about/versions/17/changes/messagequeue) pages. Android 18 is still in
beta, so they may change.

Old calls behind a version check, such as `if (Build.VERSION.SDK_INT < 21) Camera.open()`, are not reported, because
they never run on Android 18. This also works when the check is in a helper, such as `isModern()`, `isAtLeast(21)` or
`static final boolean IS_MODERN`, in Java or Kotlin.

## Install

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven("https://jitpack.io")
    }
    resolutionStrategy.eachPlugin {
        if (requested.id.id == "io.github.islam-engineer.android18check") {
            useModule("com.github.islam-engineer:Android18ReadyCheck:${requested.version}")
        }
    }
}

// build.gradle.kts (project)
plugins {
    id("io.github.islam-engineer.android18check") version "0.2.0" apply false
}

// app/build.gradle.kts
plugins {
    id("com.android.application")
    id("io.github.islam-engineer.android18check")
}
```

It is built against the Android Gradle plugin 8.7 API and tested with 9.4.1. It adds nothing to your app.

## Options

```kotlin
// app/build.gradle.kts
android18Check {
    failOnFound = true   // fail the build, for CI. Default: false

    // Skip what you have already checked
    ignoreClasses.add("com.example.camera.LegacyCamera")   // a class and its nested classes
    ignoreClasses.add("com.example.camera.*")              // a package
    ignore.add("com.example:camera-sdk:2.1.0")             // a whole library
}
```

Prefer `ignoreClasses`: ignoring a library also hides new problems elsewhere in it. If you do ignore a library, include
its version, so that it is checked again after an update. The report always says what was ignored, and the HTML report
lists it.

`android18Check` checks every release variant. To check one variant, run `android18Check<Variant>`, for example
`android18CheckDebug`.

## How to read the result

- **FOUND** is an exact call that Android 18 changes.
- **REVIEW** is a pattern that a person has to confirm. It never fails the build.

A finding is not proof of a crash. The app may never run that code, the library may handle the failure, and R8 may
remove it. Ask the SDK's authors, or test on a beta device.

## What it can't see

- Native code, and classes an SDK downloads at runtime
- A lock stored in a field declared as `Object` that holds an `Integer`
- Version checks in a helper that does more than compare `SDK_INT`, or that a subclass can override. These can cause a
  false alarm
- Pages you load in a WebView that use `content://` URLs inside their HTML
- Test libraries, which are not in the release build. Espresso needs 3.7.0+ and Robolectric 4.17+

No findings means none of these patterns were found. It doesn't prove the app works, so still test on the beta.

## Scan a library without a project

```
./gradlew scanFiles --args="some-sdk.aar other-sdk.jar"
```

## License

[Apache 2.0](LICENSE)
