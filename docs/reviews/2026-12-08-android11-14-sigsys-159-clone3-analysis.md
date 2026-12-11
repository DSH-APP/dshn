# Android 11–14 容器进程 `exit=159 (SIGSYS)` 故障诊断与修复审查报告（2026-12-08）

- **文档状态**：✅ 已审查确认（策略 `1A + 2A`）并完成 `0.4.0-rc.5` 编译与容器系统调用级验证（待 Android 11–14 实机回归闭环）
- **触发来源**：外部真机用户反馈（`vivo V2136A` / Android 14 / API 34，运行 `DSHN 0.4.0-rc.4`）
- **关联历史记录**：[docs/device-tests/2026-11-21-tablet-android11/README.md](../device-tests/2026-11-21-tablet-android11/README.md)（Android 11 平板，同样表现为 `node -v` 通过、其余 JS 检查全部 `exit=159`）
- **核心结论**：**已确证为 Android 11–14（API 30–34）系统 `seccomp-bpf` 拦截 `clone3(435)` 导致的 `SIGSYS` 强杀**，而非安装包损坏、解压失败或用户配置错误。此前 2026-11-21 报告中“推测 Android 12+ 已放行 `clone3`”的假设已被 AOSP 官方源码证伪——**`clone3` 直到 Android 15（API 35）才加入 AOSP 应用 `seccomp` 白名单**。

---

## 一、用户反馈原始证据整理

### 1.1 设备与运行态摘要

| 项 | 值 | 解读 |
|---|---|---|
| 机型 | `vivo V2136A`（vivo iQOO 8，骁龙 888 / SM8350） | 常见 Android 14 存量机型 |
| 系统 | Android **14**（`sdkInt = 34`） | 处于 API 30–34 区间 |
| APK 指纹 | `131571087:1796730501071` | 大小 `131,571,087` B，与 `DSHN-0.4.0-rc.4-release.apk` 一致 |
| 离线环境版本 | `0.3.2-u24.04.5-n24.22.3-dsh0.2.2-rc.5-pnpm10.34.9-acp-glibc` | `rootfsReady = true`，`dshVersion = 0.2.2-rc.5`，`nodeVersion = v24.22.3` |
| `/opt/dshn/*` 桥接资产 | 6 个文件 SHA-256 全部就绪（`dshn-bridge.patch.yml`、`dshn-dns-preload.cjs`、`dshn-session-bridge.mjs`、`dshn-mcp-relay.mjs`、`dshn-pty-runner.mjs`、`dshn-mcp-relay`） | 解压与完整性校验均无异常 |
| 权限与桥接开关 | `permissionTier = workspace-write`，`bridgeEnabled = false`，`hasApiKey = false` | 设备桥未开启，与本次崩溃无关 |
| 运行时状态 | `state = ERROR`，`restartCount = 4`，`bridgePingOk = false` | 触发 60s 内崩溃重启上限 |
| 错误详情 | `ACP initialize failed: Job was cancelled` | 日志连续出现 `[watchdog] Unexpected exit: ACP stdout closed: EOF` |

### 1.2 应用内「运行环境自检」截图结果

| 自检项 | 结果 | 实际执行命令（`EnvManager.runSelfTest`） | 返回详情 |
|---|---|---|---|
| `rootfs_layout` | ✅ 通过 | 检查 `bin/sh`、`opt/node24/bin/node`、`opt/dshn/dshn-session-bridge.mjs` | `ubuntu rootfs + opt/dshn ready` |
| `node_runtime` | ✅ 通过 | `/opt/node24/bin/node -v` | `v24.22.3 (>= 24.9.0)` |
| `dsh_and_bridge_syntax` | ❌ 失败 | `/opt/node24/bin/node --check /opt/dshn/dshn-session-bridge.mjs` | **`exit=159`**（stderr 为空） |
| `node_pty` | ❌ 失败 | `/opt/node24/bin/node --input-type=module -e <ptyProbeScript>` | **`exit=159`**（stderr 为空） |
| `dns_deepseek_api` | ❌ 失败 | `/opt/node24/bin/node -e <dnsLookupScript>` | **`exit=159`**（stderr 为空） |

