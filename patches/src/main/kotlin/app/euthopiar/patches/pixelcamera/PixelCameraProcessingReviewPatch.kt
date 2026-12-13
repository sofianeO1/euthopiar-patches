package app.euthopiar.patches.pixelcamera

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val VIEWER = "Lcom/google/android/patch/cameralooks/TomtePhotoViewer;"

@Suppress("unused")
val pixelCameraProcessingReviewPatch = patch(
    name = "Open photos while processing",
    description = "Toccando l'anteprima mentre la foto è ancora in elaborazione apre subito Google Foto, che mostra " +
        "l'animazione di elaborazione e poi la foto finita (come sui Pixel), invece del toast \"Elaborazione in corso\". " +
        "Richiede l'APK già patchato con le patch Pixel Camera di Akshayykadam.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_PIXEL_CAMERA, COMPATIBILITY_PIXEL_CAMERA_CLONE)

    execute {
        var found = false
        classDefForEach { if (it.type == VIEWER) found = true }
        check(found) { "Visualizzatore foto (TomtePhotoViewer) non trovato: serve l'APK con le patch di Akshayykadam." }

        val method = mutableClassDefBy(VIEWER).methods.single { it.name == "prepareReview" }
        val instructions = method.implementation!!.instructions.toList()

        // ... Toast.makeText(...).show(); return v1 (false)  ->  ... const/4 v1, 1; return v1 (true)
        val showIndex = instructions.indexOfFirst {
            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == "Landroid/widget/Toast;" && ref.name == "show"
        }
        check(showIndex >= 0) { "Toast di elaborazione non trovato." }
        val ret = instructions[showIndex + 1]
        check(ret.opcode == Opcode.RETURN) { "Istruzione dopo il toast inattesa: ${ret.opcode}." }
        val reg = (ret as OneRegisterInstruction).registerA
        method.replaceInstruction(showIndex, if (reg <= 15) "const/4 v$reg, 0x1" else "const/16 v$reg, 0x1")
    }
}
