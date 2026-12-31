# Der Code ist öffentlich: Namen bleiben lesbar, damit Fehlermeldungen verständlich sind und
# gespeicherte Bildschirmzustände (Enum- und Klassennamen) ein Update überstehen.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# Landet über rememberSaveable im gespeicherten Zustand.
-keep class at.sprout.app.Editing { *; }
