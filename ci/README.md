# GitHub Actions 安卓模拟器测试（真实豆包）

用 GitHub 免费 x64 runner（带 /dev/kvm）跑安卓模拟器，装**真实豆包 App**
和 AI 智能体模块做自动化测试。不用假豆包。

## 关键事实（查证于 2026-12-25）

- **豆包现行版只有 arm64-v8a**，没有 x86_64 库、没有通用包
  （11.6.1 约 142MB、13.1.0 约 280MB、16.2.0 约 400MB，均为 arm64-v8a）。
- **x86_64 模拟器能装 arm64 应用**：`google_apis` x86_64 镜像（API 34–37）
  自带 `libndk_translation` 转译层，ABI 列表为 `x86_64,arm64-v8a`，
  arm64 原生库被实时转译执行。本方案选 API 34（稳定、转译成熟）。
- **arm64 模拟器在 x64 runner 上跑不了**：不是慢，是模拟器直接拒绝
  （`FATAL: Avd's CPU Architecture 'arm64' is not supported by the QEMU2
  emulator on x86_64 host`）。备选是 GitHub 的 `ubuntu-24.04-arm` runner
  （真 arm64 硬件、公开仓库免费、无 KVM，TCG 模拟开机约 5–10 分钟），
  本方案暂不用，转译路线先行。
- **豆包官网不给 APK 直链**（doubao.com/download 是 JS 页面，引导去应用商店）。
  CI 下载豆包需要一条可直连的 APK URL，见下方配置；脚本会校验包名
  必须是 `com.larus.nova` 才安装，防仿冒包。

## 能测到哪一步（诚实标注）

| 项目 | 能否测 | 说明 |
|---|---|---|
| JVM 单测 50 项 | ✅ | 暗号解析/护栏/文件通道/Agent 循环 |
| AI 智能体 APK 安装/启动/UI | ✅ | 截图存 artifact |
| 文件通道协议 | ✅ | adb shell 模拟守护进程，同一协议 |
| 真实豆包安装（转译） | ⚠️ 待首跑验证 | 转译层存在，但字节系应用可能有反模拟器/转译崩溃，首跑看结果 |
| 真实豆包启动到首屏/登录页 | ⚠️ 同上 | 截图 + logcat 存 artifact |
| 豆包登录后聊天闭环 | ❌ | CI 里没法扫码/收短信验证码；且海外 runner IP 可能触发风控/地区限制 |
| LSPosed 注入豆包 | ❌（本版） | 需 root 镜像 + Magisk + Zygisk + LSPosed 模块，CI 里用 rootAVD 类脚本可做但脆弱、耗时长，列为二期 |
| 指令回填/自动发送 | ❌ | 依赖注入 + 登录，二期/真机验证 |

## 文件

- `.github/workflows/emulator-test.yml` — workflow（手动触发 + 相关文件推送触发）
- `ci/run-jvm-tests.sh` — 50 项单测（依赖从 Maven Central 下载）
- `ci/build-agent.sh` — CI 内构建智能体 APK（debug 签名现场生成，
  本地 keystore 密码不进仓库）
- `ci/emulator-test.sh` — 模拟器内测试（装智能体、文件通道、装真实豆包）
- `ai-agent-app/` — 智能体源码（图标换矢量版，因二进制文件无法经连接器推送）
- `ai-agent-test/` — 单测源码

## 豆包 APK 地址配置（二选一）

1. 仓库 Settings → Secrets and variables → Actions → Variables，
   新增 `DOUBAO_APK_URL` = 豆包 APK 直链（一次配置，之后零操作）；或
2. 手动触发 workflow 时在输入框填直链（每轮填）。

直链来源建议：APKPure 等站点的豆包 arm64-v8a 包下载链接（注意链接可能过期，
过期换新即可）；不要把豆包 APK 本体提交进仓库（体积大 + 分发版权问题）。
未配置时 workflow 跳过豆包安装、其余测试照常跑并给出警告。

## 推到哪个仓库

- **推荐：现有公开仓库 `linyutong0120-commits/poll-keeper`**——已存在、
  公开仓库 Actions 免费不限量，用户零操作，推送后在 Actions 页手动触发即可。
  缺点：与轮询守护混仓（可接受，目录隔离）。
- 或新建仓库（如 `ai-agent-lsp`）：更干净，但连接器不能建仓，
  需用户手动建一个空公开仓库（约 1 分钟），之后零操作。

## 预计耗时与额度

- 首轮（含下镜像约 1.5GB、建 AVD 快照、下载豆包 150–400MB）：约 15–25 分钟
- 后续轮（AVD 缓存命中）：约 6–12 分钟
- 公开仓库标准 runner **免费不限量**；私有仓库每月 2000 分钟免费额度，
  本 workflow 一轮约占 10–25 分钟。注意：不要把豆包登录凭证等秘密放进仓库。

## 本地已验证（2026-12-25）

- workflow YAML 语法 ✅、三个 CI 脚本 bash 语法 ✅
- `ci/run-jvm-tests.sh` 本地实跑：50 passed ✅
- `ci/build-agent.sh` 本地实跑：APK 构建 + zipalign ✅
- 模拟器部分本地无 KVM 测不了，靠首跑 CI 验证（结果看 artifact 截图/logcat）
