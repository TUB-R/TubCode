# TUB_Code (TUB_Code_md)

[English](#english) | [简体中文](#简体中文)

> 智能源码整合与上下文构建工具 —— 一键生成 AI 友好的精简上下文

**TUB_Code** 是一款专为 AI 辅助编程（如 ChatGPT, Claude, Gemini 等）打造的 Android 端源码整理工具。在将庞大的项目交给大模型分析时，它能够智能扫描、过滤并合并整个项目的代码，并自动注入专家级提示词，生成结构高度清晰的 Markdown 或 XML 文档，大幅降低 AI 幻觉，提升代码生成准确率。

## ✨ 核心特性

- 🌳 **可视化文件树预览 (Visual File Tree Preview)**
  在完整导出前，先直观地查看项目结构。支持展开/折叠目录，并可临时对任意文件或目录进行「软排除」「硬排除」或「强制包含」，精准控制本次导出的内容。
- 🧠 **精简提示词与探索提示词**
  内置 `TUB_GD`、`TUB_PY` 等精简提示词，统一引导 AI 输出可在项目根目录运行的 Python 脚本，通过 `safe_write` 原子写入完成修改。新增「探索提示词」开关，让 AI 根据需求自己挑选要读取的文件，节约上下文。`TUB_APP` 暂未开放。
- 📢 **远程公告与全新关于页**
  启动时接收云端公告，首页提供公告入口；全新关于页支持云端横幅、动态版本号、GitHub 仓库入口与应用内反馈。
- 🎯 **精准的中英文 Token 估算**
  抛弃粗暴的按字符数除以 4 的估算方式。针对中文、日文、韩文等 CJK 字符采用 1.5 token/字 的精确加权算法，准确预估你的上下文是否超出大模型限制。
- 🛡️ **智能软硬排除与二进制防误杀**
  - **软排除**：保留文件路径，省略具体内容（如 `.png`, `.mp3`）。
  - **硬排除**：连路径都不展示（如 `build/`, `.git/`）。
  - 自动检测疑似二进制文件（如无 BOM 且包含 `0x00` 字节），防止乱码浪费 Token。
- ⚡ **极速扫描与进度反馈**
  采用懒加载扫描机制与多阶段进度条，大项目也能丝滑处理，拒绝假死。
- 💾 **配置备份、恢复与历史记录**
  将排除规则、提示词、偏好设置与历史记录完整导出为 JSON 备份，支持旧版配置迁移、导入前备份当前配置、恢复出厂后自动导入，并能在应用内部重建历史文件。

## 📱 界面预览

<p align="center">
  <img src="./images/tub_welcome.jpg" width="30%" />
  &nbsp;&nbsp;&nbsp;
  <img src="./images/tub_settings.jpg" width="30%" />
  &nbsp;&nbsp;&nbsp;
  <img src="./images/tub_result.jpg" width="30%" />
</p>

*从左至右依次为：模式引导与配置导入、深度定制设置（含 TUB_GD 提示词）、导出结果与精准 Token 估算。*

## 🚀 快速开始

### 1. 下载安装
前往本仓库的 [Releases](https://github.com/TUB-R/TubCode/releases) 页面，下载最新版本的 APK 安装包。

### 2. 授予权限
首次启动时，根据引导选择存储方式：
- **外部存储**：需要授予“所有文件访问权限”（推荐，方便直接用其他编辑器打开生成的文档）。
- **应用内部**：无需权限，文件保存在 App 专属目录（卸载会清除）。

### 3. 开始合并
1. 回到首页，点击 **“选择项目文件夹”**。
2. 选择你准备喂给 AI 的代码目录。
3. （可选）如果你是完整导出，将自动弹出 **文件树预览**，确认排除或包含的文件。
4. 等待进度条完成，在结果页即可 **复制内容** 或 **分享文件** 给大模型。

## 🛠️ 进阶玩法

### 排除规则
- 默认排除规则现在可以直接删除和调整，展开后可查看完整默认列表。
- 自定义规则支持一次添加多条，换行或英文逗号分隔均可。
- 屏蔽特定文件夹：如 `build/` 或 `.godot/`（必须带 `/`）。
- 屏蔽特定后缀：如 `.log` 或 `.bin`（必须带 `.`）。

### 预置提示词引擎 (TUB Workflow)
设置中可选择 `TUB_GD`（Godot）或 `TUB_PY`（任意项目）提示词模式，导出的文档末尾会自动追加一段精简提示，要求 AI：
1. 输出可在项目根目录运行的 Python 脚本，通过安全原子写入 `safe_write` 修改文件，而不是只给代码片段。
2. 按照目标语言保持原有缩进与换行风格，读写统一使用 UTF-8。
3. 不主动编译项目，修改完成后由用户自行验证；脚本失败时先诊断再修正。

此外还可以开启「探索提示词」：针对非完整导出模式，在文档末尾提示 AI 按需生成脚本读取项目文件（单次建议不超过 40000 字符），节约上下文。`TUB_APP` 暂未开放，将引导使用 `TUB_PY`。

## 📂 项目结构 (v3.9.4)

    TUB_Code/
    ├── app/
    │   ├── src/main/kotlin/com/tub/code/md/
    │   │   ├── MainActivity.kt         # 主入口与导航控制
    │   │   ├── MainViewModel.kt        # 核心状态管理与导出逻辑
    │   │   ├── ui/screens/             # Compose UI 界面（含文件树预览等）
    │   │   ├── ui/theme/               # 主题与色彩
    │   │   └── utils/                  # 核心工具类 (SourceMergeUtils, PermissionUtils, RemotePopup, AboutBannerCache)
    │   ├── build.gradle
    │   └── AndroidManifest.xml
    ├── about_banner.txt                # 关于页远程横幅链接
    ├── popup.json                     # 远程公告配置
    ├── gradle/
    └── build.gradle

## 📝 更新日志

查看详细的版本迭代记录请移步：[CHANGELOG.md](./CHANGELOG.md)

**最新版本 v3.9.4 亮点：**
- 新增「探索提示词」，让 AI 自己挑选需要的文件内容，节约上下文。
- 新增远程公告弹窗、首页公告入口与全新关于页，支持应用内反馈。
- 重做配置导入 / 导出，支持旧版配置迁移、恢复出厂后自动导入与历史记录重建。
- 默认排除规则可直接删除调整，自定义规则支持批量添加。
- 结果预览最多显示前 10000 个字符。
- 正式包开启 R8 与资源压缩，安装包体积约 62 MB 降至约 6 MB，减少约 90.3%。
- 当前版本为实验性更新，欢迎反馈。

## 👨‍💻 技术栈

- **语言**：Kotlin
- **UI 框架**：Jetpack Compose (Material Design 3)
- **架构**：MVVM (ViewModel + StateFlow)
- **核心库**：DocumentFile (SAF 存储访问), Kotlin Coroutines (异步扫描)

## 🤝 贡献与反馈

由于这是一个个人维护的工具，非常欢迎通过应用内「应用反馈」或 GitHub Issues 反馈问题、提出新功能建议，也欢迎分享更好的 AI 提示词模板！

## 📄 开源协议

本项目基于 [MIT License](LICENSE) 开源。

---

<h1 id="english">TUB_Code (English)</h1>

> AI-friendly codebase merger & context builder. One-click to generate highly structured, LLM-ready context.

**TUB_Code** is an Android application designed for AI-assisted programming (ChatGPT, Claude, Gemini, etc.). It intelligently scans, filters, and merges your entire project's source code, automatically injecting expert-level prompts to generate well-structured Markdown or XML documents. This significantly reduces AI hallucinations and improves code generation accuracy.

## ✨ Features

- 🌳 **Visual File Tree Preview**
  Preview your project structure before exporting. Expand/collapse directories and temporarily apply "soft exclude", "hard exclude", or "force include" to specific files/folders for precise control over the exported content.
- 🧠 **Streamlined Prompts & Explore Prompt**
  Built-in `TUB_GD` and `TUB_PY` prompts guide the AI to output a Python script runnable from the project root, using `safe_write` atomic writes for modifications. The new "Explore Prompt" option lets the AI choose which files to read on demand, saving context. `TUB_APP` is temporarily unavailable.
- 📢 **Remote Announcements & Redesigned About Page**
  Receive cloud announcements at startup with a home screen announcement entry. The redesigned About page includes a cloud banner, dynamic version number, GitHub link, and in-app feedback.
- 🎯 **Accurate CJK Token Estimation**
  Ditch the naive "characters / 4" estimation. It uses a weighted algorithm (1.5 tokens/char for CJK characters) to accurately estimate context size and prevent exceeding LLM limits.
- 🛡️ **Smart Filtering & Binary Protection**
  - **Soft Exclude**: Keeps the file path but omits content (e.g., `.png`, `.mp3`).
  - **Hard Exclude**: Completely hides the file/folder (e.g., `build/`, `.git/`).
  - Automatically detects likely binary files (no BOM & contains `0x00` bytes) to prevent garbled text and wasted tokens.
- ⚡ **Blazing Fast Scanning**
  Lazy-loading scan mechanism and multi-stage progress bars ensure smooth handling of large projects without freezing.
- 💾 **Config Backup, Restore & History**
  Export all settings, exclusion rules, prompts, and history as a JSON backup. Supports legacy config migration, backing up before import, factory reset followed by automatic onboarding import, and rebuilding history files inside the app.

## 📱 Screenshots

<p align="center">
  <img src="./images/tub_welcome.jpg" width="30%" />
  &nbsp;&nbsp;&nbsp;
  <img src="./images/tub_settings.jpg" width="30%" />
  &nbsp;&nbsp;&nbsp;
  <img src="./images/tub_result.jpg" width="30%" />
</p>

*From left to right: Onboarding & Config Import, Advanced Settings (with TUB_GD prompt), Export Results & Token Estimation.*

## 🚀 Getting Started

### 1. Download & Install
Download the latest APK from the [Releases](https://github.com/TUB-R/TubCode/releases) page.

### 2. Grant Permissions
Choose your storage method during onboarding:
- **External Storage**: Requires "All files access" permission (Recommended, makes it easy to open generated docs in other editors).
- **Internal Storage**: No permission required, saved in app-specific directory (cleared upon uninstall).

### 3. Start Merging
1. Tap **"Select Project Folder"** on the home screen.
2. Choose the directory you want to feed to the AI.
3. (Optional) For full exports, a **File Tree Preview** will pop up to confirm excluded/included files.
4. Once done, **Copy Content** or **Share File** on the result page.

## 🛠️ Advanced Usage

### Exclusion Rules
- Built-in default rules can now be deleted and adjusted directly; expand to view the full default list.
- Custom rules support adding multiple entries at once, separated by newlines or English commas.
- Ignore specific folders: such as `build/` or `.godot/` (must end with `/`).
- Ignore specific extensions: such as `.log` or `.bin` (must start with `.`).

### Preset Prompt Engine (TUB Workflow)
Choose `TUB_GD` (Godot) or `TUB_PY` (any project) in settings, and a concise prompt is appended to the output. It guides the AI to:
1. Output a Python script runnable from the project root and modify files using `safe_write` atomic writes, rather than only giving snippets.
2. Preserve the target language's indentation and newline style, using UTF-8 for all reads/writes.
3. Avoid building the project automatically; let the user verify changes and diagnose script failures before retrying.

You can also enable "Explore Prompt": for non-full export modes, the document ends with a short instruction letting the AI generate a script to read project files on demand (up to about 40,000 characters per run) to save context. `TUB_APP` is temporarily unavailable and will guide users to `TUB_PY`.

## 📂 Project Structure (v3.9.4)

    TUB_Code/
    ├── app/
    │   ├── src/main/kotlin/com/tub/code/md/
    │   │   ├── MainActivity.kt         # Entry & navigation
    │   │   ├── MainViewModel.kt        # Core state & export logic
    │   │   ├── ui/screens/             # Compose UI (incl. file tree preview)
    │   │   ├── ui/theme/               # Theme & colors
    │   │   └── utils/                  # Core utils (SourceMergeUtils, PermissionUtils, RemotePopup, AboutBannerCache)
    │   ├── build.gradle
    │   └── AndroidManifest.xml
    ├── about_banner.txt                # About page remote banner URL
    ├── popup.json                     # Remote announcement config
    ├── gradle/
    └── build.gradle

## 📝 Changelog

See [CHANGELOG.md](./CHANGELOG.md) for detailed release notes.

**Highlights of v3.9.4:**
- Added "Explore Prompt" so the AI can choose which file contents it needs, saving context.
- Added remote announcement popup, home announcement entry, and a redesigned About page with in-app feedback.
- Reworked config import/export with legacy config migration, factory reset + automatic onboarding import, and history file reconstruction.
- Built-in exclusion rules can be deleted/adjusted directly; custom rules support batch adding.
- Result preview now shows up to the first 10,000 characters.
- Release build enables R8 and resource shrinking: APK size reduced from about 62 MB to about 6 MB (about 90.3% smaller).
- This is an experimental update; feedback is very welcome.

## 👨‍💻 Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose (Material Design 3)
- **Architecture**: MVVM (ViewModel + StateFlow)
- **Core Libraries**: DocumentFile (SAF), Kotlin Coroutines

## 🤝 Contributing

Feedback and feature requests are welcome via the in-app Feedback entry or GitHub Issues. Feel free to share better AI prompt templates too.

## 📄 License

This project is licensed under the [MIT License](LICENSE).
