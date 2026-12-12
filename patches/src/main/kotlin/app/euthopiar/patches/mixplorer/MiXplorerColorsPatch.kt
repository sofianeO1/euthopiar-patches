package app.euthopiar.patches.mixplorer

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal val COMPATIBILITY_MIXPLORER = Compatibility(
    name = "MiXplorer",
    packageName = "com.mixplorer",
    apkFileType = ApkFileType.APK,
    appIconColor = 0x1E88E5,
    targets = listOf(
        AppTarget(version = "6.71.14"),
        AppTarget(version = null, isExperimental = true),
    ),
)

private const val EXTENSION_CLASS = "Lapp/euthopiar/extension/mixplorer/MiXplorerColors;"

// Nomi dei colori del tema di MiXplorer: la classe del tema li elenca tutti insieme.
private val THEME_KEYS = listOf("TINT_WIDGET_ON", "BG_BAR_MAIN", "TEXT_GRID_PRIMARY")

private fun Method.strings() = implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
    .orEmpty()

/** Colore del tema: funzione statica (nome del colore, colore predefinito) -> colore. */
private fun Method.isThemeColor() =
    accessFlags and AccessFlags.STATIC.value != 0 &&
        parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;", "Ljava/lang/String;") &&
        returnType == "I"

@Suppress("unused")
val miXplorerColorsPatch = patch(
    name = "Material You colors",
    description = "MiXplorer usa i colori del tuo sfondo (Material You, Android 12+) al posto di quelli del tema, " +
        "mantenendo chiari e scuri come sono. Funziona anche con l'installazione montata (root).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_MIXPLORER)

    val tintBackgrounds by booleanOption(
        key = "tintBackgrounds",
        default = true,
        title = "Colora tutto (anche bianco e nero)",
        description = "Anche sfondi, barre, testi, bianco e nero prendono la tinta del tuo tema. " +
            "Restano solo i rossi e gli arancioni (errori, avvisi). Disattiva per cambiare solo il blu e gli altri colori accesi.",
    )

    extendWith("extensions/extension.mpe")

    execute {
        // La classe del tema: contiene l'elenco di tutti i nomi dei colori.
        var themeClass: String? = null
        classDefForEach { classDef ->
            if (themeClass != null) return@classDefForEach
            val strings = classDef.methods.flatMap { it.strings() }.toSet()
            if (THEME_KEYS.all { it in strings } && classDef.methods.count { it.isThemeColor() } == 1) {
                themeClass = classDef.type
            }
        }
        val type = themeClass ?: throw IllegalStateException("Tema di MiXplorer non trovato in questa versione.")

        val method = mutableClassDefBy(type).methods.first { it.isThemeColor() }
        val extension = if (tintBackgrounds != false) "colorAll" else "colorAccents"

        // Prima di ogni "return colore": il colore passa dall'estensione e prende la tinta Material You.
        // L'istruzione return viene sostituita (non spostata), così i salti che portano lì restano validi.
        val returns = method.implementation!!.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN }
            .map { it.index to (it.value as OneRegisterInstruction).registerA }
            .reversed()

        check(returns.isNotEmpty()) { "Tema di MiXplorer non trovato in questa versione." }

        returns.forEach { (index, register) ->
            method.replaceInstruction(index, "invoke-static { v$register }, $EXTENSION_CLASS->$extension(I)I")
            method.addInstructions(
                index + 1,
                """
                move-result v$register
                return v$register
                """,
            )
        }
    }
}
