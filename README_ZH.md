<p align="center">
  <img src=".github/assets/voicebag.svg" width="112" height="112" alt="VoiceBag 应用图标">
</p>

<h1 align="center">VoiceBag</h1>

<p align="center">
  <strong>Android 本地多模型语音工作站</strong><br>
  无需云端与显卡，在手机上离线运行开源语音合成与音色克隆模型
</p>

<p align="center">
  <strong>中文</strong> · <a href="README_JA.md">日本語</a> · <a href="README.md">English</a>
</p>

<p align="center">
  <a href="https://github.com/Renakoni/VoiceBag/releases/latest"><img src="https://img.shields.io/github/v/release/Renakoni/VoiceBag?style=flat-square&amp;label=release&amp;color=9A4930" alt="最新版本"></a>
  <img src="https://img.shields.io/badge/Android-11%2B-59665A?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android 11 及以上">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-655D57?style=flat-square" alt="ARM64">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-AGPL--3.0-6E665F?style=flat-square" alt="AGPL-3.0 许可"></a>
  <br>
  <img src="https://img.shields.io/badge/Runtime-ONNX%20Runtime%20%C2%B7%20ggml%20%C2%B7%20MNN-4B6478?style=flat-square&amp;logo=onnx&amp;logoColor=white" alt="ONNX Runtime、ggml 与 MNN">
  <img src="https://img.shields.io/badge/GPU-WebGPU%20%C2%B7%20Vulkan%20%C2%B7%20OpenCL-4D6D73?style=flat-square&amp;logo=webgpu&amp;logoColor=white" alt="WebGPU、Vulkan 与 OpenCL">
  <img src="https://img.shields.io/badge/NPU-Qualcomm%20QNN%20%C2%B7%20Hexagon-5C5675?style=flat-square&amp;logo=qualcomm&amp;logoColor=white" alt="Qualcomm QNN 与 Hexagon">
</p>

<p align="center">
  <a href="https://github.com/Renakoni/VoiceBag/releases/latest"><strong>下载 APK</strong></a>
  · <a href="https://cnb.cool/Renakoni/VoiceBag">CNB 镜像</a>
  · <a href="#支持模型与计划">支持模型</a>
  · <a href="#快速上手">快速上手</a>
  · <a href="#性能与质量">性能与质量</a>
  · <a href="#从源码构建">从源码构建</a>
  · <a href="https://github.com/Renakoni/VoiceBag/issues">反馈问题</a>
</p>

VoiceBag 将多个主流开源语音模型集成到一个 Android 本地应用中，离线提供音色克隆、声音表现控制、流式播放与本地 HTTP 接口。提供约 5 秒参考录音与对应原文，即可在手机上克隆音色。

> [!NOTE]
> 本项目对高通骁龙平台做了专门优化，使用骁龙平台以获得更完整的优化体验；至于联发科天玑，我祝他一切顺利——单纯是因为作者没钱买天玑手机，没法做针对性优化。

<p align="center">
  <img src=".github/assets/screenshots/zh/create.webp" width="195" alt="声音创作页">
  <img src=".github/assets/screenshots/zh/models.webp" width="195" alt="模型页">
  <img src=".github/assets/screenshots/zh/voices.webp" width="195" alt="我的音色页">
  <img src=".github/assets/screenshots/zh/community.webp" width="195" alt="社区音色页">
  <br>
  <sub>声音创作 · 模型 · 我的音色 · 社区音色</sub>
</p>

## 支持模型与计划

VoiceBag 采用插件化后端架构，各模型的运行库与资源包均在软件内按需独立下载和卸载，共享同一套音色库、音频输出、QQ 语音发送与本地 HTTP 接口。

