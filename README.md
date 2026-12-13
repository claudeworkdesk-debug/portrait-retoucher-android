# MS Retouch – msphotodesign.pl

Natywna aplikacja Android (Kotlin + Jetpack Compose, Material 3) do profesjonalnego, w 100% offline'owego retuszu
portretowego i ślubnego z eksportem JPG. Wykrywanie twarzy: Google ML Kit Face Mesh (468 punktów).

- Skóra: General (Dodge & Burn Soft Light + wieloskalowy Guided Filter), Texture, Shine Removal, Tone Balance, ochrona pieprzyków i piegów
- Detale twarzy: oczy, zęby, usta
- Światło i Kolor: ekspozycja, kontrast, ciepło, nasycenie
- Podgląd na proxy 1400 px; eksport w pełnej rozdzielczości (EXIF) do `Pictures/MSPhotoDesign` (JPG 96%)

Budowanie APK: push na `main` uruchamia `.github/workflows/build_apk.yml` (artefakt `app-debug`).
Lokalnie: `gradle assembleDebug` (Gradle 8.9, JDK 17).
