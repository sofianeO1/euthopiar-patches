package app.euthopiar.patches.telegram

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal val COMPATIBILITY_TELEGRAM = Compatibility(
    name = "Telegram",
    packageName = "org.telegram.messenger",
    apkFileType = ApkFileType.APK,
    appIconColor = 0x2AABEE,
    targets = listOf(
        AppTarget(version = "13.4.4"),
        AppTarget(version = null, isExperimental = true),
    ),
)

private const val EXTENSION_CLASS = "Lapp/euthopiar/extension/telegram/TelegramColors;"

// Testi che si trovano solo nella classe del tema di Telegram (temi predefiniti e modalità notte).
private val THEME_STRINGS = listOf("AutoNightModeOff", "arctic.attheme", "darkblue.attheme")

private fun Method.strings() = implementation?.instructions
    ?.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
    .orEmpty()

private fun Method.params() = parameterTypes.map(CharSequence::toString)

private fun Method.isStatic() = accessFlags and AccessFlags.STATIC.value != 0

private fun Method.methodRefs() = implementation?.instructions
    ?.mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
    .orEmpty()

/** Theme.getColor(isDefault[], chiave, senza animazione): da qui passa quasi ogni colore dell'app. */
private fun Method.isThemeGetColor() =
    isStatic() && returnType == "I" && params() == listOf("[Z", "I", "Z")

/**
 * Prima di ogni return il colore passa dall'estensione. L'istruzione return viene sostituita
 * (non spostata), così i salti che portano lì restano validi.
 */
private fun MutableMethod.filterReturns(call: String) {
    val returns = implementation!!.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN }
        .map { it.index to (it.value as OneRegisterInstruction).registerA }
        .reversed()
    check(returns.isNotEmpty()) { "Colori di Telegram non trovati in questa versione." }

    returns.forEach { (index, register) ->
        // Con registri oltre v15 serve la forma "range" dell'istruzione.
        val invoke = if (register > 15) "invoke-static/range { v$register .. v$register }" else "invoke-static { v$register }"
        replaceInstruction(index, "$invoke, $call")
        addInstructions(
            index + 1,
            """
            move-result v$register
            return v$register
            """,
        )
    }
}

@Suppress("unused")
val telegramColorsPatch = patch(
    name = "Material You colors",
    description = "Telegram usa i colori del tuo sfondo (Material You, Android 12+) al posto del blu e dei colori del tema, " +
        "mantenendo chiari e scuri come sono, anche nelle chat con un tema. Funziona anche con l'installazione montata (root).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_TELEGRAM)

    val tintBackgrounds by booleanOption(
        key = "tintBackgrounds",
        default = true,
        title = "Colora tutto (anche bianco e nero)",
        description = "Anche sfondi, bolle, testi, bianco e nero prendono la tinta del tuo tema. " +
            "Restano solo i rossi e gli arancioni (errori, elimina, chiamate perse). " +
            "Disattiva per cambiare solo il blu e gli altri colori accesi.",
    )

    extendWith("extensions/extension.mpe")

    execute {
        // 1. La classe del tema di Telegram, riconosciuta dai nomi dei temi predefiniti.
        var themeClass: String? = null
        classDefForEach { classDef ->
            if (themeClass != null) return@classDefForEach
            if (classDef.methods.none { it.isThemeGetColor() }) return@classDefForEach
            val strings = classDef.methods.flatMap { it.strings() }.toSet()
            if (THEME_STRINGS.all { it in strings }) themeClass = classDef.type
        }
        val type = themeClass ?: throw IllegalStateException("Tema di Telegram non trovato in questa versione.")
        val themeMethods = mutableClassDefBy(type).methods

        val withNeutrals = tintBackgrounds != false
        val colorCall = "$EXTENSION_CLASS->${if (withNeutrals) "colorAll" else "colorAccents"}(I)I"

        // 2. Il colore del tema (barre, liste, bolle, testi, icone...).
        val getColor = themeMethods.filter { it.isThemeGetColor() }
        check(getColor.size == 1) { "Colori di Telegram non trovati in questa versione." }

        // 3. I colori delle chat con un tema (e delle anteprime): passano da un "fornitore di colori".
        //    Theme.getColor(chiave, fornitore) chiede il colore al fornitore con una sua funzione (int) -> int.
        var provider: Pair<String, String>? = null
        themeMethods.forEach { method ->
            if (provider != null || !method.isStatic() || method.returnType != "I") return@forEach
            val params = method.params()
            if (params.size != 2 || params[0] != "I" || !params[1].startsWith("L")) return@forEach
            val refs = method.methodRefs()
            if (refs.none { it.definingClass == type && it.name == getColor.single().name }) return@forEach
            refs.firstOrNull {
                it.definingClass == params[1] && it.returnType == "I" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("I")
            }?.let { provider = params[1] to it.name }
        }

        getColor.single().filterReturns(colorCall)

        val (providerType, providerMethod) = provider ?: return@execute
        val implementations = mutableListOf<String>()
        classDefForEach { classDef ->
            if (providerType !in classDef.interfaces) return@classDefForEach
            val implemented = classDef.methods.any {
                it.name == providerMethod && it.returnType == "I" && it.params() == listOf("I") &&
                    it.implementation != null
            }
            if (implemented) implementations += classDef.type
        }
        implementations.forEach { implType ->
            mutableClassDefBy(implType).methods
                .first { it.name == providerMethod && it.returnType == "I" && it.params() == listOf("I") && it.implementation != null }
                .filterReturns(colorCall)
        }
    }
}
