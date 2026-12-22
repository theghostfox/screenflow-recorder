# ScreenFlow Recorder (Android)

Ein moderner, nativer Bildschirmrecorder für Android (**Kotlin**, **Jetpack Compose**, **Material 3**, **MediaCodec + MediaMuxer**, **AudioPlaybackCapture**), optimiert für **Android 10 bis Android 16 (API 29–36)**.

## Funktionen

- **Hardware-beschleunigte Aufnahme**: `MediaProjection` + `MediaCodec` (H.264/AVC & H.265/HEVC) + `MediaMuxer`
- **4 Audio-Modi**:
  - Stumm
  - Mikrofon
  - Internes System-/App-Audio (`AudioPlaybackCapture`, Android 10+)
  - Internes Audio + Mikrofon gleichzeitig (Echtzeit-PCM-Mixing mit Clipping-Schutz)
- **Pause & Fortsetzen**: Saubere Zeitstempel-Korrektur (PTS-Offset) ohne Bildfehler
- **Steuerung**:
  - In-App-Steuerung & Statusleisten-Benachrichtigung (Pause/Fortsetzen/Stopp)
  - Optionales, frei verschiebbares **Floating-Overlay** über anderen Apps
  - **Quick-Settings-Kachel** in den Android-Schnelleinstellungen
  - **Countdown** vor Aufnahmestart (Aus / 3 s / 5 s / 10 s)
  - Optional **Schütteln zum Stoppen** & **Stopp bei Bildschirm-Aus**
- **Umfangreiche Einstellungen** (dauerhaft gespeichert via Jetpack DataStore):
  - Auflösung (Original, 1080p, 720p, 480p mit automatischem 16-Pixel-Alignment)
  - Bildwiederholrate (24 / 30 / 60 / 90 / 120 FPS)
  - Video-Bitrate (Automatisch oder 4–32 Mbps)
  - Video-Codec (H.264 / H.265) & Ausrichtung (Auto / Hochformat / Querformat)
  - Optional **neue Datei beim Drehen**, damit Hoch- und Querformat jeweils in voller Größe gespeichert werden
  - Audio-Bitrate (96–256 kbps), Abtastrate (44,1 / 48 kHz), Mono/Stereo
  - Individuelles Dateiname-Präfix & App-Design (System / Hell / Dunkel)
- **Speicherschutz**: Zeigt freien Speicher und mögliche Aufnahmedauer an und beendet die Aufnahme, bevor der Speicher voll ist
- **Integrierte Aufnahmen-Mediathek**:
  - Speicherung per Scoped Storage direkt in `Movies/ScreenFlow`
  - Vorschau-Thumbnails, Abspielen, Teilen, Umbenennen und Löschen

## Voraussetzungen & Build

- **Android Studio** (Meerkat / Narwhal oder neuer)
- **JDK 17**
- **Android SDK 36** (`minSdk 29`, `targetSdk 36`)

```bash
# Projekt in Android Studio öffnen oder per Gradle bauen:
gradle assembleDebug
gradle assembleRelease
gradle testDebugUnitTest
```

> Hinweis: Da die `MediaProjection`- und `AudioPlaybackCapture`-APIs Hardware-Encoder und echte Audio-Streams nutzen, empfiehlt sich der Test auf einem physischen Android-Gerät.

## Lizenz

MIT – siehe [LICENSE](LICENSE).
