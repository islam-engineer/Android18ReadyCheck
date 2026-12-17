package io.github.islamengineer.android18check

import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.AnalyzerException
import org.objectweb.asm.tree.analysis.BasicInterpreter
import org.objectweb.asm.tree.analysis.BasicValue
import java.io.File
import java.util.zip.ZipFile

/** Reads compiled classes and reports the code that Android 18 changes. It never loads or runs them. */
object ClassScanner {

    /** Collects the version-check helpers in [files], so that [scan] understands calls to them from any library. */
    fun findHelpers(files: Iterable<File>): SdkHelpers {
        val helpers = SdkHelpers()
        eachClass(files) { bytes ->
            // Classes that can't be read are counted by scan.
            runCatching { parse(bytes, ClassReader.SKIP_DEBUG) }.onSuccess(helpers::add)
        }
        return helpers
    }

    fun scan(
        name: String,
        isApp: Boolean,
        files: Iterable<File>,
        helpers: SdkHelpers = findHelpers(files),
        ignoredClasses: ClassFilter = ClassFilter(emptyList()),
    ): ComponentResult {
        val findings = mutableListOf<Finding>()
        var classes = 0
        var unreadable = 0
        eachClass(files) { bytes ->
            classes++
            // A class that ASM can't read is counted and shown in the report, not silently skipped.
            runCatching { ClassCheck(parse(bytes, 0), helpers).run() }.onSuccess { findings += it }.onFailure { unreadable++ }
        }
        val (ignored, kept) = findings.distinct()
            .sortedWith(compareBy({ it.rule }, { it.level }, { it.location }))
            .partition { ignoredClasses.matches(it.className) }
        return ComponentResult(name, isApp, kept, classes, unreadable, ignored)
    }

    private fun eachClass(files: Iterable<File>, action: (ByteArray) -> Unit) {
        for (file in files) {
            if (file.isDirectory) {
                file.walkTopDown().filter { it.isFile && isClass(it.name) }.forEach { action(it.readBytes()) }
            } else if (file.isFile) {
                ZipFile(file).use { zip ->
                    zip.entries().asSequence()
                        .filter { !it.isDirectory && isClass(it.name) && !it.name.startsWith("META-INF/") }
                        .forEach { entry -> action(zip.getInputStream(entry).use { it.readBytes() }) }
                }
            }
        }
    }

    private fun isClass(name: String) = name.endsWith(".class") && !name.endsWith("module-info.class")

    private fun parse(bytes: ByteArray, flags: Int) =
        ClassNode().also { ClassReader(bytes).accept(it, flags or ClassReader.SKIP_FRAMES) }
}

/** Matches "com.example.Camera" with its nested classes, or a whole package with "com.example.*". */
class ClassFilter(private val patterns: List<String>) {
    fun matches(className: String) = patterns.any { pattern ->
        if (pattern.endsWith(".*")) className.startsWith(pattern.dropLast(1))
        else className == pattern || className.startsWith("$pattern$")
    }
}

private class ClassCheck(private val node: ClassNode, private val helpers: SdkHelpers) {
    private val findings = mutableListOf<Finding>()
    private val className = node.name.replace('/', '.')
    private val calls = node.methods.flatMap { m -> m.instructions.filterIsInstance<MethodInsnNode>() }

    private var reachable: Set<AbstractInsnNode> = emptySet()

    fun run(): List<Finding> {
        for (method in node.methods) {
            reachable = reachableOnAndroid18(method, helpers)
            camera1(method)
            messageQueue(method)
            valueLock(method)
            uriGrant(method)
            webViewContent(method)
        }
        return findings
    }

    private fun report(rule: Rule, level: Level, method: MethodNode, at: AbstractInsnNode, detail: String) {
        if (at !in reachable) return
        val line = generateSequence(at) { it.previous }.filterIsInstance<LineNumberNode>().firstOrNull()?.line
        findings += Finding(rule, level, className, method.name, line, detail)
    }

    private fun camera1(method: MethodNode) {
        for (insn in method.instructions) {
            if (insn is MethodInsnNode && insn.owner == "android/hardware/Camera" &&
                (insn.name == "open" || insn.name == "getNumberOfCameras")
            ) {
                report(Rule.CAMERA1, Level.FOUND, method, insn, "Camera.${insn.name}()")
            }
        }
    }

    private fun messageQueue(method: MethodNode) {
        for (insn in method.instructions) {
            val constant = insn.constant()
            if (constant == "mMessages") {
                if (calls.any { it.isReflectiveLookup() }) {
                    report(Rule.MESSAGE_QUEUE, Level.FOUND, method, insn, "reads MessageQueue.mMessages by reflection")
                } else if (node.methods.any { m -> m.instructions.any { it.mentionsQueue() } }) {
                    // Probably passed to a reflection helper in another class.
                    report(Rule.MESSAGE_QUEUE, Level.REVIEW, method, insn, "uses the field name mMessages together with MessageQueue")
                }
            } else if (constant == QUEUE_TYPE) {
                // Other private members are not documented as broken, but they belong to the code that was replaced.
                val member = insn.nextReal() ?: continue
                val name = member.constant() as? String ?: continue
                val lookup = generateSequence(member) { it.nextReal() }.filterIsInstance<MethodInsnNode>().firstOrNull()
                if (name != "mMessages" && lookup?.isReflectiveLookup() == true) {
                    report(Rule.MESSAGE_QUEUE, Level.REVIEW, method, insn, "reflects on MessageQueue.$name")
                }
            }
        }
    }

