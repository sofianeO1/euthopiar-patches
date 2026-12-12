package app.euthopiar.patches.playstore

import app.euthopiar.patches.whatsapp.Argb
import app.euthopiar.patches.whatsapp.folderVersion
import app.euthopiar.patches.whatsapp.materialYouFolder
import app.euthopiar.patches.whatsapp.systemColor
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.listDecodableFiles
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml

internal val COMPATIBILITY_PLAY_STORE = Compatibility(
    name = "Google Play Store",
    packageName = "com.android.vending",
    apkFileType = ApkFileType.APK,
    appIconColor = 0x01875F,
    // La patch tocca solo i colori, quindi non dipende dalla versione.
    targets = listOf(AppTarget(version = null, isExperimental = true)),
)

@Suppress("unused")
val playStoreColorsPatch = patch(
    name = "Material You colors",
    description = "Sostituisce il verde e il blu del Play Store con i colori del tuo sfondo (Material You, Android 12+). " +
        "Funziona anche con l'installazione montata (root).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_PLAY_STORE)

    val tintBackgrounds by booleanOption(
        key = "tintBackgrounds",
        default = true,
        title = "Colora tutto (anche bianco e nero)",
        description = "Anche sfondi, barre, testi, bianco e nero prendono la tinta del tuo tema. " +
            "Restano solo i rossi e gli arancioni (errori, avvisi). Disattiva per cambiare solo verde e blu.",
    )

    execute {
        val withNeutrals = tintBackgrounds != false

        // Tutti i file dei colori, dal meno al più specifico, così una cartella più specifica vince.
        val colorFiles = listDecodableFiles("res/values*/colors.xml")
            .sortedWith(compareBy({ "night" in it }, { folderVersion(it.split("/")[1]) }))

        // Cartella di destinazione -> (nome colore -> colore di sistema).
        val targets = LinkedHashMap<String, LinkedHashMap<String, String>>()

        colorFiles.forEach { path ->
            val folder = path.split("/")[1]
            val isNight = "night" in folder.split("-")
            val target = targets.getOrPut(materialYouFolder(folder)) { LinkedHashMap() }

            resourceXml(path).use { colors ->
                colors.root.children("color").forEach { element ->
                    val name = element.attribute("name") ?: return@forEach
                    val color = Argb.parse(element.text.trim()) ?: return@forEach
                    target[name] = when {
                        // Verde del Play Store (pulsante Installa, stelle, barre) e blu di Google.
                        color.isBrandGreen || color.isOtherColor -> systemColor(
                            "accent1", color,
                            noPureWhiteOrBlack = withNeutrals,
                            // Solo in tema chiaro: in tema scuro il colore resta luminoso.
                            darken = if (withNeutrals && !isNight) 10.0 else 0.0,
                        )
                        withNeutrals && color.isNeutral ->
                            systemColor("neutral2", color, noPureWhiteOrBlack = true)
                        else -> return@forEach
                    }
                }
            }
        }

        var changed = 0
        targets.forEach { (folder, colors) ->
            if (colors.isEmpty()) return@forEach
            // copy = false: aggiunge o sostituisce i colori senza toccare gli altri.
            resourceXml("res/$folder/colors.xml", copy = false).use { xml ->
                colors.forEach { (name, value) ->
                    xml.root.appendChild("color") {
                        setAttribute("name", name)
                        text = value
                    }
                }
            }
            changed += colors.size
        }

        require(changed > 0) {
            "Nessun colore del Play Store trovato da cambiare (file dei colori trovati: ${colorFiles.size})."
        }
    }
}
