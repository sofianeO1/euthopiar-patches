package app.euthopiar.patches.branding

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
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
        AppTarget(version = "1.8.0"),
        AppTarget(version = null, isExperimental = true),
    ),
)

private const val ICON_NAME = "morphe_custom_icon"

private val MIPMAP_DENSITIES = listOf(
    "mipmap-mdpi",
    "mipmap-hdpi",
    "mipmap-xhdpi",
    "mipmap-xxhdpi",
    "mipmap-xxxhdpi",
)

@Suppress("unused")
val customBrandingPatch = resourcePatch(
    name = "Custom branding",
    description = "Cambia il nome e l'icona dell'app.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_EUTHOPIAR)

    val appName by stringOption(
        key = "appName",
        default = "Euthopiar",
        title = "Nome app",
        description = "Il nome mostrato sotto l'icona.",
    )

    val iconPath by stringOption(
        key = "iconPath",
        default = null,
        title = "Cartella icona",
        description = "Cartella con le sottocartelle mipmap-mdpi … mipmap-xxxhdpi, " +
            "ognuna con ic_launcher.png. Lascia vuoto per tenere l'icona originale.",
    )

    execute {
        val newName = appName?.trim()?.takeIf { it.isNotEmpty() }
        val iconDir = iconPath?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)

        var iconCopied = false
        if (iconDir != null) {
            require(iconDir.isDirectory) { "La cartella icona non esiste: $iconDir" }
            val resDir = get("res")
            MIPMAP_DENSITIES.forEach { density ->
                val source = iconDir.resolve(density).resolve("ic_launcher.png")
                if (source.exists()) {
                    val targetDir = resDir.resolve(density).apply { mkdirs() }
                    source.copyTo(targetDir.resolve("$ICON_NAME.png"), overwrite = true)
                    iconCopied = true
                }
            }
            require(iconCopied) {
                "Nessun ic_launcher.png trovato nelle sottocartelle mipmap-* di $iconDir"
            }
        }

        if (newName == null && !iconCopied) return@execute

        document("AndroidManifest.xml").use { document ->
            val application = document.getElementsByTagName("application").item(0) as Element

            fun Element.applyBranding() {
                if (newName != null) setAttribute("android:label", newName)
                if (iconCopied) {
                    setAttribute("android:icon", "@mipmap/$ICON_NAME")
                    setAttribute("android:roundIcon", "@mipmap/$ICON_NAME")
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
