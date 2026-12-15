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
    private fun scan(name: String) = ClassScanner.scanClass(bytes(name))
    private fun List<Finding>.of(rule: Rule) = filter { it.rule == rule }.map { it.method to it.level }

    @Test
    fun `finds every pattern`() {
        val found = scan("Bad")
        assertEquals(listOf("camera" to Level.FOUND, "camera" to Level.FOUND), found.of(Rule.CAMERA1))
        assertEquals(listOf("queue" to Level.FOUND, "queueNext" to Level.REVIEW), found.of(Rule.MESSAGE_QUEUE))
        assertEquals(listOf("lockField" to Level.FOUND, "lockLocal" to Level.FOUND), found.of(Rule.VALUE_LOCK))
        assertEquals(listOf("share" to Level.REVIEW, "capture" to Level.REVIEW), found.of(Rule.URI_GRANT))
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
        assertEquals(listOf("stillRuns", "otherCheck", "inCatch"), scan("VersionChecks").map { it.method })

    @Test
    fun `reads jars and counts classes it cannot read`() {
        val jar = File.createTempFile("lib", ".jar").apply { deleteOnExit() }
        ZipOutputStream(jar.outputStream()).use { zip ->
            mapOf("fixtures/Bad.class" to bytes("Bad"), "Broken.class" to byteArrayOf(1, 2, 3)).forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        val result = ClassScanner.scan("a:b:1", false, listOf(jar))
        assertEquals(2, result.classes)
        assertEquals(1, result.unreadable)
        assertEquals(scan("Bad").distinct().size, result.findings.size)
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
