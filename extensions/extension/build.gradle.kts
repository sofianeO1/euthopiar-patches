extension {
    name = "extensions/extension.mpe"
}

android {
    namespace = "app.euthopiar.extension"
}

dependencies {
    // LiteRT 2.x (CompiledModel: NPU Qualcomm, GPU, CPU) per il miglioramento AI della Pixel Camera.
    // Senza dipendenze transitive: guava/androidx/kotlinx/Play non servono e andrebbero in conflitto con l'app.
    // Le librerie native (.so) le copia la patch "AI enhance" nell'APK.
    implementation("com.google.ai.edge.litert:litert:2.4.2") { isTransitive = false }
    implementation("com.google.ai.edge.litert:litert-api:2.4.2") { isTransitive = false }
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.1.0")
}
