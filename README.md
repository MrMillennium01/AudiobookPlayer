# Hörblatt

Lokaler Hörbuch-Player für Android ab 8.0 (API 26). Kotlin, Jetpack Compose und Media3 mit ExoPlayer und MediaSessionService.

## APK erstellen

JDK 17 und Android SDK 36 installieren. `ANDROID_HOME` setzen oder den SDK-Pfad in `local.properties` angeben. Im Projektordner ausführen:

```powershell
.\gradlew.bat :app:exportApk
```

Unter Linux/macOS: `./gradlew :app:exportApk`. Die debug-signierte `Hoerblatt.apk` liegt danach im Projektordner und wird von Git ignoriert. In Windows-OneDrive-Ordnern liegen die Build-Zwischendateien im Gradle-Benutzerverzeichnis.

## Bedienung

- **Hörbuch hinzufügen:** Geräteaudio freigeben und nach Ordner oder Name filtern oder direkt über die Systemdateiauswahl importieren.
- **Weiter:** Kapitel mit den Pfeiltasten sortieren und einen Titel eingeben oder je Datei ein Buch anlegen.
- **Bücherregal:** Titel öffnen und Start drücken. Die Zeitleiste bezieht sich auf das aktuelle Kapitel. Die 15-Sekunden-Tasten springen bei bekannter Dauer über Kapitelgrenzen hinweg.
- **Mehr:** Kapiteldatei neu zuordnen, Hörstand zurücksetzen oder das Buch archivieren. Im Archiv lässt sich ein Titel wiederherstellen.

Die App speichert Verweise auf die Originaldateien und den Hörstand lokal in SharedPreferences. Die Dateien müssen zugänglich bleiben. Der Wiedergabedienst aktualisiert den Hörstand alle fünf Sekunden und bei Player-Ereignissen. Das Löschen der App-Daten oder die Deinstallation entfernt Regal und Hörstände.
