# VoiceBag 修改版

基于 [Renakoni/VoiceBag](https://github.com/Renakoni/VoiceBag) v1.3.0 的修改版，许可证为 AGPL-3.0（见 `LICENSE`）。

## 修改内容

- 增加 OpenAI 兼容本地接口：`POST /v1/audio/speech`、`GET /v1/audio/voices`、`GET /v1/models`。
- 本地 API 增加“允许局域网访问”开关（默认关闭）；开启后可在帮助中查看本机 IPv4，并设置仅对局域网请求生效的 API 密钥。
- 本地 API 忙时请求可排队等待。
- 增加 WebDAV 多设备同步：可分别同步模型和桥接器、底模、一句话微调音色、导入模型；支持四种冲突规则和启动时检查。
- 修复同步后导入的 GPT-SoVITS 音色可能不显示的问题。

## 怎么用

- 从 [Releases](https://github.com/XukuFuku/VoiceBag/releases/latest) 下载安装。当前版本 `1.3.1.10`（`versionCode 31`，Android 11+，`arm64-v8a`）。
- 在 **设置 → 本地 API** 启用接口，本机地址为 `http://127.0.0.1:16580/v1`，本机回环调用始终不需要 API 密钥。需要局域网访问时打开 **允许局域网访问**，其他设备使用 `http://<手机局域网 IP>:16580/v1`；**API 密钥**留空则不校验，填写后局域网请求需携带 `Authorization: Bearer <密钥>`（或 `X-API-Key: <密钥>`）。
- 在 **设置 → 同步 → WebDAV 同步** 配置多设备同步。
