"""Export FireRedTeam/FireRedVAD (AED) to float32 TFLite with CMVN baked in.

Run with uv:
    uv run --python 3.11 --with torch --with tensorflow-cpu --with kaldiio \
        --with kaldi-native-fbank --with huggingface_hub --with numpy \
        tools/export_fireredvad_aed.py
"""
import hashlib
from pathlib import Path

import kaldi_native_fbank as knf
import kaldiio
import numpy as np
import tensorflow as tf
import torch
import torch.nn as nn
import torch.nn.functional as F
from huggingface_hub import hf_hub_download

HF_REPO = "FireRedTeam/FireRedVAD"
DEST_DIR = Path(__file__).resolve().parents[1] / "app/src/main/assets/models"
DEST_PATH = DEST_DIR / "fireredvad-aed.tflite"


class PtFSMN(nn.Module):
    def __init__(self, P, N1, S1, N2=0, S2=0):
        super().__init__()
        self.N1, self.S1, self.N2, self.S2 = N1, S1, N2, S2
        self.lookback_padding = (N1 - 1) * S1
        self.lookback_filter = nn.Conv1d(
            P, P, kernel_size=N1, stride=1, padding=self.lookback_padding, dilation=S1, groups=P, bias=False
        )
        if self.N2 > 0:
            self.lookahead_filter = nn.Conv1d(
                P, P, kernel_size=N2, stride=1, padding=(N2 - 1) * S2, dilation=S2, groups=P, bias=False
            )
        else:
            self.lookahead_filter = nn.Identity()

    def forward(self, inputs):
        T = inputs.size(1)
        x = inputs.permute(0, 2, 1).contiguous()
        residual = x
        lookback = self.lookback_filter(x)
        if self.N1 > 1:
            lookback = lookback[:, :, :-(self.N1 - 1) * self.S1]
        memory = residual + lookback
        if self.N2 > 0 and T > 1:
            lookahead = self.lookahead_filter(x)
            memory = memory + F.pad(lookahead[:, :, self.N2 * self.S2 :], (0, self.S2))
        return memory.permute(0, 2, 1).contiguous()


class PtDFSMNBlock(nn.Module):
    def __init__(self, H, P, N1, S1, N2=0, S2=0, dropout=0.1):
        super().__init__()
        self.fc1 = nn.Sequential(nn.Linear(P, H, bias=True), nn.ReLU(), nn.Dropout(dropout))
        self.fc2 = nn.Linear(H, P, bias=False)
        self.fsmn = PtFSMN(P, N1, S1, N2, S2)

    def forward(self, inputs):
        return self.fsmn(self.fc2(self.fc1(inputs))) + inputs


class PtDFSMN(nn.Module):
    def __init__(self, D, R, M, H, P, N1, S1, N2=0, S2=0, dropout=0.1):
        super().__init__()
        self.fc1 = nn.Sequential(nn.Linear(D, H, bias=True), nn.ReLU(), nn.Dropout(dropout))
        self.fc2 = nn.Sequential(nn.Linear(H, P, bias=True), nn.ReLU(), nn.Dropout(dropout))
        self.fsmn1 = PtFSMN(P, N1, S1, N2, S2)
        self.fsmns = nn.ModuleList([PtDFSMNBlock(H, P, N1, S1, N2, S2, dropout) for _ in range(R - 1)])
        dnn = [nn.Linear(P, H, bias=True), nn.ReLU(), nn.Dropout(dropout)]
        for _ in range(M - 1):
            dnn += [nn.Linear(H, H, bias=True), nn.ReLU(), nn.Dropout(dropout)]
        self.dnns = nn.Sequential(*dnn)

    def forward(self, inputs):
        memory = self.fsmn1(self.fc2(self.fc1(inputs)))
        for fsmn in self.fsmns:
            memory = fsmn(memory)
        return self.dnns(memory)


class PtDetectModel(nn.Module):
    def __init__(self, args):
        super().__init__()
        self.dfsmn = PtDFSMN(
            args.idim, args.R, args.M, args.H, args.P, args.N1, args.S1, args.N2, args.S2, args.dropout
        )
        self.out = nn.Linear(args.H, args.odim)

    def forward(self, feat):
        return torch.sigmoid(self.out(self.dfsmn(feat)))


def load_cmvn(cmvn_path: str):
    stats = kaldiio.load_mat(cmvn_path)
    assert stats.shape[0] == 2
    dim = stats.shape[-1] - 1
    count = stats[0, dim]
    assert count >= 1
    means = stats[0, :dim] / count
    vars_ = np.maximum((stats[1, :dim] / count) - means * means, 1e-20)
    inv_std = 1.0 / np.sqrt(vars_)
    return means.astype(np.float32), inv_std.astype(np.float32)