### 1.3 反馈原始诊断 JSON（已核对不含任何密钥或个人隐私）

```json
{
  "exportedAtMs": 1796730925560,
  "androidRelease": "14",
  "sdkInt": 34,
  "model": "vivo V2136A",
  "hasApiKey": false,
  "permissionTier": "workspace-write",
  "bridgeEnabled": false,
  "allowAccessibilityRead": false,
  "allowAccessibilityControl": false,
  "allowAdbBridge": false,
  "allowRootBridge": false,
  "rootPolicyMode": "ALLOWLIST_ONLY",
  "rootStatus": "NO_SU_BINARY",
  "rootSuDetected": false,
  "rootManagerHint": "",
  "targetDshVersion": "0.2.2-rc.5",
  "requirePerCallConfirmation": true,
  "accessibilityConnected": false,
  "manifest": {
    "schemaVersion": 1,
    "assetBundleHash": "430e9d762bd274915c69c8c91685db4610687282225b4b01428ee47cb19f77d4",
    "apkFingerprint": "131571087:1796730501071",
    "bundledEnvVersion": "0.3.2-u24.04.5-n24.22.3-dsh0.2.2-rc.5-pnpm10.34.9-acp-glibc",
    "dshVersion": "0.2.2-rc.5",
    "nodeVersion": "v24.22.3",
    "rootfsReady": true,
    "lastSelfTestPassed": false
  },
  "runtimeStatus": {
    "state": "ERROR",
    "detail": "ACP initialize failed: Job was cancelled",
    "restartCount": 4,
    "activePrompts": 0,
    "occupiedSessions": [],
    "dshVersion": "0.2.2-rc.5",
    "nodeVersion": "v24.22.3",
    "rootfsReady": true,
    "bridgePingOk": false,
    "permissionMode": "workspace-write",
    "imagePromptSupported": false
  },
  "recentLogs": [
    "[supervisor] Starting runtime...",
    "[acp] initialize failed: Job was cancelled",
    "[watchdog] Unexpected exit: ACP stdout closed: EOF",
    "[supervisor] Starting runtime...",
    "[acp] initialize failed: Job was cancelled"
  ]
}
```

---

## 二、根因证据链（逐层核验）

### 证据 1：`exit=159` = `128 + 31 (SIGSYS)`
- Linux 进程被信号终止时的 shell 退出码为 `128 + signum`。
- `159 - 128 = 31` = **`SIGSYS`（Bad system call）**。
- Android 的 App 进程从 Zygote 继承 `seccomp-bpf` 白名单过滤器（AOSP `bionic/libc/seccomp/seccomp_policy.cpp`），默认对所有不在白名单内的系统调用返回 **`SECCOMP_RET_TRAP`**。

### 证据 2：AOSP 官方 `bionic` 源码差异（Android 14 vs Android 15）
直接比对 AOSP 官方仓库中 `platform/bionic` 的 `libc/SECCOMP_ALLOWLIST_COMMON.TXT`、`libc/SYSCALLS.TXT` 与 `libc/seccomp/seccomp_policy.cpp`：

- **`android14-release`（API 34）**：
  - `SECCOMP_ALLOWLIST_COMMON.TXT` 中**没有** `clone3`（仅有 `membarrier`）。
  - `SYSCALLS.TXT` 中有 `close_range`、`statx`、`pidfd_*`，**没有** `clone3`、`rseq`、`io_uring_*`。
- **`android15-release`（API 35）** 新增条目（ARM64 相对 Android 14 **唯一**新增的应用白名单系统调用）：
  ```text
  # Since Linux 5.3, not in glibc. Not used by bionic, but increasingly
  # likely to be useful as new features are added. In particular, cgroups
  # support seems potentially useful for Android (though the struct that
  # changes size over time is obviously problematic).
  pid_t clone3(clone_args*, size_t) all
  ```
