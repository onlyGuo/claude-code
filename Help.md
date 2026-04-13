命令	描述	示例
claude	启动交互式会话	claude
claude "query"	使用初始提示启动交互式会话	claude "explain this project"
claude -p "query"	通过 SDK 查询，然后退出	claude -p "explain this function"
cat file | claude -p "query"	处理管道内容	cat logs.txt | claude -p "explain"
claude -c	在当前目录中继续最近的对话	claude -c
claude -c -p "query"	通过 SDK 继续	claude -c -p "Check for type errors"
claude -r "<session>" "query"	按 ID 或名称恢复会话	claude -r "auth-refactor" "Finish this PR"
claude update	更新到最新版本	claude update
claude auth login	登录您的 Anthropic 账户。使用 --email 预填充您的电子邮件地址，使用 --sso 强制 SSO 身份验证，使用 --console 使用 Anthropic Console 登录以进行 API 使用计费而不是 Claude 订阅	claude auth login --console
claude auth logout	从您的 Anthropic 账户登出	claude auth logout
claude auth status	以 JSON 格式显示身份验证状态。使用 --text 获取人类可读的输出。如果已登录，则以代码 0 退出，如果未登录，则以代码 1 退出	claude auth status
claude agents	列出所有已配置的 subagents，按来源分组	claude agents
claude auto-mode defaults	以 JSON 格式打印内置 auto mode 分类器规则。使用 claude auto-mode config 查看应用了设置的有效配置	claude auto-mode defaults > rules.json
claude mcp	配置 Model Context Protocol (MCP) 服务器	请参阅 Claude Code MCP 文档。
claude plugin	管理 Claude Code plugins。别名：claude plugins。请参阅 plugin 参考 了解子命令	claude plugin install code-review@claude-plugins-official

