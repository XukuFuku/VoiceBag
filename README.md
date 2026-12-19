<p align="center">
  <img src=".github/assets/voicebag.svg" width="112" height="112" alt="VoiceBag app icon">
</p>

<h1 align="center">VoiceBag</h1>

<p align="center">
  <strong>On-device multi-model speech workstation for Android</strong><br>
  Run open-source TTS and voice cloning models offline on your phone, with no cloud or desktop GPU required
</p>

<p align="center">
  <a href="README_ZH.md">中文</a> · <a href="README_JA.md">日本語</a> · <strong>English</strong>
</p>

<p align="center">
  <a href="https://github.com/Renakoni/VoiceBag/releases/latest"><img src="https://img.shields.io/github/v/release/Renakoni/VoiceBag?style=flat-square&amp;label=release&amp;color=9A4930" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-11%2B-59665A?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android 11+">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-655D57?style=flat-square" alt="ARM64">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-AGPL--3.0-6E665F?style=flat-square" alt="AGPL-3.0 License"></a>
  <br>
  <img src="https://img.shields.io/badge/Runtime-ONNX%20Runtime%20%C2%B7%20ggml%20%C2%B7%20MNN-4B6478?style=flat-square&amp;logo=onnx&amp;logoColor=white" alt="ONNX Runtime, ggml, and MNN">
  <img src="https://img.shields.io/badge/GPU-WebGPU%20%C2%B7%20Vulkan%20%C2%B7%20OpenCL-4D6D73?style=flat-square&amp;logo=webgpu&amp;logoColor=white" alt="WebGPU, Vulkan, and OpenCL">
  <img src="https://img.shields.io/badge/NPU-Qualcomm%20QNN%20%C2%B7%20Hexagon-5C5675?style=flat-square&amp;logo=qualcomm&amp;logoColor=white" alt="Qualcomm QNN and Hexagon">
</p>

<p align="center">
  <a href="https://github.com/Renakoni/VoiceBag/releases/latest"><strong>Download APK</strong></a>
  · <a href="https://cnb.cool/Renakoni/VoiceBag">CNB Mirror</a>
  · <a href="#models-and-roadmap">Models</a>
  · <a href="#getting-started">Getting Started</a>
  · <a href="#performance-and-quality">Performance</a>
  · <a href="#building-from-source">Build</a>
  · <a href="https://github.com/Renakoni/VoiceBag/issues">Issues</a>
</p>

VoiceBag integrates multiple open-source speech models into one offline Android app, providing voice cloning, delivery controls, streaming playback, and a local HTTP API. Clone a voice on device with roughly 5 seconds of reference audio and its transcript.

> [!NOTE]
> VoiceBag is specifically tuned for Qualcomm Snapdragon chips; use a Snapdragon device for the full experience. As for MediaTek Dimensity—godspeed. I simply can't afford a Dimensity phone to optimize for it.

<p align="center">
  <img src=".github/assets/screenshots/en/create.webp" width="195" alt="Create speech screen">
  <img src=".github/assets/screenshots/en/models.webp" width="195" alt="Models screen">
  <img src=".github/assets/screenshots/en/voices.webp" width="195" alt="My voices screen">
  <img src=".github/assets/screenshots/en/community.webp" width="195" alt="Community voices screen">
  <br>
  <sub>Create speech · Models · My voices · Community voices</sub>
</p>

## Models and Roadmap

VoiceBag uses a modular backend architecture. Each model runtime and resource pack is downloaded and uninstalled independently inside the app, sharing the same voice library, audio export, QQ voice sending, and local HTTP API.

