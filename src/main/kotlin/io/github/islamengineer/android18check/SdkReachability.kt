package io.github.islamengineer.android18check

import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.IntInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LookupSwitchInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TableSwitchInsnNode

private const val ANDROID_18 = 38

/**
 * The instructions of [method] that can run on Android 18.
 *
 * Libraries often keep old calls behind `if (Build.VERSION.SDK_INT < 21)`. Those branches never run on Android 18, so
 * reporting them would be a false alarm. Only checks written directly in the same method are understood.
 */
internal fun reachableOnAndroid18(method: MethodNode): Set<AbstractInsnNode> {
    val seen = HashSet<AbstractInsnNode>()
    val queue = ArrayDeque<AbstractInsnNode>()
    fun add(insn: AbstractInsnNode?) {
        if (insn != null && seen.add(insn)) queue.add(insn)
    }

    val handlersAt = HashMap<AbstractInsnNode, MutableList<AbstractInsnNode>>()
    for (block in method.tryCatchBlocks) {
        generateSequence<AbstractInsnNode>(block.start) { it.next }.takeWhile { it !== block.end }
            .forEach { handlersAt.getOrPut(it) { mutableListOf() } += block.handler }
    }

    add(method.instructions.first)
    while (queue.isNotEmpty()) {
        val insn = queue.removeFirst()
        // Labels and line numbers can't throw, so they don't make a handler reachable.
        if (insn.opcode >= 0) handlersAt[insn]?.forEach(::add)
        when {
            insn is JumpInsnNode -> when (jumpsOnAndroid18(insn)) {
                true -> add(insn.label)
                false -> add(insn.next)
                null -> {
                    add(insn.label)
                    if (insn.opcode != Opcodes.GOTO) add(insn.next)
                }
            }
            insn is TableSwitchInsnNode -> (insn.labels + insn.dflt).forEach(::add)
            insn is LookupSwitchInsnNode -> (insn.labels + insn.dflt).forEach(::add)
            insn.opcode in Opcodes.IRETURN..Opcodes.RETURN || insn.opcode == Opcodes.ATHROW -> Unit
            else -> add(insn.next)
        }
    }
    return seen
}

/** The result of an SDK_INT comparison with a constant, or null if the jump is something else. */
private fun jumpsOnAndroid18(jump: JumpInsnNode): Boolean? {
    val right = jump.previousReal() ?: return null
    val left = right.previousReal() ?: return null
    val (a, b) = when {
        left.isSdkInt() -> ANDROID_18 to (right.intConstant() ?: return null)
        right.isSdkInt() -> (left.intConstant() ?: return null) to ANDROID_18
        else -> return null
    }
    return when (jump.opcode) {
        Opcodes.IF_ICMPLT -> a < b
        Opcodes.IF_ICMPLE -> a <= b
        Opcodes.IF_ICMPGT -> a > b
        Opcodes.IF_ICMPGE -> a >= b
        Opcodes.IF_ICMPEQ -> a == b
        Opcodes.IF_ICMPNE -> a != b
        else -> null
    }
}

private fun AbstractInsnNode.isSdkInt() = this is FieldInsnNode && owner == "android/os/Build\$VERSION" && name == "SDK_INT"

internal fun AbstractInsnNode.nextReal() = generateSequence(next) { it.next }.firstOrNull { it.opcode >= 0 }
internal fun AbstractInsnNode.previousReal() = generateSequence(previous) { it.previous }.firstOrNull { it.opcode >= 0 }

internal fun AbstractInsnNode.intConstant(): Int? = when {
    this is LdcInsnNode -> cst as? Int
    this is IntInsnNode && opcode != Opcodes.NEWARRAY -> operand
    this is InsnNode && opcode in Opcodes.ICONST_M1..Opcodes.ICONST_5 -> opcode - Opcodes.ICONST_0
    else -> null
}
