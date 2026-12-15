import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    kotlin("jvm") version "2.2.10"
    `java-gradle-plugin`
    `maven-publish`
}

group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()

dependencies {
    // The oldest AGP API the plugin supports. Apps bring their own AGP.
    compileOnly("com.android.tools.build:gradle-api:8.7.3")
    implementation("org.ow2.asm:asm-tree:9.8")
    implementation("org.ow2.asm:asm-analysis:9.8")
    testImplementation("junit:junit:4.13.2")
}

java {
    withSourcesJar()
}
tasks.withType<JavaCompile>().configureEach { options.release = 17 }

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        // Keeps the plugin readable by the Kotlin compiler inside Gradle 8.
        languageVersion = KotlinVersion.KOTLIN_2_0
        apiVersion = KotlinVersion.KOTLIN_2_0
    }
}

gradlePlugin {
    plugins.create("android18check") {
        id = "io.github.islam-engineer.android18check"
        implementationClass = "io.github.islamengineer.android18check.Android18CheckPlugin"
        displayName = "Android 18 Ready Check"
        description = "Finds code in your app and its SDKs that Android 18 (API 38) breaks."
    }
}

tasks.register<JavaExec>("scanFiles") {
    description = "Scans AAR and JAR files without an Android project."
    classpath = sourceSets["test"].runtimeClasspath
    mainClass = "io.github.islamengineer.android18check.ScanFilesKt"
}
