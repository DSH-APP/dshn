package dev.dshn.core.ui.components

/**
 * Risk level for an ACP tool approval prompt (UI standard §11.4).
 *
 * - [LOW]: read-only operations (read / search / fetch). One-tap "Allow once".
 * - [MEDIUM]: file edits, or a single read-only command verified against the allowlist. One-tap "Allow once".
 * - [HIGH]: delete, move, device control, sandbox escalation, or any non-allowlisted command execution.
 *   Requires holding for 900 ms (or two taps in assistive / keyboard mode).
 */
enum class ApprovalRiskLevel {
    LOW,
    MEDIUM,
    HIGH
}

data class ApprovalRiskAssessment(
    val level: ApprovalRiskLevel,
    val reasonZh: String,
    val reasonEn: String
)

/**
 * Pure risk classifier implementing UI standard §11.4:
 *
 * 1. Read / search / fetch → LOW.
 * 2. Edit → MEDIUM.
 * 3. Delete, move, device control, or sandbox escalation → HIGH.
 * 4. Execution (running commands) defaults to HIGH; it drops to MEDIUM only when all three conditions hold:
 *    - exactly one command (no line breaks);
 *    - contains none of `;`, `|`, `&`, `$`, backtick, `>`, `<`, `(`, `)`, NUL;
 *    - the command name is in the strict read-only allowlist (e.g. `ls`, `cat`, `du`, `git status`).
 */
object ApprovalRiskClassifier {

    private val FORBIDDEN_SHELL_CHARS = charArrayOf(';', '|', '&', '$', '`', '>', '<', '(', ')', '\n', '\r', '\u0000')

    private val READ_TOOLS = setOf(
        "read", "read_file", "read_image", "view", "glob", "grep", "search", "find_files",
        "web_search", "web_fetch", "fetch", "skill", "cordis_inspect", "document_render",
        "todo_write", "get_goal", "job_list", "job_output", "schedule_list", "schedule_view",
        "team_task_list", "team_task_get",
        "list_agents", "list_session", "list_workspace", "list_subagent_models", "list_host",
        "session_search", "session_trace", "session_event_read", "session_event_search", "session_event_trace",
        "list_mcp_resources", "list_mcp_resource_templates", "read_mcp_resource",
        "load_workspace_dependencies", "lsp",
        "device_info", "device_sensors", "device_root_status"
    )

    private val EDIT_TOOLS = setOf(
        "write", "write_file", "edit", "edit_file", "str_replace_editor", "apply_patch",
        "exit_plan_mode", "present",
        "create_goal", "update_goal", "goal", "schedule_create", "schedule_edit",
        "team_task_create", "team_task_update", "document_convert", "document_recalculate",
        "subagent", "subagent_fork", "send_message", "wait_agent", "workflow", "ralph",
        "enter_worktree", "exit_worktree", "change_host"
    )

    private val HIGH_RISK_TOOLS = setOf(
        "delete", "delete_file", "remove", "rm", "move", "move_file", "mv", "rename",
        "job_kill", "interrupt_agent",
        "device_tap", "device_swipe", "device_input", "device_global_action",
        "device_adb_exec", "device_root_exec",
        "device_virtual_display_open", "device_virtual_display_action",
        "device_screenshot", "device_screen_tree"
    )

    private val EXECUTE_TOOLS = setOf(
        "bash", "sh", "zsh", "pwsh", "powershell", "shell", "exec", "execute",
        "run_command", "run_code", "terminal", "ptc", "command"
    )

    /** Commands that cannot modify files or system state when redirection & chaining are absent. */
    private val READ_ONLY_COMMANDS = setOf(
        "ls", "ll", "la", "cat", "head", "tail", "du", "df", "pwd", "whoami", "id",
        "uname", "date", "uptime", "wc", "stat", "file", "which", "type", "dirname",
        "basename", "realpath", "readlink", "tree", "rg", "grep", "egrep", "fgrep",
        "free", "ps", "env", "printenv", "echo", "printf", "md5sum", "sha256sum",
        "sha1sum", "cksum", "diff", "cmp", "nl", "cut", "uniq", "strings", "hexdump",
        "xxd", "od", "lsblk", "lscpu", "nproc", "getconf"
    )

    private val READ_ONLY_GIT_SUBCOMMANDS = setOf(
        "status", "log", "diff", "show", "rev-parse", "ls-files", "describe", "shortlog", "blame"
    )

    private val VERSION_ONLY_COMMANDS = setOf(
        "node", "npm", "pnpm", "yarn", "python", "python3", "dsh", "git", "cargo", "rustc", "java", "go"
    )

    fun classify(
        toolKind: String? = null,
        toolName: String? = null,
        command: String? = null,
        requestedSandboxMode: String? = null,
        rawInputPreview: String? = null
    ): ApprovalRiskAssessment {
        val normMode = requestedSandboxMode?.trim()?.lowercase().orEmpty()
        if (normMode.contains("danger") || normMode.contains("full-access") || normMode.contains("root")) {
            return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.HIGH,
                reasonZh = "高风险 · 请求更高系统权限",
                reasonEn = "High risk · Elevated permissions"
            )
        }

        val normName = toolName?.trim()?.lowercase().orEmpty()
        val normKind = toolKind?.trim()?.lowercase().orEmpty()

