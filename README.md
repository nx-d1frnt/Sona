# Sona

An Android local music player built with Kotlin, Jetpack Compose, and Media3, featuring offline audio analysis and DJ-style automix transitions.

## Features

- **Dual-Deck Automix Playback**: Routes two ExoPlayer decks through a shared single-`AudioTrack` mixer (`SingleAudioTrackMixer`) with custom DSP (`AutomixEqAudioProcessor`).
- **Musical Transition Planning**: Uses cached track analysis to select and plan transitions (`TransitionPlanner`):
  - Vocal Handoff, Beat Cut, Echo Out, Vinyl Brake / Tape Stop, beat-roll stutter, and drop-cut tools
  - Downbeat and phrase alignment using local beat grids
  - Vocal presence ducking to reduce overlapping vocals
  - Local K-weighted loudness matching (ITU-R BS.1770 inspired) with a stereo-linked sample limiter
- **On-Device Audio Analysis**: Background analysis pipeline (`LibraryAnalysisService`, `AutoAnalysisJobService`, `AnalysisPipeline`) extracts features from decoded PCM windows without uploading audio:
  - Beat tracking and BPM consensus (`BeatTracker`)
  - Musical key detection (`KeyDetector`)
  - Energy and spectral timbre (`TrackEnergyAnalyzer`)
  - Mid-track transition boundaries (`MidTrackTransitionDetector`)
  - Vocal activity detection via bundled **FireRedVAD AED** (`fireredvad-aed.tflite`) and Kaldi 80-bin log-mel filterbanks (`KaldiFbank`)
- **Smart Shuffle & Queue**: Builds compatibility-ranked queues progressively (`SmartMixGenerator`) with locked adjacencies, transition quality/confidence previews, per-playlist automix rules, and recent-play cooldowns.
- **Custom Transition Studio**: In-app dialog (`CustomTransitionStudioDialog`) for editing custom transition automation curves, BPM matching, and live previews.
- **Synced Lyrics**: Fetches, parses, and caches LRC lyrics from LRCLIB (`LrclibApiClient`, `LrcParser`) with manual search support.
- **Library & UI**: Local browsing across Home, Tracks, Playlists, Albums, and Artists; sorting (including BPM and energy); dynamic Material 3 theming (`MonetColorEngine`, `ArtworkPalette`); Roboto Flex and Onest variable fonts; Now Playing customization; track audio specifications and analysis timeline; localized in English, Russian, and Ukrainian.

## Tech Stack

- **Language & Build**: Kotlin 2.0.21, AGP 8.7.2, JDK 21, Gradle
- **Android SDK**: `minSdk 26`, `compileSdk 35`, `targetSdk 35` (`com.sona.player`)
- **UI**: Jetpack Compose (BOM 2024.11.00), Material 3, Navigation Compose, Coil
- **Playback**: AndroidX Media3 (ExoPlayer & MediaSession 1.5.0)
- **ML / Audio**: TensorFlow Lite 2.17.0 (`fireredvad-aed.tflite`)
- **Storage & Networking**: SQLite (with WAL), DataStore Preferences, OkHttp 4.12.0, Coroutines

## Project Structure

```text
app/src/main/java/com/sona/player/
├── analysis/      # Background & foreground library analysis services and scheduling
├── automix/       # Audio analysis engine, detectors, transition planner, EQ DSP, smart queue
├── data/          # Models, repositories, MediaStore access, user library & settings storage
├── lyrics/        # LRCLIB client, LRC parser, local lyrics cache
├── playback/      # Dual-deck playback engine, MediaSession service, single-AudioTrack mixer
└── ui/            # Compose screens, components, settings sub-pages, Material 3 theme
app/src/main/assets/models/
└── fireredvad-aed.tflite  # Bundled FireRedVAD AED model (Apache 2.0)
docs/
└── automix-transitions.md # Detailed automix design notes and validation history
tools/
├── export_fireredvad_aed.py  # Re-export FireRedVAD AED weights to TFLite
└── check_vocals.py           # Evaluate fireredvad-aed.tflite on local audio files
```

## Build & Test

Run unit tests and assemble the debug APK:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Build the release APK (minified with resource shrinking):

```bash
./gradlew :app:assembleRelease
```

A `minifiedDebug` build type is also configured for testing R8/ProGuard behavior with debug signing.

### Vocal Detector Diagnostics & Tools

To build and run on-device vocal detector diagnostics:

```bash
./gradlew -PvocalDiagnostics=true assembleDebug assembleDebugAndroidTest
adb shell am instrument -w -e songIds ID1,ID2 com.sona.player.test/com.sona.player.automix.VocalDetectorDiagnostics
```

See [app/src/main/assets/models/README.md](app/src/main/assets/models/README.md) for regression and benchmark flags, and for rebuilding `fireredvad-aed.tflite` with `tools/export_fireredvad_aed.py`.

To evaluate the bundled vocal model locally with Python:

```bash
uv run --python 3.11 --with numpy --with kaldi-native-fbank --with ai-edge-litert \
    tools/check_vocals.py /path/to/song.mp3
```

## Permissions

- `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` (API <= 32): Read local audio files
- `INTERNET` / `ACCESS_NETWORK_STATE`: Fetch lyrics from LRCLIB
- `FOREGROUND_SERVICE` (`mediaPlayback`, `dataSync`, `mediaProcessing`), `WAKE_LOCK`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`: Background playback, notifications, and library analysis

## Documentation & Attribution

- Automix architecture, selection policy, and tuning notes: [docs/automix-transitions.md](docs/automix-transitions.md)
- Bundled **FireRedVAD AED** model details and Apache 2.0 license: [app/src/main/assets/models/README.md](app/src/main/assets/models/README.md) and [app/src/main/assets/models/LICENSE.txt](app/src/main/assets/models/LICENSE.txt)
