package io.github.islamengineer.android18check

import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.FrameNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.LineNumberNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.VarInsnNode

private const val ANDROID_18 = 38

/** An int or boolean as it would be on Android 18. [fromSdk] is true if SDK_INT decided it. */
internal data class SdkValue(val number: Int, val fromSdk: Boolean)

/** The result of a comparison jump: 1 if it is taken, 0 if not. [b] is null when [a] is compared with zero. */
internal fun compare(opcode: Int, a: SdkValue, b: SdkValue?): SdkValue? {
    val x = a.number
    val y = b?.number ?: 0
    val taken = when (opcode) {
        Opcodes.IF_ICMPEQ, Opcodes.IFEQ -> x == y
        Opcodes.IF_ICMPNE, Opcodes.IFNE -> x != y
        Opcodes.IF_ICMPLT, Opcodes.IFLT -> x < y
        Opcodes.IF_ICMPGE, Opcodes.IFGE -> x >= y
        Opcodes.IF_ICMPGT, Opcodes.IFGT -> x > y
        Opcodes.IF_ICMPLE, Opcodes.IFLE -> x <= y
        else -> return null
    }
    return SdkValue(if (taken) 1 else 0, a.fromSdk || b?.fromSdk == true)
}

/**
 * Version checks that live in a method or a constant, such as `isModern()`, `isAtLeast(21)` or
 * `static final boolean IS_MODERN = SDK_INT >= 21`.
 *
 * It only collects code simple enough to work out exactly. Anything else is unknown, and the scanner then assumes that
 * both branches can run.
 */
class SdkHelpers {
    private class Method(val node: MethodNode, val isStatic: Boolean)

    private val methods = HashMap<String, Method>()
    private val constants = HashMap<String, AbstractInsnNode>()

    internal fun add(node: ClassNode) {
        for (method in node.methods) {
            val returns = Type.getReturnType(method.desc).sort
            if (returns != Type.BOOLEAN && returns != Type.INT) continue
            // A method that a subclass can override may return something else.
            val fixed = Opcodes.ACC_STATIC or Opcodes.ACC_PRIVATE or Opcodes.ACC_FINAL
            if (method.access and fixed == 0 && node.access and Opcodes.ACC_FINAL == 0) continue
            if (method.tryCatchBlocks.isNotEmpty() || method.instructions.size() == 0) continue
            if (method.instructions.any { !it.isSimple() }) continue
            methods[key(node.name, method.name, method.desc)] = Method(method, method.access and Opcodes.ACC_STATIC != 0)
        }

        val finals = node.fields.filter {
            it.access and Opcodes.ACC_STATIC != 0 && it.access and Opcodes.ACC_FINAL != 0 && (it.desc == "Z" || it.desc == "I")
        }.map { it.name }.toSet()
        val init = node.methods.firstOrNull { it.name == "<clinit>" && it.tryCatchBlocks.isEmpty() } ?: return
        for (insn in init.instructions) {
            if (insn !is FieldInsnNode || insn.opcode != Opcodes.PUTSTATIC || insn.owner != node.name || insn.name !in finals) continue
            val start = startOfAssignment(insn) ?: continue
            constants[key(insn.owner, insn.name, insn.desc)] = start
        }
    }

    /** The first instruction after the previous assignment, if everything up to [put] is simple. */
    private fun startOfAssignment(put: AbstractInsnNode): AbstractInsnNode? {
        var start = put
        while (true) {
            val before = start.previous ?: return start
            if (before.opcode == Opcodes.PUTSTATIC) return start
            if (!before.isSimple()) return null
            start = before
        }
    }

    internal fun field(insn: FieldInsnNode): SdkValue? = field(insn, 0)
    internal fun call(insn: MethodInsnNode, args: List<SdkValue?>): SdkValue? = call(insn, args, 0)

    private fun field(insn: FieldInsnNode, depth: Int): SdkValue? {
        if (insn.owner == "android/os/Build\$VERSION" && insn.name == "SDK_INT") return SdkValue(ANDROID_18, fromSdk = true)
        val start = constants[key(insn.owner, insn.name, insn.desc)] ?: return null
        return run(start, HashMap(), depth + 1)
    }

    private fun call(insn: MethodInsnNode, args: List<SdkValue?>, depth: Int): SdkValue? {
        val method = methods[key(insn.owner, insn.name, insn.desc)] ?: return null
        val locals = HashMap<Int, SdkValue?>()
        var slot = if (method.isStatic) 0 else 1
        Type.getArgumentTypes(insn.desc).forEachIndexed { i, type ->
            locals[slot] = args[i]
            slot += type.size
        }
        return run(method.node.instructions.first, locals, depth + 1)
    }

    /** Follows the code from [start] to a return or an assignment. Gives up at the first thing it can't decide. */
    private fun run(start: AbstractInsnNode, locals: Map<Int, SdkValue?>, depth: Int): SdkValue? {
        if (depth > MAX_DEPTH) return null
        val stack = ArrayDeque<SdkValue?>()
        var fromSdk = false
        var insn: AbstractInsnNode? = start
        repeat(MAX_STEPS) {
            val now = insn ?: return null
            insn = now.next
            val constant = now.intConstant()
            when {
                now.opcode < 0 -> Unit
                constant != null -> stack.addLast(SdkValue(constant, fromSdk = false))
                now is FieldInsnNode && now.opcode == Opcodes.GETSTATIC -> stack.addLast(field(now, depth))
                now is VarInsnNode -> stack.addLast(locals[now.`var`])
                now is MethodInsnNode -> {
                    val args = Type.getArgumentTypes(now.desc).map { stack.removeLast() }.reversed()
                    if (now.opcode != Opcodes.INVOKESTATIC) stack.removeLast()
                    stack.addLast(call(now, args, depth))
                }
                now is JumpInsnNode -> {
                    if (now.opcode != Opcodes.GOTO) {
                        val b = stack.removeLast()
                        val taken = if (now.opcode in Opcodes.IF_ICMPEQ..Opcodes.IF_ICMPLE) {
                            compare(now.opcode, stack.removeLast() ?: return null, b ?: return null)
                        } else {
                            compare(now.opcode, b ?: return null, null)
                        } ?: return null
                        fromSdk = fromSdk || taken.fromSdk
                        if (taken.number == 0) return@repeat
                    }
                    insn = now.label
                }
                // IRETURN or PUTSTATIC
                else -> return stack.removeLast()?.let { SdkValue(it.number, fromSdk || it.fromSdk) }
            }
        }
        return null
    }

    /** True for the few instructions that [run] understands. */
    private fun AbstractInsnNode.isSimple(): Boolean = when (this) {
        is LabelNode, is LineNumberNode, is FrameNode -> true
        is FieldInsnNode -> opcode == Opcodes.GETSTATIC && Type.getType(desc).size == 1
        is VarInsnNode -> opcode == Opcodes.ILOAD || opcode == Opcodes.ALOAD
        is MethodInsnNode -> Type.getReturnType(desc).size == 1 && Type.getArgumentTypes(desc).all { it.size == 1 }
        is JumpInsnNode -> opcode in Opcodes.IFEQ..Opcodes.IF_ICMPLE || opcode == Opcodes.GOTO
        else -> opcode == Opcodes.IRETURN || intConstant() != null
    }

    private fun key(owner: String, name: String, desc: String) = "$owner.$name$desc"

    private companion object {
        const val MAX_DEPTH = 6
        const val MAX_STEPS = 200
    }
}