    private fun valueLock(method: MethodNode) {
        if (method.instructions.none { it.opcode == Opcodes.MONITORENTER }) return
        val frames = try {
            Analyzer(TypeInterpreter()).analyze(node.name, method)
        } catch (_: AnalyzerException) {
            return
        }
        method.instructions.forEachIndexed { i, insn ->
            if (insn.opcode != Opcodes.MONITORENTER) return@forEachIndexed
            val frame = frames[i] ?: return@forEachIndexed
            val type = frame.getStack(frame.stackSize - 1).type?.internalName ?: return@forEachIndexed
            if (type in VALUE_BASED) {
                report(Rule.VALUE_LOCK, Level.FOUND, method, insn, "synchronized on ${type.substringAfterLast('/')}")
            }
        }
    }

    private fun uriGrant(method: MethodNode) {
        val constants = method.instructions.mapNotNull { it.constant() as? String }.toSet()
        for (insn in method.instructions) {
            val action = insn.constant() as? String ?: continue
            val capture = action in CAPTURE_ACTIONS
            if (!capture && action !in SEND_ACTIONS) continue
            // Only intents that carry a content URI are affected. Sharing plain text is fine.
            if ((if (capture) "output" else "android.intent.extra.STREAM") !in constants) continue
            if (grants(if (capture) READ or WRITE else READ)) continue
            val name = action.substringAfterLast('.')
            report(Rule.URI_GRANT, Level.REVIEW, method, insn, "$name intent with a URI, and no grant flag in this class")
        }
    }

    /** True if the class sets the needed flags anywhere, or grants the permission itself. */
    private fun grants(needed: Int): Boolean {
        var flags = 0
        for (call in calls) {
            if (call.name == "grantUriPermission") return true
            if (call.owner == "android/content/Intent" && (call.name == "addFlags" || call.name == "setFlags")) {
                // Flags that are not a plain constant can't be read here, so they get the benefit of the doubt.
                flags = flags or (call.previousReal()?.intConstant() ?: return true)
            }
        }
        return flags and needed == needed
    }

    private fun webViewContent(method: MethodNode) {
        if (calls.none { it.owner == "android/webkit/WebView" && it.name.startsWith("load") }) return
        if (calls.any { it.name == "setAllowContentAccess" }) return
        for (insn in method.instructions) {
            if ((insn.constant() as? String)?.startsWith("content://") == true) {
                report(Rule.WEBVIEW_CONTENT, Level.REVIEW, method, insn, "class loads a WebView and uses a content:// URL")
            }
        }
    }

    private fun MethodInsnNode.isReflectiveLookup() =
        owner == "java/lang/Class" && (name == "getDeclaredField" || name == "getDeclaredMethod")

    private fun AbstractInsnNode.mentionsQueue() = constant() == QUEUE_TYPE || constant() == "android.os.MessageQueue" ||
        (this is MethodInsnNode && (owner == QUEUE_TYPE.internalName || desc.contains(QUEUE_TYPE.descriptor)))

    private fun AbstractInsnNode.constant(): Any? = (this as? LdcInsnNode)?.cst

    private companion object {
        const val READ = 1 // Intent.FLAG_GRANT_READ_URI_PERMISSION
        const val WRITE = 2 // Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val QUEUE_TYPE: Type = Type.getObjectType("android/os/MessageQueue")
        val SEND_ACTIONS = setOf("android.intent.action.SEND", "android.intent.action.SEND_MULTIPLE")
        val CAPTURE_ACTIONS = setOf(
            "android.media.action.IMAGE_CAPTURE",
            "android.media.action.IMAGE_CAPTURE_SECURE",
            "android.media.action.VIDEO_CAPTURE",
        )

        /** The classes Java documents as value-based (JEP 390). */
        val VALUE_BASED: Set<String> = buildSet {
            listOf("Boolean", "Byte", "Character", "Short", "Integer", "Long", "Float", "Double").forEach { add("java/lang/$it") }
            listOf("Optional", "OptionalInt", "OptionalLong", "OptionalDouble").forEach { add("java/util/$it") }
            listOf(
                "Duration", "Instant", "LocalDate", "LocalDateTime", "LocalTime", "MonthDay", "OffsetDateTime", "OffsetTime",
                "Period", "Year", "YearMonth", "ZonedDateTime", "ZoneId", "ZoneOffset",
            ).forEach { add("java/time/$it") }
            listOf("HijrahDate", "JapaneseDate", "MinguoDate", "ThaiBuddhistDate").forEach { add("java/time/chrono/$it") }
        }
    }
}

/** Tracks the declared type of each reference, which is enough to see what a lock is. */
private class TypeInterpreter : BasicInterpreter(Opcodes.ASM9) {
    override fun newValue(type: Type?): BasicValue? =
        if (type != null && type.sort == Type.OBJECT) BasicValue(type) else super.newValue(type)

    override fun merge(a: BasicValue, b: BasicValue): BasicValue = when {
        a == b -> a
        a.isReference && b.isReference -> BasicValue.REFERENCE_VALUE
        else -> BasicValue.UNINITIALIZED_VALUE
    }
}
