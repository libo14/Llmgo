# Llmgo Android

Llmgo 是一个面向考研数学学习的 Android 原生应用，采用 Kotlin + Jetpack Compose + Room + OkHttp 实现。当前仓库专注维护 Android 版本，并提供可直接安装测试的 debug APK。

## 当前完成情况

- 对话优先首页：支持 ChatGPT 式多轮消息流、历史对话、文字追问、相机拍题和相册选图。
- 图文解题链路：带图问题先由视觉模型 OCR 识别题干，再交给主模型解题，适合 DeepSeek 主模型搭配 Xiaomi MiMo 视觉模型。
- 模型配置：支持 OpenAI-compatible 接口，主模型和视觉模型可分开配置，兼容 DeepSeek、硅基流动、Xiaomi MiMo 和自定义服务商。
- 本地题库：内置 `question_bank.jsonl`，支持年份 + 题号强匹配、仅题号弱匹配和文本检索。
- 资料导入：支持 `.md`、`.txt`、`.json`、`.jsonl` 手动导入题库资料。
- 图片预处理：发送前进行缩放、JPEG 压缩、EXIF 方向处理和大小上限校验。
- 公式阅读：解析与追问回答支持 LaTeX 公式渲染，内置 MathJax + WebView。
- 收藏夹：支持搜索、今日复习、复习卡、对话总结和追问合集。
- 收藏总结：再次调用 LLM，把完整对话整理为问题、核心问题、知识点、复盘思路、易错提醒和复习卡。
- 复习调度：基于艾宾浩斯间隔算法，结合“忘了 / 模糊 / 掌握”三档反馈自动更新下次复习时间。
- 数据迁移：Room 数据库已有显式 migration，升级时保留旧题库、收藏、学习资料和复习状态。

## APK 下载

仓库内已提交当前 debug APK：

```text
apk/llmgo-debug.apk
```

APK 信息：

```text
最后更新时间：2026/5/24 08:25:55
大小：12,534,546 bytes
SHA256：E5A1CFBED37B43EB77E8EA3BF890F58442C881A0FC4D8ED6E80B37061FFC4AEA
```

说明：该 APK 使用 Android debug key 签名，适合真机安装测试。手机安装时可能需要允许“安装未知来源”。正式发布前应使用 release 签名、版本号和发布渠道。

## 技术栈

- Kotlin
- Jetpack Compose
- Material 3
- Room + KSP
- OkHttp
- AndroidX Security Crypto
- WebView + MathJax
- OpenAI-compatible Chat Completions / Vision API

## 运行方式

1. 用 Android Studio 打开仓库根目录。
2. 等待 Gradle 同步。
3. 连接 Android 手机或启动模拟器。
4. 运行 `app`。

命令行构建示例：

```powershell
$env:JAVA_HOME='D:\Android studio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat :app:assembleDebug
```

构建产物默认位于：

```text
app/build/outputs/apk/debug/app-debug.apk
```

## 模型建议

- 主模型：建议使用 DeepSeek 等文本推理模型。
- 视觉模型：建议使用 `mimo-v2.5`、`mimo-v2-omni` 或 Qwen2.5-VL 等多模态模型。
- 不建议把 `mimo-v2.5-pro`、`mimo-v2-pro`、`mimo-v2-flash` 作为图片 OCR 模型。

## 隐私与本地配置

- 不要提交真实 API Key。
- `local.properties` 已被 `.gitignore` 忽略。
- `app/build/` 已被忽略，仓库中的 APK 是手动复制到 `apk/` 的测试包。
- App 内 API Key 使用本地加密偏好设置保存，不写入仓库。

## 兼容说明

手机端展示名称已经是 `Llmgo`。为保护已安装用户升级数据，`applicationId` 和内部数据库名暂不改动。