def build_tf_model(sd, args, means, inv_std):
    def linear(x, prefix, bias=True):
        w = tf.constant(sd[f"{prefix}.weight"].cpu().numpy().T, dtype=tf.float32)
        y = tf.linalg.matmul(x, w)
        if bias:
            b = tf.constant(sd[f"{prefix}.bias"].cpu().numpy(), dtype=tf.float32)
            y = y + b
        return y

    def fsmn(x, prefix):
        # x: [1, T, P] -> [1, 1, T, P]
        x4 = tf.expand_dims(x, axis=1)
        P = args.P
        # Lookback
        lb_w = sd[f"{prefix}.lookback_filter.weight"].cpu().numpy()  # [P, 1, N1]
        lb_k = tf.constant(np.transpose(lb_w, (1, 2, 0))[:, :, :, None], dtype=tf.float32)  # [1, N1, P, 1]
        lb_pad = (args.N1 - 1) * args.S1
        if lb_pad > 0:
            x_lb = tf.pad(x4, [[0, 0], [0, 0], [lb_pad, 0], [0, 0]])
        else:
            x_lb = x4
        lb_out = tf.nn.depthwise_conv2d(
            x_lb, lb_k, strides=[1, 1, 1, 1], padding="VALID", dilations=[1, args.S1]
        )
        mem = x4 + lb_out

        # Lookahead
        if args.N2 > 0:
            la_w = sd[f"{prefix}.lookahead_filter.weight"].cpu().numpy()  # [P, 1, N2]
            la_k = tf.constant(np.transpose(la_w, (1, 2, 0))[:, :, :, None], dtype=tf.float32)
            x_la = tf.pad(x4, [[0, 0], [0, 0], [0, args.N2 * args.S2], [0, 0]])[:, :, args.S2 :, :]
            la_out = tf.nn.depthwise_conv2d(
                x_la, la_k, strides=[1, 1, 1, 1], padding="VALID", dilations=[1, args.S2]
            )
            mem = mem + la_out

        return tf.squeeze(mem, axis=1)

    means_tf = tf.constant(means, dtype=tf.float32)
    inv_std_tf = tf.constant(inv_std, dtype=tf.float32)

    @tf.function(input_signature=[tf.TensorSpec([1, None, args.idim], tf.float32, name="feat")])
    def forward(feat):
        x = (feat - means_tf) * inv_std_tf
        h = tf.nn.relu(linear(x, "dfsmn.fc1.0"))
        p = tf.nn.relu(linear(h, "dfsmn.fc2.0"))
        mem = fsmn(p, "dfsmn.fsmn1")
        for r in range(args.R - 1):
            res = mem
            h_b = tf.nn.relu(linear(mem, f"dfsmn.fsmns.{r}.fc1.0"))
            p_b = linear(h_b, f"dfsmn.fsmns.{r}.fc2", bias=False)
            mem = fsmn(p_b, f"dfsmn.fsmns.{r}.fsmn") + res
        out = mem
        for m in range(args.M):
            out = tf.nn.relu(linear(out, f"dfsmn.dnns.{m * 3}"))
        logits = linear(out, "out")
        return tf.sigmoid(logits)

    return forward


def extract_kaldi_fbank(samples_i16_scale: np.ndarray) -> np.ndarray:
    opts = knf.FbankOptions()
    opts.frame_opts.samp_freq = 16000
    opts.frame_opts.frame_length_ms = 25
    opts.frame_opts.frame_shift_ms = 10
    opts.frame_opts.dither = 0.0
    opts.frame_opts.snip_edges = True
    opts.mel_opts.num_bins = 80
    opts.mel_opts.debug_mel = False
    fbank = knf.OnlineFbank(opts)
    fbank.accept_waveform(16000, samples_i16_scale.tolist())
    frames = [fbank.get_frame(i) for i in range(fbank.num_frames_ready)]
    return np.vstack(frames).astype(np.float32) if frames else np.zeros((0, 80), dtype=np.float32)


def run_tflite(interpreter, feat: np.ndarray) -> np.ndarray:
    inp = interpreter.get_input_details()[0]
    out = interpreter.get_output_details()[0]
    interpreter.resize_tensor_input(inp["index"], [1, feat.shape[0], feat.shape[1]])
    interpreter.allocate_tensors()
    interpreter.set_tensor(inp["index"], feat[None, :, :])
    interpreter.invoke()
    return interpreter.get_tensor(out["index"])[0]


