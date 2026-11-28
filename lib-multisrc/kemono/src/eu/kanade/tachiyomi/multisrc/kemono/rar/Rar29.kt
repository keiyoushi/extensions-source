package eu.kanade.tachiyomi.multisrc.kemono.rar

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import kotlin.math.abs

interface Rar29PpmEngine {
    fun resetState()
    fun initBlock(
        bitReader: RarBitReader,
        onVmFilter: ((firstByte: Int, vmPayload: ByteArray, window: RarDecodeWindow) -> Unit)? = null,
    )
    fun decodeChunk(
        window: RarDecodeWindow,
        maxBytesToProduce: Long,
        fileBasePos: Long,
        out: OutputStream,
        onFlushed: (Long) -> Unit,
    ): PpmBlockOutcome
}

enum class PpmBlockOutcome {
    END_OF_FILE,
    SWITCH_TO_LZ_KEEP_TABLES,
    SWITCH_TO_NEW_TABLE,
    CONTINUE_PPM,
}

class RarVm {
    companion object {
        const val MEM_SIZE = 0x40000
        const val MEM_MASK = MEM_SIZE - 1
        const val GLOBAL_MEM_ADDR = 0x3C000
        const val GLOBAL_MEM_SIZE = 0x4000
        const val FIXED_GLOBAL_SIZE = 64
        private const val MAX_VM_OPS = 25_000_000

        private const val FC = 1
        private const val FZ = 2
        private const val FS = Int.MIN_VALUE

        private const val OP_NONE = 0
        private const val OP_REG = 1
        private const val OP_INT = 2
        private const val OP_REGMEM = 3
        private const val OP_MEM = 4

        private const val CF_OP0 = 0x00
        private const val CF_OP1 = 0x01
        private const val CF_OP2 = 0x02
        private const val CF_OPMASK = 0x03
        private const val CF_BYTEMODE = 0x04
        private const val CF_CHFLAGS = 0x08
        private const val CF_JUMP = 0x10
        private const val CF_PROC = 0x20
        private const val CF_USEFLAGS = 0x40

        private val CMD_FLAGS = intArrayOf(
            CF_OP2 or CF_BYTEMODE,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP1 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP1 or CF_JUMP,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1 or CF_JUMP or CF_USEFLAGS,
            CF_OP1,
            CF_OP1,
            CF_OP1 or CF_PROC,
            CF_OP0 or CF_PROC,
            CF_OP1 or CF_BYTEMODE,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP1 or CF_BYTEMODE or CF_CHFLAGS,
            CF_OP0,
            CF_OP0,
            CF_OP0 or CF_USEFLAGS,
            CF_OP0 or CF_CHFLAGS,
            CF_OP2,
            CF_OP2,
            CF_OP2 or CF_BYTEMODE,
            CF_OP2 or CF_BYTEMODE,
            CF_OP2 or CF_BYTEMODE,
            CF_OP2 or CF_BYTEMODE or CF_USEFLAGS or CF_CHFLAGS,
            CF_OP2 or CF_BYTEMODE or CF_USEFLAGS or CF_CHFLAGS,
            CF_OP0,
        )

        fun readVmNumber(br: RarBitReader): Int = when (br.readBits(2)) {
            0 -> br.readBits(4)
            1 -> {
                val v = br.readBits(8)
                if (v < 16) {
                    // Top nibble is zero: sign-extended 8-bit value stored after those 4 bits.
                    (-256) or ((v shl 4) or br.readBits(4))
                } else {
                    v
                }
            }
            2 -> br.readBits(16)
            else -> br.readBits(32)
        }
    }

    data class VmOperand(
        val type: Int = OP_NONE,
        val reg: Int = 0,
        val value: Int = 0,
    )

    data class VmInstruction(
        val op: Int,
        val byteMode: Boolean,
        val op1: VmOperand = VmOperand(),
        val op2: VmOperand = VmOperand(),
    )

    class VmProgram(
        val instructions: List<VmInstruction>,
        val staticData: ByteArray,
        var globalData: ByteArray = ByteArray(0),
    )

    val mem = ByteArray(MEM_SIZE)
    private val r = IntArray(8)
    private var flags = 0

    fun readMem32(addr: Int): Int {
        val a = addr and MEM_MASK
        return (mem[a].toInt() and 0xFF) or
            ((mem[(a + 1) and MEM_MASK].toInt() and 0xFF) shl 8) or
            ((mem[(a + 2) and MEM_MASK].toInt() and 0xFF) shl 16) or
            ((mem[(a + 3) and MEM_MASK].toInt() and 0xFF) shl 24)
    }

    fun writeMem32(addr: Int, value: Int) {
        val a = addr and MEM_MASK
        mem[a] = (value and 0xFF).toByte()
        mem[(a + 1) and MEM_MASK] = ((value ushr 8) and 0xFF).toByte()
        mem[(a + 2) and MEM_MASK] = ((value ushr 16) and 0xFF).toByte()
        mem[(a + 3) and MEM_MASK] = ((value ushr 24) and 0xFF).toByte()
    }

    fun compileProgram(rawCodeWithXor: ByteArray): VmProgram {
        require(rawCodeWithXor.size >= 2) { "RAR VM program too short (${rawCodeWithXor.size} bytes)" }

        var xorCheck = 0
        for (i in 1 until rawCodeWithXor.size) {
            xorCheck = xorCheck xor (rawCodeWithXor[i].toInt() and 0xFF)
        }
        val expectedXor = rawCodeWithXor[0].toInt() and 0xFF
        require((xorCheck and 0xFF) == expectedXor) {
            "RAR VM program XOR checksum mismatch (expected=0x${expectedXor.toString(16)}, actual=0x${(xorCheck and 0xFF).toString(16)})"
        }

        val bytecode = rawCodeWithXor.copyOfRange(1, rawCodeWithXor.size)
        val br = RarBitReader(ByteArrayInputStream(bytecode))
        val totalBits = bytecode.size * 8L

        val staticData = if (br.readBits(1) == 1) {
            val staticLen = readVmNumber(br) + 1
            require(staticLen in 1..GLOBAL_MEM_SIZE) { "Invalid RAR VM static data length: $staticLen" }
            ByteArray(staticLen) { br.readBits(8).toByte() }
        } else {
            ByteArray(0)
        }

        val instructions = ArrayList<VmInstruction>()
        while ((br.totalBitsRead ushr 3) < bytecode.size) {
            if (totalBits - br.totalBitsRead <= 8L) {
                val rem = (totalBits - br.totalBitsRead).toInt()
                if (rem <= 0) break
                val peek = br.peek16Padded(rem) and 0xFFFF
                if (peek == 0) break
            }

            val curIp = instructions.size
            var op = br.readBits(4)
            if ((op and 0x08) != 0) {
                op = ((op shl 2) or br.readBits(2)) - 24
            }
            require(op in CMD_FLAGS.indices) { "Invalid RAR VM opcode: $op" }

            val cmdFlags = CMD_FLAGS[op]
            val byteMode = ((cmdFlags and CF_BYTEMODE) != 0) && (br.readBits(1) == 1)
            val opCount = cmdFlags and CF_OPMASK
            val isJumpOrProc = (cmdFlags and (CF_JUMP or CF_PROC)) != 0

            val op1 = if (opCount >= 1) decodeOperand(br, byteMode, isJumpOrProc && opCount == 1, curIp) else VmOperand()
            val op2 = if (opCount == 2) decodeOperand(br, byteMode, false, curIp) else VmOperand()

            instructions.add(VmInstruction(op, byteMode, op1, op2))
        }

        instructions.add(VmInstruction(op = 22, byteMode = false))
        return VmProgram(instructions, staticData)
    }

    private fun decodeOperand(br: RarBitReader, byteMode: Boolean, isJumpTarget: Boolean, curIp: Int): VmOperand {
        if (br.readBits(1) == 1) {
            return VmOperand(type = OP_REG, reg = br.readBits(3))
        }
        if (br.readBits(1) == 0) {
            var v = if (byteMode) br.readBits(8) else readVmNumber(br)
            if (isJumpTarget) {
                v = if (v >= 256) {
                    v - 256
                } else {
                    val rel = when {
                        v >= 136 -> v - 264
                        v >= 16 -> v - 8
                        v >= 8 -> v - 16
                        else -> v
                    }
                    curIp + rel
                }
            }
            return VmOperand(type = OP_INT, value = v)
        }
        if (br.readBits(1) == 0) {
            return VmOperand(type = OP_REGMEM, reg = br.readBits(3), value = 0)
        }
        return if (br.readBits(1) == 0) {
            val reg = br.readBits(3)
            VmOperand(type = OP_REGMEM, reg = reg, value = readVmNumber(br))
        } else {
            VmOperand(type = OP_MEM, value = readVmNumber(br))
        }
    }

    private fun getOperandValue(op: VmOperand, byteMode: Boolean): Int = when (op.type) {
        OP_REG -> if (byteMode) r[op.reg] and 0xFF else r[op.reg]
        OP_INT -> if (byteMode) op.value and 0xFF else op.value
        OP_REGMEM -> {
            val addr = (r[op.reg] + op.value) and MEM_MASK
            if (byteMode) mem[addr].toInt() and 0xFF else readMem32(addr)
        }
        OP_MEM -> {
            val addr = op.value and MEM_MASK
            if (byteMode) mem[addr].toInt() and 0xFF else readMem32(addr)
        }
        else -> 0
    }

    private fun setOperandValue(op: VmOperand, byteMode: Boolean, value: Int) {
        when (op.type) {
            OP_REG -> {
                if (byteMode) {
                    r[op.reg] = (r[op.reg] and -256) or (value and 0xFF)
                } else {
                    r[op.reg] = value
                }
            }
            OP_REGMEM -> {
                val addr = (r[op.reg] + op.value) and MEM_MASK
                if (byteMode) mem[addr] = (value and 0xFF).toByte() else writeMem32(addr, value)
            }
            OP_MEM -> {
                val addr = op.value and MEM_MASK
                if (byteMode) mem[addr] = (value and 0xFF).toByte() else writeMem32(addr, value)
            }
        }
    }

    private fun updateFlags(result: Int, byteMode: Boolean, carry: Int) {
        val masked = if (byteMode) result and 0xFF else result
        val sign = if (byteMode) {
            if ((masked and 0x80) != 0) FS else 0
        } else {
            if (masked < 0) FS else 0
        }
        val zero = if (masked == 0) FZ else 0
        flags = sign or zero or (carry and FC)
    }