CLI 标志
使用这些命令行标志自定义 Claude Code 的行为。claude --help 不会列出每个标志，因此标志在 --help 中的缺失并不意味着它不可用。
标志	描述	示例
--add-dir	为 Claude 添加额外的工作目录以读取和编辑文件。授予文件访问权限；大多数 .claude/ 配置 不会从这些目录中发现。验证每个路径是否存在为目录	claude --add-dir ../apps ../lib
--agent	为当前会话指定代理（覆盖 agent 设置）	claude --agent my-custom-agent
--agents	通过 JSON 动态定义自定义 subagents。使用与 subagent frontmatter 相同的字段名称，加上代理指令的 prompt 字段	claude --agents '{"reviewer":{"description":"Reviews code","prompt":"You are a code reviewer"}}'
--allow-dangerously-skip-permissions	将 bypassPermissions 添加到 Shift+Tab 模式循环中而不启动它。允许您以不同的模式（如 plan）开始，稍后切换到 bypassPermissions。请参阅 权限模式	claude --permission-mode plan --allow-dangerously-skip-permissions
--allowedTools	无需提示权限即可执行的工具。请参阅 权限规则语法 了解模式匹配。要限制哪些工具可用，请改用 --tools	"Bash(git log *)" "Bash(git diff *)" "Read"
--append-system-prompt	将自定义文本附加到默认系统提示的末尾	claude --append-system-prompt "Always use TypeScript"
--append-system-prompt-file	从文件加载额外的系统提示文本并附加到默认提示	claude --append-system-prompt-file ./extra-rules.txt
--bare	最小模式：跳过 hooks、skills、plugins、MCP 服务器、自动内存和 CLAUDE.md 的自动发现，以便脚本化调用启动更快。Claude 可以访问 Bash、文件读取和文件编辑工具。设置 CLAUDE_CODE_SIMPLE。请参阅 bare mode	claude --bare -p "query"
--betas	要包含在 API 请求中的 Beta 标头（仅限 API 密钥用户）	claude --betas interleaved-thinking
--channels	（研究预览）MCP 服务器，其 channel 通知 Claude 应在此会话中侦听。以空格分隔的 plugin:<name>@<marketplace> 条目列表。需要 Claude.ai 身份验证	claude --channels plugin:my-notifier@my-marketplace
--chrome	启用 Chrome 浏览器集成 以进行网络自动化和测试	claude --chrome
--continue, -c	加载当前目录中最近的对话	claude --continue
--dangerously-load-development-channels	启用不在批准的允许列表中的 channels，用于本地开发。接受 plugin:<name>@<marketplace> 和 server:<name> 条目。提示确认	claude --dangerously-load-development-channels server:webhook
--dangerously-skip-permissions	跳过权限提示。等同于 --permission-mode bypassPermissions。请参阅 权限模式 了解此操作跳过和不跳过的内容	claude --dangerously-skip-permissions
--debug	启用调试模式，可选类别过滤（例如，"api,hooks" 或 "!statsig,!file"）	claude --debug "api,mcp"
--debug-file <path>	将调试日志写入特定文件路径。隐式启用调试模式。优先于 CLAUDE_CODE_DEBUG_LOGS_DIR	claude --debug-file /tmp/claude-debug.log
--disable-slash-commands	为此会话禁用所有 skills 和命令	claude --disable-slash-commands
--disallowedTools	从模型的上下文中删除的工具，无法使用	"Bash(git log *)" "Bash(git diff *)" "Edit"
--effort	为当前会话设置 工作量级别。选项：low、medium、high、max（仅限 Opus 4.6）。会话范围内，不会持久化到设置	claude --effort high
--fallback-model	当默认模型过载时启用自动回退到指定模型（仅打印模式）	claude -p --fallback-model sonnet "query"
--fork-session	恢复时，创建新的会话 ID 而不是重用原始 ID（与 --resume 或 --continue 一起使用）	claude --resume abc123 --fork-session
--from-pr	恢复链接到特定 GitHub PR 的会话。接受 PR 号或 URL。通过 gh pr create 创建时会自动链接会话	claude --from-pr 123
--ide	如果恰好有一个有效的 IDE 可用，则在启动时自动连接到 IDE	claude --ide
--init	运行初始化 hooks 并启动交互模式	claude --init
--init-only	运行初始化 hooks 并退出（无交互式会话）	claude --init-only
--include-hook-events	在输出流中包含所有 hook 生命周期事件。需要 --output-format stream-json	claude -p --output-format stream-json --include-hook-events "query"
--include-partial-messages	在输出中包含部分流事件。需要 --print 和 --output-format stream-json	claude -p --output-format stream-json --include-partial-messages "query"
--input-format	为打印模式指定输入格式（选项：text、stream-json）	claude -p --output-format json --input-format stream-json
--json-schema	在代理完成其工作流后获得与 JSON Schema 匹配的验证 JSON 输出（仅打印模式，请参阅 结构化输出）	claude -p --json-schema '{"type":"object","properties":{...}}' "query"
--maintenance	运行维护 hooks 并启动交互模式	claude --maintenance
--max-budget-usd	API 调用前停止的最大美元金额（仅打印模式）	claude -p --max-budget-usd 5.00 "query"
--max-turns	限制代理转数（仅打印模式）。达到限制时以错误退出。默认无限制	claude -p --max-turns 3 "query"
--mcp-config	从 JSON 文件或字符串加载 MCP 服务器（以空格分隔）	claude --mcp-config ./mcp.json
--model	为当前会话设置模型，使用最新模型的别名（sonnet 或 opus）或模型的完整名称	claude --model claude-sonnet-4-6
--name, -n	为会话设置显示名称，显示在 /resume 和终端标题中。您可以使用 claude --resume <name> 恢复命名会话。

