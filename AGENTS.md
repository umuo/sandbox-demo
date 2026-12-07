# AGENTS.md

本文件面向在本仓库工作的编程 Agent 与协作者，约定代码边界、Java 8 基线、安全红线与验证流程。

## 1. 项目概述

- **Maven 坐标**：`io.github.umuo:agent-sandbox-sdk`（当前版本 `1.0.0-SNAPSHOT`，当前开发分支 `jdk1.8`）。
- **项目定位**：面向 Java Agent 的跨平台操作系统级进程沙箱 SDK。调用方传入明确的 `executable`、`argv` 与不可变 `SandboxPolicy`，由操作系统内核/原生机制限制目标进程及其后代，**不依赖解析命令文本（Bash/CMD/PowerShell/Python 等）来判定安全性**。
- **三平台执行机制**：
  - **Linux**：`bubblewrap`（mount/user/PID/IPC/UTS namespace）+ classic-BPF seccomp 过滤（`DENY` 拒绝网络 socket，`ALLOW` 仍拒绝 `AF_UNIX` 与 `io_uring_setup`）。
  - **macOS**：Seatbelt（`/usr/bin/sandbox-exec` deny-default profile + `sandbox-exec -D` 传参）+ 可信探针预检 + Java 进程监督。
  - **Windows（默认零配置）**：当前普通用户 + `WRITE_RESTRICTED` token + 随机 capability SID + 临时 NTFS ACL + `DELETE` 限制 + kill-on-close Job Object（只支持 `ReadPolicy.HOST` 与 `NetworkPolicy.ALLOW`，拒绝 elevated 进程调用）。
  - **Windows（可选专用账户后端）**：`AgentSbxOffline` / `AgentSbxOnline` 专用账户 + DPAPI 加密口令 + SID 级 Windows Firewall 规则 + 版本化 worker JAR + 双层 Job Object（仅在显式配置 `windowsProductionHome(...)` 时启用）。

## 2. 范围克制与稳定优先（重要）

- **定位锁定为轻量级本地进程沙箱**：核心目标是保证当前已实现功能稳定、可靠、易用，而不是把 SDK 扩成重型容器/虚拟化平台。
- **禁止主动过度开发新功能**：除非用户明确提出需求，否则**不得**擅自新增重型子系统或后端（如 cgroup 控制器、VM 管理器、网络代理、多租户编排框架）、增加非必要的公共 API/配置开关，或主动推进 `docs/optimization-roadmap-jdk8.md` 中尚未确认立项的远期扩展项。
- **优先做稳、做小改动**：日常维护聚焦于 Bug 修复、守住安全红线、补齐回归测试、保持文档与实际代码一致，以及保障 JDK 8 基线与三平台 CI 通过。
- **尊重操作系统原生差异**：如实保留各平台机制的客观边界（例如 Windows 默认零配置后端专注防越界写、防删除与 Job 内存/进程数限额，不强求 `DECLARED_ONLY` 读取白名单），不为了“强行拉齐三平台能力”引入脆弱的 hack 或破坏零配置体验的重型依赖。

## 3. 目录与包结构

- `src/main/java/io/github/sandboxdemo/api/` 与 `sdk/`：**唯一对外稳定公共 API**（核心入口 `SandboxClient`、`SandboxRequest`、`SandboxPolicy`、`SandboxResult`、`SandboxRuntime`、`SandboxCapabilities`、`SandboxExecutionBudget` 等）。`maven-javadoc-plugin` 仅对外生成这两个包的 Javadoc。
- `src/main/java/io/github/sandboxdemo/core/`：内部公共执行语义（`PathPolicyValidator`、`EnvironmentPolicy`、`ProcessExecutor`、`ManagedExecution`、`LimitedOutput`、`OutputCallbacks`、`ResourceAdmission`、`Java8` 兼容工具等），无外部兼容性承诺。
- `src/main/java/io/github/sandboxdemo/platform/{linux,macos,windows}/`：三平台后端及 JNA/原生实现，无外部兼容性承诺。
- `src/main/java/io/github/sandboxdemo/demo/SandboxCli.java`：命令行演示/运维入口（`-all.jar` 的 `Main-Class`，包含 `status`、`run`、`demo`、`setup-windows`、`uninstall-windows`）。
- `src/test/java/io/github/sandboxdemo/`：JUnit 5 单元测试与三平台原生集成测试。
- `examples/sdk-consumer/`：独立的外部消费示例 Maven 工程（Java 8 基线，直接消费本地安装的 `1.0.0-SNAPSHOT`）。
- `docs/` 与 `mkdocs.yml`：MkDocs Material 文档站源码；`site/` 为构建产物，**禁止手工编辑**。
- `.github/workflows/ci.yml` 与 `.github/scripts/`：CI 矩阵、文档 Java 8 片段编译检查（`check-doc-examples.py`）、Windows 原生验收及证据门禁脚本。

## 4. 核心安全与设计红线

1. **Fail Closed（失败关闭）**：
   - 任何缺失前置条件、不支持的策略组合或环境异常都必须拒绝执行（如 `SandboxBackendUnavailableException` 或校验异常），**严禁降级为普通 `ProcessBuilder`** 或“先执行再记录警告”。
   - 典型必须拒绝的场景：Windows 默认后端请求 `NetworkPolicy.DENY` 或 `ReadPolicy.DECLARED_ONLY`；非 Windows 请求 `DeletionPolicy.DENY`；elevated 进程调用 Windows 默认后端；策略路径包含符号链接、reparse point、UNC 或非 NTFS 路径；未开启 PATH 搜索时使用非绝对路径可执行文件。
