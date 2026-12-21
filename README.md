# NicoEnhance

[![Build](https://github.com/KotobaWakusei/NicoEnhance/actions/workflows/build.yml/badge.svg)](https://github.com/KotobaWakusei/NicoEnhance/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/KotobaWakusei/NicoEnhance)](https://github.com/KotobaWakusei/NicoEnhance/releases)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://developer.android.com/studio/releases/platforms)

基于 LSPosed 的 niconico Android 客户端增强模块。

## 功能

- **界面汉化** — 将 niconico 日文 UI 整句翻译为简体中文（2290+ 资源键 / 1560+ 整句文本，不做词语替换）
- **广告移除** — 移除应用内广告、Banner 广告、视频广告
- **WebView 翻译** — 翻译版权页面和贡献者渲染器内容
- **高级会员解锁** — 解锁 niconico 高级会员功能
- **Compose 文本翻译** — 翻译 Jetpack Compose 动态文本
- **Preference 翻译** — 翻译设置页面 Preference 标题/摘要
- **运行时配置** — 可在 niconico 设置页面中开关各项功能

## 要求

| 项 | 要求 |
| --- | --- |
| Android | 10 (API 29) 或更高 |
| 框架 | 支持现代 libxposed API 102 的框架：LSPosed 2.x / JingMatrix 分支 / Vector 等（旧版 LSPosed 1.9.x 仅支持传统 Xposed API，不适用） |
| 设备 | 已 Root（KernelSU / Magisk / APatch） |

## 安装

1. 在 LSPosed 管理器中启用 NicoEnhance 模块
2. 勾选目标应用 `jp.nicovideo.android`
3. 强制停止并重新打开 niconico
4. 在 niconico 设置页面中可找到 NicoEnhance 配置入口

## 下载

[Releases](https://github.com/KotobaWakusei/NicoEnhance/releases)

## 构建

```bash
./gradlew test               # JVM 单元测试
./gradlew assembleDebug      # 调试包（不需要 keystore）
./gradlew assembleRelease    # 发布包（有 keystore 用发布签名，否则退回 debug 签名）
```

构建产物位于 `app/build/outputs/apk/`。发布签名通过环境变量注入：

| 环境变量 | 说明 |
| --- | --- |
| `KS_STORE_PASSWORD` | keystore 密码 |
| `KS_KEY_ALIAS` | 密钥别名 |
| `KS_KEY_PASSWORD` | 密钥密码 |
| `KS_KEYSTORE_BASE64` | 仅 CI：base64 编码的 `nicoenhance.jks` 内容 |

## 目录结构

```
app/src/main/
├── assets/translations/zh-CN/   # 翻译资源（strings 资源键 / exact 整句）
├── java/io/github/nicoenhance/  # 模块源码
└── resources/META-INF/xposed/   # LSPosed 模块元数据
app/src/test/                    # JVM 单元测试（翻译词典 / 模块状态判定）
scripts/                         # 词典审计等辅助脚本
```

## 致谢

- 本项目的功能参考自 [NAuxiliary](https://github.com/chorusfruit-233/NAuxiliary)
- 翻译资源基于 niconico Android 客户端提取

## 贡献

欢迎提交 Issue 与 PR，请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 与 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

## 免责声明

- 本项目为个人学习与技术研究项目，与株式会社ドワンゴ（DWANGO）及 niconico 官方**无任何关联**，也未获其授权。
- 「高级会员解锁」等功能可能违反 niconico 服务条款，请在遵守当地法律与平台条款的前提下自行评估使用，风险自负。
- 请支持正版服务；若官方要求，本项目将移除相关功能。

## License

[GNU General Public License v3.0](LICENSE)
