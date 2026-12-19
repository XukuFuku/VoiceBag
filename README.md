# VoiceBag 1.3.0.1 — OpenAI 兼容本地 API 修改版

本仓库基于 [Renakoni/VoiceBag](https://github.com/Renakoni/VoiceBag) `v1.3.0` 修改，为 VoiceBag 的本地 HTTP 服务增加 OpenAI 兼容的语音合成接口和请求排队能力，供 DSH Go、Readest 等软件把 VoiceBag 作为本地 TTS 后端使用。

## 修改了什么

### OpenAI 兼容接口

- `POST /v1/audio/speech`（别名 `POST /audio/speech`）：语音合成。
- `GET /v1/audio/voices`（别名 `GET /audio/voices`）：返回音色列表，当前只有 `voicebag`。
- `GET /v1/models`：返回模型列表，当前只有 `voicebag`。
- 使用 VoiceBag 当前选中的音色。
- `input` 为必填文本；`model`、`voice`、`response_format` 等字段会被接受以兼容客户端，但不切换音色；输出始终是完整 WAV，不使用流式传输。
- 可选 `language` 字段覆盖输出语言。
- 接口不需要 API Key。
- 原有 `/infer` 等接口保持不变。

### 请求排队

- 设置位置：**设置 → 本地 API → 忙时请求处理**。
- **排队等待**（默认）：忙时新请求按到达顺序排队，当前合成结束后依次处理，不返回 409。
- **立即拒绝（409）**：忙时直接返回 409。
- 同一时间仍只执行一个模型推理；排队请求最多等待 5 分钟，超过后返回 504。
- 客户端断开连接后，对应的排队请求或正在进行的推理会被取消。
- 不支持真正的并行推理：模型后端为单实例、单推理 runtime。

## 怎么用

### 安装 APK

- 下载：[GitHub Releases](https://github.com/XukuFuku/VoiceBag/releases/latest)
- 文件：`VoiceBag-1.3.0.1-arm64-openai.apk`
- 版本：`1.3.0.1`（`versionCode 20`）
- 要求：Android 11+，`arm64-v8a`
- APK SHA-256：`A91F096BEB4D990E8C4C6F78B4817CC3C33D0B7FB854EC3F37D368699E794818`
- APK 签名证书 SHA-256：`1c32da559abebd780827002ef9a50f1df82544dd5e2a8ce0b45019f40c05ee33`

如果手机上装的是上一版自签名 APK，可直接覆盖安装，数据会保留。如果装的是官方签名版或其他签名版，需要先卸载旧版；卸载会清除应用内的模型和音色。

模型运行库和权重不包含在 APK 中，仍需在 VoiceBag 应用内下载。

### 启用本地接口

1. 在 VoiceBag 里下载模型并选中要用的音色。
2. 打开 **设置 → 本地 API**，默认端口为 `16580`。
3. 在 **忙时请求处理** 中选择 **排队等待**（默认）。

### 调用示例

```bash
curl -X POST "http://127.0.0.1:16580/v1/audio/speech" \
  -H "Content-Type: application/json" \
  -d '{"model":"tts-1","input":"你好，这是 VoiceBag。","voice":"alloy","response_format":"wav"}' \
  --output speech.wav

curl "http://127.0.0.1:16580/v1/audio/voices"
```

电脑端访问手机上的服务时先执行：

```powershell
adb forward tcp:16580 tcp:16580
```

### Readest

在自定义 TTS 中添加服务：

- Base URL：`http://127.0.0.1:16580/v1`
- 模型：任意，例如 `tts-1`
- API Key：留空
- 格式：WAV

### DSH Go

在 DSH Go 中选择 OpenAI 兼容的声音服务：

- Base URL：`http://127.0.0.1:16580/v1`
- 模型：`voicebag`
- 音色：`voicebag`

DSH Go 2.1.0 对单句外部 TTS 请求有 20 秒超时；如果排队时间加合成时间超过 20 秒，DSH Go 可能改用自己的系统语音。

## 许可证

本仓库基于 Renakoni/VoiceBag，按 GNU Affero General Public License v3.0（AGPL-3.0）授权；许可证和第三方声明见 `LICENSE`、`NOTICE` 与 `licenses/`。