    fun execute(program: VmProgram, initRegs: IntArray) {
        System.arraycopy(initRegs, 0, r, 0, 8)
        flags = 0

        r[7] -= 4
        writeMem32(r[7], -1)

        var ip = 0
        var opsExecuted = 0
        val code = program.instructions

        while (ip in code.indices) {
            if (++opsExecuted > MAX_VM_OPS) {
                throw IllegalStateException("RAR VM exceeded max instruction limit ($MAX_VM_OPS)")
            }

            val ins = code[ip]
            val bm = ins.byteMode

            when (ins.op) {
                0 -> setOperandValue(ins.op1, bm, getOperandValue(ins.op2, bm))
                1 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    val res = v1 - v2
                    val carry = if (Integer.compareUnsigned(v1, v2) < 0) FC else 0
                    updateFlags(res, bm, carry)
                }
                2 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    val res = v1 + v2
                    val carry = if (bm) {
                        if ((res and 0x100) != 0) FC else 0
                    } else {
                        if (Integer.compareUnsigned(res, v1) < 0) FC else 0
                    }
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                3 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    val res = v1 - v2
                    val carry = if (Integer.compareUnsigned(v1, v2) < 0) FC else 0
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                4 -> if ((flags and FZ) != 0) {
                    ip = ins.op1.value
                    continue
                }
                5 -> if ((flags and FZ) == 0) {
                    ip = ins.op1.value
                    continue
                }
                6 -> {
                    val res = getOperandValue(ins.op1, bm) + 1
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, flags and FC)
                }
                7 -> {
                    val res = getOperandValue(ins.op1, bm) - 1
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, flags and FC)
                }
                8 -> {
                    ip = ins.op1.value
                    continue
                }
                9 -> {
                    val res = getOperandValue(ins.op1, bm) xor getOperandValue(ins.op2, bm)
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, 0)
                }
                10 -> {
                    val res = getOperandValue(ins.op1, bm) and getOperandValue(ins.op2, bm)
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, 0)
                }
                11 -> {
                    val res = getOperandValue(ins.op1, bm) or getOperandValue(ins.op2, bm)
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, 0)
                }
                12 -> {
                    val res = getOperandValue(ins.op1, bm) and getOperandValue(ins.op2, bm)
                    updateFlags(res, bm, 0)
                }
                13 -> if ((flags and FS) != 0) {
                    ip = ins.op1.value
                    continue
                }
                14 -> if ((flags and FS) == 0) {
                    ip = ins.op1.value
                    continue
                }
                15 -> if ((flags and FC) != 0) {
                    ip = ins.op1.value
                    continue
                }
                16 -> if ((flags and (FC or FZ)) != 0) {
                    ip = ins.op1.value
                    continue
                }
                17 -> if ((flags and (FC or FZ)) == 0) {
                    ip = ins.op1.value
                    continue
                }
                18 -> if ((flags and FC) == 0) {
                    ip = ins.op1.value
                    continue
                }
                19 -> {
                    val v = getOperandValue(ins.op1, false)
                    r[7] -= 4
                    writeMem32(r[7], v)
                }
                20 -> {
                    val v = readMem32(r[7])
                    r[7] += 4
                    setOperandValue(ins.op1, false, v)
                }
                21 -> {
                    r[7] -= 4
                    writeMem32(r[7], ip + 1)
                    ip = ins.op1.value
                    continue
                }
                22 -> {
                    val retAddr = readMem32(r[7])
                    r[7] += 4
                    if (retAddr == -1) return
                    ip = retAddr
                    continue
                }
                23 -> {
                    val res = getOperandValue(ins.op1, bm).inv()
                    setOperandValue(ins.op1, bm, res)
                }
                24 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val shift = getOperandValue(ins.op2, bm) and 0x1F
                    val res = v1 shl shift
                    val width = if (bm) 8 else 32
                    val carry = if (shift in 1..width && ((v1 ushr (width - shift)) and 1) != 0) FC else 0
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                25 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val shift = getOperandValue(ins.op2, bm) and 0x1F
                    val res = v1 ushr shift
                    val carry = if (shift in 1..32 && ((v1 ushr (shift - 1)) and 1) != 0) FC else 0
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                26 -> {
                    val raw = getOperandValue(ins.op1, bm)
                    val signed = if (bm) raw.toByte().toInt() else raw
                    val shift = getOperandValue(ins.op2, bm) and 0x1F
                    val res = signed shr shift
                    val carry = if (shift in 1..32 && ((signed shr (shift - 1)) and 1) != 0) FC else 0
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                27 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val res = -v1
                    val carry = if ((if (bm) v1 and 0xFF else v1) != 0) FC else 0
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                28 -> {
                    for (regIdx in 0..7) {
                        r[7] -= 4
                        writeMem32(r[7], r[regIdx])
                    }
                }
                29 -> {
                    r[7] += 4
                    for (regIdx in 6 downTo 0) {
                        r[regIdx] = readMem32(r[7])
                        r[7] += 4
                    }
                }
                30 -> {
                    r[7] -= 4
                    writeMem32(r[7], flags)
                }
                31 -> {
                    flags = readMem32(r[7])
                    r[7] += 4
                }
                32 -> {
                    val v2 = getOperandValue(ins.op2, byteMode = true) and 0xFF
                    setOperandValue(ins.op1, byteMode = false, v2)
                }
                33 -> {
                    val v2 = (getOperandValue(ins.op2, byteMode = true) and 0xFF).toByte().toInt()
                    setOperandValue(ins.op1, byteMode = false, v2)
                }
                34 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    setOperandValue(ins.op1, bm, v2)
                    setOperandValue(ins.op2, bm, v1)
                }
                35 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    setOperandValue(ins.op1, bm, v1 * v2)
                }
                36 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    if (v2 != 0) {
                        setOperandValue(ins.op1, bm, Integer.divideUnsigned(v1, v2))
                    }
                }
                37 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    val cIn = flags and FC
                    val res = v1 + v2 + cIn
                    val carry = if (bm) {
                        if ((res and 0x100) != 0) FC else 0
                    } else {
                        if (Integer.compareUnsigned(res, v1) < 0 || (cIn != 0 && res == v1)) FC else 0
                    }
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                38 -> {
                    val v1 = getOperandValue(ins.op1, bm)
                    val v2 = getOperandValue(ins.op2, bm)
                    val cIn = flags and FC
                    val res = v1 - v2 - cIn
                    val carry = if (Integer.compareUnsigned(v1, v2) < 0 || (cIn != 0 && v1 == v2)) FC else 0
                    setOperandValue(ins.op1, bm, res)
                    updateFlags(res, bm, carry)
                }
                39 -> {}
            }
            ip++
        }
    }
}

class Rar29VmFilterManager {
    private companion object {
        const val STD_NONE = 0
        const val STD_E8 = 1
        const val STD_E8E9 = 2
        const val STD_ITANIUM = 3
        const val STD_DELTA = 4
        const val STD_RGB = 5
        const val STD_AUDIO = 6
        const val MAX_UNPACK_FILTERS = 8192
        const val MAX_CHANNELS = 1024
        const val STD_MEM_LIMIT = RarVm.MEM_SIZE

        // (code length, CRC32 of the whole program incl. XOR byte, type) as in unrar's RarVM::Prepare.
        val STD_LIST = arrayOf(
            Triple(53, 0xad576887L, STD_E8),
            Triple(57, 0x3cd7e57eL, STD_E8E9),
            Triple(120, 0x3769893fL, STD_ITANIUM),
            Triple(29, 0x0e06077dL, STD_DELTA),
            Triple(149, 0x1c2c5dc8L, STD_RGB),
            Triple(216, 0xbc85e701L, STD_AUDIO),
        )
    }

    private class VmFilter(val code: ByteArray, val stdType: Int) {
        var program: RarVm.VmProgram? = null
        var execCount = 0
    }

    private class Stage(val filter: VmFilter, val initRegs: IntArray, val globalData: ByteArray?)

    private class PendingBlock(val startPos: Long, val length: Int) {
        val stages = ArrayList<Stage>()
        var applied = false
    }

    private val vm = RarVm()
    private val filters = ArrayList<VmFilter>()
    private val oldFilterLengths = ArrayList<Int>()
    private var lastFilter = 0
    private var lastBlock: PendingBlock? = null

    fun reset() {
        filters.clear()
        oldFilterLengths.clear()
        lastFilter = 0
        lastBlock = null
    }

