# TUB_Code (TUB_Code_md)

[English](#english) | [简体中文](#简体中文)

> 智能源码整合与上下文构建工具 —— 一键生成 AI 友好的精简上下文

**TUB_Code** 是一款专为 AI 辅助编程（如 ChatGPT, Claude, Gemini 等）打造的 Android 端源码整理工具。在将庞大的项目交给大模型分析时，它能够智能扫描、过滤并合并整个项目的代码，并自动注入专家级提示词，生成结构高度清晰的 Markdown 或 XML 文档，大幅降低 AI 幻觉，提升代码生成准确率。

## ✨ 核心特性

- 🌳 **可视化文件树预览 (Visual File Tree Preview)**
  在完整导出前，先直观地查看项目结构。支持展开/折叠目录，并可临时对任意文件或目录进行「软排除」「硬排除」或「强制包含」，精准控制本次导出的内容。
- 🧠 **内置多端专家级提示词**
  内置针对不同技术栈深度优化的提示词体系（如 `TUB_GD`、`TUB_APP`、`TUB_PY`），自动注入防翻车策略、代码规范、安全写入逻辑（如 `safe_write` 原子写入），让 AI 输出的代码能直接跑通。
- 🎯 **精准的中英文 Token 估算**
  抛弃粗暴的按字符数除以 4 的估算方式。针对中文、日文、韩文等 CJK 字符采用 1.5 token/字 的精确加权算法，准确预估你的上下文是否超出大模型限制。
- 🛡️ **智能软硬排除与二进制防误杀**
  - **软排除**：保留文件路径，省略具体内容（如 `.png`, `.mp3`）。
  - **硬排除**：连路径都不展示（如 `build/`, `.git/`）。
  - 自动检测疑似二进制文件（如无 BOM 且包含 `0x00` 字节），防止乱码浪费 Token。
- ⚡ **极速扫描与进度反馈**
  采用懒加载扫描机制与多阶段进度条，大项目也能丝滑处理，拒绝假死。
- 💾 **配置导入导出与历史记录**
  一键将你的所有排除规则、提示词、偏好设置导出为 JSON 备份，在换机或设备间无缝同步。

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
前往本仓库的 [Releases](https://github.com/TUB-R/TUB_Code/releases) 页面，下载最新版本的 APK 安装包。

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

### 排除规则语法
- 屏蔽特定文件夹：在设置中添加 `build/` 或 `.godot/`（必须带 `/`）。
- 屏蔽特定后缀：添加 `.log` 或 `.bin`（必须带 `.`）。

### 预置提示词引擎 (TUB Workflow)
如果你在设置中选择了 `TUB_GD` (Godot) 或 `TUB_APP` (Android) 提示词模式，导出的文档末尾会自动追加一段“系统级要求”。它强制要求 AI 在输出代码时：
1. 绝不使用直接覆写（`write_text`），而是使用安全原子写入 `safe_write`。
2. 保持原生缩进（Godot 用 Tab，Android 用 4 空格）。
3. 针对不同版本（如 Godot 4.4+ 的 `.uid` 机制、4.6+ 的 `unique_id`）规避已知陷阱。

## 📂 项目结构 (v3.8.1)

    TUB_Code/
    ├── app/
    │   ├── src/main/kotlin/com/tub/code/md/
    │   │   ├── MainActivity.kt         # 主入口与导航控制
    │   │   ├── MainViewModel.kt        # 核心状态管理与导出逻辑
    │   │   ├── ui/screens/             # Compose UI 界面（含文件树预览等）
    │   │   ├── ui/theme/               # 主题与色彩
    │   │   └── utils/                  # 核心工具类 (SourceMergeUtils, PermissionUtils)
    │   ├── build.gradle
    │   └── AndroidManifest.xml
    ├── gradle/
    └── build.gradle

## 📝 更新日志

查看详细的版本迭代记录请移步：[CHANGELOG.md](./CHANGELOG.md)

**最新版本 v3.8.1 亮点：**
- 新增文件树可视化预览与临时排除功能。
- 包名及源码目录彻底重构为 `com.tub.code.md`。
- 优化 Token 估算算法，支持中文权重。
- 修复存储权限请求流程及 SAF URI 路径解析。

## 👨‍💻 技术栈

- **语言**：Kotlin
- **UI 框架**：Jetpack Compose (Material Design 3)
- **架构**：MVVM (ViewModel + StateFlow)
- **核心库**：DocumentFile (SAF 存储访问), Kotlin Coroutines (异步扫描)

## 🤝 贡献与反馈

由于这是一个个人维护的工具，非常欢迎提交 Issues 反馈 Bug 或提出新功能建议。如果你有更好的“AI 提示词模板”，也欢迎通过 Issue 分享！

## 📄 开源协议

本项目基于 [MIT License](LICENSE) 开源。

---

<h1 id="english">TUB_Code (English)</h1>

> AI-friendly codebase merger & context builder. One-click to generate highly structured, LLM-ready context.

**TUB_Code** is an Android application designed for AI-assisted programming (ChatGPT, Claude, Gemini, etc.). It intelligently scans, filters, and merges your entire project's source code, automatically injecting expert-level prompts to generate well-structured Markdown or XML documents. This significantly reduces AI hallucinations and improves code generation accuracy.

## ✨ Features

- 🌳 **Visual File Tree Preview**
  Preview your project structure before exporting. Expand/collapse directories and temporarily apply "soft exclude", "hard exclude", or "force include" to specific files/folders for precise control over the exported content.
- 🧠 **Built-in Expert Prompts**
  Deeply optimized prompt systems for different tech stacks (e.g., `TUB_GD`, `TUB_APP`, `TUB_PY`). It automatically injects coding standards, anti-failure strategies, and safe write logic (like `safe_write` atomic operations) so the AI-generated code works right out of the box.
- 🎯 **Accurate CJK Token Estimation**
  Ditch the naive "characters / 4" estimation. It uses a weighted algorithm (1.5 tokens/char for CJK characters) to accurately estimate context size and prevent exceeding LLM limits.
- 🛡️ **Smart Filtering & Binary Protection**
  - **Soft Exclude**: Keeps the file path but omits content (e.g., `.png`, `.mp3`).
  - **Hard Exclude**: Completely hides the file/folder (e.g., `build/`, `.git/`).
  - Automatically detects likely binary files (no BOM & contains `0x00` bytes) to prevent garbled text and wasted tokens.
- ⚡ **Blazing Fast Scanning**
  Lazy-loading scan mechanism and multi-stage progress bars ensure smooth handling of large projects without freezing.
- 💾 **Config Import/Export & History**
  Export all your exclusion rules, prompts, and preferences as a JSON backup, and seamlessly sync across devices.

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
Download the latest APK from the [Releases](https://github.com/TUB-R/TUB_Code/releases) page.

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

### Exclusion Rules Syntax
- Ignore specific folders: Add `build/` or `.godot/` in settings (must end with `/`).
- Ignore specific extensions: Add `.log` or `.bin` (must start with `.`).

### Preset Prompt Engine (TUB Workflow)
When selecting `TUB_GD` (Godot) or `TUB_APP` (Android) prompt modes, a "System Requirement" block is appended to the output. It enforces the AI to:
1. Use safe atomic writes (`safe_write`) instead of direct overwrites.
2. Maintain native indentation (Tabs for Godot, 4 spaces for Android).
3. Avoid version-specific pitfalls (e.g., `.uid` in Godot 4.4+, `unique_id` in 4.6+).

## 📂 Project Structure (v3.8.1)

    TUB_Code/
    ├── app/
    │   ├── src/main/kotlin/com/tub/code/md/
    │   │   ├── MainActivity.kt         # Entry & navigation
    │   │   ├── MainViewModel.kt        # Core state & export logic
    │   │   ├── ui/screens/             # Compose UI (incl. file tree preview)
    │   │   ├── ui/theme/               # Theme & colors
    │   │   └── utils/                  # Core utils (SourceMergeUtils, PermissionUtils)
    │   ├── build.gradle
    │   └── AndroidManifest.xml
    ├── gradle/
    └── build.gradle

## 📝 Changelog

See [CHANGELOG.md](./CHANGELOG.md) for detailed release notes.

**Highlights of v3.8.1:**
- Added visual file tree preview and temporary exclusion.
- Refactored package name and directory to `com.tub.code.md`.
- Optimized Token estimation algorithm (CJK support).
- Fixed storage permission flow and SAF URI parsing.

## 👨‍💻 Tech Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose (Material Design 3)
- **Architecture**: MVVM (ViewModel + StateFlow)
- **Core Libraries**: DocumentFile (SAF), Kotlin Coroutines

## 🤝 Contributing

Issues and feature requests are welcome! If you have a better AI prompt template, feel free to share it via an Issue.

## 📄 License

This project is licensed under the [MIT License](LICENSE).
