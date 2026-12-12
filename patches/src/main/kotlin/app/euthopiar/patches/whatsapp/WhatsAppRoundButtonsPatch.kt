package app.euthopiar.patches.whatsapp

import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.xml.XmlElement

private const val STYLES = "res/values/styles.xml"

// Nomi degli stili in WhatsApp 2.26.47.82: si provano per primi, così non serve cercare.
// Stile dei pulsanti della barra in alto (fotocamera, Meta AI, ...).
private const val KNOWN_ACTION_BUTTON_STYLE = "style_0x7f150312"
// Stile del pulsante "altre opzioni" (i tre puntini).
private const val KNOWN_OVERFLOW_BUTTON_STYLE = "style_0x7f1506a9"

private const val BUTTON_DRAWABLE = "sf_round_button"
private const val BUTTON_FILL = "sf_round_button_fill"

private fun XmlElement.items() = children("item")

private fun XmlElement.item(name: String) = items().firstOrNull { it.attribute("name") == name }

@Suppress("unused")
val whatsAppRoundButtonsPatch = patch(
    name = "Round buttons",
    description = "Pulsanti tondi nella barra in alto (fotocamera, tre puntini...), come su iPhone. " +
        "Il cerchio prende il colore del tema (Material You su Android 12+). " +
        "Funziona anche con l'installazione montata (root).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WHATSAPP)

    val buttonSize by intOption(
        key = "buttonSize",
        default = 40,
        values = mapOf(
            "Piccolo (36)" to 36,
            "Medio (40)" to 40,
            "Grande (44)" to 44,
        ),
        title = "Dimensione cerchio",
        description = "Diametro del cerchio dietro ai pulsanti, in dp.",
    ) { it == null || it in 24..48 }

    execute {
        val size = buttonSize ?: 40

        // Cerchio dietro all'icona, con l'effetto al tocco limitato al cerchio.
        resourceFile("res/drawable/$BUTTON_DRAWABLE.xml", false).apply {
            parentFile.mkdirs()
            writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <ripple xmlns:android="http://schemas.android.com/apk/res/android"
                    android:color="?android:attr/colorControlHighlight">
                    <item android:width="${size}dp" android:height="${size}dp" android:gravity="center">
                        <shape android:shape="oval">
                            <solid android:color="@color/$BUTTON_FILL" />
                        </shape>
                    </item>
                </ripple>
                """.trimIndent(),
            )
        }

        // Colore del cerchio: trasparente, segue il colore delle icone.
        resourceFile("res/color/$BUTTON_FILL.xml", false).apply {
            parentFile.mkdirs()
            writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <selector xmlns:android="http://schemas.android.com/apk/res/android">
                    <item android:color="?android:attr/colorControlNormal" android:alpha="0.12" />
                </selector>
                """.trimIndent(),
            )
        }

        // Da Android 12: tinta Material You presa dallo sfondo.
        resourceFile("res/color-v31/$BUTTON_FILL.xml", false).apply {
            parentFile.mkdirs()
            writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <selector xmlns:android="http://schemas.android.com/apk/res/android">
                    <item android:color="@android:color/system_accent1_500" android:alpha="0.18" />
                </selector>
                """.trimIndent(),
            )
        }

        resourceXml(STYLES).use { styles ->
            val all = styles.root.children("style")
            fun byName(name: String) = all.firstOrNull { it.attribute("name") == name }

            // Stile dei pulsanti: quello indicato dal tema con android:actionButtonStyle.
            val actionStyleName = byName(KNOWN_ACTION_BUTTON_STYLE)?.attribute("name")
                ?: all.asSequence()
                    .mapNotNull { it.item("android:actionButtonStyle")?.text?.trim() }
                    .firstOrNull { it.startsWith("@style/") }
                    ?.substringAfter("/")

            // Stile dei tre puntini: quello con l'id menuitem_overflow.
            val overflowStyle = byName(KNOWN_OVERFLOW_BUTTON_STYLE)
                ?.takeIf { s -> s.item("android:id")?.text?.endsWith("menuitem_overflow") == true }
                ?: all.firstOrNull { s -> s.item("android:id")?.text?.endsWith("menuitem_overflow") == true }

            val targets = listOfNotNull(actionStyleName?.let(::byName), overflowStyle)
            require(targets.isNotEmpty()) {
                "Stili dei pulsanti della barra in alto non trovati in questa versione di WhatsApp."
            }

            targets.forEach { style ->
                style.item("android:background")?.remove()
                style.appendChild("item") {
                    setAttribute("name", "android:background")
                    text = "@drawable/$BUTTON_DRAWABLE"
                }
            }
        }
    }
}