    fun parseAndSchedule(firstByte: Int, vmPayload: ByteArray, window: RarDecodeWindow) {
        val br = RarBitReader(ByteArrayInputStream(vmPayload))

        val filterPos: Int = if ((firstByte and 0x80) != 0) {
            val raw = RarVm.readVmNumber(br)
            if (raw == 0) {
                reset()
                0
            } else {
                raw - 1
            }
        } else {
            lastFilter
        }
        require(filterPos >= 0 && filterPos <= filters.size && filterPos <= oldFilterLengths.size) {
            "Invalid RAR VM filter reference index: $filterPos (total=${filters.size})"
        }
        lastFilter = filterPos
        val isNewFilter = filterPos == filters.size
        if (isNewFilter) {
            require(filterPos <= MAX_UNPACK_FILTERS) { "Too many distinct RAR VM filters" }
            oldFilterLengths.add(0)
        }

        var blockStartRel = RarVm.readVmNumber(br).toLong() and 0xFFFFFFFFL
        if ((firstByte and 0x40) != 0) {
            blockStartRel += 258L
        }

        val blockLengthRaw = if ((firstByte and 0x20) != 0) {
            RarVm.readVmNumber(br).also { oldFilterLengths[filterPos] = it }
        } else {
            oldFilterLengths[filterPos]
        }
        val blockLength = blockLengthRaw.toLong() and 0xFFFFFFFFL

        val initRegs = IntArray(8)
        initRegs[3] = RarVm.GLOBAL_MEM_ADDR
        initRegs[4] = blockLengthRaw
        if ((firstByte and 0x10) != 0) {
            val regMask = br.readBits(7)
            for (regIdx in 0 until 7) {
                if ((regMask and (1 shl regIdx)) != 0) {
                    initRegs[regIdx] = RarVm.readVmNumber(br)
                }
            }
        }

        if (isNewFilter) {
            val codeLen = RarVm.readVmNumber(br).toLong() and 0xFFFFFFFFL
            require(codeLen in 1L until 0x10000L) { "Invalid RAR VM code size: $codeLen" }
            val rawCode = ByteArray(codeLen.toInt()) { br.readBits(8).toByte() }

            var xorSum = 0
            for (i in 1 until rawCode.size) xorSum = xorSum xor (rawCode[i].toInt() and 0xFF)
            require((xorSum and 0xFF) == (rawCode[0].toInt() and 0xFF)) {
                "RAR VM program XOR checksum mismatch"
            }

            val crc = CRC32().also { it.update(rawCode) }.value
            val stdType = STD_LIST.firstOrNull { it.first == rawCode.size && it.second == crc }?.third ?: STD_NONE
            filters.add(VmFilter(rawCode, stdType))
        }
        val filter = filters[filterPos]

        var globalData: ByteArray? = null
        if ((firstByte and 0x08) != 0) {
            val globalLen = RarVm.readVmNumber(br).toLong() and 0xFFFFFFFFL
            require(globalLen <= RarVm.GLOBAL_MEM_SIZE) { "Invalid RAR VM global data length: $globalLen" }
            globalData = ByteArray(globalLen.toInt()) { br.readBits(8).toByte() }
        }

        if (blockLength == 0L || blockLength > RarVm.GLOBAL_MEM_ADDR) return

        val stage = Stage(filter, initRegs, globalData)
        val startPos = window.writePos + blockStartRel
        val prev = lastBlock
        if (prev != null && !prev.applied && prev.startPos == startPos && prev.length == blockLength.toInt()) {
            // Several filters on the same block are applied one after another (unrar UnpWriteBuf30).
            prev.stages.add(stage)
            return
        }

        val block = PendingBlock(startPos, blockLength.toInt())
        block.stages.add(stage)
        lastBlock = block
        window.addFilter(
            startPos,
            block.length,
        ) { winBuf, winMask, blockStart, length, fileOffset ->
            block.applied = true
            var data = extractWindowBlock(winBuf, winMask, blockStart, length)
            for (st in block.stages) {
                data = runStage(st, data, fileOffset)
            }
            data
        }
    }

    private fun runStage(stage: Stage, data: ByteArray, fileOffset: Long): ByteArray {
        val filter = stage.filter
        val regs = stage.initRegs
        val offset32 = fileOffset.toInt()
        return when (filter.stdType) {
            STD_E8 -> stdE8(data, offset32, false)
            STD_E8E9 -> stdE8(data, offset32, true)
            STD_ITANIUM -> stdItanium(data, offset32)
            STD_DELTA -> stdDelta(data, regs[0])
            STD_RGB -> stdRgb(data, regs[0], regs[1])
            STD_AUDIO -> stdAudio(data, regs[0])
            else -> runCustomProgram(stage, data, fileOffset)
        }
    }

    private fun stdE8(data: ByteArray, fileOffset: Int, includeE9: Boolean): ByteArray {
        val size = data.size
        if (size < 4) return data
        val fileSize = 0x1000000
        var curPos = 0
        var i = 0
        while (curPos < size - 4) {
            val b = data[i++].toInt() and 0xFF
            curPos++
            if (b == 0xE8 || (includeE9 && b == 0xE9)) {
                val offset = curPos + fileOffset
                val addr = (data[i].toInt() and 0xFF) or ((data[i + 1].toInt() and 0xFF) shl 8) or
                    ((data[i + 2].toInt() and 0xFF) shl 16) or ((data[i + 3].toInt() and 0xFF) shl 24)
                var fixed: Int? = null
                if (addr < 0) {
                    if (addr + offset >= 0) fixed = addr + fileSize
                } else if (addr - fileSize < 0) {
                    fixed = addr - offset
                }
                if (fixed != null) {
                    data[i] = fixed.toByte()
                    data[i + 1] = (fixed ushr 8).toByte()
                    data[i + 2] = (fixed ushr 16).toByte()
                    data[i + 3] = (fixed ushr 24).toByte()
                }
                i += 4
                curPos += 4
            }
        }
        return data
    }

    private fun itaniumGetBits(d: ByteArray, base: Int, bitPos: Int, bitCount: Int): Int {
        val inAddr = base + bitPos / 8
        val inBit = bitPos and 7
        var field = (d[inAddr].toInt() and 0xFF) or ((d[inAddr + 1].toInt() and 0xFF) shl 8) or
            ((d[inAddr + 2].toInt() and 0xFF) shl 16) or ((d[inAddr + 3].toInt() and 0xFF) shl 24)
        field = field ushr inBit
        return field and (-1 ushr (32 - bitCount))
    }

    private fun itaniumSetBits(d: ByteArray, base: Int, value: Int, bitPos: Int) {
        val inAddr = base + bitPos / 8
        val inBit = bitPos and 7
        var andMask = -1 ushr 12
        andMask = (andMask shl inBit).inv()
        var field = value shl inBit
        for (i in 0 until 4) {
            d[inAddr + i] = ((d[inAddr + i].toInt() and andMask) or field).toByte()
            andMask = (andMask ushr 8) or 0xFF000000.toInt()
            field = field ushr 8
        }
    }

    private fun stdItanium(data: ByteArray, fileOffset: Int): ByteArray {
        val size = data.size
        if (size < 21) return data
        val masks = intArrayOf(4, 4, 6, 6, 0, 0, 7, 7, 4, 4, 0, 0, 4, 4, 0, 0)
        var curPos = 0
        var fo = fileOffset ushr 4
        var d = 0
        while (curPos < size - 21) {
            val sel = (data[d].toInt() and 0x1F) - 0x10
            if (sel >= 0) {
                val cmdMask = masks[sel]
                if (cmdMask != 0) {
                    for (i in 0..2) {
                        if ((cmdMask and (1 shl i)) != 0) {
                            val startPos = i * 41 + 5
                            val opType = itaniumGetBits(data, d, startPos + 37, 4)
                            if (opType == 5) {
                                val off = itaniumGetBits(data, d, startPos + 13, 20)
                                itaniumSetBits(data, d, (off - fo) and 0xFFFFF, startPos + 13)
                            }
                        }
                    }
                }
            }
            d += 16
            curPos += 16
            fo++
        }
        return data
    }

    private fun stdDelta(data: ByteArray, channelsReg: Int): ByteArray {
        val size = data.size
        val channels = channelsReg.toLong() and 0xFFFFFFFFL
        if (size > STD_MEM_LIMIT / 2 || channels > MAX_CHANNELS || channels == 0L) return data
        val ch = channels.toInt()
        val out = ByteArray(size)
        var srcPos = 0
        for (c in 0 until ch) {
            var prev = 0
            var dst = c
            while (dst < size) {
                prev = (prev - (data[srcPos++].toInt() and 0xFF)) and 0xFF
                out[dst] = prev.toByte()
                dst += ch
            }
        }
        return out
    }

    private fun stdRgb(data: ByteArray, widthReg: Int, posRReg: Int): ByteArray {
        val size = data.size
        val width = (widthReg - 3).toLong() and 0xFFFFFFFFL
        val posR = posRReg.toLong() and 0xFFFFFFFFL
        if (size > STD_MEM_LIMIT / 2 || size < 3 || width > size || posR > 2) return data
        val w = width.toInt()
        val out = ByteArray(size)
        var srcPos = 0
        for (c in 0 until 3) {
            var prev = 0
            var i = c
            while (i < size) {
                val predicted: Int
                if (i >= w + 3) {
                    val upper = out[i - w].toInt() and 0xFF
                    val upperLeft = out[i - w - 3].toInt() and 0xFF
                    val p = prev + upper - upperLeft
                    val pa = abs(p - prev)
                    val pb = abs(p - upper)
                    val pc = abs(p - upperLeft)
                    predicted = if (pa <= pb && pa <= pc) {
                        prev
                    } else if (pb <= pc) {
                        upper
                    } else {
                        upperLeft
                    }
                } else {
                    predicted = prev
                }
                prev = (predicted - (data[srcPos++].toInt() and 0xFF)) and 0xFF
                out[i] = prev.toByte()
                i += 3
            }
        }
        var i = posR.toInt()
        val border = size - 2
        while (i < border) {
            val g = out[i + 1].toInt()
            out[i] = (out[i] + g).toByte()
            out[i + 2] = (out[i + 2] + g).toByte()
            i += 3
        }
        return out
    }

    private fun stdAudio(data: ByteArray, channelsReg: Int): ByteArray {
        val size = data.size
        val channels = channelsReg.toLong() and 0xFFFFFFFFL
        if (size > STD_MEM_LIMIT / 2 || channels > 128 || channels == 0L) return data
        val ch = channels.toInt()
        val out = ByteArray(size)
        var srcPos = 0
        for (c in 0 until ch) {
            var prevByte = 0
            var prevDelta = 0
            val dif = IntArray(7)
            var d1 = 0
            var d2 = 0
            var d3: Int
            var k1 = 0
            var k2 = 0
            var k3 = 0
            var i = c
            var byteCount = 0
            while (i < size) {
                d3 = d2
                d2 = prevDelta - d1
                d1 = prevDelta

                var predicted = 8 * prevByte + k1 * d1 + k2 * d2 + k3 * d3
                predicted = (predicted ushr 3) and 0xFF

                val curByte = data[srcPos++].toInt() and 0xFF
                predicted -= curByte
                out[i] = predicted.toByte()
                prevDelta = (predicted - prevByte).toByte().toInt()
                prevByte = predicted and 0xFF

                val d = curByte.toByte().toInt() shl 3
                dif[0] += abs(d)
                dif[1] += abs(d - d1)
                dif[2] += abs(d + d1)
                dif[3] += abs(d - d2)
                dif[4] += abs(d + d2)
                dif[5] += abs(d - d3)
                dif[6] += abs(d + d3)

                if ((byteCount and 0x1F) == 0) {
                    var minDif = dif[0]
                    var numMinDif = 0
                    dif[0] = 0
                    for (j in 1 until 7) {
                        if (dif[j] < minDif) {
                            minDif = dif[j]
                            numMinDif = j
                        }
                        dif[j] = 0
                    }
                    when (numMinDif) {
                        1 -> if (k1 >= -16) k1--
                        2 -> if (k1 < 16) k1++
                        3 -> if (k2 >= -16) k2--
                        4 -> if (k2 < 16) k2++
                        5 -> if (k3 >= -16) k3--
                        6 -> if (k3 < 16) k3++
                    }
                }
                i += ch
                byteCount++
            }
        }
        return out
    }

