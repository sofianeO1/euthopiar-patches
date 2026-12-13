package app.euthopiar.patches.pixelcamera

import app.morphe.patcher.patch.rawResourcePatch
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val GCA_LIB = "lib/arm64-v8a/libgcastartup.so"

/**
 * Funzione che elenca le piattaforme OpenCL (11.3.038):
 *   mov x1, xzr / mov x19, x8 / ldr x9, [x23] / blr x9 / cbnz w0, <errore> / ldr w22, [sp,#0x2c] / cbz w22, <0 piattaforme>
 * x9 è clGetPlatformIDs: se libOpenCL.so non si è caricata vale 0 e "blr x9" salta all'indirizzo 0 (SIGSEGV).
 */
private val CALL_SITE_SIGNATURE = byteArrayOf(
    0xe1.toByte(), 0x03, 0x1f, 0xaa.toByte(), // mov x1, xzr
    0xf3.toByte(), 0x03, 0x08, 0xaa.toByte(), // mov x19, x8
    0xe9.toByte(), 0x02, 0x40, 0xf9.toByte(), // ldr x9, [x23]
    0x20, 0x01, 0x3f, 0xd6.toByte(), // blr x9
    0x20, 0x03, 0x00, 0x35, // cbnz w0, +0x64
    0xf6.toByte(), 0x2f, 0x40, 0xb9.toByte(), // ldr w22, [sp, #0x2c]
    0x56, 0x06, 0x00, 0x34, // cbz w22, +0xc8
)
private const val BLR_OFFSET = 12
private const val CBZ_OFFSET = 24

private fun ByteArray.findAligned(pattern: ByteArray): List<Int> {
    val hits = mutableListOf<Int>()
    var i = 0
    while (i <= size - pattern.size) {
        var match = true
        for (j in pattern.indices) if (this[i + j] != pattern[j]) { match = false; break }
        if (match) hits += i
        i += 4
    }
    return hits
}

/** Spazio libero (padding a zero) subito prima della sezione .plt, nel segmento eseguibile. */
private fun ByteArray.caveBeforePlt(needed: Int): Int {
    val buf = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
    val shoff = buf.getLong(0x28).toInt()
    val shentsize = buf.getShort(0x3a).toInt()
    val shnum = buf.getShort(0x3c).toInt()
    val shstrndx = buf.getShort(0x3e).toInt()
    data class Sec(val name: String, val offset: Int, val size: Int, val exec: Boolean)
    fun header(i: Int) = shoff + i * shentsize
    val strOff = buf.getLong(header(shstrndx) + 0x18).toInt()
    val sections = (0 until shnum).map { i ->
        val h = header(i)
        var n = strOff + buf.getInt(h)
        val name = buildString { while (this@caveBeforePlt[n] != 0.toByte()) append(this@caveBeforePlt[n++].toInt().toChar()) }
        Sec(name, buf.getLong(h + 0x18).toInt(), buf.getLong(h + 0x20).toInt(), buf.getLong(h + 0x08) and 0x4L != 0L)
    }
    val plt = sections.singleOrNull { it.name == ".plt" } ?: throw IllegalStateException("Sezione .plt non trovata.")
    val prevEnd = sections.filter { it.exec && it.offset < plt.offset }.maxOf { it.offset + it.size }
    val cave = (prevEnd + 3) and 3.inv()
    check(cave + needed <= plt.offset) { "Spazio libero prima di .plt insufficiente." }
    check((cave until cave + needed).all { this[it] == 0.toByte() }) { "Lo spazio prima di .plt non è vuoto." }
    return cave
}

private fun ByteArray.putInsn(at: Int, insn: Int) =
    ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).putInt(at, insn)

private fun branch(opcode: Int, from: Int, to: Int) = opcode or (((to - from) shr 2) and 0x3ffffff)

@Suppress("unused")
val pixelCameraOpenClPatch = rawResourcePatch(
    name = "OpenCL fallback",
    description = "Se OpenCL (GPU) non è disponibile per le app, la fotocamera continua senza invece di chiudersi " +
        "con un crash nativo (SIGSEGV a indirizzo 0). Modifica libgcastartup.so (solo arm64). " +
        "Richiede l'installazione normale, non montata.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_PIXEL_CAMERA, COMPATIBILITY_PIXEL_CAMERA_CLONE)

    execute {
        val lib = get(GCA_LIB)
        check(lib.exists()) { "$GCA_LIB non trovato: serve l'APK con le librerie arm64." }
        val bytes = lib.readBytes()

        val hits = bytes.findAligned(CALL_SITE_SIGNATURE)
        check(hits.size == 1) { "Chiamata OpenCL non trovata in questa versione (${hits.size} corrispondenze)." }
        val site = hits.single()
        val call = site + BLR_OFFSET
        // Destinazione del "cbz w22": il percorso "0 piattaforme", che registra un errore e prosegue.
        val cbz = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(site + CBZ_OFFSET)
        val noPlatforms = site + CBZ_OFFSET + (((cbz shr 5) and 0x7ffff) shl 13 shr 11)

        // Codice aggiunto: cbz x9, +8 / br x9 / b <0 piattaforme>
        val cave = bytes.caveBeforePlt(12)
        bytes.putInsn(cave, 0xB4000049.toInt())
        bytes.putInsn(cave + 4, 0xD61F0120.toInt())
        bytes.putInsn(cave + 8, branch(0x14000000, cave + 8, noPlatforms))
        // blr x9 -> bl <codice aggiunto> (se x9 non è 0, "br x9" torna qui come prima).
        bytes.putInsn(call, branch(0x94000000.toInt(), call, cave))

        lib.writeBytes(bytes)
    }
}
