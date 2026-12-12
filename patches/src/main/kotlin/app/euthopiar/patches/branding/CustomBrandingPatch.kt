package app.euthopiar.patches.branding

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.ImageSize
import app.morphe.patcher.patch.colorOption
import app.morphe.patcher.patch.imageOption
import app.morphe.patcher.patch.folderOption
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import org.w3c.dom.Element
import java.io.File

private val COMPATIBILITY_EUTHOPIAR = Compatibility(
    name = "Euthopiar",
    packageName = "com.euthopiar",
    apkFileType = ApkFileType.APK,
    appIconColor = 0xE50914,
    targets = listOf(
        AppTarget(version = "1.8.1"),
        AppTarget(version = "1.8.0"),
        AppTarget(version = null, isExperimental = true),
    ),
)

// Nomi dei file che il creatore di icone di Morphe Manager genera.
private const val BACKGROUND_FILE = "morphe_adaptive_background_custom.png"
private const val FOREGROUND_FILE = "morphe_adaptive_foreground_custom.png"
private const val MONOCHROME_FILE = "morphe_adaptive_monochrome_custom.xml"
private const val LEGACY_FILE = "ic_launcher.png"

// Nomi delle risorse aggiunte all'app (diversi da quelli originali per evitare conflitti).
private const val ICON = "euth_custom_icon"
private const val ICON_BACKGROUND = "euth_custom_icon_background"
private const val ICON_FOREGROUND = "euth_custom_icon_foreground"
private const val ICON_MONOCHROME = "euth_custom_icon_monochrome"
private const val ICON_IMAGE = "euth_custom_icon_image"
private const val ICON_IMAGE_INSET = "euth_custom_icon_image_inset"
private const val ICON_BG_COLOR = "euth_custom_icon_bg"

private val MIPMAP_DENSITIES = mapOf(
    "mipmap-mdpi" to "108x108 px",
    "mipmap-hdpi" to "162x162 px",
    "mipmap-xhdpi" to "216x216 px",
    "mipmap-xxhdpi" to "324x324 px",
    "mipmap-xxxhdpi" to "432x432 px",
)

private fun File.hasAdaptiveIcon(density: String) =
    resolve("$density/$BACKGROUND_FILE").isFile && resolve("$density/$FOREGROUND_FILE").isFile

private fun File.hasLegacyIcon(density: String) = resolve("$density/$LEGACY_FILE").isFile

private fun isValidIconFolder(path: String): Boolean {
    val folder = File(path.trim())
    return folder.isDirectory && MIPMAP_DENSITIES.keys.any {
        folder.hasAdaptiveIcon(it) || folder.hasLegacyIcon(it)
    }
}