    // Fallback for non-standard programs; rar/unrar encoders only emit the six standard ones.
    private fun runCustomProgram(stage: Stage, data: ByteArray, fileOffset: Long): ByteArray {
        val filter = stage.filter
        val program = filter.program ?: vm.compileProgram(filter.code).also {
            it.globalData = ByteArray(RarVm.GLOBAL_MEM_SIZE - RarVm.FIXED_GLOBAL_SIZE)
            if (it.staticData.isNotEmpty()) {
                System.arraycopy(it.staticData, 0, it.globalData, 0, minOf(it.staticData.size, it.globalData.size))
            }
            filter.program = it
        }

        val length = data.size
        System.arraycopy(data, 0, vm.mem, 0, length)
        vm.mem.fill(0, RarVm.GLOBAL_MEM_ADDR, RarVm.MEM_SIZE)

        val dynamicGlobalSize = RarVm.GLOBAL_MEM_SIZE - RarVm.FIXED_GLOBAL_SIZE
        System.arraycopy(program.globalData, 0, vm.mem, RarVm.GLOBAL_MEM_ADDR + RarVm.FIXED_GLOBAL_SIZE, dynamicGlobalSize)
        stage.globalData?.let {
            System.arraycopy(it, 0, vm.mem, RarVm.GLOBAL_MEM_ADDR + RarVm.FIXED_GLOBAL_SIZE, minOf(it.size, dynamicGlobalSize))
        }

        val regs = stage.initRegs.copyOf()
        regs[4] = length
        regs[5] = filter.execCount
        regs[6] = fileOffset.toInt()
        for (regIdx in 0 until 7) {
            vm.writeMem32(RarVm.GLOBAL_MEM_ADDR + regIdx * 4, regs[regIdx])
        }
        vm.writeMem32(RarVm.GLOBAL_MEM_ADDR + 0x1C, length)
        vm.writeMem32(RarVm.GLOBAL_MEM_ADDR + 0x20, 0)
        vm.writeMem32(RarVm.GLOBAL_MEM_ADDR + 0x24, fileOffset.toInt())
        vm.writeMem32(RarVm.GLOBAL_MEM_ADDR + 0x28, (fileOffset ushr 32).toInt())
        vm.writeMem32(RarVm.GLOBAL_MEM_ADDR + 0x2C, filter.execCount)

        vm.execute(program, regs)
        filter.execCount++

        System.arraycopy(vm.mem, RarVm.GLOBAL_MEM_ADDR + RarVm.FIXED_GLOBAL_SIZE, program.globalData, 0, dynamicGlobalSize)

        var newPos = vm.readMem32(RarVm.GLOBAL_MEM_ADDR + 0x20) and RarVm.MEM_MASK
        var newSize = vm.readMem32(RarVm.GLOBAL_MEM_ADDR + 0x1C) and RarVm.MEM_MASK
        if (newPos + newSize >= RarVm.MEM_SIZE) {
            newPos = 0
            newSize = 0
        }
        return vm.mem.copyOfRange(newPos, newPos + newSize)
    }
}

class Rar29Decoder(
    dictSize: Int = 4 * 1024 * 1024,
    maxDictionarySize: Long = 256L * 1024L * 1024L,
    private val ppmEngine: Rar29PpmEngine? = null,
) : RarStreamDecoder {
    companion object {
        private const val NC29 = 299
        private const val DC29 = 60
        private const val LDC29 = 17
        private const val RC29 = 28
        private const val HUFF_TABLE_SIZE_29 = NC29 + DC29 + LDC29 + RC29

        private val L_DECODE_29 = intArrayOf(
            0, 1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 14, 16, 20, 24, 28,
            32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224,
        )
        private val L_BITS_29 = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
            3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5,
        )

        private val SHORT_DIST_29 = intArrayOf(0, 4, 8, 16, 32, 64, 128, 192)
        private val SHORT_BITS_29 = intArrayOf(2, 2, 3, 4, 5, 6, 6, 6)

        // Same generator as unrar's Unpack29 (DBitLengthCounts).
        private val DIST_BIT_LENGTH_COUNTS = intArrayOf(4, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 14, 0, 12)
        private val D_DECODE_29 = IntArray(DC29)
        private val D_BITS_29 = IntArray(DC29)

        init {
            var dist = 0
            var slot = 0
            for ((bitLength, count) in DIST_BIT_LENGTH_COUNTS.withIndex()) {
                repeat(count) {
                    D_DECODE_29[slot] = dist
                    D_BITS_29[slot] = bitLength
                    slot++
                    dist += 1 shl bitLength
                }
            }
        }
    }

    private val window = RarDecodeWindow(dictSize, maxDictionarySize)
    private val bitReader = RarBitReader(NULL_INPUT_STREAM)
    private val vmManager = Rar29VmFilterManager()

    private val bitLengthTable = RarHuffmanDecoder()
    private val mainTable = RarHuffmanDecoder()
    private val distTable = RarHuffmanDecoder()
    private val lowDistTable = RarHuffmanDecoder()
    private val repDistTable = RarHuffmanDecoder()
    private val codeLengths = IntArray(HUFF_TABLE_SIZE_29)
    private val oldCodeLengths = IntArray(HUFF_TABLE_SIZE_29)

    private val oldDist = IntArray(4)
    private var lastLength = 0
    private var prevLowDist = 0
    private var lowDistRepCount = 0
    private var tablesInitialized = false
    private var inPpmMode = false
    private var tablesRead3 = false

    fun resetState() {
        window.resetForNewFile(keepHistory = false)
        vmManager.reset()
        oldCodeLengths.fill(0)
        oldDist.fill(0)
        lastLength = 0
        prevLowDist = 0
        lowDistRepCount = 0
        tablesInitialized = false
        inPpmMode = false
        tablesRead3 = false
        ppmEngine?.resetState()
    }

    override fun ensureWindowSize(requestedDictSize: Int, maxDictionarySize: Long) {
        window.ensureSize(requestedDictSize, maxDictionarySize)
    }

    override fun decodeEntryStream(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean,
        out: OutputStream,
        extraDist: Boolean,
    ): Long = decodeFile(
        packedInput = packedInput,
        packedSize = packedSize,
        unpackedSize = unpackedSize,
        method = method,
        isSolid = isSolid,
        isEncrypted = isEncrypted,
        out = out,
    )

    fun decodeFile(
        packedInput: InputStream,
        packedSize: Long,
        unpackedSize: Long,
        method: Int,
        isSolid: Boolean,
        isEncrypted: Boolean = false,
        out: OutputStream,
    ): Long {
        val normMethod = if (method >= 0x30) method - 0x30 else method

        if (!isSolid) {
            resetState()
        } else {
            window.resetForNewFile(keepHistory = true)
        }

        val fileBasePos = window.writePos

        if (normMethod == 0) {
            var totalWritten = 0L
            packedInput.copyRarStoredStream(packedSize, unpackedSize, isEncrypted, "RAR4") { buf, off, len ->
                window.writeBytes(buf, off, len)
                totalWritten += window.flushTo(out, fileBasePos)
            }
            return totalWritten
        }

        require(normMethod in 1..5) { "Unsupported RAR4 compression method: $method" }
        if (unpackedSize == 0L && packedSize == 0L) return 0L

        bitReader.reset(packedInput)

        var needNewTable = !isSolid || !tablesRead3
        var totalWritten = 0L

        while (true) {
            if (needNewTable) {
                readBlockHeader()
                needNewTable = false
            }

            if (inPpmMode) {
                val ppm = ppmEngine
                    ?: throw UnsupportedOperationException("Archive uses RAR4 PPMd compression")
                val remaining = unpackedSize - (window.writePos - fileBasePos)
                val outcome = ppm.decodeChunk(window, remaining, fileBasePos, out) { flushed ->
                    totalWritten += flushed
                }
                totalWritten += window.flushTo(out, fileBasePos)

                when (outcome) {
                    PpmBlockOutcome.END_OF_FILE -> break
                    PpmBlockOutcome.SWITCH_TO_LZ_KEEP_TABLES -> inPpmMode = false
                    PpmBlockOutcome.SWITCH_TO_NEW_TABLE -> needNewTable = true
                    PpmBlockOutcome.CONTINUE_PPM -> {}
                }
            } else {
                val step = decodeLzBlock(fileBasePos, unpackedSize, out) { flushed ->
                    totalWritten += flushed
                }
                when (step) {
                    LzBlockOutcome.END_OF_FILE -> break
                    LzBlockOutcome.CONTINUE_SAME_TABLES -> {}
                    LzBlockOutcome.READ_NEW_TABLE -> needNewTable = true
                }
            }
        }

        totalWritten += window.flushTo(out, fileBasePos)
        require(totalWritten == unpackedSize) {
            "RAR4 unpacked size mismatch: expected $unpackedSize bytes, decoded $totalWritten bytes"
        }
        return totalWritten
    }

    private enum class LzBlockOutcome {
        END_OF_FILE,
        CONTINUE_SAME_TABLES,
        READ_NEW_TABLE,
    }

    private fun readBlockHeader() {
        bitReader.alignByte()
        if ((bitReader.peek16Padded(1) and 0x8000) != 0) {
            val ppm = ppmEngine
                ?: throw UnsupportedOperationException("Archive uses RAR4 PPMd compression")
            ppm.initBlock(bitReader) { firstByte, vmPayload, win ->
                vmManager.parseAndSchedule(firstByte, vmPayload, win)
            }
            inPpmMode = true
            tablesInitialized = false
            return
        }
        bitReader.consumeBits(1)

        inPpmMode = false
        prevLowDist = 0
        lowDistRepCount = 0
        if (bitReader.readBits(1) == 0) {
            oldCodeLengths.fill(0)
        }

        val lengths = bitReader.readHuffmanCodeLengths(
            totalCodes = HUFF_TABLE_SIZE_29,
            bitLengthTable = bitLengthTable,
            oldLengths = oldCodeLengths,
            dstLengths = codeLengths,
        )

        System.arraycopy(lengths, 0, oldCodeLengths, 0, HUFF_TABLE_SIZE_29)
        mainTable.init(lengths, 0, NC29)
        distTable.init(lengths, NC29, DC29)
        lowDistTable.init(lengths, NC29 + DC29, LDC29)
        repDistTable.init(lengths, NC29 + DC29 + LDC29, RC29)
        tablesInitialized = true
        tablesRead3 = true
    }

    private fun decodeLzBlock(
        fileBasePos: Long,
        expectedUnpackedSize: Long,
        out: OutputStream,
        onFlushed: (Long) -> Unit,
    ): LzBlockOutcome {
        require(tablesInitialized) { "RAR4 LZ block missing Huffman tables" }

        while (true) {
            val sym = mainTable.readSym(bitReader)

            when {
                sym < 256 -> {
                    window.writeByte(sym)
                }

                sym == 256 -> {
                    if (bitReader.readBits(1) == 1) {
                        tablesRead3 = false
                        return LzBlockOutcome.READ_NEW_TABLE
                    }
                    // "00": new file, keep tables; "01": new file, tables follow at the next file.
                    tablesRead3 = bitReader.readBits(1) == 0
                    return LzBlockOutcome.END_OF_FILE
                }

                sym == 257 -> {
                    readAndScheduleVmFilter()
                }

                sym == 258 -> {
                    if (lastLength > 0) {
                        window.copyBytes(oldDist[0], lastLength)
                    }
                }

                sym in 259..262 -> {
                    val distIdx = sym - 259
                    val distance = oldDist[distIdx]
                    for (i in distIdx downTo 1) {
                        oldDist[i] = oldDist[i - 1]
                    }
                    oldDist[0] = distance

                    val length = decodeLength29(repDistTable.readSym(bitReader), baseOffset = 2)
                    lastLength = length
                    window.copyBytes(distance, length)
                }

                sym in 263..270 -> {
                    val shortIdx = sym - 263
                    val distance = SHORT_DIST_29[shortIdx] + bitReader.readBits(SHORT_BITS_29[shortIdx]) + 1
                    oldDist[3] = oldDist[2]
                    oldDist[2] = oldDist[1]
                    oldDist[1] = oldDist[0]
                    oldDist[0] = distance
                    lastLength = 2
                    window.copyBytes(distance, 2)
                }

                sym in 271 until NC29 -> {
                    var length = decodeLength29(sym - 271)
                    val distance = decodeDistance29(distTable.readSym(bitReader))
                    if (distance >= 0x2000) {
                        length++
                        if (distance >= 0x40000) {
                            length++
                        }
                    }

                    oldDist[3] = oldDist[2]
                    oldDist[2] = oldDist[1]
                    oldDist[1] = oldDist[0]
                    oldDist[0] = distance
                    lastLength = length
                    window.copyBytes(distance, length)
                }

                else -> throw IllegalStateException("Unexpected RAR4 main Huffman symbol: $sym")
            }

            if (window.availableToFlush() >= 65536L) {
                onFlushed(window.flushTo(out, fileBasePos))
            }

            val decodedSoFar = window.writePos - fileBasePos
            require(decodedSoFar <= expectedUnpackedSize) {
                "RAR4 stream exceeded expected unpacked size ($decodedSoFar > $expectedUnpackedSize)"
            }
        }
    }

    private fun decodeLength29(slot: Int, baseOffset: Int = 3): Int {
        require(slot in L_DECODE_29.indices) { "Invalid RAR4 length slot: $slot" }
        return L_DECODE_29[slot] + bitReader.readBits(L_BITS_29[slot]) + baseOffset
    }

    private fun decodeDistance29(slot: Int): Int {
        require(slot in D_DECODE_29.indices) { "Invalid RAR4 distance slot: $slot" }
        val base = D_DECODE_29[slot]
        val dBits = D_BITS_29[slot]
        if (dBits < 4) {
            return base + bitReader.readBits(dBits) + 1
        }
        val high = if (dBits > 4) (bitReader.readBits(dBits - 4) shl 4) else 0
        val low = if (lowDistRepCount > 0) {
            lowDistRepCount--
            prevLowDist
        } else {
            val lSym = lowDistTable.readSym(bitReader)
            if (lSym == 16) {
                lowDistRepCount = 15
                prevLowDist
            } else {
                prevLowDist = lSym
                lSym
            }
        }
        return base + high + low + 1
    }

    private fun readAndScheduleVmFilter() {
        val firstByte = bitReader.readBits(8)
        var length = (firstByte and 7) + 1
        if (length == 7) {
            length = bitReader.readBits(8) + 7
        } else if (length == 8) {
            length = bitReader.readBits(16)
        }
        val vmPayload = ByteArray(length) { bitReader.readBits(8).toByte() }
        vmManager.parseAndSchedule(firstByte, vmPayload, window)
    }
}

