package pl.msphotodesign.retoucher.engine

/** Ustawienia retuszu pojedynczej osoby (skóra + detale twarzy). */
data class PersonParams(
    val general: Float = 0f,      // 0..100
    val texture: Float = 0f,      // -50..50
    val shine: Float = 0f,        // 0..100
    val tone: Float = 0f,         // 0..100
    val preserveMoles: Boolean = true,
    val eyes: Float = 0f,         // 0..100
    val teeth: Float = 0f,        // 0..100
    val lips: Float = 0f          // 0..100
) {
    val isActive: Boolean
        get() = general != 0f || texture != 0f || shine != 0f || tone != 0f ||
            eyes != 0f || teeth != 0f || lips != 0f
}

/** Ustawienia światła i koloru – dotyczą całego zdjęcia. */
data class GlobalParams(
    val exposure: Float = 0f,     // -50..50
    val contrast: Float = 0f,     // -50..50
    val warmth: Float = 0f,       // -50..50
    val saturation: Float = 0f    // -50..50
) {
    val isNeutral: Boolean
        get() = exposure == 0f && contrast == 0f && warmth == 0f && saturation == 0f
}
