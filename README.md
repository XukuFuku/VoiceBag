# VoiceBag 1.3.0.1 — OpenAI 兼容本地 API 修改版

本仓库基于 [Renakoni/VoiceBag](https://github.com/Renakoni/VoiceBag) `v1.3.0`（提交 `643d128`）修改，不是上游官方版本。

原仓库面向普通用户的说明、发布说明、演示资源和开发文档已移除，本 README 只说明本修改版做了什么、如何使用，以及如何构建。

## 下载

- APK 发布页：[GitHub Releases](https://github.com/XukuFuku/VoiceBag/releases/latest)
- 当前版本：`1.3.0.1`（`versionCode 20`）
- 架构：`arm64-v8a`，最低 Android 11
- APK：`VoiceBag-1.3.0.1-arm64-openai.apk`
- APK SHA-256：`A91F096BEB4D990E8C4C6F78B4817CC3C33D0B7FB854EC3F37D368699E794818`
- 签名证书 SHA-256：`1c32da559abebd780827002ef9a50f1df82544dd5e2a8ce0b45019f40c05ee33`（与上一版自签名 APK 相同）

APK 是应用本体。模型运行库、模型权重和音色仍按 VoiceBag 原有机制在应用内下载。

## 修改内容

### 1. 新增 OpenAI 兼容本地 API

新增路由：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/v1/audio/speech` | 语音合成，`/audio/speech` 为别名 |
| `GET` | `/v1/audio/voices` | 返回音色列表，`/audio/voices` 为别名 |
| `GET` | `/v1/models` | 返回模型列表 |

请求行为：

- 使用 VoiceBag 当前选中的音色。
- 接受 OpenAI 风格的 `input`、`model`、`voice`、`response_format` 等字段。
- `input` 必填；`model`、`voice` 仅接受，不切换 VoiceBag 音色。
- 可选 `language` 字段覆盖应用的输出语言。
- 非流式：一次请求合成整段文字，返回完整 WAV；`response_format` 会被接受，但输出始终是 WAV。
- 本地接口不需要 API Key。
- OpenAI 兼容路由的错误采用 `{"error":{"message":...,"type":...,"param":...,"code":...}}` 格式。
- 原有 `/infer`、`/status`、`/models` 等接口保持不变。

### 2. 忙时请求处理

设置路径：**设置 → 本地 API → 忙时请求处理**

- **排队等待**（默认）：合成进行中收到的新请求先进入队列，等待当前合成结束后依次处理，不再直接返回 409。
- **立即拒绝（409）**：保留修改前行为。

排队行为：

- FIFO 顺序；同一时间仍只执行一个模型推理。
- 排队请求最多等待 5 分钟，超过后返回 HTTP 504。
- 最多接受 32 个并发 HTTP 请求进入排队。
- 客户端断开后，会取消对应的排队请求或正在进行的推理。
- 本修改版不提供并行推理模式。模型 worker 是单实例、单推理 runtime；强行并行会争用同一个模型会话，并可能导致内存或 GPU/NPU 资源问题。

### 3. 客户端适配

**Readest（自定义 TTS）**

- Base URL：`http://127.0.0.1:16580/v1`
- 模型：任意，例如 `tts-1`
- 格式：WAV
- API Key：留空
- 音色列表来自 `/v1/audio/voices`

**DSH Go**

- 声音服务选择 OpenAI 兼容类型。
- Base URL 填到 `/v1`：`http://127.0.0.1:16580/v1`
- 模型、音色可填 `voicebag`；VoiceBag 实际使用应用内当前音色。
- 手机与电脑不在同一端时先执行：`adb forward tcp:16580 tcp:16580`

注意：DSH Go 2.1.0 对单句外部 TTS 请求有 20 秒超时。如果“排队时间 + 合成时间”超过 20 秒，DSH Go 仍会改用自己的系统语音；这是 DSH Go 客户端侧的超时限制，本修改版通过排队和断连取消减少触发，但无法突破该 20 秒限制。

### 4. 其他修改

- 新增本地 API 调度相关单元测试，共 8 个测试通过。
- 版本号更新为 `1.3.0.1` / `versionCode 20`，用于覆盖安装上一版自签名 APK。
- README 改为只说明本次修改；原仓库的顶层用户说明、发布说明和演示资源已删除。
- 仍保留上游许可证、第三方声明和必要的开发者技术文档。

修改的主要文件：

- `Android/app/src/main/java/dev/renakoni/voicebox/api/LocalHttpApiServer.kt`
- `Android/app/src/main/java/dev/renakoni/voicebox/api/LocalHttpApiModels.kt`
- `Android/app/src/main/java/dev/renakoni/voicebox/AppSettingsRepository.kt`
- `Android/app/src/main/java/dev/renakoni/voicebox/VoiceBoxBackendService.kt`
- `Android/app/src/main/java/dev/renakoni/voicebox/studio/SettingsPage.kt`
- `Android/app/src/main/java/dev/renakoni/voicebox/studio/StudioViewModel.kt`
- `Android/app/src/main/res/values/strings.xml`
- `Android/app/src/main/res/values-zh/strings.xml`
- `Android/app/src/test/java/dev/renakoni/voicebox/api/LocalHttpApiServerTest.kt`
- `Android/gradle.properties`

## 使用方法

1. 在 VoiceBag 里下载所需模型并选中一个音色。
2. 打开 **设置 → 本地 API**，默认端口为 `16580`。
3. 在 **忙时请求处理** 中保持默认的 **排队等待**。
4. 调用接口：

```bash
curl -X POST "http://127.0.0.1:16580/v1/audio/speech" \
  -H "Content-Type: application/json" \
  -d '{"model":"tts-1","input":"你好，这是 VoiceBag。","voice":"alloy","response_format":"wav"}' \
  --output speech.wav

curl "http://127.0.0.1:16580/v1/audio/voices"
```

电脑端访问手机上的服务时：

```powershell
adb forward tcp:16580 tcp:16580
```

## 安装说明

- 需要 Android 11+ 的 `arm64-v8a` 设备。
- 当前 APK 使用与上一版自签名 APK 相同的签名证书，`versionCode` 从 19 升到 20，可直接覆盖安装并保留应用数据。
- 如果设备上装的是官方签名版或其他签名的 VoiceBag，需要先卸载旧版才能安装；卸载会清除应用内的模型、音色等数据。
- 签名私钥和密码文件没有提交到仓库。

## 构建

需要 JDK 21、Android SDK 37（包含 NDK `28.2.13676358`、CMake `3.22.1`）和 Python 3.12+。

```powershell
cd Android
./gradlew.bat :app:testDebugUnitTest --tests "dev.renakoni.voicebox.api.LocalHttpApiServerTest"
./gradlew.bat :app:assembleRelease
```

发布构建要求以下签名文件存在：

- `Android/signing/voicebox-release.jks`
- `Android/signing/voicebox-release.password`（非空）
- 密钥别名：`voicebox_release`

## 许可证与上游

本仓库是 Renakoni/VoiceBag 的修改分支。原项目及本仓库的修改按 GNU Affero General Public License v3.0（AGPL-3.0）授权；请保留 `LICENSE`、`NOTICE` 和 `licenses/` 中的版权及第三方许可信息。

本修改版与 Renakoni/VoiceBag 上游维护者没有隶属或背书关系。