| Model | Status | Highlights |
|---|---|---|
| [GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS) | ✅ Supported | V2 Pro, V2 Pro Plus, V4, and V5 Turbo; cross-lingual cloning, community voice browsing, and on-device `.ckpt` / `.pth` conversion |
| [Ming-TTS 0.5B](https://github.com/inclusionAI/Ming-3.0-tts) | ✅ Supported | 93 built-in official voices, single-clip cloning, emotion and dialect controls, reading instructions, and streaming playback |
| [Qwen3-TTS-0.6B](https://github.com/QwenLM/Qwen3-TTS) | ✅ Supported | Official `0.6B-Base` Q4_K_M weights, 10 languages, zero-shot cloning and direct speech, streaming playback, and on-device `.safetensors` conversion |
| [VoxCPM 1.5](https://github.com/OpenBMB/VoxCPM) | ✅ Supported | Official `Q8_0` weights, Chinese and English, zero-shot cloning and default voice, 44.1 kHz output, streaming playback, and CFG / sampling-step controls |
| [CosyVoice3-0.5B-2512](https://github.com/FunAudioLLM/CosyVoice) | ✅ Supported | Official `0.5B` Q4 weights, 9 languages, zero-shot cloning and official voice, reading instructions, and streaming playback |
| [OmniVoice](https://github.com/k2-fsa/OmniVoice) | ✅ Supported | Official `FP16` weights, 9 languages, zero-shot cloning, voice-attribute / accent / dialect instructions, and speed / duration controls |
| [IndexTTS-2.5](https://github.com/index-tts/index-tts) | 🗺️ Planned | Planned for mobile support |
| [Fish Audio S1-mini](https://github.com/fishaudio/fish-speech) | 🗺️ Planned | Planned for mobile support |

## Features

- **On-demand model packs**: The app shell and inference backends stay separate to keep the APK small. Download or uninstall individual model runtimes and packs inside the app, and manage disk usage under **Settings → Storage management**.
- **Offline hardware acceleration**: Inference runs entirely on device once assets are ready, with no cloud calls or desktop GPU. Supports WebGPU, Vulkan, OpenCL, and QNN GPU acceleration, plus Qualcomm QNN and Hexagon HTP hybrid acceleration on compatible Snapdragon phones.
- **Official voices, cloning, and local weights**: Use built-in official voices, import community voices in one tap, or clone a speaker across languages from a short recording. Supported models add emotion, dialect, reading-instruction, and streaming controls, plus on-device conversion for local `.ckpt`, `.pth`, and `.safetensors` weights.
- **Native QQ voice messages**: Send generated audio as native, tap-to-play QQ voice messages rather than plain audio attachments. [Watch QQ demo](https://github.com/Renakoni/VoiceBag/blob/main/.github/assets/demo-qq.mp4)
- **Local HTTP API**: Lightweight `127.0.0.1` server for audiobook readers, Tasker, or other clients, with desktop access via ADB port forwarding.

### OpenAI-compatible local API

When **Settings → Local API** is enabled, VoiceBag also serves an OpenAI-compatible speech endpoint on the same local port. It uses the voice currently selected in the app and needs no API key. The default port is `16580`; change it under **Settings → Local API** if needed.

```bash
# From the phone (or from a desktop after: adb forward tcp:16580 tcp:16580)
curl -X POST "http://127.0.0.1:16580/v1/audio/speech" \
  -H "Content-Type: application/json" \
  -d '{"model":"tts-1","input":"Hello from VoiceBag.","voice":"alloy","response_format":"wav"}' \
  --output speech.wav

curl "http://127.0.0.1:16580/v1/audio/voices"
```

The compatible routes are `POST /v1/audio/speech`, `GET /v1/audio/voices`, and `GET /v1/models` (the `/audio/speech` and `/audio/voices` aliases are also available). `input` is synthesized as one request and returned as a complete WAV file; streaming is not used. `model` and `voice` are accepted for client compatibility, but VoiceBag uses the active voice selected in the app. `response_format` is accepted, and audio is always WAV. An optional `language` field overrides the app's output language. VoiceBag still runs one model inference at a time. By default, requests that arrive while a synthesis is running wait in a FIFO queue instead of returning 409; under **Settings → Local API → When busy** you can choose between queueing and rejecting immediately. Queued requests are cancelled when the client disconnects. There is no parallel inference mode because the installed model backend is single-instance.

## Demo

https://github.com/user-attachments/assets/67a03ecb-e05f-4551-a5f9-5caa80f1a1ae

<sub>▶ 33-second demo with sound and Chinese captions. Every Roxy line was generated on a Xiaomi 14 running VoiceBag.</sub>

## Getting Started

Download **VoiceBag 1.2.5** from [GitHub Releases](https://github.com/Renakoni/VoiceBag/releases/latest) or the [CNB mirror](https://cnb.cool/Renakoni/VoiceBag/-/releases) for ARM64 devices running Android 11 or later. VoxCPM 1.5, CosyVoice3-0.5B, and OmniVoice require Android 12+, and OmniVoice also requires Snapdragon QNN GPU.

CosyVoice3-0.5B, OmniVoice, in-app guides, storage management, and in-app CNB mirrors are currently available in the [1.3.0 pre-release](https://github.com/Renakoni/VoiceBag/releases/tag/v1.3.0).

> [!WARNING]
> Versions 1.2.0 and later cannot be installed over releases prior to 1.2.0. If you are upgrading from an older pre-1.2.0 build, uninstall it first. When upgrading from 1.2.0–1.2.5, download the latest APK in a browser and install it over the existing app to keep your local models and voices.

### First synthesis

The walkthrough below uses **Qwen3-TTS-0.6B** as an example. It runs on Android 11+, supports 10 languages, and generates speech directly without a reference recording.

1. Install and open **VoiceBag**, go to **Models**, expand **Qwen3-TTS-0.6B**, and install the inference bridge and **Audio codec**.
2. Go to **Voices**, find **Qwen3-TTS-0.6B** under **Official**, download it, and tap to select.
3. Go to **Create**, select the output language if needed, enter text or tap **Sample**, choose **Full audio** or **Stream**, and tap **Generate speech**.
4. Once the clip appears under **Latest audio**, tap Play to listen, then save, share, or send it to QQ.

Per-model setup steps, reference rules, and synthesis parameters are available inside the app: tap the book icon on a card in **Models** for the **Model guide**, and tap the help icon in **Create → Advanced settings** for the **Parameter guide**.

### Other ways to get started

- **Clone a voice from audio**: Install the target model's components in **Models**, tap **Clone voice** in **Voices**, pick the model, name the voice, add 3 to 10 seconds of clean speech with a transcript, and save to use it in **Create**. See each model's **Model guide** for its reference rules.
- **Import local weights**: Supported for **GPT-SoVITS** and **Qwen3-TTS-0.6B**. Tap **Import voice** in **Voices**, pick the model family, and select `.ckpt` / `.pth` or `config.json` / `.safetensors` files as prompted for on-device conversion.
- **Browse community voices**: Install the GPT-SoVITS inference bridge and **V 2/4/5 shared resources** in **Models**, then tap the store icon in the top-right corner of **Voices** to open **Community voices** and import in one tap.

### Downloads in mainland China

Users in mainland China can download the APK directly from [CNB Releases](https://cnb.cool/Renakoni/VoiceBag/-/releases). In-app models and voice assets use mainland China mirrors automatically.

<details>
<summary><strong>One-time setup for QQ voice messages</strong></summary>

1. Turn on **Wireless debugging** in Android's Developer options.
2. On the **Send to QQ** screen, tap **Connect**, enter the six-digit pairing code shown by Android, and tap **Pair and connect**. Pairing is only needed once.
3. Tap **Choose contact and send**, then open the target chat in QQ. VoiceBag will record a placeholder voice message, replace its audio, and send it. Leave QQ untouched until it finishes.

Each message must be shorter than 60 seconds.

</details>

## Performance and Quality

All mobile benchmarks were measured on a **Xiaomi 14 (Snapdragon 8 Gen 3, 16 GB RAM)** using the same Chinese short sentence (~3.5–5 s) and long passage (~19–26 s), with official weights or fixed presets and seeds. Once models and caches were warm, each configuration and length ran **10 times** at normal ambient temperature with no thermal throttling; values are reported as **mean ± standard deviation**.

| Model | Execution Path | Short RTF | Long RTF | ASR Agreement |
|---|---|---:|---:|---:|
| GPT-SoVITS V2 Pro Plus | GPU | 0.614 | 0.556 | 99.34% |
| GPT-SoVITS V2 Pro Plus | GPU + NPU | 0.627 | 0.511 | 99.72% |
| GPT-SoVITS V4 | GPU | 1.992 | 1.822 | 100.00% / 100.00% |
| GPT-SoVITS V4 | GPU + NPU | 1.267 | 0.927 | 100.00% / 99.21% |
| GPT-SoVITS V5 Turbo | GPU | 2.038 | 1.816 | 99.72% |
| GPT-SoVITS V5 Turbo | GPU + NPU | 1.313 | 0.954 | 99.62% |
| Ming-TTS 0.5B | GPU | 1.821 | 1.055 | 100.00% / 100.00% |
| Ming-TTS 0.5B | GPU + NPU | 1.599 | 0.574 | 100.00% / 99.89% |
| Qwen3-TTS-0.6B | GPU | 1.105 | 0.781 | 100.00% / 100.00% |
| Qwen3-TTS-0.6B | GPU + NPU | 0.991 | 0.707 | 100.00% / 100.00% |
| VoxCPM 1.5 | GPU | 0.861 | 0.865 | 100.00% / 100.00% |
| VoxCPM 1.5 | GPU + NPU | 0.504 | 0.462 | 100.00% / 100.00% |
| CosyVoice3-0.5B | GPU | 0.730 | 0.610 | 100.00% / 100.00% |
| CosyVoice3-0.5B | GPU + NPU | 0.868 | 0.650 | 100.00% / 100.00% |
| OmniVoice | GPU | 2.917 | 3.436 | 100.00% / 100.00% |
| OmniVoice | GPU + NPU | 0.879 | 1.019 | 100.00% / 100.00% |

- **RTF (Real-Time Factor)**: Inference time ÷ audio duration. Values below `1.0` run faster than real-time playback.
- **ASR agreement**: Transcribed offline with SenseVoice and scored after stripping punctuation as `(1 − character edit distance ÷ reference length) × 100%`. Where two percentages are shown, values correspond to short / long results respectively.
- **Execution paths**: GPU runs on CPU + WebGPU (GPT-SoVITS / Ming-TTS), CPU + Vulkan (Qwen3-TTS), CPU + OpenCL (VoxCPM 1.5 / CosyVoice3-0.5B), or CPU + QNN GPU (OmniVoice); GPU + NPU adds Qualcomm QNN or Hexagon HTP heterogeneous acceleration.

<details>
<summary><strong>GPT-SoVITS detailed benchmarks</strong></summary>

#### 1. Mobile vs. desktop GPU latency

The desktop baseline runs the [official repository](https://github.com/RVC-Boss/GPT-SoVITS) CUDA implementation on an RTX 3070 Ti Laptop (8 GB VRAM, 16 GB RAM), using official weights and the same Chinese reference clip (~4 s short sentence, ~22 s long passage).

| Model | Implementation / Device | Short time (s) | Short RTF | Long time (s) | Long RTF |
|---|---|---:|---:|---:|---:|
| V2 Pro Plus | GPT-SoVITS · RTX 3070 Ti Laptop | 1.380 ± 0.382 | 0.341 ± 0.089 | 6.153 ± 0.301 | 0.265 ± 0.007 |
| V2 Pro Plus | VoiceBag · GPU | 2.587 ± 0.182 | 0.614 ± 0.043 | 12.637 ± 0.453 | 0.556 ± 0.005 |
| V2 Pro Plus | VoiceBag · GPU + NPU | 2.618 ± 0.927 | 0.627 ± 0.286 | 11.955 ± 0.608 | 0.511 ± 0.007 |
| V4 (4-step) | VoiceBag · GPU | 7.767 ± 0.253 | 1.992 ± 0.058 | 41.348 ± 2.913 | 1.822 ± 0.050 |
| V4 (4-step) | VoiceBag · GPU + NPU | 5.197 ± 0.284 | 1.267 ± 0.046 | 20.700 ± 1.141 | 0.927 ± 0.018 |
| V5 Turbo | GPT-SoVITS · RTX 3070 Ti Laptop | 1.680 ± 0.326 | 0.416 ± 0.086 | 6.217 ± 0.566 | 0.278 ± 0.021 |
| V5 Turbo | VoiceBag · GPU | 8.173 ± 0.429 | 2.038 ± 0.102 | 40.676 ± 2.589 | 1.816 ± 0.043 |
| V5 Turbo | VoiceBag · GPU + NPU | 5.367 ± 0.301 | 1.313 ± 0.074 | 21.479 ± 0.867 | 0.954 ± 0.021 |

#### 2. Waveform error and transcription accuracy

Waveform error compares phone GPU + NPU output against official PyTorch FP32 under identical inputs and noise. SenseVoice transcribed all clips generated in the latency runs.

| Model | RMS Short | RMS Long | ASR · Official CUDA | ASR · Phone GPU | ASR · Phone GPU + NPU |
|---|---:|---:|---:|---:|---:|
| V2 Pro Plus | 0.2323% | 0.2351% | 99.06% | 99.34% | 99.72% |
| V4 (4-step) | — | — | — | 100.00% / 100.00% | 100.00% / 99.21% |
| V5 Turbo | 1.4489% | 0.6537% | 99.25% | 99.72% | 99.62% |

- **V4 (4-step) notes**: Measured on VoiceBag 1.2.4 with GPT-SoVITS runtime v10 (custom ONNX Runtime) and official V4 weights, outputting 48 kHz mono 16-bit PCM WAV (`3.904 ± 0.222 s` / `4.104 ± 0.222 s` short, `22.676 ± 1.115 s` / `22.320 ± 0.873 s` long for GPU / GPU + NPU). Under GPU + NPU, each acoustic chunk runs 3 Hexagon HTP steps and 1 WebGPU step, lowering short RTF by **36.4%** (`1.992 → 1.267`) and long RTF by **49.1%** (`1.822 → 0.927`, faster than real time). Across all 40 formal clips, 0 PCM samples clipped, skin temperature stayed `32.9–44.0 °C` at request start (`44.6 °C` peak), and Android thermal status remained `0`.
- **Relative RMS error**: `RMS(phone − official) ÷ RMS(official) × 100%`; lower means closer numerical match to FP32.
- See [Architecture and Optimizations](docs/METHODS_EN.md) for model analysis and scheduling details.

</details>

<details>
<summary><strong>Ming-TTS 0.5B detailed benchmarks</strong></summary>

Repeated runs used the official Chinese preset `灵小柔`, outputting 44.1 kHz mono 16-bit PCM WAV.

| Execution Path | Passage | Audio Length (s) | End-to-End Time (s) | Inference RTF | ASR Agreement |
|---|---|---:|---:|---:|---:|
| GPU | Short | 3.57 ± 0.11 | 11.88 ± 0.50 | 1.821 ± 0.068 | 100.00% |
| GPU | Long | 19.19 ± 0.40 | 25.70 ± 1.03 | 1.055 ± 0.044 | 100.00% |
| GPU + NPU | Short | 3.59 ± 0.11 | 11.20 ± 0.42 | 1.599 ± 0.031 | 100.00% |
| GPU + NPU | Long | 19.17 ± 0.30 | 16.42 ± 0.52 | 0.574 ± 0.009 | 99.89% |

- **NPU speedup**: Accelerating acoustic synthesis via QNN reduces long-passage RTF by **45.5%** and cuts end-to-end latency from 25.70 s to 16.42 s.
- **Timing breakdown**: Inference RTF divides core synthesis time by output WAV duration. End-to-end time also includes app preparation, session setup, and WAV export (~5.4 s on long passages).
- **Cold start and cache**: Cold short-sentence requests take 12.87 s on GPU. First-time NPU graph compilation takes 17.53 s and caches a ~205 MB QNN context; subsequent runs reuse the cache and drop to 11.39 s.
- **Additional checks**: All generated WAV files decoded cleanly with zero clipping; NPU checks for Chinese voice cloning and English presets both reached 100.00% ASR agreement.

</details>

<details>
<summary><strong>Qwen3-TTS-0.6B detailed benchmarks</strong></summary>

Measured on VoiceBag 1.2.3 with the official Qwen3 runtime v6 and `Qwen3-TTS-0.6B-Base Q4_K_M` weights in the foreground (screen on), performing ICL voice cloning with the same 4.325 s Chinese reference clip (`seed 42`, sampling enabled), outputting 24 kHz mono float32 WAV.

| Execution Path | Passage | Audio Length (s) | End-to-End Time (s) | Core Inference (s) | First PCM (s) | Inference RTF | ASR Agreement |
|---|---|---:|---:|---:|---:|---:|---:|
| GPU | Short | 4.48 ± 0.00 | 5.03 ± 0.03 | 4.95 ± 0.03 | 1.50 ± 0.01 | 1.105 ± 0.006 | 100.00% |
| GPU | Long | 22.00 ± 0.00 | 17.31 ± 0.17 | 17.19 ± 0.18 | 1.50 ± 0.01 | 0.781 ± 0.008 | 100.00% |
| GPU + NPU | Short | 4.24 ± 0.00 | 4.26 ± 0.07 | 4.20 ± 0.07 | 1.48 ± 0.01 | 0.991 ± 0.017 | 100.00% |
| GPU + NPU | Long | 23.68 ± 0.00 | 16.85 ± 0.62 | 16.74 ± 0.62 | 1.48 ± 0.01 | 0.707 ± 0.026 | 100.00% |

- **Backend and NPU speedup**: Talker runs on 4 CPU threads (`int8mm` kernel), the codec runs on Vulkan (`Vulkan0`), and GPU + NPU offloads DAC layers to Hexagon v75 (`HTP0`). Enabling NPU lowers short-sentence RTF from `1.105` to `0.991` (faster than real time) and long-passage RTF by **9.5%** (`0.781 → 0.707`).
- **v6 runtime improvement**: Compared with VoiceBag 1.2.2 / Qwen3 runtime v5 on the same device and inputs, v6 cuts inference RTF by **11.2%** (GPU short), **9.6%** (GPU long), **14.9%** (GPU + NPU short), and **15.5%** (GPU + NPU long), with 10/10 bit-exact sample parity against v5 across all four configurations.
- **Cold start and direct synthesis**: In single-run short-sentence checks, fresh-process first cloning (reusing disk cache) takes `10.89 s` (`1.148 s` load, `4.946 s` first PCM, RTF `1.889`) on GPU and `7.87 s` (`1.067 s` load, `3.559 s` first PCM, RTF `1.498`) on GPU + NPU. Warm reference-free synthesis starts streaming in `0.320 s` / `0.307 s` with total time `4.61 s` / `3.76 s` and RTF `0.799` / `0.651` (GPU / GPU + NPU).
- **Additional checks**: Across all 44 generated clips (40 warm + 4 single-run checks), SenseVoice ASR edit distance was `0` (`100.00%` agreement), peak amplitude stayed at `0.5474` with `0` clipped samples, and skin temperature remained `31.8–43.7 °C` with Android thermal status `0`.

</details>

<details>
<summary><strong>VoxCPM 1.5 detailed benchmarks</strong></summary>

Measured on VoiceBag 1.2.4 (integration build) with VoxCPM 1.5 runtime v7 and `Q8_0` weights (`4` CPU threads, CFG `2.0`, `10` sampling steps, `seed 12345`), performing foreground whole-utterance voice cloning with the same 4.325 s Chinese reference clip and transcript, outputting 44.1 kHz mono 16-bit PCM WAV.

| Execution Path | Passage | Audio Length (s) | End-to-End Time (s) | Core Inference (s) | First PCM (s) | Inference RTF | ASR Agreement |
|---|---|---:|---:|---:|---:|---:|---:|
| GPU (`CPU + Adreno`) | Short | 4.96 ± 0.00 | 4.34 ± 0.16 | 4.27 ± 0.17 | 1.30 ± 0.03 | 0.861 ± 0.034 | 100.00% |
| GPU (`CPU + Adreno`) | Long | 24.32 ± 0.00 | 21.15 ± 0.72 | 21.03 ± 0.72 | 1.46 ± 0.02 | 0.865 ± 0.030 | 100.00% |
| GPU + NPU (`CPU + Adreno + HTP`) | Short | 4.96 ± 0.00 | 2.57 ± 0.03 | 2.50 ± 0.03 | 0.93 ± 0.01 | 0.504 ± 0.006 | 100.00% |
| GPU + NPU (`CPU + Adreno + HTP`) | Long | 25.86 ± 0.20 | 12.05 ± 0.13 | 11.93 ± 0.13 | 1.11 ± 0.02 | 0.462 ± 0.004 | 100.00% |

- **Backend and NPU speedup**: Both paths decode audio on Adreno OpenCL; enabling Hexagon HTP lowers mean per-request median LocDiT patch latency on long passages from `111.11 ms` to `42.33 ms`, cutting short-sentence RTF by **41.5%** (`0.861 → 0.504`) and long-passage RTF by **46.6%** (`0.865 → 0.462`).
- **Timing definitions**: Inference RTF divides core inference time by output audio duration. First PCM measures from the start of core inference until the decoder delivers the first audio batch (interactive streaming tap-to-play latency was not measured in this run).
- **Transcription and thermal checks**: All 40 clips reached `0` character edit distance on offline SenseVoice (`100.00%` agreement). Android thermal status remained `0` throughout, with device skin temperature at `31.7–43.4 °C` (GPU) and `24.4–37.5 °C` (GPU + NPU; after an interruption following 3 rounds, the remaining 7 rounds were completed after restart and warmup, excluding incomplete and warmup runs).
- **Reference audio edge cases**: Valid 100 ms clips are handled safely on GPU in v7 (with byte-identical full-clip outputs vs. v6), whereas ultra-short (~100 ms) or truncated WAV inputs on the HTP path can still crash the worker process; standard ~5 s reference clips are recommended.

</details>

<details>
<summary><strong>CosyVoice3-0.5B detailed benchmarks</strong></summary>

Measured on VoiceBag 1.2.6 (versionCode 18) with CosyVoice3 runtime v7 and published `0.5B Q4` weights (`seed 1986`, Top-K `25`, Top-P `0.8`, speed `1.0`), performing foreground whole-utterance voice cloning with the same 4.325 s Chinese reference clip and transcript, outputting 24 kHz mono float32 WAV.

| Execution Path | Passage | Audio Length (s) | End-to-End Time (s) | Core Inference (s) | First PCM (s) | Inference RTF | ASR Agreement |
|---|---|---:|---:|---:|---:|---:|---:|
| GPU (`CPU + Adreno OpenCL`) | Short | 4.08 ± 0.00 | 3.05 ± 0.02 | 2.98 ± 0.02 | 2.98 ± 0.02 | 0.730 ± 0.004 | 100.00% |
| GPU (`CPU + Adreno OpenCL`) | Long | 21.92 ± 0.00 | 13.50 ± 0.12 | 13.38 ± 0.13 | 7.37 ± 0.11 | 0.610 ± 0.006 | 100.00% |
| GPU + NPU (`CPU + Adreno OpenCL + HTP`) | Short | 4.08 ± 0.00 | 3.62 ± 0.03 | 3.54 ± 0.03 | 3.55 ± 0.03 | 0.868 ± 0.007 | 100.00% |
| GPU + NPU (`CPU + Adreno OpenCL + HTP`) | Long | 21.92 ± 0.00 | 14.36 ± 0.13 | 14.24 ± 0.13 | 7.58 ± 0.07 | 0.650 ± 0.006 | 100.00% |

- **Backend and HTP comparison**: The GPU path runs Flow on Adreno OpenCL (MNN) and LLM via `cosyvoice.cpp` / `ggml`, already well faster than real time (`0.730` short / `0.610` long). Offloading part of the HiFT decoder to Hexagon HTP changes mean inference RTF by **+19.0%** on short sentences and **+6.5%** on long passages, making pure GPU faster on Xiaomi 14.
- **Warmup and timing**: Initial GPU long-passage warmup took `44.27 s` to build OpenCL shape caches (excluded from formal stats; after an interruption at 10 GPU samples, the run resumed with fresh warmup). First PCM is measured from bridge request start, including warm setup.
- **Transcription, waveform, and thermals**: Across all 40 formal clips, SenseVoice total edit distance was `0 / 2120` (`100.00%` agreement), peak amplitude stayed at `0.5369` with `0` clipped samples (`≥ 1.0`), Android thermal status stayed `0`, and skin temperature remained `33.35–36.71 °C` (GPU) and `34.71–37.65 °C` (GPU + NPU).

</details>

<details>
<summary><strong>OmniVoice detailed benchmarks</strong></summary>

Measured on VoiceBag 1.2.6 (`faa7c0f`) with OmniVoice runtime v6, official `FP16` weights and clone encoders v1, and shared QNN/ORT v1 (`32` steps, speed `1.0×`, guidance `2.0`, position temperature `5.0`, `seed 42`, post-processing on, auto duration), performing Chinese zero-shot voice cloning via the local API with the same 4.325 s reference clip and transcript, outputting 24 kHz mono 16-bit PCM WAV.

| Execution Path | Passage | Audio Length (s) | Request Time (s) | Inference Time (s) | Inference RTF | ASR Agreement |
|---|---|---:|---:|---:|---:|---:|
| GPU (`CPU + QNN GPU`) | Short | 3.880 ± 0.000 | 11.334 ± 0.332 | 11.316 ± 0.331 | 2.917 ± 0.085 | 100.00% |
| GPU (`CPU + QNN GPU`) | Long | 20.000 ± 0.000 | 68.747 ± 1.070 | 68.729 ± 1.070 | 3.436 ± 0.053 | 100.00% |
| GPU + NPU (`CPU + QNN GPU + HTP`) | Short | 3.880 ± 0.000 | 3.427 ± 0.006 | 3.412 ± 0.006 | 0.879 ± 0.002 | 100.00% |
| GPU + NPU (`CPU + QNN GPU + HTP`) | Long | 20.000 ± 0.000 | 20.401 ± 0.086 | 20.386 ± 0.088 | 1.019 ± 0.004 | 100.00% |

- **NPU speedup**: Enabling Hexagon HTP accelerates short sentences by **3.32×** (`2.917 → 0.879`, faster than real time) and full single-request long passages (6 internal segments on graph `b384`) by **3.37×** (`3.436 → 1.019`, near real time).
- **Timing definitions**: Inference RTF uses the app-reported value, inference time is computed as `RTF × WAV duration`, and request time is app-reported `generationDurationMs`.
- **Transcription, waveform, and thermals**: All 40 formal clips achieved `0` SenseVoice edit distance (`100.00%` agreement) and `0` clipped samples, with Android thermal status `0` before and after every formal run (1 attempt, `htp-long-06`, reached thermal status 3 and was re-run after cooling). Pre-request battery temperature stayed below `38 °C`, and skin temperature ranged `37.6–43.7 °C` (GPU) and `33.8–45.7 °C` (GPU + NPU).

</details>

## Building from Source

Requires JDK 21, Android SDK 37 (with NDK and CMake), and Python 3.12+.

```powershell
git clone https://github.com/Renakoni/VoiceBag.git
cd VoiceBag/Android
.\gradlew.bat :app:assembleDebug
```

`:app:assembleDebug` builds the app shell, which downloads model runtimes from Releases on demand. To package a WebGPU-enabled GPT-SoVITS backend yourself, build the custom ONNX Runtime ([build script](tools/build_ort_webgpu.ps1), [patches](Android/model/gptsovits/patches)) and pass `-PvoiceboxOrtAar=<path-to-AAR>` when running `:model:gptsovits:bundleDebugBridge` or `:model:gptsovits:bundleReleaseBridge`; omitting it builds a CPU-only backend package.

## Feedback and Contributing

[Issues](https://github.com/Renakoni/VoiceBag/issues) and [pull requests](https://github.com/Renakoni/VoiceBag/pulls) are welcome. When reporting a bug, please include the app version, phone model, TTS model used, and steps to reproduce.

## Credits and License

Special thanks to the open-source projects and authors behind VoiceBag:

- Models and inference: [GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS), [Ming-3.0-tts](https://github.com/inclusionAI/Ming-3.0-tts), [Qwen3-TTS](https://github.com/QwenLM/Qwen3-TTS), [VoxCPM](https://github.com/OpenBMB/VoxCPM), [VoxCPM.cpp](https://github.com/bluryar/VoxCPM.cpp), [CosyVoice](https://github.com/FunAudioLLM/CosyVoice), [cosyvoice.cpp](https://github.com/Lourdle/cosyvoice.cpp), [OmniVoice](https://github.com/k2-fsa/OmniVoice), [ggml](https://github.com/ggml-org/ggml), [MNN](https://github.com/alibaba/MNN), [Genie-TTS](https://github.com/High-Logic/Genie-TTS), [RinStel Android](https://github.com/RinStel/Genie-TTS-Android), and [gsv.cpp](https://github.com/KakaruHayate/gsv.cpp).
- UI and component references: [Microsoft Fluent UI Android](https://github.com/microsoft/fluentui-android) and [NextVol](licenses/NextVol-Apache-2.0.txt).
- The Roxy voice in the demo video comes from [Shinowing](https://github.com/Shinowing)'s [Shinowing_AI_model](https://github.com/Shinowing/Shinowing_AI_model). Thank you for sharing it.

VoiceBag's original code and modifications are licensed under [GNU AGPL-3.0](LICENSE).

Third-party components retain their own copyrights and licenses; see [licenses](licenses), the native dependencies in [app](Android/app/src/main/cpp/third_party), [core](Android/core/src/main/cpp/third_party), and [GPT-SoVITS](Android/model/gptsovits/src/main/cpp/third_party), and the `*-licenses` assets in the app and bridge packages. Releases include the corresponding source for relevant dependencies.
