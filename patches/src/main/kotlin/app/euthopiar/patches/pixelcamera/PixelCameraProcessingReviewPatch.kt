package app.euthopiar.patches.pixelcamera

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val VIEWER = "Lcom/google/android/patch/cameralooks/TomtePhotoViewer;"
private const val WAIT = "Lapp/euthopiar/extension/pixelcamera/ProcessingWait;"

private fun Method.callsPrepareReview() = implementation?.instructions?.any {
    val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
    ref?.definingClass == VIEWER && ref.name == "prepareReview"
} == true

@Suppress("unused")
val pixelCameraProcessingReviewPatch = patch(
    name = "Processing animation",
    description = "Toccando l'anteprima mentre la foto è ancora in elaborazione, mostra un anello animato attorno " +
        "alla miniatura (come sui Pixel) e apre la foto appena è pronta, invece del toast \"Elaborazione in corso\". " +
        "Richiede l'APK già patchato con le patch Pixel Camera di Akshayykadam.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_PIXEL_CAMERA, COMPATIBILITY_PIXEL_CAMERA_CLONE)

    extendWith("extensions/extension.mpe")

    execute {
        var viewerFound = false
        val callers = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type == VIEWER) viewerFound = true
            if (classDef.methods.any { it.callsPrepareReview() }) callers += classDef.type
        }
        check(viewerFound) { "Visualizzatore foto (TomtePhotoViewer) non trovato: serve l'APK con le patch di Akshayykadam." }
        check(callers.isNotEmpty()) { "Apertura dell'anteprima non trovata." }

        // 1. Toast -> anello animato e apertura automatica (prepareReview(Activity p0, Intent p1, boolean p2)).
        val prepare = mutableClassDefBy(VIEWER).methods.single { it.name == "prepareReview" }
        val instructions = prepare.implementation!!.instructions.toList()
        val showIndex = instructions.indexOfFirst {
            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
            ref?.definingClass == "Landroid/widget/Toast;" && ref.name == "show"
        }
        check(showIndex >= 0) { "Toast di elaborazione non trovato." }
        check(instructions[showIndex + 1].opcode == Opcode.RETURN) { "Istruzione dopo il toast inattesa." }
        prepare.replaceInstruction(
            showIndex,
            "invoke-static { p0, p1 }, $WAIT->start(Landroid/app/Activity;Landroid/content/Intent;)V",
        )

        // 2. All'apertura dell'anteprima ricordiamo la vista della miniatura (parametro View).
        callers.forEach { type ->
            mutableClassDefBy(type).methods.filter { it.callsPrepareReview() }.forEach { method ->
                val viewIndex = method.parameterTypes.indexOfFirst { it.toString() == "Landroid/view/View;" }
                if (viewIndex < 0) return@forEach
                val p = viewIndex + if (method.accessFlags and 0x8 != 0) 0 else 1
                method.addInstruction(0, "invoke-static/range { p$p .. p$p }, $WAIT->setThumbnail(Landroid/view/View;)V")
            }
        }
    }
}