| 模型 | 状态 | 说明 |
|---|---|---|
| [GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS) | ✅ 已支持 | 支持 V2 Pro、V2 Pro Plus、V4 与 V5 Turbo，支持跨语种克隆、社区音色浏览与在手机上直接导入转换 `.ckpt` / `.pth` 权重 |
| [Ming-TTS 0.5B](https://github.com/inclusionAI/Ming-3.0-tts) | ✅ 已支持 | 内置 93 个官方音色，支持单音频克隆、情感与方言控制、朗读指令及流式播放 |
| [Qwen3-TTS-0.6B](https://github.com/QwenLM/Qwen3-TTS) | ✅ 已支持 | 官方 `0.6B-Base` Q4_K_M 权重，支持 10 种语言、零样本克隆与直接朗读、流式播放，以及在手机上直接导入转换 `.safetensors` 权重 |
| [VoxCPM 1.5](https://github.com/OpenBMB/VoxCPM) | ✅ 已支持 | 官方 `Q8_0` 权重，支持中英双语、零样本克隆与默认音色、44.1 kHz 高保真输出、流式播放及 CFG / 采样步数控制 |
| [CosyVoice3-0.5B-2512](https://github.com/FunAudioLLM/CosyVoice) | ✅ 已支持 | 官方 `0.5B` Q4 权重，支持 9 种语言、零样本克隆与官方音色、朗读指令及流式播放 |
| [OmniVoice](https://github.com/k2-fsa/OmniVoice) | ✅ 已支持 | 官方 `FP16` 权重，支持 9 种语言、零样本克隆、音色属性 / 口音 / 方言指令，以及语速与时长控制 |
| [IndexTTS-2.5](https://github.com/index-tts/index-tts) | 🗺️ 计划接入 | 适配规划中 |
| [Fish Audio S1-mini](https://github.com/fishaudio/fish-speech) | 🗺️ 计划接入 | 适配规划中 |

## 核心特性

- **多模型按需扩展**：应用本体与推理后端分离，各模型运行库和资源包在软件内按需下载与卸载，并可在 **设置 → 存储管理** 清理占用，避免安装包体积膨胀。
- **全离线与硬件加速**：模型就绪后全程本地推理，无需云端服务与桌面显卡。支持 WebGPU、Vulkan、OpenCL 与 QNN GPU 加速，兼容的高通骁龙机型可进一步启用 Qualcomm QNN 或 Hexagon HTP 异构加速。
- **官方音色、克隆与本地权重**：支持直接选用官方音色、一键导入社区角色，或使用短参考录音进行零样本与跨语种克隆；按模型支持情感、方言、朗读指令与流式播放，并可在手机本地导入转换 `.ckpt`、`.pth` 与 `.safetensors` 权重。
- **原生 QQ 语音条发送**：生成后可直接发送为 QQ 聊天中的原生可播放语音消息，而非普通音频附件。[查看 QQ 发送演示](https://github.com/Renakoni/VoiceBag/blob/main/.github/assets/demo-qq.mp4)
- **本地 HTTP 服务**：内置轻量 `127.0.0.1` 接口，方便「阅读」等听书软件、Tasker 或其他客户端调度合成，电脑端也可经 ADB 端口转发调用。

### OpenAI 兼容本地接口

在 **设置 → 本地 API** 中启用服务后，VoiceBag 会在同一个本地端口提供 OpenAI 兼容的语音接口。接口使用应用内当前选中的音色，无需 API Key；默认端口为 `16580`，可在 **设置 → 本地 API** 中修改。

```bash
# 手机本机调用；电脑端先执行 adb forward tcp:16580 tcp:16580
curl -X POST "http://127.0.0.1:16580/v1/audio/speech" \
  -H "Content-Type: application/json" \
  -d '{"model":"tts-1","input":"你好，这是 VoiceBag。","voice":"alloy","response_format":"wav"}' \
  --output speech.wav

curl "http://127.0.0.1:16580/v1/audio/voices"
```

兼容路由为 `POST /v1/audio/speech`、`GET /v1/audio/voices` 和 `GET /v1/models`，同时提供 `/audio/speech`、`/audio/voices` 别名。传入的 `input` 会作为一次请求完整合成并返回 WAV 文件，不使用流式传输。`model` 和 `voice` 字段会被接受以兼容客户端，但实际使用 VoiceBag 当前选中的音色；`response_format` 会被接受，输出始终为 WAV；可选 `language` 字段会覆盖应用的输出语言。VoiceBag 每次仍只运行一个模型推理。默认情况下，合成进行中到达的请求会按先来先到排队等待，而不是立即返回 409；可在 **设置 → 本地 API → 忙时请求处理** 中选择“排队等待”或“立即拒绝（409）”。客户端断开后，排队中的请求会被取消。由于已安装的模型后端为单实例，没有提供并行推理模式。

## 演示

https://github.com/user-attachments/assets/67a03ecb-e05f-4551-a5f9-5caa80f1a1ae

<sub>▶ 33 秒有声演示。视频里的 Roxy 语音均由小米 14 上的 VoiceBag 本地生成。</sub>

## 快速上手

从 [GitHub Releases](https://github.com/Renakoni/VoiceBag/releases/latest) 或 [CNB 镜像](https://cnb.cool/Renakoni/VoiceBag/-/releases) 下载 **VoiceBag 1.2.5**，需要 Android 11 及以上 ARM64 设备。VoxCPM 1.5、CosyVoice3-0.5B 与 OmniVoice 需要 Android 12 及以上，其中 OmniVoice 需高通骁龙 QNN GPU。

CosyVoice3-0.5B、OmniVoice 以及应用内指南、存储管理与 CNB 镜像源目前包含在 [1.3.0 预发布版](https://github.com/Renakoni/VoiceBag/releases/tag/v1.3.0) 中。

> [!WARNING]
> 1.2.0 及以上版本不支持从 1.2.0 之前的旧版本覆盖安装。如仍在使用 1.2.0 之前的旧版，请先卸载再安装。从 1.2.0–1.2.5 升级时，请在浏览器下载新版 APK 后覆盖安装，以保留本地模型和音色。

### 首次语音合成

下面以 **Qwen3-TTS-0.6B** 为例完成首次语音合成。该模型支持 Android 11 及以上系统与 10 种语言，无需准备参考录音即可直接发声。

1. 安装并打开 **VoiceBag**，切换到底部 **模型** 页，展开 **Qwen3-TTS-0.6B**，安装推理桥接与 **音频编解码器**。
2. 切换到底部 **音色** 页，在 **官方音色** 列表中下载 **Qwen3-TTS-0.6B**，下载完成后点击选中。
3. 切换到底部 **创作** 页，按需选择输出语言，输入文本或点击 **示例**，选择 **整段** 或 **流式**，点击 **生成语音**。
4. 音频出现在 **最近生成** 后点击播放即可试听，并支持保存、分享或发送为 QQ 语音。

各模型的上手步骤、参考音频规则与参数说明都在应用内提供：在 **模型** 页点击卡片上的书本图标可看 **模型说明**，在 **创作 → 高级设置** 点击问号图标可看 **参数说明**。

### 其他用法

- **用参考音频克隆音色**：在 **模型** 页安装目标模型所需组件，点击 **音色** 页的 **克隆音色**，选定模型、填写名称并添加 3 到 10 秒人声录音与原文，保存后即可在 **创作** 页使用。不同模型的输入要求见对应 **模型说明**。
- **导入本地训练权重**：支持 **GPT-SoVITS** 与 **Qwen3-TTS-0.6B**。点击 **音色** 页的 **导入音色**，选定模型家族后按提示导入 `.ckpt` / `.pth` 或 `config.json` / `.safetensors`，在本地完成转换即可使用。
- **一键导入社区音色**：在 **模型** 页安装 GPT-SoVITS 推理桥接与 **V 2/4/5 通用资源** 后，点击 **音色** 页右上角商店图标进入 **社区音色**，即可筛选并一键导入。

### 中国大陆下载

中国大陆用户可直接从 [CNB Releases](https://cnb.cool/Renakoni/VoiceBag/-/releases) 下载安装包，应用内模型与音色资源均已接入国内镜像，直连即可。

<details>
<summary><strong>发 QQ 语音条前的一次性设置</strong></summary>

1. 在系统「开发者选项」里打开「无线调试」。
2. 在 VoiceBag 的 **发送 QQ 语音** 页点击 **连接**，按提示输入系统给出的六位配对码并点击 **配对并连接**。配对一次即可。
3. 之后点击 **选择联系人并发送**，在 QQ 里打开目标会话，VoiceBag 会自动完成录制占位、替换和发送。过程中请不要操作 QQ。

单条语音需短于 60 秒。

</details>

## 性能与质量

手机端基准均在 **小米 14（骁龙 8 Gen 3，16 GB RAM）** 上实测。测试沿用同一套中文短句（约 3.5–5 秒）与长段（约 19–26 秒）文本，使用官方权重或固定预设与随机种子；模型加载与缓存就绪后，在常温无热降频状态下，每种配置与文本长度各重复生成 **10 次**，取均值与标准差。

| 模型 | 执行路径 | 短句 RTF | 长段 RTF | ASR 转写一致率 |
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

- **RTF**：推理耗时 ÷ 音频时长，小于 `1.0` 表示生成快于播放。
- **ASR 转写一致率**：使用离线 SenseVoice 识别生成音频，去除标点后按 `（1 − 字符编辑距离 ÷ 原文字数）× 100%` 计算。列出两组百分比的条目依次为短句与长段结果。
- **执行路径**：GPU 路径由 CPU 与 WebGPU（GPT-SoVITS / Ming-TTS）、CPU 与 Vulkan（Qwen3-TTS）、CPU 与 OpenCL（VoxCPM 1.5 / CosyVoice3-0.5B）或 CPU 与 QNN GPU（OmniVoice）协同运算；GPU + NPU 路径进一步接入 Qualcomm QNN 或 Hexagon HTP 进行异构加速。

<details>
<summary><strong>GPT-SoVITS 详细基准</strong></summary>

#### 1. 手机端与 PC 端推理耗时

对照项运行[官方仓库](https://github.com/RVC-Boss/GPT-SoVITS)的 CUDA 实现，测试机配置为 RTX 3070 Ti Laptop 8 GB 显存、16 GB RAM。短句约 4 秒，长段约 22 秒，使用官方权重与同一份中文参考录音。

| 模型 | 实现 / 设备 | 短句耗时（秒） | 短句 RTF | 长段耗时（秒） | 长段 RTF |
|---|---|---:|---:|---:|---:|
| V2 Pro Plus | GPT-SoVITS · RTX 3070 Ti Laptop | 1.380 ± 0.382 | 0.341 ± 0.089 | 6.153 ± 0.301 | 0.265 ± 0.007 |
| V2 Pro Plus | VoiceBag · GPU | 2.587 ± 0.182 | 0.614 ± 0.043 | 12.637 ± 0.453 | 0.556 ± 0.005 |
| V2 Pro Plus | VoiceBag · GPU + NPU | 2.618 ± 0.927 | 0.627 ± 0.286 | 11.955 ± 0.608 | 0.511 ± 0.007 |
| V4（4 步） | VoiceBag · GPU | 7.767 ± 0.253 | 1.992 ± 0.058 | 41.348 ± 2.913 | 1.822 ± 0.050 |
| V4（4 步） | VoiceBag · GPU + NPU | 5.197 ± 0.284 | 1.267 ± 0.046 | 20.700 ± 1.141 | 0.927 ± 0.018 |
| V5 Turbo | GPT-SoVITS · RTX 3070 Ti Laptop | 1.680 ± 0.326 | 0.416 ± 0.086 | 6.217 ± 0.566 | 0.278 ± 0.021 |
| V5 Turbo | VoiceBag · GPU | 8.173 ± 0.429 | 2.038 ± 0.102 | 40.676 ± 2.589 | 1.816 ± 0.043 |
| V5 Turbo | VoiceBag · GPU + NPU | 5.367 ± 0.301 | 1.313 ± 0.074 | 21.479 ± 0.867 | 0.954 ± 0.021 |

#### 2. 波形相对误差与转写一致率

固定输入和噪声，对比手机 GPU + NPU 与官方 PyTorch FP32 的声学输出；另用 SenseVoice 核对性能测试中的全部生成音频。

| 模型 | RMS 短句 | RMS 长段 | 一致率 · 官方 CUDA | 一致率 · 手机 GPU | 一致率 · 手机 GPU + NPU |
|---|---:|---:|---:|---:|---:|
| V2 Pro Plus | 0.2323% | 0.2351% | 99.06% | 99.34% | 99.72% |
| V4（4 步） | — | — | — | 100.00% / 100.00% | 100.00% / 99.21% |
| V5 Turbo | 1.4489% | 0.6537% | 99.25% | 99.72% | 99.62% |

- **V4（4 步）说明**：在 VoiceBag 1.2.4 与 GPT-SoVITS 运行库 v10（定制 ONNX Runtime）下使用官方 V4 权重实测，输出 48 kHz 单声道 16-bit PCM WAV（GPU / GPU + NPU 音频时长：短句 `3.904 ± 0.222` 秒 / `4.104 ± 0.222` 秒，长段 `22.676 ± 1.115` 秒 / `22.320 ± 0.873` 秒）。GPU + NPU 路径每个声学块执行 3 次 Hexagon HTP 与 1 次 WebGPU，短句 RTF 降低 **36.4%**（`1.992 → 1.267`），长段 RTF 降低 **49.1%**（`1.822 → 0.927`，快于实时播放）。全部 40 份正式音频满幅削波点为 `0`，请求起始机身温度 `32.9–44.0 °C`（峰值 `44.6 °C`），Android 热状态全程为 `0`。
- **RMS 相对误差**：`RMS(手机波形 − 官方波形) ÷ RMS(官方波形) × 100%`，越低表示计算结果越接近官方 FP32。
- 架构分析与异构调度方案详见[实现方案与优化](docs/METHODS.md)。

</details>

<details>
<summary><strong>Ming-TTS 0.5B 详细基准</strong></summary>

重复测试选用官方预设「灵小柔」，输出规格为 44.1 kHz 单声道 16-bit PCM WAV。

| 执行路径 | 文本 | 音频时长（秒） | 请求总耗时（秒） | 推理 RTF | 转写一致率 |
|---|---|---:|---:|---:|---:|
| GPU | 短句 | 3.57 ± 0.11 | 11.88 ± 0.50 | 1.821 ± 0.068 | 100.00% |
| GPU | 长段 | 19.19 ± 0.40 | 25.70 ± 1.03 | 1.055 ± 0.044 | 100.00% |
| GPU + NPU | 短句 | 3.59 ± 0.11 | 11.20 ± 0.42 | 1.599 ± 0.031 | 100.00% |
| GPU + NPU | 长段 | 19.17 ± 0.30 | 16.42 ± 0.52 | 0.574 ± 0.009 | 99.89% |

- **加速收益**：启用 NPU 加速声学生成后，长段平均 RTF 降低 **45.5%**，请求总耗时从 25.70 秒降至 16.42 秒。
- **统计口径**：推理 RTF 为核心推理耗时除以输出 WAV 时长；请求总耗时另计入应用准备、会话加载与 WAV 写入，长段中约占 5.4 秒。
- **冷启动与缓存**：冷短句在 GPU 路径下请求耗时 12.87 秒；NPU 首次建图耗时 17.53 秒并生成约 205 MB 的 QNN 缓存，后续同输入复用缓存降至 11.39 秒。
- **附加测试**：测试生成的所有 WAV 均可正常解码且无削波失真；NPU 路径下的中文克隆与英文预设抽检转写一致率均为 100.00%。

</details>

<details>
<summary><strong>Qwen3-TTS-0.6B 详细基准</strong></summary>

使用 VoiceBag 1.2.3 正式版、正式千问 v6 桥接与官方 `Qwen3-TTS-0.6B-Base Q4_K_M` 权重，在前台亮屏状态下使用同一份 4.325 秒中文参考录音进行 ICL 音色克隆（`seed 42`，启用采样），输出 24 kHz 单声道 float32 WAV。

| 执行路径 | 文本 | 音频时长（秒） | 请求总耗时（秒） | 核心推理耗时（秒） | 首段 PCM（秒） | 推理 RTF | 转写一致率 |
|---|---|---:|---:|---:|---:|---:|---:|
| GPU | 短句 | 4.48 ± 0.00 | 5.03 ± 0.03 | 4.95 ± 0.03 | 1.50 ± 0.01 | 1.105 ± 0.006 | 100.00% |
| GPU | 长段 | 22.00 ± 0.00 | 17.31 ± 0.17 | 17.19 ± 0.18 | 1.50 ± 0.01 | 0.781 ± 0.008 | 100.00% |
| GPU + NPU | 短句 | 4.24 ± 0.00 | 4.26 ± 0.07 | 4.20 ± 0.07 | 1.48 ± 0.01 | 0.991 ± 0.017 | 100.00% |
| GPU + NPU | 长段 | 23.68 ± 0.00 | 16.85 ± 0.62 | 16.74 ± 0.62 | 1.48 ± 0.01 | 0.707 ± 0.026 | 100.00% |

- **后端与 NPU 收益**：Talker 运行于 4 个 CPU 线程（`int8mm` 内核），codec 使用 Vulkan（`Vulkan0`），GPU + NPU 路径进一步将 DAC 卸载至 Hexagon v75（`HTP0`）。启用 NPU 后，短句推理 RTF 由 `1.105` 降至 `0.991`（快于实时播放），长段 RTF 降低 **9.5%**（`0.781 → 0.707`）。
- **v6 桥接对比 1.2.2 / v5**：同机同输入下，v6 使推理 RTF 分别降低 **11.2%**（GPU 短句）、**9.6%**（GPU 长段）、**14.9%**（GPU + NPU 短句）与 **15.5%**（GPU + NPU 长段），四组测试 10/10 与 v5 逐采样完全一致。
- **首次克隆与直接朗读**：单次短句抽检中，新进程首次克隆（复用磁盘缓存）在 GPU / GPU + NPU 路径下总耗时分别为 `10.89` 秒 / `7.87` 秒（加载 `1.148` 秒 / `1.067` 秒，首段 PCM `4.946` 秒 / `3.559` 秒，RTF `1.889` / `1.498`）；热态无参考直接朗读首段 PCM 仅 `0.320` 秒 / `0.307` 秒，总耗时 `4.61` 秒 / `3.76` 秒，RTF `0.799` / `0.651`。
- **附加校验**：全部 44 个生成 WAV（40 次热态克隆 + 4 次单次测试）SenseVoice 转写编辑距离均为 `0`（一致率 `100.00%`），最大峰值 `0.5474` 且满幅削波点为 `0`，测试期间皮温 `31.8–43.7 °C`，系统热状态始终为 `0`。

</details>

<details>
<summary><strong>VoxCPM 1.5 详细基准</strong></summary>

使用 VoiceBag 1.2.4 集成测试版、VoxCPM 1.5 v7 桥接与官方 `Q8_0` 权重（4 个 CPU 线程、CFG `2.0`、`10` 采样步、种子 `12345`），在前台整句合成模式下使用同一份 4.325 秒中文参考录音及原文克隆音色，输出 44.1 kHz 单声道 16-bit PCM WAV。

| 执行路径 | 文本 | 音频时长（秒） | 请求总耗时（秒） | 核心推理耗时（秒） | 首批 PCM（秒） | 推理 RTF | 转写一致率 |
|---|---|---:|---:|---:|---:|---:|---:|
| GPU（`CPU + Adreno`） | 短句 | 4.96 ± 0.00 | 4.34 ± 0.16 | 4.27 ± 0.17 | 1.30 ± 0.03 | 0.861 ± 0.034 | 100.00% |
| GPU（`CPU + Adreno`） | 长段 | 24.32 ± 0.00 | 21.15 ± 0.72 | 21.03 ± 0.72 | 1.46 ± 0.02 | 0.865 ± 0.030 | 100.00% |
| GPU + NPU（`CPU + Adreno + HTP`） | 短句 | 4.96 ± 0.00 | 2.57 ± 0.03 | 2.50 ± 0.03 | 0.93 ± 0.01 | 0.504 ± 0.006 | 100.00% |
| GPU + NPU（`CPU + Adreno + HTP`） | 长段 | 25.86 ± 0.20 | 12.05 ± 0.13 | 11.93 ± 0.13 | 1.11 ± 0.02 | 0.462 ± 0.004 | 100.00% |

- **后端与 NPU 收益**：两条路径均通过 Adreno OpenCL 解码音频；启用 Hexagon HTP 后，长段 LocDiT 单次请求 patch 耗时中位数均值由 `111.11 ms` 降至 `42.33 ms`，短句平均 RTF 降低 **41.5%**（`0.861 → 0.504`），长段平均 RTF 降低 **46.6%**（`0.865 → 0.462`）。
- **统计口径**：推理 RTF 为核心推理耗时除以实际生成音频时长；首批 PCM 从核心推理开始计时至解码器交付第一批音频为止（本次未测交互式流式点击到播放的延迟）。
- **转写与温控**：全部 40 条生成音频的离线 SenseVoice 转写字符编辑距离均为 `0`（一致率 `100.00%`）。测试期间 Android 热状态始终为 `0`，机身温度为 `31.7–43.4 °C`（GPU）与 `24.4–37.5 °C`（GPU + NPU；该组完成 3 轮后中断，重启并预热后补完其余 7 轮，未完成请求与预热均未计入统计）。
- **参考录音边界说明**：v7 在 GPU 路径下可正常处理 100 ms 有效短录音（完整录音输出与 v6 逐字节一致），但 HTP 路径在遇到约 100 ms 超短录音或截断 WAV 时仍可能触发工作进程异常退出，建议使用常规约 5 秒的完整参考录音。

</details>

<details>
<summary><strong>CosyVoice3-0.5B 详细基准</strong></summary>

使用 VoiceBag 1.2.6（版本号 18）、CosyVoice3 v7 桥接与发布的 `0.5B Q4` 权重（种子 `1986`、Top-K `25`、Top-P `0.8`、语速 `1.0`），在前台亮屏预热后使用同一份 4.325 秒中文参考录音与原文做整句音色克隆，输出 24 kHz 单声道 float32 WAV。

| 执行路径 | 文本 | 音频时长（秒） | 请求总耗时（秒） | 核心推理耗时（秒） | 首批 PCM（秒） | 推理 RTF | 转写一致率 |
|---|---|---:|---:|---:|---:|---:|---:|
| GPU（`CPU + Adreno OpenCL`） | 短句 | 4.08 ± 0.00 | 3.05 ± 0.02 | 2.98 ± 0.02 | 2.98 ± 0.02 | 0.730 ± 0.004 | 100.00% |
| GPU（`CPU + Adreno OpenCL`） | 长段 | 21.92 ± 0.00 | 13.50 ± 0.12 | 13.38 ± 0.13 | 7.37 ± 0.11 | 0.610 ± 0.006 | 100.00% |
| GPU + NPU（`CPU + Adreno OpenCL + HTP`） | 短句 | 4.08 ± 0.00 | 3.62 ± 0.03 | 3.54 ± 0.03 | 3.55 ± 0.03 | 0.868 ± 0.007 | 100.00% |
| GPU + NPU（`CPU + Adreno OpenCL + HTP`） | 长段 | 21.92 ± 0.00 | 14.36 ± 0.13 | 14.24 ± 0.13 | 7.58 ± 0.07 | 0.650 ± 0.006 | 100.00% |

- **后端与 HTP 对比**：GPU 路径由 Adreno OpenCL（MNN）执行 Flow、`cosyvoice.cpp` / `ggml` 执行 LLM，已大幅快于实时播放（短句 `0.730` / 长段 `0.610`）。将部分 HiFT 解码卸载至 Hexagon HTP 后，短句与长段平均推理 RTF 分别变化 **+19.0%** 与 **+6.5%**，在小米 14 上纯 GPU 路径更快。
- **预热与计时**：首次 GPU 长段预热耗时 `44.27` 秒以建立 OpenCL 输入形状缓存（未计入正式统计；GPU 组完成 10 条后中断并重新预热补测）。首批 PCM 从桥接开始处理请求计时，包含热态准备时间。
- **转写、波形与温控**：全部 40 条正式样本离线 SenseVoice 合计字符编辑距离 `0 / 2120`（一致率 `100.00%`），最大绝对振幅 `0.5369`，满幅削波点为 `0`；Android 热状态全程为 `0`，机身温度为 `33.35–36.71 °C`（GPU）与 `34.71–37.65 °C`（GPU + NPU）。

</details>

<details>
<summary><strong>OmniVoice 详细基准</strong></summary>

使用 VoiceBag 1.2.6（`faa7c0f`）、OmniVoice v6 桥接、官方 `FP16` 权重及克隆编码器 v1、公共 QNN/ORT v1（`32` 步、语速 `1.0×`、引导系数 `2.0`、位置温度 `5.0`、种子 `42`、开启后处理、自动时长），经本地 API 使用同一份 4.325 秒中文参考录音与原文进行零样本克隆，输出 24 kHz 单声道 16-bit PCM WAV。

| 执行路径 | 文本 | 音频时长（秒） | 请求耗时（秒） | 推理耗时（秒） | 推理 RTF | 转写一致率 |
|---|---|---:|---:|---:|---:|---:|
| GPU（`CPU + QNN GPU`） | 短句 | 3.880 ± 0.000 | 11.334 ± 0.332 | 11.316 ± 0.331 | 2.917 ± 0.085 | 100.00% |
| GPU（`CPU + QNN GPU`） | 长段 | 20.000 ± 0.000 | 68.747 ± 1.070 | 68.729 ± 1.070 | 3.436 ± 0.053 | 100.00% |
| GPU + NPU（`CPU + QNN GPU + HTP`） | 短句 | 3.880 ± 0.000 | 3.427 ± 0.006 | 3.412 ± 0.006 | 0.879 ± 0.002 | 100.00% |
| GPU + NPU（`CPU + QNN GPU + HTP`） | 长段 | 20.000 ± 0.000 | 20.401 ± 0.086 | 20.386 ± 0.088 | 1.019 ± 0.004 | 100.00% |

- **NPU 加速收益**：启用 Hexagon HTP 后，短句推理加速 **3.32 倍**（`2.917 → 0.879`，快于实时播放），单次请求完整长段（`b384` 图、内部 6 分段）加速 **3.37 倍**（`3.436 → 1.019`，接近实时）。
- **统计口径**：推理 RTF 取应用上报值，推理耗时按 `RTF × 实际 WAV 时长` 计算，请求耗时取应用上报的 `generationDurationMs`。
- **转写、波形与温控**：全部 40 条正式样本离线 SenseVoice 编辑距离均为 `0`（一致率 `100.00%`），削波点为 `0`；请求前后 Android 热状态均为 `0`（`htp-long-06` 曾触发热状态 3，已排除并在冷却后补测）。起始电池温度低于 `38 °C`，机身温度范围为 `37.6–43.7 °C`（GPU）与 `33.8–45.7 °C`（GPU + NPU）。

</details>

## 从源码构建

需要 JDK 21、Android SDK 37（含 NDK、CMake）和 Python 3.12+。

```powershell
git clone https://github.com/Renakoni/VoiceBag.git
cd VoiceBag/Android
.\gradlew.bat :app:assembleDebug
```

`:app:assembleDebug` 构建应用本体，各模型的推理后端按需在软件内从 Release 下载。如需自行打包带 WebGPU 加速的 GPT-SoVITS 后端，请先构建定制 ONNX Runtime（[构建脚本](tools/build_ort_webgpu.ps1)、[补丁](Android/model/gptsovits/patches)），并在执行 `:model:gptsovits:bundleDebugBridge` 或 `:model:gptsovits:bundleReleaseBridge` 时通过 `-PvoiceboxOrtAar=<AAR路径>` 传入；不传该参数时默认打包 CPU 推理版本。

## 问题反馈

欢迎提交 [Issue](https://github.com/Renakoni/VoiceBag/issues) 或 [Pull Request](https://github.com/Renakoni/VoiceBag/pulls)。反馈问题请附应用版本、手机型号、使用的模型与复现步骤。

## 致谢与许可

感谢以下开源项目与作者：

- 模型与推理生态：[GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS)、[Ming-3.0-tts](https://github.com/inclusionAI/Ming-3.0-tts)、[Qwen3-TTS](https://github.com/QwenLM/Qwen3-TTS)、[VoxCPM](https://github.com/OpenBMB/VoxCPM)、[VoxCPM.cpp](https://github.com/bluryar/VoxCPM.cpp)、[CosyVoice](https://github.com/FunAudioLLM/CosyVoice)、[cosyvoice.cpp](https://github.com/Lourdle/cosyvoice.cpp)、[OmniVoice](https://github.com/k2-fsa/OmniVoice)、[ggml](https://github.com/ggml-org/ggml)、[MNN](https://github.com/alibaba/MNN)、[Genie-TTS](https://github.com/High-Logic/Genie-TTS)、[RinStel Android](https://github.com/RinStel/Genie-TTS-Android) 与 [gsv.cpp](https://github.com/KakaruHayate/gsv.cpp)。
- 界面与组件参考：[Microsoft Fluent UI Android](https://github.com/microsoft/fluentui-android) 与 [NextVol](licenses/NextVol-Apache-2.0.txt)。
- 演示视频中的洛琪希（Roxy）音色来自 [Shinowing](https://github.com/Shinowing) 的 [Shinowing_AI_model](https://github.com/Shinowing/Shinowing_AI_model)，感谢作者分享模型。

VoiceBag 的原创代码与修改采用 [GNU AGPL-3.0](LICENSE) 许可。

第三方组件保留各自的版权与许可证，见 [licenses](licenses)、[应用](Android/app/src/main/cpp/third_party)、[公共音频](Android/core/src/main/cpp/third_party)、[GPT-SoVITS](Android/model/gptsovits/src/main/cpp/third_party) 的原生依赖目录，以及应用和桥接包中的 `*-licenses` 资产。Release 附带相关依赖的对应源码。