        // Device bridge control tools are always high risk even if ACP kind is "other".
        if (normName.startsWith("device_") && normName !in READ_TOOLS) {
            return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.HIGH,
                reasonZh = "高风险 · 设备控制操作",
                reasonEn = "High risk · Device control"
            )
        }
        if (normName in HIGH_RISK_TOOLS) {
            return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.HIGH,
                reasonZh = highReasonZhFor(normName, normKind),
                reasonEn = highReasonEnFor(normName, normKind)
            )
        }

        // Explicit ACP tool kind (when provided and specific).
        when (normKind) {
            "delete", "move" -> return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.HIGH,
                reasonZh = highReasonZhFor(normName, normKind),
                reasonEn = highReasonEnFor(normName, normKind)
            )
            "execute" -> return classifyExecute(command)
            "read", "search", "fetch", "think" -> return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.LOW,
                reasonZh = "低风险 · 只读查询",
                reasonEn = "Low risk · Read-only"
            )
            "edit" -> return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.MEDIUM,
                reasonZh = "中风险 · 修改文件",
                reasonEn = "Medium risk · Edit files"
            )
        }

        // Fallback on concrete DSH tool names (DSH dsh-acp currently sends kind="other").
        return when {
            normName in EXECUTE_TOOLS -> classifyExecute(command)
            normName in READ_TOOLS -> ApprovalRiskAssessment(
                level = ApprovalRiskLevel.LOW,
                reasonZh = "低风险 · 只读查询",
                reasonEn = "Low risk · Read-only"
            )
            normName in EDIT_TOOLS -> {
                // apply_patch can delete or rename files; inspect its preview when present.
                val preview = rawInputPreview.orEmpty()
                if (normName == "apply_patch" && (preview.contains("*** Delete File:") || preview.contains("*** Move to:"))) {
                    ApprovalRiskAssessment(
                        level = ApprovalRiskLevel.HIGH,
                        reasonZh = "高风险 · 补丁含删除或移动文件",
                        reasonEn = "High risk · Patch deletes or moves files"
                    )
                } else {
                    ApprovalRiskAssessment(
                        level = ApprovalRiskLevel.MEDIUM,
                        reasonZh = "中风险 · 修改文件",
                        reasonEn = "Medium risk · Edit files"
                    )
                }
            }
            !command.isNullOrBlank() -> classifyExecute(command)
            else -> ApprovalRiskAssessment(
                level = ApprovalRiskLevel.MEDIUM,
                reasonZh = "中风险 · 需要确认",
                reasonEn = "Medium risk · Needs confirmation"
            )
        }
    }

    /**
     * Classifies a shell / execution command: HIGH by default, MEDIUM only if it is a single
     * read-only allowlisted command without chaining, piping, expansion, or redirection.
     */
    fun classifyExecute(command: String?): ApprovalRiskAssessment {
        if (isSafeReadOnlyCommand(command)) {
            return ApprovalRiskAssessment(
                level = ApprovalRiskLevel.MEDIUM,
                reasonZh = "中风险 · 只读命令",
                reasonEn = "Medium risk · Read-only command"
            )
        }
        return ApprovalRiskAssessment(
            level = ApprovalRiskLevel.HIGH,
            reasonZh = "高风险 · 执行命令",
            reasonEn = "High risk · Execute command"
        )
    }

    fun isSafeReadOnlyCommand(command: String?): Boolean {
        val raw = command?.trim() ?: return false
        if (raw.isEmpty()) return false
        if (raw.any { it in FORBIDDEN_SHELL_CHARS }) return false
        // Reject backslash line continuations / escape tricks outside simple args.
        if (raw.contains("\\\n") || raw.contains("\\\r")) return false

        val tokens = splitSimpleTokens(raw) ?: return false
        if (tokens.isEmpty()) return false

        // Reject inline env assignments like FOO=bar cmd or LD_PRELOAD=...
        val cmd = tokens[0]
        if ('=' in cmd || '/' in cmd || '\\' in cmd) return false

        if (cmd in READ_ONLY_COMMANDS) {
            return true
        }
        if (cmd == "git") {
            val sub = tokens.getOrNull(1) ?: return false
            if (sub in READ_ONLY_GIT_SUBCOMMANDS) return true
            if (sub == "branch") {
                val args = tokens.drop(2)
                return args.isEmpty() || args.all { it in setOf("-a", "--all", "-r", "--remotes", "-v", "-vv", "--list", "--show-current") }
            }
            if (sub == "tag") {
                val args = tokens.drop(2)
                return args.isEmpty() || args.all { it in setOf("-l", "--list") }
            }
            return false
        }
        if (cmd in VERSION_ONLY_COMMANDS) {
            return tokens.size == 2 && tokens[1] in setOf("-v", "-V", "--version")
        }
        return false
    }

    /** Simple whitespace/quote splitter that returns null on unclosed quotes. */
    private fun splitSimpleTokens(input: String): List<String>? {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quote: Char? = null
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                quote != null -> {
                    if (c == quote) {
                        quote = null
                    } else {
                        cur.append(c)
                    }
                }
                c == '\'' || c == '"' -> quote = c
                c.isWhitespace() -> {
                    if (cur.isNotEmpty()) {
                        out.add(cur.toString())
                        cur.clear()
                    }
                }
                else -> cur.append(c)
            }
            i++
        }
        if (quote != null) return null
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private fun highReasonZhFor(normName: String, normKind: String): String = when {
        normKind == "delete" || normName in setOf("delete", "delete_file", "remove", "rm") -> "高风险 · 删除后可能无法恢复"
        normKind == "move" || normName in setOf("move", "move_file", "mv", "rename") -> "高风险 · 移动或重命名文件"
        normName == "job_kill" -> "高风险 · 终止后台任务"
        else -> "高风险 · 设备控制操作"
    }

    private fun highReasonEnFor(normName: String, normKind: String): String = when {
        normKind == "delete" || normName in setOf("delete", "delete_file", "remove", "rm") -> "High risk · Deletion may be irreversible"
        normKind == "move" || normName in setOf("move", "move_file", "mv", "rename") -> "High risk · Moves or renames files"
        normName == "job_kill" -> "High risk · Stops a background job"
        else -> "High risk · Device control"
    }
}
