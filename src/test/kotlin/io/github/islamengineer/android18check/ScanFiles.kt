package io.github.islamengineer.android18check

import java.io.File
import java.util.zip.ZipFile

/** Scans AAR and JAR files without an Android project: ./gradlew scanFiles --args="a.aar b.jar" */
fun main(args: Array<String>) {
    val jars = args.map(::File).associateWith { file ->
        if (file.extension != "aar") listOf(file) else ZipFile(file).use { zip ->
            zip.entries().asSequence().filter { it.name == "classes.jar" || it.name.matches(Regex("libs/.*\\.jar")) }.map { entry ->
                File.createTempFile("classes", ".jar").apply {
                    deleteOnExit()
                    zip.getInputStream(entry).use { input -> outputStream().use(input::copyTo) }
                }
            }.toList()
        }
    }
    val helpers = ClassScanner.findHelpers(jars.values.flatten())
    val components = jars.map { (file, classes) -> ClassScanner.scan(file.name, false, classes, helpers) }
    println(TextReport.render(CheckResult("files", "no project", null, components)))
}