/rename 在会话中更改名称，也会在提示栏中显示	claude -n "my-feature-work"
--no-chrome	为此会话禁用 Chrome 浏览器集成	claude --no-chrome
--no-session-persistence	禁用会话持久化，以便会话不会保存到磁盘且无法恢复（仅打印模式）	claude -p --no-session-persistence "query"
--output-format	为打印模式指定输出格式（选项：text、json、stream-json）	claude -p "query" --output-format json
--enable-auto-mode	在 Shift+Tab 循环中解锁 auto mode。需要 Team、Enterprise 或 API 计划以及 Claude Sonnet 4.6 或 Opus 4.6	claude --enable-auto-mode
--permission-mode	以指定的 权限模式 开始。接受 default、acceptEdits、plan、auto、dontAsk 或 bypassPermissions。覆盖设置文件中的 defaultMode	claude --permission-mode plan
--permission-prompt-tool	指定 MCP 工具以在非交互模式下处理权限提示	claude -p --permission-prompt-tool mcp_auth_tool "query"
--plugin-dir	仅为此会话从目录加载插件。每个标志采用一个路径。重复该标志以获取多个目录：--plugin-dir A --plugin-dir B	claude --plugin-dir ./my-plugins
--print, -p	打印响应而不进入交互模式（请参阅 Agent SDK 文档 了解编程使用详情）	claude -p "query"
--remote	在 claude.ai 上创建新的 网络会话，提供任务描述	claude --remote "Fix the login bug"
--remote-control, --rc	启动启用了 Remote Control 的交互式会话，以便您也可以从 claude.ai 或 Claude 应用控制它。可选地为会话传递名称	claude --remote-control "My Project"
--replay-user-messages	从 stdin 重新发出用户消息到 stdout 以进行确认。需要 --input-format stream-json 和 --output-format stream-json	claude -p --input-format stream-json --output-format stream-json --replay-user-messages
--resume, -r	按 ID 或名称恢复特定会话，或显示交互式选择器以选择会话	claude --resume auth-refactor
--session-id	为对话使用特定的会话 ID（必须是有效的 UUID）	claude --session-id "550e8400-e29b-41d4-a716-446655440000"
--setting-sources	逗号分隔的设置源列表以加载（user、project、local）	claude --setting-sources user,project
--settings	设置 JSON 文件的路径或 JSON 字符串以加载其他设置	claude --settings ./settings.json
--strict-mcp-config	仅使用来自 --mcp-config 的 MCP 服务器，忽略所有其他 MCP 配置	claude --strict-mcp-config --mcp-config ./mcp.json
--system-prompt	用自定义文本替换整个系统提示	claude --system-prompt "You are a Python expert"
--system-prompt-file	从文件加载系统提示，替换默认提示	claude --system-prompt-file ./custom-prompt.txt
--teleport	在本地终端中恢复 网络会话	claude --teleport
--teammate-mode	设置 agent team 队友的显示方式：auto（默认）、in-process 或 tmux。请参阅 选择显示模式	claude --teammate-mode in-process
--tmux	为 worktree 创建 tmux 会话。需要 --worktree。在可用时使用 iTerm2 原生窗格；传递 --tmux=classic 以使用传统 tmux	claude -w feature-auth --tmux
--tools	限制 Claude 可以使用的内置工具。使用 "" 禁用所有，"default" 表示全部，或工具名称如 "Bash,Edit,Read"	claude --tools "Bash,Edit,Read"
--verbose	启用详细日志记录，显示完整的逐轮输出	claude --verbose
--version, -v	输出版本号	claude -v
--worktree, -w	在隔离的 git worktree 中启动 Claude，位于 <repo>/.claude/worktrees/<name>。如果未给出名称，则自动生成一个	claude -w feature-auth

