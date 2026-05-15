# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

- Build the plugin: `./gradlew build`
- Run in IntelliJ sandbox: `./gradlew runIde`
- Compile Kotlin sources: `./gradlew compileKotlin`

## Architecture

This is a Java/Kotlin IntelliJ IDEA plugin using the IntelliJ Platform Gradle Plugin and Compose UI.

**Core Components:**
1.  `ClaudeCliService` (`src/main/kotlin/.../ClaudeCliService.kt`): Handles the execution of the external `claude` CLI tool, including resolving the executable path, managing sessions, and running commands. It returns `CliResult` objects containing output and success status.
2.  `MyToolWindowFactory` & `ClaudeCodeToolWindowPanel` (`src/main/kotlin/.../MyToolWindow.kt`): The main UI entry point. It uses JCEF (Java Chromium Embedded Framework) to render a web-based interface (HTML/CSS/JS) for the chat. The Kotlin panel manages the JCEF browser instance and communicates with the JavaScript frontend via a `JBCefJSQuery` bridge.
3.  `ClaudeChangeTrackerService` (`src/main/kotlin/.../ClaudeChangeTrackerService.kt`): Manages file state. It captures snapshots of the project directory before and after CLI execution to track unsaved changes, allowing users to preview, apply, or discard file modifications via git operations.
4.  `ClaudeCodeSettingsState` (`src/main/kotlin/.../ClaudeCodeSettingsState.kt`): Persists plugin settings (e.g., executable path, config file path) and handles synchronization with an external `settings.json` file used by the Claude CLI.
5.  `ClaudeChatSessionState` (`src/main/kotlin/.../ClaudeChatSessionState.kt`): Persists chat session metadata (titles, IDs, resume keys) using the IDE's workspace storage.

**Web Interface:**
The static web resources located in `src/main/resources/web/toolwindow/` (index.html, styles.css, app.js) are injected into the JCEF browser.
- `app.js` handles UI rendering and user interactions, communicating back to the Kotlin layer via the bridge mechanism.
- `styles.css` provides styling compatible with both light and dark IDE themes.
