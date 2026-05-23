# 研数导学 Android

这是 `研数导学 Agent` 的 Android 原生版本，采用 Kotlin + Jetpack Compose + Room + OkHttp 实现。当前已经可以构建 APK，并已在仓库内提供 debug 安装包用于真机测试。

## 当前完成情况

- 首次启动配置主 API，支持 OpenAI-compatible 接口与自定义服务商。
- 设置页可单独配置视觉识别 API，主模型与视觉模型可以分开填写。
- 支持 DeepSeek、硅基流动、Xiaomi MiMo、自定义 OpenAI-compatible 服务商。
- 内置 `question_bank.jsonl` 作为本地题库，支持年份 + 题号强匹配、仅题号弱匹配和文本检索。
- 支持 `.md`、`.txt`、`.json`、`.jsonl` 手动导入题库资料。
- 首页已改为对话优先 V1，支持 ChatGPT 式多轮消息流、历史对话、文字追问、相机拍题和相册选图。
- 主对话页已收敛为极简聊天流，收藏夹页、设置页和阅读页采用白底卡片式移动端布局。
- 图片发送前会进行缩放、JPEG 压缩、EXIF 方向处理和大小上限校验。
- 解析与追问回答支持 LaTeX 公式渲染，内置 MathJax + WebView。
- 追问结果页支持原题 / 原答案折叠展示，回答区更适合长内容阅读。
- 支持“收藏总结”：再次调用 LLM，把完整对话整理为核心问题、知识点、复盘思路、易错提醒和复习卡。
- 支持一键收藏首答和多轮追问为“追问合集”，后续追问会自动追加。
- 收藏夹支持搜索、今日复习、复习卡、对话总结和追问合集，不再按基础 / 强化分区。
- 复习卡详情优先展示原题，最终答案默认折叠；复习队列使用具体题目标题和高等数学知识点标签。
- 设置页提供清空收藏夹入口，只删除 App 内收藏 / 复习资料，不影响题库文件和历史对话。
- 复习调度使用艾宾浩斯间隔算法，结合“忘了 / 模糊 / 掌握”三档反馈自动更新下次复习时间。
- Room 数据库已添加显式 migration，升级时保留旧题库、收藏、学习资料和复习状态。

## APK 下载

仓库内已提交当前 debug APK：

```text
apk/kaoyan-math-agent-debug.apk
```

APK 信息：

```text
最后更新时间：2026/5/23 21:09:12
大小：12,676,221 bytes
SHA256：42D05B539ADA0775E349C9A6866FAB7761EA687C9D44399AF667FA1F63D80731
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

## 隐私与本地配置

- 不要提交真实 API Key。
- `local.properties` 已被 `.gitignore` 忽略。
- `app/build/` 已被忽略，仓库中的 APK 是手动复制到 `apk/` 的测试包。
- App 内 API Key 使用本地加密偏好设置保存，不写入仓库。