- **直接推论**：
  - Android **15 / 16 / 17**（如 `vivo V2352A` Android 16、`vivo V2618A` Android 17）的 Zygote 白名单**放行 `clone3(435)`**。
  - Android **11 / 12 / 13 / 14**（API 30–34，含本次 `vivo V2136A` Android 14 与 2026-11-21 Android 11 平板）的 Zygote 白名单均**拦截 `clone3(435)`**。

### 证据 3：为何 `node -v` 通过，但 `node --check` / `node -e` / `dsh` 全挂 `159`
- `node -v` 在解析命令行参数阶段打印版本号后立即 `return 0`，**不初始化 V8 平台线程池、不调用 `pthread_create()`**。
- `node --check`、`node -e` 以及 `dsh --profile acp` 在进入 V8 / libuv 初始化阶段即调用 **`pthread_create()`** 创建工作线程。
- Ubuntu 24.04 使用 **`glibc 2.39`**，其 `nptl/pthread_create.c` 的线程创建序列为：
  1. 先经内部内联 `rt_sigprocmask` 调用 `__libc_signal_block_all(&original_sigmask)`，**屏蔽包括 `SIGSYS` 在内的全部信号**（该调用为 `libc` 内部内联 `svc #0`，不经过 `LD_PRELOAD` 的 `pthread_sigmask` / `sigprocmask` 符号钩子）。
  2. 在 `SIGSYS` 被屏蔽的状态下，调用内部静态函数 `__clone3`（`sysdeps/unix/sysv/linux/aarch64/clone3.S`），发起内联 `svc #0`（`x8 = 435`）。
  3. Android 11–14 的 `seccomp` 过滤器命中默认分支 `SECCOMP_RET_TRAP`；Linux 内核（`seccomp_send_sigsys` → `force_sig_seccomp`）检测到目标线程已屏蔽 `SIGSYS`，**绕过所有用户态 `SIGSYS` 信号处理器，直接强制重置为 `SIG_DFL` 并杀掉整个进程**，返回 `exit=159` 且无任何 stderr。