class PpmRangeCoder {
    companion object {
        private const val TOP = 1L shl 24
        private const val BOT = 1L shl 15
    }

    private var br: RarBitReader = RarBitReader(NULL_INPUT_STREAM)
    private var low = 0L
    private var code = 0L
    private var range = 0xFFFFFFFFL

    var lowCount = 0L
    var highCount = 0L
    var scale = 0L

    fun init(bitReader: RarBitReader) {
        br = bitReader
        low = 0L
        code = 0L
        range = 0xFFFFFFFFL
        repeat(4) {
            val b = br.readBits(8).toLong() and 0xFFL
            code = ((code shl 8) or b) and 0xFFFFFFFFL
        }
    }

    fun getCurrentCount(): Long {
        range = Integer.divideUnsigned(range.toInt(), scale.toInt()).toLong() and 0xFFFFFFFFL
        return Integer.divideUnsigned(((code - low) and 0xFFFFFFFFL).toInt(), range.toInt()).toLong() and 0xFFFFFFFFL
    }

    fun getCurrentShiftCount(shift: Int): Long {
        range = range ushr shift
        return Integer.divideUnsigned(((code - low) and 0xFFFFFFFFL).toInt(), range.toInt()).toLong() and 0xFFFFFFFFL
    }

    fun decode() {
        low = (low + range * lowCount) and 0xFFFFFFFFL
        range = (range * (highCount - lowCount)) and 0xFFFFFFFFL
        normalize()
    }

    private fun normalize() {
        while (true) {
            val xorDiff = (low xor (low + range)) and 0xFFFFFFFFL
            if (xorDiff >= TOP) {
                if (range >= BOT) break
                range = (-low) and (BOT - 1L)
            }
            val b = br.readBits(8).toLong() and 0xFFL
            code = ((code shl 8) or b) and 0xFFFFFFFFL
            range = (range shl 8) and 0xFFFFFFFFL
            low = (low shl 8) and 0xFFFFFFFFL
        }
    }
}

class PpmSubAllocator {
    companion object {
        const val UNIT_SIZE = 12
        private const val N1 = 4
        private const val N2 = 4
        private const val N3 = 4
        private const val N4 = 26
        private const val N_INDEXES = N1 + N2 + N3 + N4

        val INDX_TO_UNITS = IntArray(N_INDEXES).apply {
            var idx = 0
            var k = 1
            repeat(N1) {
                this[idx++] = k
                k += 1
            }
            k += 1
            repeat(N2) {
                this[idx++] = k
                k += 2
            }
            k += 1
            repeat(N3) {
                this[idx++] = k
                k += 3
            }
            k += 1
            repeat(N4) {
                this[idx++] = k
                k += 4
            }
        }

        val UNITS_TO_INDX = IntArray(128).apply {
            var k = 0
            for (i in 0 until 128) {
                if (INDX_TO_UNITS[k] < i + 1) k++
                this[i] = k
            }
        }
    }

    var heap: ByteArray = ByteArray(0)
        private set
    private var subAllocatorSize = 0
    private var heapStart = 0
    private var heapEnd = 0
    var pText = 0
    var fakeUnitsStart = 0
        private set
    private var unitsStart = 0
    private var loUnit = 0
    private var hiUnit = 0
    private var glueCount = 0
    private val freeList = IntArray(N_INDEXES)

    fun start(sizeMB: Int) {
        val targetBytes = sizeMB shl 20
        if (subAllocatorSize != targetBytes) {
            // Reserve 1 unit at offset 0 (NULL) and 1 spare unit at hiUnit for the glue sentinel.
            heap = ByteArray(targetBytes + 2 * UNIT_SIZE)
            subAllocatorSize = targetBytes
        }
        initSubAllocator()
    }

    fun initSubAllocator() {
        freeList.fill(0)
        heapStart = UNIT_SIZE
        pText = heapStart

        val size2 = UNIT_SIZE * (subAllocatorSize / 8 / UNIT_SIZE * 7)
        val size1 = subAllocatorSize - size2

        hiUnit = heapStart + subAllocatorSize
        loUnit = heapStart + size1
        unitsStart = loUnit
        fakeUnitsStart = heapStart + size1
        heapEnd = hiUnit - UNIT_SIZE
        glueCount = 0
    }

    fun getInt32(addr: Int): Int = (heap[addr].toInt() and 0xFF) or
        ((heap[addr + 1].toInt() and 0xFF) shl 8) or
        ((heap[addr + 2].toInt() and 0xFF) shl 16) or
        ((heap[addr + 3].toInt() and 0xFF) shl 24)

