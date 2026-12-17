package io.github.islamengineer.android18check

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ClassScannerTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/fixtures/$name.class")!!.use { it.readBytes() }

    /** Scans [name] the way the plugin does, with the version-check helpers from [others] on the classpath. */
    private fun scan(name: String, vararg others: String): List<Finding> {
        val helpers = ClassScanner.findHelpers(listOf(jar(name, *others)))
        return ClassScanner.scan(name, false, listOf(jar(name)), helpers).findings
    }

    private fun jar(vararg names: String) = jar(names.associate { "fixtures/$it.class" to bytes(it) })
    private fun jar(entries: Map<String, ByteArray>): File {
        val jar = File.createTempFile("lib", ".jar").apply { deleteOnExit() }
        ZipOutputStream(jar.outputStream()).use { zip ->
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return jar
    }
    private fun List<Finding>.of(rule: Rule) = filter { it.rule == rule }.map { it.method to it.level }

    @Test
    fun `finds every pattern`() {
        val found = scan("Bad")
        assertEquals(listOf("camera" to Level.FOUND, "camera" to Level.FOUND), found.of(Rule.CAMERA1))
        assertEquals(listOf("queue" to Level.FOUND, "queueNext" to Level.REVIEW), found.of(Rule.MESSAGE_QUEUE))
        assertEquals(listOf("lockField" to Level.FOUND, "lockLocal" to Level.FOUND), found.of(Rule.VALUE_LOCK))
        assertEquals(listOf("capture" to Level.REVIEW, "share" to Level.REVIEW), found.of(Rule.URI_GRANT))
        assertEquals(listOf("web" to Level.REVIEW), found.of(Rule.WEBVIEW_CONTENT))
        assertTrue(found.all { it.line != null })
    }

    @Test
    fun `leaves correct code alone`() = assertEquals(emptyList<Finding>(), scan("Good"))

    @Test
    fun `capture needs the write flag`() =
        assertEquals(listOf("capture" to Level.REVIEW), scan("ReadOnlyCapture").of(Rule.URI_GRANT))

    @Test
    fun `skips branches that never run on Android 18`() =
        assertEquals(listOf("inCatch", "otherCheck", "stillRuns"), scan("VersionChecks").map { it.method }.sorted())

    @Test
    fun `understands version checks in java helpers`() {
        val found = scan("UsesHelpers", "Helpers", "Helpers\$Open").map { it.method }.sorted()
        assertEquals(listOf("bugFlag", "joined", "overridable", "partlyUnknown", "runsOnModern", "unknownLevel"), found)
    }

    @Test
    fun `understands version checks in kotlin helpers`() {
        val found = scan("KotlinUsesHelpers", "KotlinHelpers", "KotlinHelpersKt", "WithCompanion", "WithCompanion\$Companion")
        assertEquals(listOf("runsOnModern"), found.map { it.method })
    }

    @Test
    fun `reports the call when the helper is not on the classpath`() =
        assertTrue(scan("UsesHelpers").any { it.method == "method" })

    @Test
    fun `ignored classes are left out but still counted`() {
        fun result(vararg patterns: String) = ClassScanner.scan(
            "lib", false, listOf(jar("Bad", "ReadOnlyCapture")), ignoredClasses = ClassFilter(patterns.toList()),
        )
        assertEquals(listOf("fixtures.ReadOnlyCapture"), result("fixtures.Bad").findings.map { it.className })
        assertTrue(result("fixtures.Bad").ignored.all { it.className == "fixtures.Bad" })
        assertTrue(result("fixtures.*").findings.isEmpty())
        assertTrue("a name that only starts the same must not match", result("fixtures.Ba").ignored.isEmpty())

        val report = CheckResult(":app", "release", 37, listOf(result("fixtures.Bad")), listOf("a:b:1"))
        assertEquals(1, report.review)
        assertEquals(0, report.found)
        assertTrue("1 library not checked" in TextReport.render(report))
        assertTrue("fixtures.Bad.lockField" in HtmlReport.render(report))
    }

    @Test
    fun `class filter covers nested classes`() =
        assertTrue(ClassFilter(listOf("a.B")).let { it.matches("a.B\$C") && it.matches("a.B") && !it.matches("a.Bc") })

    @Test
    fun `reads jars and counts classes it cannot read`() {
        val jar = jar(mapOf("fixtures/Bad.class" to bytes("Bad"), "Broken.class" to byteArrayOf(1, 2, 3)))
        val result = ClassScanner.scan("a:b:1", false, listOf(jar))
        assertEquals(2, result.classes)
        assertEquals(1, result.unreadable)
        assertEquals(scan("Bad").size, result.findings.size)
    }

    @Test
    fun `reports name the library and escape html`() {
        val result = CheckResult(":app", "release", 37, listOf(ComponentResult("a:<b>:1", false, scan("Bad"), 1, 0)))
        val html = HtmlReport.render(result)
        assertTrue("a:&lt;b&gt;:1" in html)
        assertFalse("a:<b>" in html)
        assertTrue("fixtures.Bad.lockField:" in TextReport.render(result))
    }
}
