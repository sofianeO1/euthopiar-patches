package app.euthopiar.patches.pixelcamera

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.rawResourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val AI = "Lapp/euthopiar/extension/pixelcamera/AiEnhance;"
private const val RES = "/pixelcamera/ai/"

/** Copia nell'APK il modello AI (assets) e le librerie LiteRT (lib/arm64-v8a). */
private val aiFilesPatch = rawResourcePatch {
    execute {
        fun copy(resource: String, target: String) {
            val bytes = object {}.javaClass.getResourceAsStream(RES + resource)?.use { it.readBytes() }
                ?: throw IllegalStateException("Risorsa $resource mancante nel pacchetto delle patch.")
            val file = get(target)
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
        copy("enhance.tflite", "assets/euthopiar/enhance.tflite")
        copy("zoom.tflite", "assets/euthopiar/zoom.tflite")
        copy("libtensorflowlite_jni.so", "lib/arm64-v8a/libtensorflowlite_jni.so")
        copy("libtensorflowlite_gpu_jni.so", "lib/arm64-v8a/libtensorflowlite_gpu_jni.so")
    }
}

@Suppress("unused")
val pixelCameraAiEnhancePatch = patch(
    name = "AI enhance",
    description = "Dopo HDR+ passa la foto a una rete neurale (Real-ESRGAN compatta, BSD-3) sulla GPU, che toglie il " +
        "rumore residuo e rende più netti i bordi; poi la mescola con l'originale e sovrascrive la foto. Con lo zoom " +
        "digitale da 3x in su ricostruisce i dettagli del ritaglio (zoom AI). Allunga " +
        "l'elaborazione di qualche secondo (l'anello di \"Processing animation\" aspetta anche l'AI). Le foto " +
        "migliorate perdono Ultra HDR e Motion Photo. Serve l'installazione normale.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_PIXEL_CAMERA, COMPATIBILITY_PIXEL_CAMERA_CLONE)

    dependsOn(aiFilesPatch)
    extendWith("extensions/extension.mpe")

    val strength by intOption(
        key = "strength",
        default = 50,
        values = mapOf("Leggera" to 30, "Media" to 50, "Forte" to 75, "Massima" to 100),
        title = "Forza del miglioramento AI",
        description = "Quanto del risultato AI mescolare con la foto di HDR+, da 1 a 100.",
    )

    execute {
        val value = (strength ?: 50).coerceIn(1, 100)
        mutableClassDefBy(AI).methods.single { it.name == "strength" }
            .replaceInstruction(0, "const/16 v0, $value")

        // A ogni scatto (prima di Gcam_StartShotCapture) si avvia l'osservatore delle foto salvate.
        val owners = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lapp/euthopiar/")) return@classDefForEach
            if (classDef.methods.any { m -> m.startsShot() }) owners += classDef.type
        }
        check(owners.isNotEmpty()) { "Avvio dello scatto HDR+ non trovato." }
        owners.forEach { type ->
            mutableClassDefBy(type).methods.filter { it.startsShot() }.forEach { method ->
                val idx = method.implementation!!.instructions.indexOfFirst { it.isStartShot() }
                method.addInstruction(idx, "invoke-static {}, $AI->onShot()V")
            }
        }
    }
}

private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.isStartShot(): Boolean {
    val ref = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return ref.definingClass == "Lcom/google/googlex/gcam/GcamModuleJNI;" && ref.name == "Gcam_StartShotCapture"
}

private fun com.android.tools.smali.dexlib2.iface.Method.startsShot() =
    implementation?.instructions?.any { it.isStartShot() } == true
