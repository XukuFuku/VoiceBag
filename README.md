# VoiceBag 修改版

基于 [Renakoni/VoiceBag](https://github.com/Renakoni/VoiceBag) v1.3.0 的修改版，许可证为 AGPL-3.0（见 `LICENSE`）。

## 修改内容

- 增加 OpenAI 兼容本地接口：`POST /v1/audio/speech`、`GET /v1/audio/voices`、`GET /v1/models`，不需要 API Key。
- 本地 API 增加“允许局域网访问”开关（默认关闭）；开启后同一局域网内的设备可用手机 IP 和端口访问。
- 本地 API 忙时请求可排队等待。
- 增加 WebDAV 多设备同步：可分别同步模型和桥接器、底模、一句话微调音色、导入模型；支持四种冲突规则和启动时检查。
- 修复同步后导入的 GPT-SoVITS 音色可能不显示的问题。

## 怎么用

- 从 [Releases](https://github.com/XukuFuku/VoiceBag/releases/latest) 下载安装。当前版本 `1.3.1.8`（`versionCode 29`，Android 11+，`arm64-v8a`）。
- 在 **设置 → 本地 API** 启用接口，地址为 `http://127.0.0.1:16580/v1`。需要局域网访问时打开 **允许局域网访问**，其他设备使用 `http://<手机局域网 IP>:16580/v1`；接口没有密码，请只在可信网络使用。
- 在 **设置 → 同步 → WebDAV 同步** 配置多设备同步。
