package io.github.islamengineer.android18check

import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InsnNode
import org.objectweb.asm.tree.IntInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.LabelNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.LookupSwitchInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TableSwitchInsnNode

/**
 * The instructions of [method] that can run on Android 18.
 *
 * Libraries often keep old calls behind `if (Build.VERSION.SDK_INT < 21)` or `if (!isModern())`. Those branches never
 * run on Android 18, so reporting them would be a false alarm.
 */
internal fun reachableOnAndroid18(method: MethodNode, helpers: SdkHelpers): Set<AbstractInsnNode> {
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

    val conditions = Conditions(method, helpers)
    add(method.instructions.first)
    while (queue.isNotEmpty()) {
        val insn = queue.removeFirst()
        // Labels and line numbers can't throw, so they don't make a handler reachable.
        if (insn.opcode >= 0) handlersAt[insn]?.forEach(::add)
        when {
            insn is JumpInsnNode -> when (conditions.jumps(insn)) {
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

/** Decides the jumps of one method that depend only on SDK_INT, directly or through a helper. */
private class Conditions(method: MethodNode, private val helpers: SdkHelpers) {
    /** Where paths can meet. The instruction before one of these didn't necessarily run. */
    private val joins: Set<LabelNode> = buildSet {
        for (insn in method.instructions) {
            when (insn) {
                is JumpInsnNode -> add(insn.label)
                is TableSwitchInsnNode -> addAll(insn.labels + insn.dflt)
                is LookupSwitchInsnNode -> addAll(insn.labels + insn.dflt)
            }
        }
        method.tryCatchBlocks.forEach { add(it.handler) }
    }

    /** True if [jump] is always taken on Android 18, false if never, null if that isn't known. */
    fun jumps(jump: JumpInsnNode): Boolean? {
        if (jump.opcode !in Opcodes.IFEQ..Opcodes.IF_ICMPLE) return null
        val right = before(jump) ?: return null
        val b = valueOf(right) ?: return null
        val result = if (jump.opcode >= Opcodes.IF_ICMPEQ) {
            compare(jump.opcode, before(right)?.let(::valueOf) ?: return null, b)
        } else {
            compare(jump.opcode, b, null)
        }
        return result?.takeIf { it.fromSdk }?.let { it.number != 0 }
    }

    /** The instruction that always runs right before [insn], or null if another path can lead here. */
    private fun before(insn: AbstractInsnNode): AbstractInsnNode? =
        generateSequence(insn.previous) { it.previous }.firstOrNull { it.opcode >= 0 || it in joins }?.takeIf { it.opcode >= 0 }

    private fun valueOf(insn: AbstractInsnNode): SdkValue? {
        insn.intConstant()?.let { return SdkValue(it, fromSdk = false) }
        return when {
            insn is FieldInsnNode && insn.opcode == Opcodes.GETSTATIC -> helpers.field(insn)
            insn is MethodInsnNode -> {
                // Arguments are only read when all of them are plain constants, as in isAtLeast(21).
                val count = Type.getArgumentTypes(insn.desc).size
                val args = generateSequence(before(insn), ::before).take(count).map { it.intConstant() }.toList().reversed()
                val known = args.size == count && args.none { it == null }
                helpers.call(insn, List(count) { i -> if (known) SdkValue(args[i]!!, fromSdk = false) else null })
            }
            else -> null
        }
    }
}

internal fun AbstractInsnNode.nextReal() = generateSequence(next) { it.next }.firstOrNull { it.opcode >= 0 }
internal fun AbstractInsnNode.previousReal() = generateSequence(previous) { it.previous }.firstOrNull { it.opcode >= 0 }

internal fun AbstractInsnNode.intConstant(): Int? = when {
    this is LdcInsnNode -> cst as? Int
    this is IntInsnNode && opcode != Opcodes.NEWARRAY -> operand
    this is InsnNode && opcode in Opcodes.ICONST_M1..Opcodes.ICONST_5 -> opcode - Opcodes.ICONST_0
    else -> null
}