### 证据 4：`bxroot v0.2.5` 源码核查（`livepatch.c` 与 `clone3_guard.c`）
核查当前 vendored 的上游 [`qiannianhuanxiang/bxroot`](https://github.com/qiannianhuanxiang/bxroot)（`v0.2.5`，见 `vendor/bxroot/PROVENANCE.md`）源码：

1. `src/runtime/sigsys.c`：虽然注册了 `SIGSYS` 处理器并钩住了导出的 `pthread_sigmask`/`sigprocmask`，但无法阻止 `glibc` 在 `pthread_create` 内部用内联 `svc` 屏蔽 `SIGSYS` 后再发起内联 `clone3`。
2. `src/runtime/syscall_guard.c`：仅接管 `syscall()` 导出符号，拦截 `io_uring` 家族（`425/426/427`）返回 `ENOSYS`，同样拦不到 `glibc` 内部内联 `clone3`。
3. `src/runtime/livepatch.c`：对 `libc.so.6` 可执行段做指令级热补丁，但 **`g_scan_nrs` 仅包含 `{ 99 (set_robust_list), 293 (rseq) }`**，**不包含 `435 (clone3)`**。
4. `src/runtime/clone3_guard.c`（未参与构建的实验记录）：
   - 作者当时测试机本身放行 `clone3`（见 `test/clone3/seccomp_block_clone3.c` 注释：“本环境 seccomp 并不拦 clone3”）。
   - 作者曾尝试覆盖导出符号 `__clone3`（因内部调用不走 PLT 失败），又曾尝试在 `livepatch.c` 里把 `clone3` 同样中和为 **`MOV_X0_0`（`mov x0, #0`）**，触发了 `glibc` 的 `allocatestack.c` 断言后放弃。
   - **触发 `allocatestack.c` 断言的精确原因**：在 aarch64 `glibc 2.39` 的 `clone3.S` 中，指令序列为：
     ```asm
     mov x8, #435            ; __NR_clone3
     svc #0                  ; 0xd4000001
     cmn x0, #4095           ; 返回值是否在 [-4095, -1]（错误码区间）
     b.hs SYSCALL_ERROR      ; 若是错误码，置 errno = -x0 并返回 -1
     cbz x0, thread_start    ; ★ 若 x0 == 0，代表当前处于新子线程！直接跳子线程入口！
     ret                     ; 父线程返回子线程 tid
     ```
     将 `svc #0` 替换为 `mov x0, #0`（`0xd2800000`）会使父线程误走 `cbz x0, thread_start` 子线程分支导致踩栈崩溃；
     而实际上 **`livepatch.c` 中已经预定义了 `#define MOV_X0_ENOSYS 0x928004a0u`（`movn x0, #37`，即 `mov x0, #-38 = -ENOSYS`）**，目前没有任何站点使用。若将 `clone3(435)` 的 `svc #0` 替换为 **`MOV_X0_ENOSYS`**：
     - `cmn x0, #4095` 命中错误分支 → `SYSCALL_ERROR` 设 `errno = ENOSYS (38)` 并返回 `-1`；
     - `glibc 2.39` 的 `create_thread()` 收到 `-1 / ENOSYS` 后，**按既定老内核兼容路径自动回退到 `clone(2)`（系统调用 220）**，而 `clone(2)` 在 Android 11–17 全版本白名单内均被放行。

---

## 三、顺带暴露的 DSHN 应用侧可观测性与防御缺口

本次反馈同时暴露了 DSHN 侧三个值得同步改进的问题：

1. **崩溃日志丢弃真实退出码**（`core/runtime/src/main/java/dev/dshn/app/runtime/RuntimeSupervisor.kt`）：
   - `dsh` 被 `SIGSYS(159)` 秒杀后，监督器只记录了 `[acp] initialize failed: Job was cancelled` 与 `[watchdog] Unexpected exit: ACP stdout closed: EOF`，未记录 `proc.exitValue()`（`159`），导致排障只能靠用户去运行环境页做自检才看到 `exit=159`。
   - 面对不可自愈的 `exit=159`，监督器仍会执行 4 次无意义的重启循环才进入 `ERROR`。
2. **自检失败文案缺乏语义说明**（`core/runtime/src/main/java/dev/dshn/app/runtime/EnvManager.kt`）：
   - `runSelfTest()` 仅展示裸字符串 `exit=159`，未提示这是系统 `seccomp` 拦截信号（`SIGSYS`）。
3. **缺少防御性 `UV_USE_IO_URING=0`**（`core/runtime/src/main/java/dev/dshn/app/runtime/ContainerLauncher.kt`）：
   - 目前依赖 `bxroot` 的 `syscall_guard` 拦截 `425–427`；在 `ContainerLauncher.environment()` 中显式默认注入 `UV_USE_IO_URING=0` 可从 libuv 源头规避 `io_uring` 探测，零副作用。

---

## 四、待审查的修复方案与风险评估

以下方案供二次确认与审查，确认后再进入实施：

### 方案 A（推荐 · 根治 Android 11–14 兼容性）：`bxroot` `livepatch` 增加 `clone3(435) → MOV_X0_ENOSYS`
1. **核心改动（`bxroot/src/runtime/livepatch.c`）**：
   - 将 `g_scan_nrs` 扩展为结构体数组 `{ nr, insn }`：
     - `99 (set_robust_list)` → `MOV_X0_0`（保持原行为不变）
     - `293 (rseq)` → `MOV_X0_0`（保持原行为不变）
     - `435 (clone3)` → **`MOV_X0_ENOSYS` (`0x928004a0u`)**（仅当命中 `PR_GET_SECCOMP == 2` 或环境变量 `BXROOT_PATCH_CLONE3=1` 时启用；建议在 Android `SDK < 35` 下由 DSHN 自动传入 `BXROOT_PATCH_CLONE3=1`，或直接在 `PR_GET_SECCOMP == 2` 时启用——需在审查时敲定门控粒度）。
   - **关键审查点（指令形态与安全边界）**：
     - 须核对当前离线包 Ubuntu 24.04 `libc.so.6`（`glibc 2.39`）中 `objdump -d` 的 `clone3` 实际指令序列，确认 `mov x8, #435` 到 `svc #0` 的距离在 `LP_SCAN_WINDOW (12)` 之内，且中间无分支/改写 `x8` 指令；
     - 须确认 `libc.so.6` 中是否存在其他 `mov x8, #435` 站点（除 `__clone3` 外，是否被 `posix_spawn` / `_Fork` 等直接内联），且每个站点紧随 `svc #0` 之后都是标准的错误码检查（`cmn x0, #4095`）+ `clone(2)` 回退路径；
     - 须通过上游 `bxroot` 已有测试 + **新增 `SECCOMP_RET_TRAP`（阻断 `435`）真机/容器对抗测试**（注意：上游 `test/clone3/seccomp_block_clone3.c` 用的是 `SECCOMP_RET_ERRNO`，不足以模拟 Android 14 的 `SECCOMP_RET_TRAP`！测试必须用 `SECCOMP_RET_TRAP` 拦截 `435` 验证 `pthread_create` + `node -e` + `node-pty` + `dsh --profile acp` 全绿）。
2. **上游协同与供应链合规（对照 `vendor/bxroot/PROVENANCE.md`）**：
   - **路径 A1（最快本地验证 → 上游 PR）**：在本地 fork `bxroot` 应用上述小补丁，按 16 KB 页对齐编译 `libbxroot-runtime.so`，记录完整源码 commit、编译参数与 SHA-256 到 `vendor/bxroot/PROVENANCE.md`，并向上游 `qiannianhuanxiang/bxroot` 提交 PR（待上游发布新 tag 后再切回官方 release tarball）。
   - **路径 A2（纯等待上游合入后再更新）**：先提 Issue / PR 给 `qiannianhuanxiang/bxroot`，待官方 release 后按 `PROVENANCE.md` 原流程更新；期间文档明确标注当前 RC 仅支持 Android 15+。

### 方案 B（无论选 A1 还是 A2 均建议立即落地）：DSHN 运行时诊断与防御加固
1. `ContainerLauncher.kt`：默认环境变量新增 `UV_USE_IO_URING=0`。
2. `RuntimeSupervisor.kt`：子进程异常退出时采集并记录真实 `exitCode`；若为 `159`，停止自动重启循环并输出可读中文/英文错误（`容器进程被系统 seccomp 拦截 (exit=159 / SIGSYS)`）。
3. `EnvManager.kt`：`runSelfTest()` 遇到 `exit=159` 时附带 `SIGSYS / Android seccomp` 说明。

---

## 五、二次确认与审查清单（供决策）

- [ ] **复核 AOSP 结论**：确认 `android14-release` 与 `android15-release` 的 `SECCOMP_ALLOWLIST_COMMON.TXT` 差异（`clone3` 为 Android 15 才新增）。
- [ ] **复核容器内 `libc.so.6` 反汇编**：对内置 Ubuntu 24.04.5 的 `libc.so.6` 做 `objdump -d`，逐一核对所有 `mov x8, #435`（`0xd2803668`）站点与后续错误回退逻辑。
- [ ] **门控策略拍板**：`clone3 → MOV_X0_ENOSYS` 是「所有 `PR_GET_SECCOMP == 2` 设备默认开启」还是「仅 `SDK < 35` 通过 `BXROOT_PATCH_CLONE3=1` 按需开启」（后者对已稳定的 Android 15–17 零影响，风险面最小）。
- [ ] **供应链策略拍板**：是否允许先以 MIT 源码自编 `libbxroot-runtime.so` 并在 `vendor/bxroot/PROVENANCE.md` 留痕（同时向上游提 PR），还是严格等待上游官方 release。
- [ ] **验证机安排**：除用 `SECCOMP_RET_TRAP(435)` 探针在现有测试机模拟验证外，是否联系反馈用户（`vivo V2136A` Android 14）或用之前的 Android 11 平板实机复测确认。
