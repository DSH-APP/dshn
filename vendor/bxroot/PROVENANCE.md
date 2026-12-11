# bxroot vendored 来源与安全审查记录

## 来源
- 项目：https://github.com/qiannianhuanxiang/bxroot （MIT 许可）
- 版本：**v0.2.5**（release 发布于 2026-11-03）
- 下载 URL：https://github.com/qiannianhuanxiang/bxroot/releases/download/v0.2.5/bxroot-v0.2.5-android-arm64.tar.gz
- 官方校验文件：https://github.com/qiannianhuanxiang/bxroot/releases/download/v0.2.5/SHA256SUMS.txt
- 审查日期：2026-11-12

## 完整性（双重校验）
- 外层 tarball SHA256：`58fa3cb280233e7e31350ffab33922aa5b4eb79d57cb2e75885feb55b5eacfd6`
  - 与官方 SHA256SUMS.txt **逐字匹配**；大小 842279 B 与 release 元数据一致
- 解包后内部 SHA256SUMS：8 个原生件 `sha256sum -c` **全部 OK**

## 包体审查
- 内容：8 个原生件 + docs（LICENSE/README/CHANGELOG）+ 构建元数据（VERSION/BUILD-NOTES/BUILD-METADATA/FILE-TYPES.txt/SHA256SUMS）
- **无可疑额外文件**（无脚本、无意外二进制）
- 架构：全部 **ELF 64-bit ARM aarch64**（llvm-readelf 确认）
- 页对齐：LOAD 段 Align = **0x4000（16KB）**，满足 Android 15+ 16KB 页设备要求
- 构建 profile：**default**（copyout_verified=0, claim_verified=0，SysV SHM 新建保守关闭，与上游 README 一致）

## 产物清单（→ app/src/main/jniLibs/arm64-v8a/）
| 文件 | 字节 | 类型 | 来源路径 |
|---|---|---|---|
| libbxroot.so | 715176 | 静态可执行（launcher，伪装 .so） | bin/libbxroot.so |
| libbxroot-runtime.so | 397808 | 共享库（LD_PRELOAD 钩子主体；v0.2.5 + PR #9 + `483193e` `BXROOT_PATCH_CLONE3=1`） | `BUILD_RUNTIME.sh -O2` |
| libbxroot-ulx.so | 691440 | static-pie（自研 ELF 加载器） | lib/ |
| libbxroot-linker.so | 18928 | 共享库 | lib/ |
| libbxroot-bridge.so | 19608 | 共享库（宿主/客户桥接） | lib/ |
| libbxroot-stub-loader.so | 19848 | 共享库（静态二进制 PT_INTERP 修补） | lib/ |
| libbxroot-enter.so | 37760 | PIE（native v3 guest 回入口） | bin/ |
| libbxroot-host.so | 8240 | 静态可执行（bx-host，重命名 .so 以便打包） | bin/bx-host |

## 2026-12-11 `libbxroot-runtime.so` 增量构建审查（Android 11–14 `clone3` 修复）
- **源码基线**：`qiannianhuanxiang/bxroot` `v0.2.5` + 已合并上游 PR #9（`276fdac` / `db47ff1`）+ 本地修复分支 `fix/android14-clone3-enosys` @ `483193e`（MIT 许可，待提上游 PR）。
- **变更内容**：`src/runtime/livepatch.c/.h` 与 `src/runtime/syscall_guard.c` 新增显式开关 `BXROOT_PATCH_CLONE3=1`，在 Android 11–14（API 30–34）上将 `libc.so.6` 内联 `clone3(435)` 改写为 `MOV_X0_ENOSYS (0x928004a0)` 并拦截 `syscall(435)` 返回 `-1/ENOSYS`，未开启时行为与原 `v0.2.5` 一致。
- **构建环境**：Docker `--platform linux/arm64` `ubuntu:24.04`（Ubuntu 24.04.5 LTS，GCC `13.3.0-6ubuntu2~24.04.1`，GLIBC `2.39-0ubuntu8.13`），执行原版 `BUILD_RUNTIME.sh -O2`（`default` profile：`copyout_verified=0, claim_verified=0`，零告警，1 次通过）。
- **校验结果**：
  - `SHA-256`：`54e17bae93805bd20fd410bb301cf24e864d36a1bfdd8eff2d67f2a8a759ba48`（`397,808` B）
  - ELF：`ELF64` / `DYN` / `AArch64`，全部 `LOAD` 段 `Align = 0x4000`（16 KB 对齐），`NEEDED` 仅 `[libc.so.6, ld-linux-aarch64.so.1]`，471 导出符号含 23/23 D4 符号与全部 native backend 符号。
  - 验证通过：`RUN_LIVEPATCH_SCAN.sh`、`RUN_LIVEPATCH_AUDIT.sh`（默认 3 站点；`BXROOT_PATCH_CLONE3=1` 精确 4 站点含 `clone3 -> 0x928004a0`）、全栈真实 DSHN 容器（Ubuntu 24.04.5 + Node `v24.22.3` + DSH `0.2.2-rc.5` + `node-pty`）`QEMU_STRACE=1` 实证 `clone3/435` 降至 `0`。

## 审查结论
**通过**。其余 7 个二进制件保持官方 `v0.2.5` 原件，`libbxroot-runtime.so` 为基于官方 MIT 源码的最小化增量构建并通过全部符号、16 KB 对齐与系统调用级验证；待上游官方发布包含该修复的新 release 后按规范切回官方 tarball。
bxroot 是用户态兼容运行时，**不是安全沙箱**（上游 README 明示）；威胁模型见设计文档 §8（agent 不可信、密钥出 bind 集）。

## 升级约定
待上游 `qiannianhuanxiang/bxroot` 发布含 `BXROOT_PATCH_CLONE3` 的官方 release 后，重新走完整官方 release 审查流程并更新本记录。