package app.euthopiar.patches.pixelcamera

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val NOT_FOUND = "Physical camera with matching ID not found: "

private fun Method.notFoundString(): Int? = implementation?.instructions?.indexOfFirst {
    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == NOT_FOUND
}?.takeIf { it >= 0 }

@Suppress("unused")
val pixelCameraLogicalCameraPatch = patch(
    name = "Use logical camera results",
    description = "Il OnePlus riporta i risultati degli scatti con l'ID della fotocamera logica (0) invece di quello " +
        "dell'obiettivo fisico usato. Invece di chiudersi con \"Physical camera with matching ID not found: 0\", " +
        "la fotocamera usa i dati della fotocamera logica.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_PIXEL_CAMERA, COMPATIBILITY_PIXEL_CAMERA_CLONE)

    execute {
        var owner: String? = null
        classDefForEach { classDef ->
            if (owner == null && classDef.methods.any { it.notFoundString() != null }) owner = classDef.type
        }
        val type = owner ?: throw IllegalStateException("Ricerca dell'obiettivo fisico non trovata in questa versione.")

        mutableClassDefBy(type).methods.filter { it.notFoundString() != null }.forEach { method ->
            check(method.accessFlags and AccessFlags.STATIC.value != 0) { "Metodo inatteso (non statico)." }
            check(method.returnType == method.parameterTypes.first().toString()) { "Metodo inatteso (tipo di ritorno)." }
            val instructions = method.implementation!!.instructions.toList()
            val start = method.notFoundString()!!
            val throwIndex = (start until instructions.size).first { instructions[it].opcode == Opcode.THROW }
            // throw -> return del primo parametro (le caratteristiche della fotocamera logica), stessa dimensione.
            method.replaceInstruction(throwIndex, "return-object p0")
        }
    }
}