    fun putInt32(addr: Int, v: Int) {
        heap[addr] = (v and 0xFF).toByte()
        heap[addr + 1] = ((v ushr 8) and 0xFF).toByte()
        heap[addr + 2] = ((v ushr 16) and 0xFF).toByte()
        heap[addr + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    fun getUInt16(addr: Int): Int = (heap[addr].toInt() and 0xFF) or ((heap[addr + 1].toInt() and 0xFF) shl 8)

    fun putUInt16(addr: Int, v: Int) {
        heap[addr] = (v and 0xFF).toByte()
        heap[addr + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun insertNode(p: Int, indx: Int) {
        putInt32(p, freeList[indx])
        freeList[indx] = p
    }

    private fun removeNode(indx: Int): Int {
        val retVal = freeList[indx]
        freeList[indx] = getInt32(retVal)
        return retVal
    }

    private fun unitsToBytes(nu: Int): Int = UNIT_SIZE * nu

    private fun splitBlock(pv: Int, oldIndx: Int, newIndx: Int) {
        val uDiff = INDX_TO_UNITS[oldIndx] - INDX_TO_UNITS[newIndx]
        val p = pv + unitsToBytes(INDX_TO_UNITS[newIndx])
        var i = UNITS_TO_INDX[uDiff - 1]
        if (INDX_TO_UNITS[i] != uDiff) {
            insertNode(p, --i)
            val k = INDX_TO_UNITS[i]
            insertNode(p + unitsToBytes(k), uDiff - k - 1)
        } else {
            insertNode(p, i)
        }
    }

    private fun glueFreeBlocks() {
        val s0 = heapStart + subAllocatorSize
        if (loUnit != hiUnit) {
            heap[loUnit] = 0
        }

        putInt32(s0 + 4, s0)
        putInt32(s0 + 8, s0)

        for (i in 0 until N_INDEXES) {
            while (freeList[i] != 0) {
                val p = removeNode(i)
                putUInt16(p, 0xFFFF)
                putUInt16(p + 2, INDX_TO_UNITS[i])
                val headNext = getInt32(s0 + 4)
                putInt32(p + 4, headNext)
                putInt32(p + 8, s0)
                putInt32(headNext + 8, p)
                putInt32(s0 + 4, p)
            }
        }

        var p = getInt32(s0 + 4)
        while (p != s0) {
            var nu = getUInt16(p + 2)
            var p1 = p + unitsToBytes(nu)
            while (p1 < hiUnit && getUInt16(p1) == 0xFFFF) {
                val nu1 = getUInt16(p1 + 2)
                if (nu + nu1 >= 0x10000) break
                val prev1 = getInt32(p1 + 8)
                val next1 = getInt32(p1 + 4)
                putInt32(prev1 + 4, next1)
                putInt32(next1 + 8, prev1)
                nu += nu1
                putUInt16(p + 2, nu)
                p1 = p + unitsToBytes(nu)
            }
            p = getInt32(p + 4)
        }

        p = getInt32(s0 + 4)
        while (p != s0) {
            val nextP = getInt32(p + 4)
            val prevP = getInt32(p + 8)
            putInt32(prevP + 4, nextP)
            putInt32(nextP + 8, prevP)

            var nu = getUInt16(p + 2)
            var cur = p
            while (nu > 128) {
                insertNode(cur, N_INDEXES - 1)
                nu -= 128
                cur += unitsToBytes(128)
            }
            var i = UNITS_TO_INDX[nu - 1]
            if (INDX_TO_UNITS[i] != nu) {
                val k = INDX_TO_UNITS[--i]
                insertNode(cur + unitsToBytes(k), nu - k - 1)
            }
            insertNode(cur, i)
            p = nextP
        }
    }

    private fun allocUnitsRare(indx: Int): Int {
        if (glueCount == 0) {
            glueCount = 255
            glueFreeBlocks()
            if (freeList[indx] != 0) {
                return removeNode(indx)
            }
        }

        var i = indx
        while (++i < N_INDEXES) {
            if (freeList[i] != 0) {
                val retVal = removeNode(i)
                splitBlock(retVal, i, indx)
                return retVal
            }
        }

        glueCount--
        val bytesNeeded = unitsToBytes(INDX_TO_UNITS[indx])
        if (fakeUnitsStart - pText > bytesNeeded) {
            fakeUnitsStart -= bytesNeeded
            unitsStart -= bytesNeeded
            return unitsStart
        }
        return 0
    }

    fun allocUnits(nu: Int): Int {
        val indx = UNITS_TO_INDX[nu - 1]
        if (freeList[indx] != 0) {
            return removeNode(indx)
        }
        val retVal = loUnit
        loUnit += unitsToBytes(INDX_TO_UNITS[indx])
        if (loUnit <= hiUnit) {
            return retVal
        }
        loUnit -= unitsToBytes(INDX_TO_UNITS[indx])
        return allocUnitsRare(indx)
    }

    fun allocContext(): Int {
        if (hiUnit != loUnit) {
            hiUnit -= UNIT_SIZE
            return hiUnit
        }
        if (freeList[0] != 0) {
            return removeNode(0)
        }
        return allocUnitsRare(0)
    }

    fun expandUnits(oldPtr: Int, oldNu: Int): Int {
        val i0 = UNITS_TO_INDX[oldNu - 1]
        val i1 = UNITS_TO_INDX[oldNu]
        if (i0 == i1) return oldPtr
        val ptr = allocUnits(oldNu + 1)
        if (ptr != 0) {
            System.arraycopy(heap, oldPtr, heap, ptr, unitsToBytes(oldNu))
            insertNode(oldPtr, i0)
        }
        return ptr
    }

    fun shrinkUnits(oldPtr: Int, oldNu: Int, newNu: Int): Int {
        val i0 = UNITS_TO_INDX[oldNu - 1]
        val i1 = UNITS_TO_INDX[newNu - 1]
        if (i0 == i1) return oldPtr
        if (freeList[i1] != 0) {
            val ptr = removeNode(i1)
            System.arraycopy(heap, oldPtr, heap, ptr, unitsToBytes(newNu))
            insertNode(oldPtr, i0)
            return ptr
        }
        splitBlock(oldPtr, i0, i1)
        return oldPtr
    }

    fun freeUnits(ptr: Int, oldNu: Int) {
        insertNode(ptr, UNITS_TO_INDX[oldNu - 1])
    }
}

class Rar29PpmDecoder(
    private val maxMemoryMB: Int = 64,
) : Rar29PpmEngine {

    companion object {
        private const val INT_BITS = 7
        private const val PERIOD_BITS = 7
        private const val TOT_BITS = INT_BITS + PERIOD_BITS
        private const val INTERVAL = 1 shl INT_BITS
        private const val BIN_SCALE = 1 shl TOT_BITS
        private const val MAX_FREQ = 124

        private val EXP_ESCAPE = intArrayOf(25, 14, 9, 7, 5, 5, 4, 4, 4, 3, 3, 3, 2, 2, 2, 2)
        private val INIT_BIN_ESC = intArrayOf(0x3CDD, 0x1F3F, 0x59BF, 0x48F3, 0x64A1, 0x5ABC, 0x6632, 0x6051)

        private val NS2BS_INDX = IntArray(256) { i ->
            when {
                i == 0 -> 0
                i == 1 -> 2
                i < 11 -> 4
                else -> 6
            }
        }

        private val NS2_INDX = IntArray(256).apply {
            for (i in 0 until 3) this[i] = i
            var m = 3
            var k = 1
            var step = 1
            for (i in 3 until 256) {
                this[i] = m
                if (--k == 0) {
                    k = ++step
                    m++
                }
            }
        }
    }

    private class See2Context {
        var summ = 0
        var shift = 0
        var count = 0

        fun init(initVal: Int) {
            shift = PERIOD_BITS - 4
            summ = (initVal shl shift) and 0xFFFF
            count = 4
        }

        fun getMean(): Int {
            val retVal = summ ushr shift
            summ = (summ - retVal) and 0xFFFF
            return retVal + (if (retVal == 0) 1 else 0)
        }

        fun update() {
            if (shift < PERIOD_BITS && --count == 0) {
                summ = (summ + summ) and 0xFFFF
                count = 3 shl (shift++)
            }
        }
    }

    private val subAlloc = PpmSubAllocator()
    private val coder = PpmRangeCoder()
    private val see2Cont = Array(25) { Array(16) { See2Context() } }
    private val dummySee2 = See2Context().apply {
        summ = 0xAF8F
        shift = 7
        count = 0
    }
    private val binSumm = Array(128) { IntArray(64) }

    private var minContext = 0
    private var maxContext = 0
    private var foundState = 0
    private var numMasked = 0
    private var initEsc = 0
    private var orderFall = 0
    private var maxOrder = 0
    private var runLength = 0
    private var initRL = 0
    private var prevSuccess = 0
    private var hiBitsFlag = 0
    private var escCount = 1
    private val psScratch = IntArray(65)
    private val charMask = IntArray(256)
    private val unmaskedScratch = IntArray(256)

    private var escChar = 2
    private var initialized = false
    private var vmFilterCallback: ((Int, ByteArray, RarDecodeWindow) -> Unit)? = null

    override fun resetState() {
        initialized = false
        escChar = 2
    }

    override fun initBlock(
        bitReader: RarBitReader,
        onVmFilter: ((firstByte: Int, vmPayload: ByteArray, window: RarDecodeWindow) -> Unit)?,
    ) {
        vmFilterCallback = onVmFilter
        val maxOrderRaw = bitReader.readBits(8)
        val reset = (maxOrderRaw and 0x20) != 0
        val rawAllocMB = if (reset) bitReader.readBits(8) + 1 else 0
        if ((maxOrderRaw and 0x40) != 0) {
            escChar = bitReader.readBits(8)
        }

        coder.init(bitReader)

        if (reset) {
            var order = (maxOrderRaw and 0x1F) + 1
            if (order > 16) {
                order = 16 + (order - 16) * 3
            }
            require(order >= 2) { "Invalid PPMd maxOrder: $order" }
            require(rawAllocMB in 1..maxMemoryMB) {
                "PPMd requested memory ($rawAllocMB MB) exceeds maxMemoryMB ($maxMemoryMB MB)"
            }
            subAlloc.start(rawAllocMB)
            maxOrder = order
            restartModelRare()
            initialized = true
        } else {
            require(initialized) { "PPMd stream missing initial model reset flag" }
        }
    }

    override fun decodeChunk(
        window: RarDecodeWindow,
        maxBytesToProduce: Long,
        fileBasePos: Long,
        out: OutputStream,
        onFlushed: (Long) -> Unit,
    ): PpmBlockOutcome {
        var produced = 0L
        while (true) {
            val c = decodeChar()
            if (c < 0) return PpmBlockOutcome.END_OF_FILE

            if (c == escChar) {
                when (val cmd = decodeChar()) {
                    0 -> return PpmBlockOutcome.SWITCH_TO_NEW_TABLE
                    2 -> return PpmBlockOutcome.END_OF_FILE
                    3 -> {
                        val firstByte = decodeChar()
                        require(firstByte >= 0) { "Unexpected EOF reading PPM VM filter header" }
                        var length = (firstByte and 7) + 1
                        if (length == 7) {
                            length = decodeChar() + 7
                        } else if (length == 8) {
                            val hi = decodeChar()
                            val lo = decodeChar()
                            require(hi >= 0 && lo >= 0) { "Unexpected EOF reading PPM VM filter length" }
                            length = (hi shl 8) or lo
                        }
                        val vmPayload = ByteArray(length) {
                            val b = decodeChar()
                            require(b >= 0) { "Unexpected EOF reading PPM VM payload" }
                            b.toByte()
                        }
                        vmFilterCallback?.invoke(firstByte, vmPayload, window)
                    }
                    4 -> {
                        var dist = 0
                        repeat(3) {
                            val b = decodeChar()
                            require(b >= 0) { "Unexpected EOF reading PPM LZ distance" }
                            dist = (dist shl 8) or (b and 0xFF)
                        }
                        val lenByte = decodeChar()
                        require(lenByte >= 0) { "Unexpected EOF reading PPM LZ length" }
                        val len = (lenByte and 0xFF) + 32
                        require(produced + len <= maxBytesToProduce) {
                            "PPMd LZ match exceeded expected unpacked size (${produced + len} > $maxBytesToProduce)"
                        }
                        window.copyBytes(dist + 2, len)
                        produced += len
                    }
                    5 -> {
                        val lenByte = decodeChar()
                        require(lenByte >= 0) { "Unexpected EOF reading PPM RLE length" }
                        val len = (lenByte and 0xFF) + 4
                        require(produced + len <= maxBytesToProduce) {
                            "PPMd RLE match exceeded expected unpacked size (${produced + len} > $maxBytesToProduce)"
                        }
                        window.copyBytes(1, len)
                        produced += len
                    }
                    else -> {
                        if (cmd < 0) return PpmBlockOutcome.END_OF_FILE
                        require(produced + 1 <= maxBytesToProduce) {
                            "PPMd escaped literal exceeded expected unpacked size (${produced + 1} > $maxBytesToProduce)"
                        }
                        window.writeByte(c)
                        produced++
                    }
                }
            } else {
                require(produced + 1 <= maxBytesToProduce) {
                    "PPMd literal exceeded expected unpacked size (${produced + 1} > $maxBytesToProduce)"
                }
                window.writeByte(c)
                produced++
            }

            if (window.availableToFlush() >= 65536L) {
                onFlushed(window.flushTo(out, fileBasePos))
            }
        }
    }

    private fun ctxNumStats(ctx: Int): Int = subAlloc.getUInt16(ctx)
    private fun setCtxNumStats(ctx: Int, v: Int) = subAlloc.putUInt16(ctx, v)
    private fun ctxSummFreq(ctx: Int): Int = subAlloc.getUInt16(ctx + 2)
    private fun setCtxSummFreq(ctx: Int, v: Int) = subAlloc.putUInt16(ctx + 2, v)
    private fun ctxStats(ctx: Int): Int = subAlloc.getInt32(ctx + 4)
    private fun setCtxStats(ctx: Int, v: Int) = subAlloc.putInt32(ctx + 4, v)
    private fun ctxSuffix(ctx: Int): Int = subAlloc.getInt32(ctx + 8)
    private fun setCtxSuffix(ctx: Int, v: Int) = subAlloc.putInt32(ctx + 8, v)
    private fun ctxOneState(ctx: Int): Int = ctx + 2

    private fun stSym(st: Int): Int = subAlloc.heap[st].toInt() and 0xFF
    private fun setStSym(st: Int, v: Int) {
        subAlloc.heap[st] = v.toByte()
    }
    private fun stFreq(st: Int): Int = subAlloc.heap[st + 1].toInt() and 0xFF
    private fun setStFreq(st: Int, v: Int) {
        subAlloc.heap[st + 1] = v.toByte()
    }
    private fun stSucc(st: Int): Int = subAlloc.getInt32(st + 2)
    private fun setStSucc(st: Int, v: Int) = subAlloc.putInt32(st + 2, v)

    private fun copyState(dst: Int, src: Int) {
        System.arraycopy(subAlloc.heap, src, subAlloc.heap, dst, 6)
    }

    private fun swapStates(s1: Int, s2: Int) {
        for (i in 0 until 6) {
            val tmp = subAlloc.heap[s1 + i]
            subAlloc.heap[s1 + i] = subAlloc.heap[s2 + i]
            subAlloc.heap[s2 + i] = tmp
        }
    }

    private fun restartModelRare() {
        charMask.fill(0)
        escCount = 1
        subAlloc.initSubAllocator()
        initRL = -(minOf(maxOrder, 12)) - 1
        minContext = subAlloc.allocContext()
        maxContext = minContext
        setCtxSuffix(minContext, 0)
        orderFall = maxOrder
        setCtxNumStats(minContext, 255)
        setCtxSummFreq(minContext, 257)
        foundState = subAlloc.allocUnits(256 / 2)
        setCtxStats(minContext, foundState)

        runLength = initRL
        prevSuccess = 0
        for (i in 0 until 256) {
            val st = foundState + i * 6
            setStSym(st, i)
            setStFreq(st, 1)
            setStSucc(st, 0)
        }

        for (i in 0 until 128) {
            for (k in 0 until 8) {
                val initVal = BIN_SCALE - INIT_BIN_ESC[k] / (i + 2)
                for (m in 0 until 64 step 8) {
                    binSumm[i][k + m] = initVal
                }
            }
        }

        for (i in 0 until 25) {
            for (k in 0 until 16) {
                see2Cont[i][k].init(5 * i + 10)
            }
        }
    }

    private fun createSuccessors(skip: Boolean, p1Init: Int): Int {
        val upBranch = stSucc(foundState)
        var pc = minContext
        val ps = psScratch
        var psCount = 0

        if (!skip) {
            ps[psCount++] = foundState
        }

        var p1 = p1Init
        while (ctxSuffix(pc) != 0) {
            pc = ctxSuffix(pc)
            var p: Int
            if (p1 != 0) {
                p = p1
                p1 = 0
            } else if (ctxNumStats(pc) != 0) {
                p = ctxStats(pc)
                val targetSym = stSym(foundState)
                while (stSym(p) != targetSym) {
                    p += 6
                }
            } else {
                p = ctxOneState(pc)
            }
            if (stSucc(p) != upBranch) {
                pc = stSucc(p)
                break
            }
            ps[psCount++] = p
        }

        if (psCount == 0) return pc

        val upSym = subAlloc.heap[upBranch].toInt() and 0xFF
        val upSucc = upBranch + 1
        val upFreq = if (ctxNumStats(pc) != 0) {
            if (pc <= subAlloc.pText) return 0
            var p = ctxStats(pc)
            while (stSym(p) != upSym) p += 6
            val cf = stFreq(p) - 1
            val s0 = ctxSummFreq(pc) - (ctxNumStats(pc) + 1) - cf
            1 + if (2 * cf <= s0) (if (5 * cf > s0) 1 else 0) else ((2 * cf + 3 * s0 - 1) / (2 * s0))
        } else {
            stFreq(ctxOneState(pc))
        }

        var curCtx = pc
        while (psCount > 0) {
            val newCtx = subAlloc.allocContext()
            if (newCtx == 0) return 0
            setCtxNumStats(newCtx, 0)
            val os = ctxOneState(newCtx)
            setStSym(os, upSym)
            setStFreq(os, upFreq)
            setStSucc(os, upSucc)
            setCtxSuffix(newCtx, curCtx)
            setStSucc(ps[--psCount], newCtx)
            curCtx = newCtx
        }
        return curCtx
    }

    private fun updateModel() {
        val fsSym = stSym(foundState)
        val fsFreq = stFreq(foundState)
        var fsSucc = stSucc(foundState)
        var p = 0

        if (fsFreq < MAX_FREQ / 4 && ctxSuffix(minContext) != 0) {
            val sfx = ctxSuffix(minContext)
            if (ctxNumStats(sfx) != 0) {
                p = ctxStats(sfx)
                if (stSym(p) != fsSym) {
                    do {
                        p += 6
                    } while (stSym(p) != fsSym)
                    if (stFreq(p) >= stFreq(p - 6)) {
                        swapStates(p, p - 6)
                        p -= 6
                    }
                }
                if (stFreq(p) < MAX_FREQ - 9) {
                    setStFreq(p, stFreq(p) + 2)
                    setCtxSummFreq(sfx, ctxSummFreq(sfx) + 2)
                }
            } else {
                p = ctxOneState(sfx)
                if (stFreq(p) < 32) {
                    setStFreq(p, stFreq(p) + 1)
                }
            }
        }

        if (orderFall == 0) {
            val nextCtx = createSuccessors(true, p)
            minContext = nextCtx
            maxContext = nextCtx
            if (minContext == 0) {
                restartModelRare()
                return
            }
            setStSucc(foundState, minContext)
            return
        }

        subAlloc.heap[subAlloc.pText++] = fsSym.toByte()
        var successor = subAlloc.pText
        if (subAlloc.pText >= subAlloc.fakeUnitsStart) {
            restartModelRare()
            return
        }

        if (fsSucc != 0) {
            if (fsSucc <= subAlloc.pText) {
                fsSucc = createSuccessors(false, p)
                if (fsSucc == 0) {
                    restartModelRare()
                    return
                }
            }
            setStSucc(foundState, fsSucc)
            if (--orderFall == 0) {
                successor = fsSucc
                if (maxContext != minContext) {
                    subAlloc.pText--
                }
            }
        } else {
            setStSucc(foundState, successor)
            fsSucc = minContext
        }

        val ns = ctxNumStats(minContext) + 1
        val s0 = ctxSummFreq(minContext) - ns - (fsFreq - 1)
        var pc = maxContext
        while (pc != minContext) {
            val ns1 = ctxNumStats(pc) + 1
            if (ns1 != 1) {
                if ((ns1 and 1) == 0) {
                    val newStats = subAlloc.expandUnits(ctxStats(pc), ns1 ushr 1)
                    if (newStats == 0) {
                        restartModelRare()
                        return
                    }
                    setCtxStats(pc, newStats)
                }
                val add = (if (2 * ns1 < ns) 1 else 0) +
                    2 * (if (4 * ns1 <= ns && ctxSummFreq(pc) <= 8 * ns1) 1 else 0)
                setCtxSummFreq(pc, ctxSummFreq(pc) + add)
            } else {
                val newStats = subAlloc.allocUnits(1)
                if (newStats == 0) {
                    restartModelRare()
                    return
                }
                copyState(newStats, ctxOneState(pc))
                setCtxStats(pc, newStats)
                val f = stFreq(newStats)
                setStFreq(newStats, if (f < MAX_FREQ / 4 - 1) f + f else MAX_FREQ - 4)
                setCtxSummFreq(pc, stFreq(newStats) + initEsc + (if (ns > 3) 1 else 0))
            }

            val cf = 2 * fsFreq * (ctxSummFreq(pc) + 6)
            val sf = s0 + ctxSummFreq(pc)
            val newSt = ctxStats(pc) + ns1 * 6
            setCtxNumStats(pc, ns1)
            setStSym(newSt, fsSym)
            setStSucc(newSt, successor)

            if (cf < 6 * sf) {
                val freq = 1 + (if (cf > sf) 1 else 0) + (if (cf >= 4 * sf) 1 else 0)
                setStFreq(newSt, freq)
                setCtxSummFreq(pc, ctxSummFreq(pc) + 3)
            } else {
                val freq = 4 + (if (cf >= 9 * sf) 1 else 0) + (if (cf >= 12 * sf) 1 else 0) + (if (cf >= 15 * sf) 1 else 0)
                setStFreq(newSt, freq)
                setCtxSummFreq(pc, ctxSummFreq(pc) + freq)
            }
            pc = ctxSuffix(pc)
        }

        minContext = fsSucc
        maxContext = fsSucc
    }

    private fun rescale(ctx: Int) {
        val ns = ctxNumStats(ctx)
        val stats = ctxStats(ctx)
        var p = foundState
        while (p != stats) {
            swapStates(p, p - 6)
            p -= 6
        }

        setStFreq(stats, stFreq(stats) + 4)
        setCtxSummFreq(ctx, ctxSummFreq(ctx) + 4)
        var sumFreq = stFreq(stats)
        var escFreq = ctxSummFreq(ctx) - sumFreq
        val adder = if (orderFall != 0) 1 else 0
        sumFreq = (sumFreq + adder) ushr 1
        setStFreq(stats, sumFreq)

        for (i in 1..ns) {
            val st = stats + i * 6
            escFreq -= stFreq(st)
            val f = (stFreq(st) + adder) ushr 1
            setStFreq(st, f)
            sumFreq += f
            if (f > stFreq(st - 6)) {
                val tmpSymFreq = subAlloc.getUInt16(st)
                val tmpSucc = subAlloc.getInt32(st + 2)
                var cur = st
                do {
                    copyState(cur, cur - 6)
                    cur -= 6
                } while (cur != stats && f > stFreq(cur - 6))
                subAlloc.putUInt16(cur, tmpSymFreq)
                subAlloc.putInt32(cur + 2, tmpSucc)
            }
        }

        if (stFreq(stats + ns * 6) == 0) {
            var zeros = 0
            while (stFreq(stats + (ns - zeros) * 6) == 0) zeros++
            escFreq += zeros
            val newNs = ns - zeros
            setCtxNumStats(ctx, newNs)
            if (newNs == 0) {
                val sym = stSym(stats)
                var f = stFreq(stats)
                val succ = stSucc(stats)
                var esc = escFreq
                do {
                    f -= f ushr 1
                    esc = esc ushr 1
                } while (esc > 1)
                subAlloc.freeUnits(stats, (ns + 2) ushr 1)
                val oneState = ctxOneState(ctx)
                setStSym(oneState, sym)
                setStFreq(oneState, f)
                setStSucc(oneState, succ)
                foundState = oneState
                return
            }
            val n0 = (ns + 2) ushr 1
            val n1 = (newNs + 2) ushr 1
            if (n0 != n1) {
                setCtxStats(ctx, subAlloc.shrinkUnits(stats, n0, n1))
            }
            foundState = ctxStats(ctx)
        } else {
            foundState = stats
        }

        setCtxSummFreq(ctx, sumFreq + escFreq - (escFreq ushr 1))
    }

    private fun makeEscFreq(ctx: Int, diff: Int): See2Context {
        val ns = ctxNumStats(ctx)
        if (ns != 255) {
            val sfx = ctxSuffix(ctx)
            val i1 = NS2_INDX[diff - 1]
            val i2 = (if (diff < ctxNumStats(sfx) - ns) 1 else 0) +
                2 * (if (ctxSummFreq(ctx) < 11 * (ns + 1)) 1 else 0) +
                4 * (if (numMasked > diff) 1 else 0) +
                hiBitsFlag
            val see = see2Cont[i1][i2]
            coder.scale = see.getMean().toLong()
            return see
        }
        coder.scale = 1L
        return dummySee2
    }

    private fun decodeBinSymbol(ctx: Int) {
        val rs = ctxOneState(ctx)
        val sym = stSym(rs)
        val freq = stFreq(rs)
        val sfx = ctxSuffix(ctx)
        hiBitsFlag = if (stSym(foundState) >= 0x40) 8 else 0

        val row = freq - 1
        val col = prevSuccess + NS2BS_INDX[ctxNumStats(sfx)] + hiBitsFlag + 2 * (if (sym >= 0x40) 8 else 0) + ((runLength ushr 26) and 0x20)
        val bs = binSumm[row][col and 63]

        if (coder.getCurrentShiftCount(TOT_BITS) < bs.toLong()) {
            foundState = rs
            if (freq < 128) setStFreq(rs, freq + 1)
            coder.lowCount = 0L
            coder.highCount = bs.toLong()
            coder.decode()
            binSumm[row][col and 63] = (bs + INTERVAL - ((bs + (1 shl (PERIOD_BITS - 2))) ushr PERIOD_BITS)) and 0xFFFF
            prevSuccess = 1
            runLength++
        } else {
            coder.lowCount = bs.toLong()
            coder.highCount = BIN_SCALE.toLong()
            coder.decode()
            val newBs = (bs - ((bs + (1 shl (PERIOD_BITS - 2))) ushr PERIOD_BITS)) and 0xFFFF
            binSumm[row][col and 63] = newBs
            initEsc = EXP_ESCAPE[newBs ushr 10]
            numMasked = 1
            charMask[sym] = escCount
            prevSuccess = 0
            foundState = 0
        }
    }

    private fun decodeSymbol1(ctx: Int) {
        val ns = ctxNumStats(ctx)
        val stats = ctxStats(ctx)
        coder.scale = ctxSummFreq(ctx).toLong()
        val count = coder.getCurrentCount()
        if (count >= coder.scale) throw IllegalStateException("Corrupt PPMd range count ($count >= ${coder.scale})")

        var p = stats
        var hiCnt = stFreq(p).toLong()
        if (count < hiCnt) {
            coder.highCount = hiCnt
            prevSuccess = if (2 * hiCnt > coder.scale) 1 else 0
            runLength += prevSuccess
            foundState = p
            val newF = stFreq(p) + 4
            setStFreq(p, newF)
            setCtxSummFreq(ctx, ctxSummFreq(ctx) + 4)
            if (newF > MAX_FREQ) rescale(ctx)
            coder.lowCount = 0L
            coder.decode()
            return
        }

        prevSuccess = 0
        repeat(ns) {
            p += 6
            hiCnt += stFreq(p).toLong()
            if (hiCnt > count) {
                coder.highCount = hiCnt
                coder.lowCount = hiCnt - stFreq(p).toLong()
                coder.decode()
                update1(ctx, p)
                return
            }
        }

        hiBitsFlag = if (stSym(foundState) >= 0x40) 8 else 0
        coder.lowCount = hiCnt
        coder.highCount = coder.scale
        coder.decode()

        numMasked = ns + 1
        for (i in 0..ns) {
            charMask[stSym(stats + i * 6)] = escCount
        }
        foundState = 0
    }

    private fun update1(ctx: Int, p: Int) {
        foundState = p
        val newF = stFreq(p) + 4
        setStFreq(p, newF)
        setCtxSummFreq(ctx, ctxSummFreq(ctx) + 4)
        if (newF > stFreq(p - 6)) {
            swapStates(p, p - 6)
            foundState = p - 6
            if (newF > MAX_FREQ) rescale(ctx)
        }
    }

    private fun decodeSymbol2(ctx: Int) {
        val ns = ctxNumStats(ctx)
        val diff = ns + 1 - numMasked
        val see = makeEscFreq(ctx, diff)
        val stats = ctxStats(ctx)

        val unmasked = unmaskedScratch
        var uCount = 0
        var hiCnt = 0L
        for (i in 0..ns) {
            val st = stats + i * 6
            if (charMask[stSym(st)] != escCount) {
                hiCnt += stFreq(st).toLong()
                unmasked[uCount++] = st
            }
        }

        coder.scale += hiCnt
        val count = coder.getCurrentCount()
        if (count >= coder.scale) throw IllegalStateException("Corrupt PPMd symbol2 range count")

        if (count < hiCnt) {
            var acc = 0L
            for (idx in 0 until uCount) {
                val st = unmasked[idx]
                acc += stFreq(st).toLong()
                if (acc > count) {
                    coder.highCount = acc
                    coder.lowCount = acc - stFreq(st).toLong()
                    coder.decode()
                    see.update()
                    update2(ctx, st)
                    return
                }
            }
        }

        coder.lowCount = hiCnt
        coder.highCount = coder.scale
        coder.decode()
        see.summ = (see.summ + coder.scale.toInt()) and 0xFFFF
        numMasked = ns + 1
        for (idx in 0 until uCount) {
            charMask[stSym(unmasked[idx])] = escCount
        }
    }

    private fun update2(ctx: Int, p: Int) {
        foundState = p
        val newF = stFreq(p) + 4
        setStFreq(p, newF)
        setCtxSummFreq(ctx, ctxSummFreq(ctx) + 4)
        if (newF > MAX_FREQ) rescale(ctx)
        escCount = (escCount + 1) and 0xFF
        runLength = initRL
    }

    fun decodeChar(): Int {
        if (minContext <= 0) return -1

        if (ctxNumStats(minContext) != 0) {
            decodeSymbol1(minContext)
        } else {
            decodeBinSymbol(minContext)
        }

        while (foundState == 0) {
            do {
                orderFall++
                minContext = ctxSuffix(minContext)
                if (minContext <= 0) return -1
            } while (ctxNumStats(minContext) + 1 == numMasked)

            decodeSymbol2(minContext)
        }

        val ch = stSym(foundState)
        if (orderFall == 0 && stSucc(foundState) > subAlloc.pText) {
            val s = stSucc(foundState)
            minContext = s
            maxContext = s
        } else {
            updateModel()
            if (escCount == 0) {
                escCount = 1
                charMask.fill(0)
            }
        }
        return ch
    }
}