系统提示标志
Claude Code 提供四个标志用于自定义系统提示。所有四个都在交互和非交互模式下工作。
标志	行为	示例
--system-prompt	替换整个默认提示	claude --system-prompt "You are a Python expert"
--system-prompt-file	用文件内容替换	claude --system-prompt-file ./prompts/review.txt
--append-system-prompt	附加到默认提示	claude --append-system-prompt "Always use TypeScript"
--append-system-prompt-file	将文件内容附加到默认提示	claude --append-system-prompt-file ./style-rules.txt
--system-prompt 和 --system-prompt-file 互斥。附加标志可以与任一替换标志组合。
对于大多数用例，使用附加标志。附加保留 Claude Code 的内置功能，同时添加您的要求。仅当您需要对系统提示进行完全控制时，才使用替换标志。

内置命令
Claude Code 中可用的内置命令的完整参考。

在 Claude Code 中输入 / 可以查看所有可用命令，或输入 / 后跟任何字母来筛选。并非所有命令对每个用户都可见。某些命令取决于您的平台、计划或环境。例如，/desktop 仅在 macOS 和 Windows 上显示，/upgrade 和 /privacy-settings 仅在 Pro 和 Max 计划上可用，而当您的终端原生支持其快捷键时，/terminal-setup 会被隐藏。
Claude Code 还包括捆绑的 skills，如 /simplify、/batch、/debug 和 /loop，当您输入 / 时会与内置命令一起显示。要创建您自己的命令，请参阅 skills。
在下表中，<arg> 表示必需的参数，[arg] 表示可选参数。
命令	用途
/add-dir <path>	为当前会话期间的文件访问添加工作目录。大多数 .claude/ 配置不会从添加的目录中发现
/agents	管理 agent 配置
/btw <question>	提出快速附加问题，无需添加到对话中
/chrome	配置 Claude in Chrome 设置
/clear	清除对话历史记录并释放上下文。别名：/reset、/new
/color [color|default]	为当前会话设置提示栏颜色。可用颜色：red、blue、green、yellow、purple、orange、pink、cyan。使用 default 重置
/compact [instructions]	压缩对话，可选择性地提供焦点说明
/config	打开设置界面以调整主题、模型、输出样式和其他偏好设置。别名：/settings
/context	将当前上下文使用情况可视化为彩色网格。显示上下文密集型工具、内存膨胀和容量警告的优化建议
/copy [N]	将最后一个助手响应复制到剪贴板。传递数字 N 以复制第 N 个最新响应：/copy 2 复制倒数第二个。当存在代码块时，显示交互式选择器以选择单个块或完整响应。在选择器中按 w 将选择内容写入文件而不是剪贴板，这在 SSH 上很有用
/cost	显示令牌使用统计信息。有关订阅特定的详细信息，请参阅成本跟踪指南
/desktop	在 Claude Code Desktop 应用中继续当前会话。仅限 macOS 和 Windows。别名：/app
/diff	打开交互式差异查看器，显示未提交的更改和每轮差异。使用左/右箭头在当前 git 差异和单个 Claude 轮次之间切换，使用上/下浏览文件
/doctor	诊断并验证您的 Claude Code 安装和设置
/effort [low|medium|high|max|auto]	设置模型工作量级别。low、medium 和 high 在会话间保持。max 仅适用于当前会话，需要 Opus 4.6。auto 重置为模型默认值。不带参数时，显示当前级别。立即生效，无需等待当前响应完成
/exit	退出 CLI。别名：/quit
/export [filename]	将当前对话导出为纯文本。使用文件名时，直接写入该文件。不使用文件名时，打开对话框以复制到剪贴板或保存到文件
/extra-usage	配置额外使用量以在达到速率限制时继续工作
/fast [on|off]	切换快速模式开启或关闭
/feedback [report]	提交关于 Claude Code 的反馈。别名：/bug
/branch [name]	在此点创建当前对话的分支。别名：/fork
/help	显示帮助和可用命令
/hooks	查看工具事件的 hook 配置
/ide	管理 IDE 集成并显示状态
/init	使用 CLAUDE.md 指南初始化项目。设置 CLAUDE_CODE_NEW_INIT=1 以获得交互式流程，该流程还会引导您完成 skills、hooks 和个人内存文件
/insights	生成报告，分析您的 Claude Code 会话，包括项目领域、交互模式和摩擦点
/install-github-app	为存储库设置 Claude GitHub Actions 应用。引导您选择存储库并配置集成
/install-slack-app	安装 Claude Slack 应用。打开浏览器以完成 OAuth 流程
/keybindings	打开或创建您的快捷键配置文件
/login	登录到您的 Anthropic 账户
/logout	从您的 Anthropic 账户登出
/mcp	管理 MCP server 连接和 OAuth 身份验证
/memory	编辑 CLAUDE.md 内存文件，启用或禁用 auto-memory，并查看自动内存条目
/mobile	显示二维码以下载 Claude 移动应用。别名：/ios、/android
/model [model]	选择或更改 AI 模型。对于支持的模型，使用左/右箭头调整工作量级别。更改立即生效，无需等待当前响应完成
/passes	与朋友分享一周免费的 Claude Code。仅在您的账户符合条件时可见
/permissions	管理工具权限的允许、询问和拒绝规则。打开交互式对话框，您可以按范围查看规则、添加或删除规则、管理工作目录，以及查看最近的自动模式拒绝。别名：/allowed-tools
/plan [description]	直接从提示进入 Plan Mode。传递可选描述以进入 Plan Mode 并立即开始该任务，例如 /plan fix the auth bug
/plugin	管理 Claude Code plugins
/powerup	通过带有动画演示的快速交互式课程发现 Claude Code 功能
/pr-comments [PR]	获取并显示来自 GitHub pull request 的评论。自动检测当前分支的 PR，或传递 PR URL 或编号。需要 gh CLI
/privacy-settings	查看和更新您的隐私设置。仅对 Pro 和 Max 计划订阅者可用
/release-notes	查看完整的更改日志，最新版本最接近您的提示
/reload-plugins	重新加载所有活跃 plugins 以应用待处理的更改，无需重启。报告每个已重新加载组件的计数并标记任何加载错误
/remote-control	使此会话可从 claude.ai 进行远程控制。别名：/rc
/remote-env	为使用 --remote 启动的网络会话配置默认远程环境
/rename [name]	重命名当前会话并在提示栏上显示名称。不使用名称时，从对话历史记录自动生成一个
/resume [session]	按 ID 或名称恢复对话，或打开会话选择器。别名：/continue
/review	已弃用。改为安装 code-review plugin：claude plugin install code-review@claude-plugins-official
/rewind	将对话和/或代码倒回到上一个点，或从选定的消息进行总结。请参阅 checkpointing。别名：/checkpoint
/sandbox	切换 sandbox mode。仅在支持的平台上可用
/schedule [description]	创建、更新、列出或运行 Cloud scheduled tasks。Claude 会以对话方式引导您完成设置
/security-review	分析当前分支上的待处理更改以查找安全漏洞。审查 git 差异并识别注入、身份验证问题和数据泄露等风险
/skills	列出可用的 skills
/stats	可视化每日使用情况、会话历史记录、连续记录和模型偏好
/status	打开设置界面（状态选项卡），显示版本、模型、账户和连接性。在 Claude 响应时工作，无需等待当前响应完成
/statusline	配置 Claude Code 的状态行。描述您想要的内容，或不带参数运行以从您的 shell 提示自动配置
/stickers	订购 Claude Code 贴纸
/tasks	列出并管理后台任务。也可用作 /bashes
/terminal-setup	为 Shift+Enter 和其他快捷键配置终端快捷键。仅在需要它的终端中可见，如 VS Code、Alacritty 或 Warp
/theme	更改颜色主题。包括浅色和深色变体、色盲友好（道尔顿化）主题和使用您终端颜色调色板的 ANSI 主题
/upgrade	打开升级页面以切换到更高的计划层级
/usage	显示计划使用限制和速率限制状态
/vim	在 Vim 和普通编辑模式之间切换