def main():
    ckpt_path = hf_hub_download(repo_id=HF_REPO, filename="AED/model.pth.tar")
    cmvn_path = hf_hub_download(repo_id=HF_REPO, filename="AED/cmvn.ark")
    pkg = torch.load(ckpt_path, map_location="cpu", weights_only=False)
    args = pkg["args"]
    print("Model args:", vars(args))

    pt_model = PtDetectModel(args)
    pt_model.load_state_dict(pkg["model_state_dict"], strict=True)
    pt_model.eval()

    means, inv_std = load_cmvn(cmvn_path)
    tf_fn = build_tf_model(pkg["model_state_dict"], args, means, inv_std)
    concrete = tf_fn.get_concrete_function()

    converter = tf.lite.TFLiteConverter.from_concrete_functions([concrete], tf_fn)
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    tflite_bytes = converter.convert()

    DEST_DIR.mkdir(parents=True, exist_ok=True)
    DEST_PATH.write_bytes(tflite_bytes)
    sha256 = hashlib.sha256(tflite_bytes).hexdigest()
    print(f"Exported {DEST_PATH} ({len(tflite_bytes):,} bytes), SHA-256={sha256}")

    interp = tf.lite.Interpreter(model_content=tflite_bytes)
    interp.allocate_tensors()
    t1_in = interp.get_input_details()[0]
    t1_out = interp.get_output_details()[0]
    interp.set_tensor(t1_in["index"], np.zeros((1, 1, args.idim), dtype=np.float32))
    interp.invoke()
    assert interp.get_tensor(t1_out["index"]).shape == (1, 1, args.odim)
    print("T=1 default-shape allocate_tensors + invoke OK")
    rng = np.random.default_rng(42)
    for T in (15, 100, 357):
        raw = rng.normal(0.0, 5.0, size=(1, T, args.idim)).astype(np.float32)
        with torch.no_grad():
            normed = (raw - means) * inv_std
            pt_out = pt_model(torch.from_numpy(normed)).numpy()[0]
        tl_out = run_tflite(interp, raw[0])
        np.testing.assert_allclose(tl_out, pt_out, rtol=1e-4, atol=1e-4)
    print("TFLite matches PyTorch for T=15, 100, 357")

    # Smoke checks matching VocalDetectorRegression.kt
    silence = np.zeros(96_000, dtype=np.float32)
    probs_sil = run_tflite(interp, extract_kaldi_fbank(silence * 32768.0))
    max_sil_vocal = float(probs_sil[:, :2].max())
    print(f"Silence max vocal prob: {max_sil_vocal:.6f}")
    assert max_sil_vocal < 0.1, f"Silence vocal prob too high: {max_sil_vocal}"

    t = np.arange(96_000, dtype=np.float64) / 16_000.0
    tone = (0.2 * np.sin(2 * np.pi * 440.0 * t)).astype(np.float32)
    probs_tone = run_tflite(interp, extract_kaldi_fbank(tone * 32768.0))
    max_tone_vocal = float(probs_tone[:, :2].max())
    print(f"440 Hz tone max vocal prob: {max_tone_vocal:.6f}")
    assert max_tone_vocal < 0.2, f"440 Hz tone vocal prob too high: {max_tone_vocal}"

    env = 0.5 + 0.5 * np.sin(2 * np.pi * 2.0 * t)
    chord = np.zeros_like(t)
    for freq in (110.0, 138.59, 164.81):
        for h in range(1, 7):
            chord += (0.05 / h) * np.sin(2 * np.pi * freq * h * t)
    chord = (chord * env).astype(np.float32)
    probs_chord = run_tflite(interp, extract_kaldi_fbank(chord * 32768.0))
    max_chord_vocal = float(probs_chord[:, :2].max())
    print(f"Synthetic harmonic chord max vocal prob: {max_chord_vocal:.6f}")
    assert max_chord_vocal < 0.2, f"Synthetic chord vocal prob too high: {max_chord_vocal}"

    # Deterministic Kaldi Fbank reference for Kotlin unit test parity
    ref_t = np.arange(1600, dtype=np.float64) / 16_000.0
    ref_wave = (0.25 * np.sin(2 * np.pi * 310.0 * ref_t) + 0.15 * np.sin(2 * np.pi * 1250.0 * ref_t)).astype(np.float32)
    ref_fbank = extract_kaldi_fbank(ref_wave * 32768.0)
    print("Reference fbank shape:", ref_fbank.shape)
    print("Reference fbank frame 0 (first 10 bins):", np.round(ref_fbank[0, :10], 5).tolist())
    print("Reference fbank frame 5 (bins 20..30):", np.round(ref_fbank[5, 20:30], 5).tolist())


if __name__ == "__main__":
    main()