@Suppress("unused")
val customBrandingPatch = resourcePatch(
    name = "Custom branding",
    description = "Cambia il nome e l'icona dell'app. " +
        "Non funziona con le installazioni montate (root): usa l'installazione normale.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_EUTHOPIAR)

    val customName by stringOption(
        key = "customName",
        title = "App name",
        description = "Il nome dell'app mostrato sotto l'icona. Lascia vuoto per tenere quello originale.",
    )

    val iconImage by imageOption(
        key = "iconImage",
        title = "Icona (immagine)",
        description = "Scegli un'immagine (PNG, JPG o WEBP) da usare come icona. " +
            "Meglio quadrata, almeno 512x512. Un PNG con sfondo trasparente viene messo " +
            "sopra il colore di sfondo scelto qui sotto.",
        recommendedSize = ImageSize(512, 512),
    ) {
        it == null || it.isBlank() || File(it.trim()).isFile
    }

    val iconBackground by colorOption(
        key = "iconBackground",
        default = "#140C24",
        title = "Colore di sfondo icona",
        description = "Il colore dietro l'immagine dell'icona.",
    )

    val customIcon by folderOption(
        key = "customIcon",
        title = "Cartella icona (avanzato)",
        description = """
            Alternativa all'immagine singola: una cartella con l'icona già preparata.
            Se scegli un'immagine qui sopra, questa cartella viene ignorata.

            Per prepararla a mano, la cartella deve contenere una o più di queste cartelle:
            ${MIPMAP_DENSITIES.keys.joinToString("\n") { "- $it" }}

            Ognuna con:
            $FOREGROUND_FILE
            $BACKGROUND_FILE

            Dimensioni:
            ${MIPMAP_DENSITIES.map { (dpi, dim) -> "- $dpi: $dim" }.joinToString("\n")}

            Facoltativo: 'drawable/$MONOCHROME_FILE' per l'icona a tema.
            In alternativa basta un '$LEGACY_FILE' in ogni cartella mipmap.
        """.trimIndent(),
    ) {
        it == null || isValidIconFolder(it)
    }

    execute {
        val newName = customName?.trim()?.takeIf { it.isNotEmpty() }
        val iconFolder = customIcon?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)

        fun copy(source: File, target: String) {
            val file = resourceFile("res/$target", false)
            file.parentFile.mkdirs()
            source.copyTo(file, overwrite = true)
        }

        val imageFile = iconImage?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)

        var iconSet = false
        if (imageFile != null) {
            require(imageFile.isFile) { "Immagine non trovata: $imageFile" }
            val ext = imageFile.extension.lowercase().let { if (it == "jpeg") "jpg" else it }
            require(ext in setOf("png", "jpg", "webp")) { "Formato non supportato: $ext" }

            copy(imageFile, "drawable-nodpi/$ICON_IMAGE.$ext")

            val color = iconBackground?.trim()?.takeIf { Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?").matches(it) }
                ?: "#140C24"

            resourceFile("res/drawable/$ICON_IMAGE_INSET.xml", false).apply {
                parentFile.mkdirs()
                writeText(
                    """
                    <?xml version="1.0" encoding="utf-8"?>
                    <inset xmlns:android="http://schemas.android.com/apk/res/android"
                        android:drawable="@drawable/$ICON_IMAGE"
                        android:inset="17%" />
                    """.trimIndent()
                )
            }
            resourceFile("res/drawable/$ICON_BG_COLOR.xml", false).apply {
                parentFile.mkdirs()
                writeText(
                    """
                    <?xml version="1.0" encoding="utf-8"?>
                    <shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
                        <solid android:color="$color" />
                    </shape>
                    """.trimIndent()
                )
            }
            resourceFile("res/mipmap-anydpi-v26/$ICON.xml", false).apply {
                parentFile.mkdirs()
                writeText(
                    """
                    <?xml version="1.0" encoding="utf-8"?>
                    <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                        <background android:drawable="@drawable/$ICON_BG_COLOR" />
                        <foreground android:drawable="@drawable/$ICON_IMAGE_INSET" />
                    </adaptive-icon>
                    """.trimIndent()
                )
            }
            iconSet = true
        } else if (iconFolder != null) {
            val adaptive = MIPMAP_DENSITIES.keys.filter { iconFolder.hasAdaptiveIcon(it) }

            if (adaptive.isNotEmpty()) {
                adaptive.forEach { density ->
                    copy(iconFolder.resolve("$density/$BACKGROUND_FILE"), "$density/$ICON_BACKGROUND.png")
                    copy(iconFolder.resolve("$density/$FOREGROUND_FILE"), "$density/$ICON_FOREGROUND.png")
                }

                val monochrome = iconFolder.resolve("drawable/$MONOCHROME_FILE")
                val hasMonochrome = monochrome.isFile
                if (hasMonochrome) copy(monochrome, "drawable/$ICON_MONOCHROME.xml")

                val adaptiveXml = buildString {
                    appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
                    appendLine("""<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">""")
                    appendLine("""    <background android:drawable="@mipmap/$ICON_BACKGROUND" />""")
                    appendLine("""    <foreground android:drawable="@mipmap/$ICON_FOREGROUND" />""")
                    if (hasMonochrome) {
                        appendLine("""    <monochrome android:drawable="@drawable/$ICON_MONOCHROME" />""")
                    }
                    appendLine("</adaptive-icon>")
                }
                resourceFile("res/mipmap-anydpi-v26/$ICON.xml", false).apply {
                    parentFile.mkdirs()
                    writeText(adaptiveXml)
                }
                iconSet = true
            } else {
                MIPMAP_DENSITIES.keys.filter { iconFolder.hasLegacyIcon(it) }.forEach { density ->
                    copy(iconFolder.resolve("$density/$LEGACY_FILE"), "$density/$ICON.png")
                    iconSet = true
                }
            }

            require(iconSet) { "Nessuna icona valida trovata in $iconFolder" }
        }

        if (newName == null && !iconSet) return@execute

        document("AndroidManifest.xml").use { document ->
            val application = document.getElementsByTagName("application").item(0) as Element

            fun Element.applyBranding() {
                if (newName != null) setAttribute("android:label", newName)
                if (iconSet) {
                    setAttribute("android:icon", "@mipmap/$ICON")
                    setAttribute("android:roundIcon", "@mipmap/$ICON")
                }
            }

            application.applyBranding()

            listOf("activity", "activity-alias").forEach { tag ->
                val nodes = application.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val activity = nodes.item(i) as Element
                    if (activity.isLauncher()) activity.applyBranding()
                }
            }
        }
    }
}

private fun Element.isLauncher(): Boolean {
    val categories = getElementsByTagName("category")
    for (i in 0 until categories.length) {
        val name = (categories.item(i) as Element).getAttribute("android:name")
        if (name == "android.intent.category.LAUNCHER") return true
    }
    return false
}
