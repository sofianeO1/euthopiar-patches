extension {
    name = "extensions/extension.mpe"
}

android {
    namespace = "app.euthopiar.extension"
}

dependencies {
    // LiteRT (TensorFlow Lite) per il miglioramento AI della Pixel Camera.
    // Le librerie native (.so) le copia la patch "AI enhance" nell'APK.
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    implementation("com.google.ai.edge.litert:litert-gpu:1.4.2")
}
