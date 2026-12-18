"""Evaluate bundled fireredvad-aed.tflite on local audio (requires ffmpeg, numpy, kaldi-native-fbank, tflite-runtime or ai-edge-litert).

Usage:
    uv run --python 3.11 --with numpy --with kaldi-native-fbank --with ai-edge-litert \
        tools/check_vocals.py /path/to/song.mp3 ...
"""
import subprocess
import sys
from pathlib import Path

import kaldi_native_fbank as knf
import numpy as np

try:
    from ai_edge_litert.interpreter import Interpreter
except ImportError:
    try:
        from tflite_runtime.interpreter import Interpreter
    except ImportError:
        import tensorflow as tf
        Interpreter = tf.lite.Interpreter

MODEL = Path(__file__).resolve().parents[1] / "app/src/main/assets/models/fireredvad-aed.tflite"


def extract_fbank(pcm_f32: np.ndarray) -> np.ndarray:
    opts = knf.FbankOptions()
    opts.frame_opts.samp_freq = 16000
    opts.frame_opts.frame_length_ms = 25
    opts.frame_opts.frame_shift_ms = 10
    opts.frame_opts.dither = 0.0
    opts.frame_opts.snip_edges = True
    opts.mel_opts.num_bins = 80
    opts.mel_opts.debug_mel = False
    fbank = knf.OnlineFbank(opts)
    fbank.accept_waveform(16000, (pcm_f32 * 32768.0).tolist())
    frames = [fbank.get_frame(i) for i in range(fbank.num_frames_ready)]
    return np.vstack(frames).astype(np.float32) if frames else np.zeros((0, 80), dtype=np.float32)


def smooth(values: np.ndarray, width: int = 5) -> np.ndarray:
    if len(values) == 0 or width <= 1:
        return values
    half = width // 2
    out = np.empty_like(values)
    for i in range(len(values)):
        lo = max(0, i - half)
        hi = min(len(values), i + half + 1)
        out[i] = values[lo:hi].mean()
    return out


if __name__ == "__main__":
    interp = Interpreter(model_path=str(MODEL), num_threads=2)
    inp = interp.get_input_details()[0]
    out = interp.get_output_details()[0]
    for filename in sys.argv[1:]:
        pcm = np.frombuffer(
            subprocess.check_output(
                ["ffmpeg", "-v", "error", "-i", filename, "-f", "f32le", "-ar", "16000", "-ac", "1", "-"]
            ),
            dtype=np.float32,
        )
        duration = len(pcm)
        ranges = [
            (0, min(384_000, duration * 35 // 100)),
            (int(duration * 0.48), min(max(int(duration * 0.22), 224_000), 672_000)),
            (duration - min(max(int(duration * 0.28), 288_000), 608_000, duration // 2), duration),
        ]
        active, total = 0, 0
        for start, length in ranges[:2] + [(ranges[2][0], duration - ranges[2][0])]:
            window = pcm[start : start + length]
            if len(window) < 400:
                continue
            feat = extract_fbank(window)
            interp.resize_tensor_input(inp["index"], [1, feat.shape[0], 80])
            interp.allocate_tensors()
            interp.set_tensor(inp["index"], feat[None, :, :])
            interp.invoke()
            probs = interp.get_tensor(out["index"])[0]
            vocal = smooth(np.maximum(probs[:, 0], probs[:, 1]), 5)
            active += int((vocal >= 0.5).sum())
            total += len(vocal)
        ratio = active / total if total else 0.0
        print(f"{Path(filename).name}: vocal_activity={ratio:.1%} ({active}/{total} frames)")
