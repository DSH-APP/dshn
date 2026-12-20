package dev.dshn.app.runtime

/**
 * Translates common runtime, ACP, network, HTTP, sandbox, seccomp, and Root errors into concise,
 * actionable Chinese (or English when [isZh] is `false`) while preserving a short original cue
 * when helpful for diagnostics.
 */
object ErrorLocalizer {

    private val INTERNAL_WRAPPER_PREFIXES = listOf(
        "Internal error: turn failed:",
        "Internal error:",
        "turn failed:",
        "Error:"
    )

    fun stripGenericPrefixes(raw: String): String {
        var cur = raw.trim()
        repeat(4) {
            val next = INTERNAL_WRAPPER_PREFIXES.firstNotNullOfOrNull { prefix ->
                if (cur.startsWith(prefix, ignoreCase = true)) {
                    cur.substring(prefix.length).trim()
                } else {
                    null
                }
            }
            if (next != null && next.isNotEmpty()) {
                cur = next
            } else {
                return cur
            }
        }
        return cur
    }

    fun localize(raw: String, isZh: Boolean = true): String {
        val original = raw.trim()
        if (original.isEmpty()) return original
        val core = stripGenericPrefixes(original)
        if (!isZh) return core

        val lower = core.lowercase()
        val rawSuffix = if (core.length <= 120) "（$core）" else ""

        return when {
            // Airplane mode / network / transport / DNS failures
            lower.contains("transport failed") ||
                lower.contains("could not reach") ||
                lower.contains("fetch failed") ||
                lower.contains("network error") ||
                lower.contains("networkerror") ||
                lower.contains("econnrefused") ||
                lower.contains("econnreset") ||
                lower.contains("enetunreach") ||
                lower.contains("ehostunreach") ||
                lower.contains("enotfound") ||
                lower.contains("eai_again") ||
                lower.contains("und_err_connect_timeout") ||
                lower.contains("und_err_socket") ||
                lower.contains("socket hang up") ->
                "网络请求失败：无法连接模型服务，请检查是否开启飞行模式、Wi-Fi/流量、VPN 或代理设置$rawSuffix"

            // Account & credentials
            lower.contains("sign in to deepseek") ||
                lower.contains("account_sign_in_required") ||
                lower.contains("account_token_invalid") ->
                "DeepSeek 官方账号登录已过期，请前往「设置 → 模型与 API Key」重新登录或改用 API Key"

            lower.contains("no credentials for provider") ||
                lower.contains("invalid api key") ||
                lower.contains("authentication fails") ||
                lower.contains("invalid_api_key") ||
                containsHttpCode(lower, 401) ||
                lower.contains("unauthorized") ->
                "鉴权失败：API Key 无效、已过期或未配置，请前往「设置 → 模型与 API Key」检查$rawSuffix"

            lower.contains("insufficient balance") ||
                lower.contains("insufficient_quota") ||
                lower.contains("quota exceeded") ||
                containsHttpCode(lower, 402) ->
                "账户余额或额度不足，请前往服务商控制台确认余额后重试$rawSuffix"

            containsHttpCode(lower, 403) || lower.contains("forbidden") ->
                "无权访问该模型或接口（HTTP 403），请检查账号权限或 API Key 范围$rawSuffix"

            lower.contains("model_not_found") ||
                lower.contains("model not found") ||
                (containsHttpCode(lower, 404) || lower.contains("not found")) && lower.contains("http") ->
                "接口地址或模型不存在（HTTP 404），请检查 Base URL 与模型名称$rawSuffix"

            containsHttpCode(lower, 429) ||
                lower.contains("rate limit") ||
                lower.contains("too many requests") ||
                lower.contains("overloaded") ->
                "请求过于频繁或服务端繁忙（429），请稍后重试$rawSuffix"

            containsHttpCode(lower, 500) ||
                containsHttpCode(lower, 502) ||
                containsHttpCode(lower, 503) ||
                containsHttpCode(lower, 504) ||
                lower.contains("internal server error") ||
                lower.contains("bad gateway") ||
                lower.contains("service unavailable") ||
                lower.contains("gateway timeout") ->
                "模型服务端暂时异常（5xx），请稍后重试$rawSuffix"

            // TLS / certificate issues
            lower.contains("unable_to_verify_leaf_signature") ||
                lower.contains("cert_") ||
                lower.contains("certificate") ||
                lower.contains("ssl") && lower.contains("error") ||
                lower.contains("tls") && lower.contains("error") ->
                "HTTPS 证书校验失败，请检查系统时间、VPN/抓包代理或自定义网关证书$rawSuffix"

            // Timeouts
            lower.contains("prompt_idle_timeout") ->
                "长时间无新输出，已自动停止本轮，可点击重试继续"

            lower.contains("timed out") ||
                lower.contains("timeout") ||
                lower.contains("aborterror") ||
                lower.contains("etimedout") ->
                "请求或命令超时，请检查网络连接或稍后重试$rawSuffix"

            // Sandbox / seccomp / chroot
            lower.contains("no sandbox backend is usable") ||
                (lower.contains("sandbox mode") && lower.contains("workspace-write")) ->
                "当前内核不支持沙箱后端（workspace-write），请在「设置 → 权限与工作区」切换为完全访问，或启用 Root chroot 模式"

            lower.contains("function not implemented") ||
                lower.contains("enosys") ||
                lower.contains("sigsys") ||
                lower.contains("exit=159") ->
                "系统内核或 seccomp 策略拦截了该操作（ENOSYS/SIGSYS）；如需完整 Linux 权限可启用「Root chroot」模式"

            lower.contains("no space left") || lower.contains("enospc") ->
                "手机存储空间不足，请清理空间后重试"

            lower.contains("eacces") ||
                lower.contains("operation not permitted") ||
                lower.contains("eperm") ||
                lower.contains("permission denied") ->
                "权限不足（EACCES/EPERM），请检查文件权限或确认是否已启用并授权 Root chroot$rawSuffix"

            lower.contains("enoent") || lower.contains("no such file or directory") ->
                "找不到指定文件或可执行程序（ENOENT）$rawSuffix"

            lower.contains("leaving no pressure budget") ||
                lower.contains("leaving no message budget") ||
                lower.contains("compaction-basic") && lower.contains("headroom") ->
                "模型上下文窗口不足以容纳 DSH 压缩预留（默认预留 65536 headroomTokens），请更新至最新 DSHN 或调大模型上下文 / 调小 maxTokens$rawSuffix"

            lower.contains("reasoning_effort") && lower.contains("not supported") ->
                "当前模型不支持所选的推理强度档位（请检查该模型的 reasoningEfforts 支持列表）$rawSuffix"

            // Context / safety / concurrency
            lower.contains("maximum context length") ||
                lower.contains("context_length") ||
                lower.contains("too many tokens") ||
                lower.contains("token limit") ->
                "对话内容超出模型上下文长度上限，请新建对话或精简内容后重试"

            lower.contains("content_refused") ||
                lower.contains("content_filter") ||
                lower.contains("content safety") ->
                "内容被安全策略拦截，请调整表述后重试$rawSuffix"

            lower.contains("already in flight") ->
                "上一轮请求仍在处理中，请稍候或先停止当前生成"

            lower.contains("job was cancelled") ->
                "任务已取消（可能因应用切后台或运行时重启中断）"

            // Runtime supervisor / lifecycle
            lower.contains("failed to acquire single-writer runtime lock") ->
                "运行环境锁已被占用，请稍后重试或停止后重启运行环境"

            lower.contains("asset staging failed") ->
                "运行环境资源准备失败，请前往「设置 → 运行环境」重试修复$rawSuffix"

            lower.contains("container rootfs or bxroot binary missing") ||
                lower.contains("container rootfs or node 24 runtime is not ready") ->
                "运行环境文件不完整，请前往「设置 → 运行环境」点击修复"

            lower.contains("crash loop detected") ->
                "运行环境连续崩溃，已停止自动重启，请查看诊断日志或切换回 bxroot / 修复环境"

            lower.contains("acp stdout closed") ||
                lower.contains("is not running") ||
                lower.contains("eof") && lower.contains("stdout") ->
                "后台运行环境已退出或尚未就绪，请重试或前往「设置 → 运行环境」重启$rawSuffix"

            // Root / su errors
            lower.contains("no su binary") ->
                "未检测到 su（请确认已安装 Magisk / KernelSU / APatch）"

            lower.contains("superuser denied") ||
                lower.contains("root authorization denied") ||
                lower.contains("root authorization was revoked") ->
                "Root 授权被拒绝或已撤销，请在 Root 管理器中重新授权"

            lower.contains("dshn_chroot_err") || lower.contains("exit=111") ->
                "Root chroot 启动失败：Ubuntu rootfs 缺少 /bin/sh，请在「设置 → 运行环境」点击修复"

            lower.contains("exit=112") || lower.contains("exit=113") || lower.contains("exit=114") ->
                "Root chroot 挂载失败（/dev、/proc、/sys 或工作区），请检查 Root 授权或切回 bxroot 模式$rawSuffix"

            else -> core
        }
    }

    private fun containsHttpCode(lower: String, code: Int): Boolean =
        Regex("""\b$code\b""").containsMatchIn(lower)
}