2. **诚实表达能力与回收证据**：
   - 保留如实的 `SandboxEnforcement`（Linux/macOS 为 `FULL`，Windows 为 `PARTIAL`）与资源回收状态。
   - **严禁**把未确认的回收（如 macOS `processes`、Windows `hostResources` 的 `UNKNOWN`）伪装成 `CONFIRMED`，也不得通过删除 `UNKNOWN` 分支或跳过原生测试来“提高通过率”。
3. **最小环境与默认脱敏**：
   - 子进程环境变量严格走 `EnvironmentPolicy` allowlist，不继承宿主 secrets（API Key、云凭据等）。
   - 异常与诊断默认脱敏，不暴露环境变量值和 stdin 正文。
4. **不可变策略与并发安全**：
   - `SandboxRequest` / `SandboxPolicy` 为一次执行的不可变快照；`SandboxClient` 支持多线程并发复用（共享执行预算 `SandboxExecutionBudget`，默认 32 个在途名额）。
5. **严格守住公共 API 边界**：
   - `api` 和 `sdk` 包不得泄露 `core`、`platform`、`demo` 或 JNA 内部类型；调整公共接口时必须同步保障 `examples/sdk-consumer` 可用。

## 5. Java 8 基线与代码规范

- **Java 8 兼容要求**：
  - POM 设定 `maven.compiler.release=8`，SDK 最低运行基线为 JDK 8。
  - **严禁**在主代码、测试、`examples/sdk-consumer` 及未标注版本的文档示例中使用 JDK 9+ API（例如 `Path.of`、`List.of`、`Set.of`、`Map.of`、`String.isBlank`、`String.repeat`、`Files.readString`、`Files.writeString`、`InputStream.readAllBytes`、`ProcessHandle` 等）。
  - 路径统一使用 `Paths.get(...)`；集合工厂、字符串、字节读取等统一复用 `io.github.sandboxdemo.core.Java8`。
- **代码风格与静态门禁**：
  - 使用 Spotless + `google-java-format`（`AOSP` 风格，4 空格缩进），自动清理未使用的 import、行尾空格并保留末尾换行。POM 会在 JDK 11+ 下自动激活 `modern-build-jdk` profile。
  - `mvn verify` 同时强制执行：`maven-enforcer-plugin`（Java >= 8、Maven >= 3.6.3、依赖收敛）、`maven-dependency-plugin:analyze-only`（`failOnWarning=true`）、`maven-javadoc-plugin` 与 `spotless:check`。
  - 修改 `api`/`sdk` 包的公开类型或注释时，确保 Javadoc 构建无错误。

## 6. 常用构建与验证命令

- **全量构建与检查（单元测试 + Enforcer + Javadoc + Spotless + 依赖分析）**：
  ```bash
  mvn clean verify
  ```
- **仅格式化代码**：
  ```bash
  mvn spotless:apply
  ```
- **安装本地 SNAPSHOT（供外部示例工程消费）**：
  ```bash
  mvn clean install
  # 快速跳过测试安装：mvn -DskipTests install
  ```
- **验证外部消费示例工程**（需先 `mvn install`）：
  ```bash
  mvn -f examples/sdk-consumer/pom.xml clean package
  ```
- **校验公开文档中的 Java 8 代码片段**（需先 `mvn compile`）：
  ```bash
  python3 .github/scripts/check-doc-examples.py
  ```
- **文档站严格构建**：
  ```bash
  .venv-docs/bin/python -m mkdocs build --strict
  ```
- **Windows 原生证据门禁脚本单元测试**：
  ```bash
  python3 -m unittest discover -s .github/scripts -p 'test_windows_native_evidence.py'
  ```
- **原生集成测试环境变量开关**（默认关闭，按需开启）：
  - 通用：`SANDBOX_RUN_PLATFORM_INTEGRATION=1`、`SANDBOX_RUN_LIFECYCLE_INTEGRATION=1`、`SANDBOX_RUN_OUTPUT_INTEGRATION=1`、`SANDBOX_RUN_READINESS_INTEGRATION=1`、`SANDBOX_RUN_ENVIRONMENT_INTEGRATION=1`、`SANDBOX_RUN_RESOURCE_INTEGRATION=1`
  - Windows 验收互斥开关：`SANDBOX_WINDOWS_DEFAULT_ACCEPTANCE=1`（普通用户默认后端）与 `SANDBOX_WINDOWS_PRODUCTION_TEST=1`（专用账户后端）**不能同时设置**。

## 7. 文档与 CI 同步约定

- 修改策略语义、平台行为、能力矩阵或限制时，需同步更新对应文档：`README.md`、`docs/SDK.md`、`docs/policy-model.md`、`docs/security-boundaries.md`、`docs/SECURITY.md` 与 `docs/platforms/{linux,macos,windows}.md`。
- 文档只把“当前代码已实现并验证”的能力写成保证；路线图、建议与历史记录（如 `docs/optimization-roadmap-jdk8.md`、`docs/agt-maintenance-progress.md`）必须明确区分。
- 新增包含 Java 代码示例的文档页面时，需同步更新 `.github/scripts/check-doc-examples.py` 的 `DOCUMENTS` 列表与宿主输入夹具。
- 新增、重命名或调整 Windows 原生必测方法时，需同步核对 `.github/scripts/windows-native-required.json`。
- **不要手工编辑或提交生成产物与本地目录**：`target/`、`site/`、`examples/*/target/`、`.venv-docs/`、`.sandbox-demo/`。
