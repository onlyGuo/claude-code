# Claude Code GUI

Claude Code GUI is an IntelliJ IDEA plugin that provides a native GUI experience for Claude Code with a dedicated tool window, file change preview workflow, and external `settings.json` synchronization.

Claude Code GUI 是一个 IntelliJ IDEA 插件，用于将 Claude Code 以图形化方式集成到 IDE 中，提供聊天窗口、文件改动预览与应用/取消流程，以及外部 `settings.json` 配置同步能力。

Repository: https://github.com/onlyGuo/claude-code
Publisher: guoshengkai

## Features

- Chat with Claude Code directly inside IntelliJ IDEA
- Preview generated file changes before applying them
- Apply or discard pending edits, including newly created files
- Manage Claude `settings.json` from the IDE settings page
- Render markdown replies with IDE-aware typography and styled code blocks

## Configuration

Open **Settings / Preferences → Tools → Claude Code GUI** and choose your external `settings.json` file.
The plugin will load its values automatically and keep edits synchronized back to the file.

For users in mainland China, you can create a compatible TOKEN (ApiKey) for Claude Code via https://0101.run. When creating the ApiKey, make sure to select a <strong>Claude Code compatible</strong> group.

中国大陆用户可以通过 https://0101.run 创建 Claude Code 兼容的 TOKEN（ApiKey）。创建 ApiKey 时，请注意选择 <strong>Claude Code 兼容</strong> 的分组。

Supported settings include:

- BaseURL
- ApiKey
- Default Opus / Sonnet / Haiku models
- Allow / deny permission lists
- Always thinking toggle
- Enabled plugins list

## Development

Build the plugin:

```bash
./gradlew build
```

Run it in the IntelliJ sandbox:

```bash
./gradlew runIde
```

Verify the Kotlin sources compile:

```bash
./gradlew compileKotlin
```

<!-- This is an IntelliJ IDEA plugin for Claude Code integration -->
