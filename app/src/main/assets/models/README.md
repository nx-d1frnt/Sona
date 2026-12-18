# FireRedVAD AED for offline vocal activity detection

This app bundles the **FireRedVAD AED** (Audio Event Detection) model exported to float32 TFLite
(`fireredvad-aed.tflite`). No microphone or network is used.

- Upstream repository: https://github.com/FireRedTeam/FireRedVAD
- Model weights: https://huggingface.co/FireRedTeam/FireRedVAD (`AED/model.pth.tar`, `AED/cmvn.ark`)
- License: Apache License 2.0 (see `LICENSE.txt`)
- SHA-256 (`fireredvad-aed.tflite`): `84fffc93c6ffa0c67515b586f29c744d40376c830ac49d91b7c1123ad2dbe359`

## Architecture & frontend

- Architecture: 8-block DFSMN + 1 DNN layer (`R=8, M=1, H=256, P=128, N1=20, S1=1, N2=20, S2=1`),
  with global Kaldi CMVN normalization baked into the TFLite graph.
- Input: `[1, T, 80]` float32 Kaldi 80-bin log-mel filterbank features extracted at 16 kHz mono
  (25 ms frame length, 10 ms hop, Povey window, `preemph=0.97`, `low_freq=20 Hz`, `high_freq=8000 Hz`,
  int16-scaled PCM `[-32768..32768]`) via `KaldiFbank.kt`.
- Output: `[1, T, 3]` float32 sigmoid probabilities per 10 ms frame: `[speech, singing, music]`.
- Vocal score: `max(speech, singing)` per frame, smoothed with a 5-frame (50 ms) moving average,
  and aggregated into contiguous 250 ms `VocalSection`s (with digital silence zeroed).
- Rebuild with `tools/export_fireredvad_aed.py`.
- Evaluate on local audio with `tools/check_vocals.py`.

## Diagnostics

Build diagnostics with `./gradlew -PvocalDiagnostics=true assembleDebug assembleDebugAndroidTest`,
install both APKs, then run:
- `adb shell am instrument -w -e songIds ID1,ID2 com.sona.player.test/com.sona.player.automix.VocalDetectorDiagnostics`
- `adb shell am instrument -w -e regression true -e songIds ID com.sona.player.test/com.sona.player.automix.VocalDetectorDiagnostics`
- `adb shell am instrument -w -e benchmark true -e songIds ID com.sona.player.test/com.sona.player.automix.VocalDetectorDiagnostics`
