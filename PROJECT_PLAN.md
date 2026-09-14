# Xray Android UID Routing VPN 项目计划

## 1. 项目目标

在 `D:\mcp-agent-workspace\xray-routing-android-app` 开发一个基于 Xray-core 的 Android VPN 应用：

- Kotlin + Jetpack Compose
- 使用 Android `VpnService` 建立 TUN
- 启动 Xray-core
- 将 TUN 流量交给 Xray
- Xray 能识别连接所属 Android UID
- UI 显示**实际产生过连接并被观察到的 App**，包括应用图标、应用名称、包名、UID
- 点击 App 进入详情页
- 每个 App 可设置 `Direct` / `Proxy`
- Routing 根据 UID 决定 outbound
- 不要求一开始就实现完整代理配置编辑器；先把 VPN/TUN/Xray/UID routing 主链路跑通

## 2. 核心架构

```text
Android App
│
├── Jetpack Compose UI
│   ├── Connection/App List
│   └── App Detail
│       └── Direct / Proxy
│
├── VpnService
│   ├── establish() -> TUN file descriptor
│   └── lifecycle / foreground service
│
├── XrayManager
│   ├── start Xray
│   ├── stop Xray
│   ├── health/status
│   └── config generation
│
├── UID / ProcessFinder bridge
│   ├── Xray asks Android for connection owner UID
│   ├── Android resolves connection -> UID
│   └── UID -> PackageManager/ApplicationInfo
│
└── AppRepository
    ├── observed UID set
    ├── UID -> app metadata cache
    └── per-UID routing policy

                 │
                 ▼
              Xray Core
                 │
          ┌──────┴──────┐
          ▼             ▼
       DIRECT          PROXY
                        │
                  Proxy Server
```

## 3. 必须先明确的两个 UID 概念

不要把下面两个功能混在一起：

### A. Android VPN 层选择哪些 App 进入 VPN

`VpnService.Builder.addAllowedApplication()` / `addDisallowedApplication()` 是控制哪些应用进入 VPN/TUN。

本项目第一阶段不要依赖这个机制实现 UI 中的 Direct/Proxy，因为目标是让 App 连接进入 Xray 后，由 Xray routing 决定 outbound。

### B. Xray 层识别连接属于哪个 App

真正的 UID routing 链路：

```text
TUN connection
    ↓
Xray inbound / connection handling
    ↓
ProcessFinder / Android bridge
    ↓
Android 根据连接信息查询 owner UID
    ↓
UID
    ↓
Xray routing
    ↓
proxy / direct
```

TUN packet 本身不会直接携带 Android UID。

## 4. App 列表的设计

需求不是启动时把所有已安装 App 都显示出来，而是：

> 显示所有**连接过来的 / 被 Xray 观察到的 App**。

因此核心数据模型建议：

```kotlin
data class ObservedApp(
    val uid: Int,
    val packageNames: List<String>,
    val appName: String,
    val icon: Drawable?,
    val routingMode: RoutingMode,
    val lastSeen: Long,
    val connectionCount: Long
)

enum class RoutingMode {
    DIRECT,
    PROXY
}
```

实际项目中 Compose 不应直接持有 `Drawable`，更推荐 repository/UI model 使用可稳定序列化的 packageName，再由 Android UI 层加载图标；具体实现可根据架构调整。

### UID -> App metadata

Android 侧可使用 `PackageManager` / `ApplicationInfo` 做 UID 反查：

```text
UID
 ↓
PackageManager
 ↓
ApplicationInfo
 ├── packageName
 ├── applicationLabel
 └── applicationIcon
```

注意 UID 与 package 并不严格保证一对一，因此模型最好支持 `List<String>` packageNames。

### Package visibility

Android 11+ 存在 package visibility 限制。不要默认认为可以无限制枚举所有安装包，也不要为了 UID routing 盲目添加 `QUERY_ALL_PACKAGES`。本项目应该优先采用“观察到 UID 后按 UID 查询/解析”的方式，并根据实际 API 行为处理 package visibility。

## 5. Xray 集成策略

优先研究并实现 AndroidLibXrayLite / Xray Android binding 的路线，而不是一开始通过 `ProcessBuilder` 启动 release executable。

原因：

- `VpnService.establish()` 得到的 TUN FD 需要可靠地交给 Xray
- ProcessFinder/UID 查询需要 Android callback
- 同进程 binding 更容易把 TUN FD、Android framework 查询、生命周期、callback 串起来
- 最终目标本身就是 Android VPN + UID routing，而不只是一个本地 SOCKS 代理

但是项目需要保留一个清晰的 `XrayEngine` 抽象，允许后续切换实现：

```kotlin
interface XrayEngine {
    suspend fun start(config: String, tunFd: Int): Result<Unit>
    suspend fun stop()
    fun isRunning(): Boolean
}
```

第一阶段可先做真实 Xray integration；如果上游 binding 集成成本过高，可以先建立 stub/fake engine 验证 UI 和状态机。

## 6. Xray routing 目标

逻辑目标：

```text
UID 10101 -> direct
UID 10102 -> proxy
UID 10103 -> direct
```

配置层不要把 Android packageName 直接当作 Xray routing 条件；Xray 运行时核心识别的是 UID/connection owner，Android UI 负责：

```text
packageName / app selection
        ↓
UID policy
        ↓
Xray routing config
```

默认策略建议：

- 新观察到的 App：`DIRECT` 或可配置默认值
- 用户点击详情页后切换 `DIRECT` / `PROXY`
- 配置持久化到 DataStore/Room
- Xray routing 更新需要设计为安全重载或在下一次启动生效；不要为了每次点击都粗暴杀掉 VPN

## 7. UI 设计

使用 Material 3 + Jetpack Compose。

### 主页面

建议：

```text
┌─────────────────────────────┐
│ Xray VPN              ON/OFF│
├─────────────────────────────┤
│ VPN: Connected              │
│                             │
│ Observed Apps               │
│                             │
│ [icon] Chrome        Proxy  │
│ [icon] YouTube       Direct │
│ [icon] Telegram      Proxy  │
│                             │
└─────────────────────────────┘
```

列表只展示 observed apps。

每项至少显示：

- 图标
- App 名称
- packageName（可作为次级信息）
- 当前 routing mode
- 最近连接时间/连接数量（可选）

### App Detail

点击进入：

```text
┌─────────────────────────────┐
│ ← Chrome                    │
│                             │
│       [App Icon]            │
│       Chrome                │
│       com.android.chrome    │
│       UID 10167             │
│                             │
│ Routing                     │
│                             │
│   ○ Direct                  │
│   ● Proxy                   │
│                             │
│ Connections: 42             │
│ Last seen: ...              │
└─────────────────────────────┘
```

## 8. 推荐项目结构

```text
xray-routing-android-app/
├── PROJECT_PLAN.md
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
├── gradlew
├── gradlew.bat
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/.../
│       │   ├── MainActivity.kt
│       │   ├── vpn/
│       │   │   ├── XrayVpnService.kt
│       │   │   ├── XrayEngine.kt
│       │   │   └── XrayEngineImpl.kt
│       │   ├── xray/
│       │   │   ├── XrayConfig.kt
│       │   │   └── ProcessFinderBridge.kt
│       │   ├── apps/
│       │   │   ├── AppRepository.kt
│       │   │   ├── AppResolver.kt
│       │   │   └── ObservedApp.kt
│       │   ├── routing/
│       │   │   ├── RoutingPolicy.kt
│       │   │   └── RoutingRepository.kt
│       │   └── ui/
│       │       ├── App.kt
│       │       ├── AppListScreen.kt
│       │       ├── AppDetailScreen.kt
│       │       └── theme/
│       └── res/
└── README.md
```

包名可自行确定，例如 `com.example.xrayrouting`。

## 9. VPN 生命周期

建议状态机：

```text
STOPPED
   │
   │ user taps Start
   ▼
STARTING
   │
   ├── VpnService.prepare()
   ├── establish TUN
   ├── initialize ProcessFinder bridge
   ├── build Xray config
   └── start Xray
   │
   ▼
RUNNING
   │
   ├── observe UID
   ├── resolve app metadata
   ├── update observed app list
   └── apply routing policy
   │
   ▼
STOPPING
   │
   ▼
STOPPED
```

异常时要进入 `ERROR`，UI 显示可读错误，不允许 silent failure。

## 10. 连接观察机制

目标是每当 ProcessFinder/Xray 获得一个 UID 时：

```text
UID
 ↓
AppRepository.observe(uid)
 ↓
是否已有？
 ├── 是 -> 更新 lastSeen / count
 └── 否 -> AppResolver.resolve(uid)
               ↓
          packageName / label / icon
               ↓
          保存 observed app
               ↓
          Compose StateFlow 更新 UI
```

推荐使用：

```kotlin
StateFlow<List<ObservedApp>>
```

Compose：

```kotlin
collectAsStateWithLifecycle()
```

## 11. 持久化

至少持久化：

```text
UID/package identity
routing mode
```

建议使用 DataStore 保存 routing policy；如果后续要保存连接统计、历史等，再引入 Room。

不要把 `Drawable` 放进持久化层。

## 12. TUN 与 Xray 的关键原则

- Android `VpnService` 必须正确建立 TUN
- TUN FD 的 ownership/lifetime 必须明确
- Xray 关闭时不能泄漏 FD
- VPN Service 生命周期不能依赖 Activity
- Android 现代版本需要正确处理 foreground service / VPN service 的限制和通知
- DNS 行为要在第二阶段明确；第一阶段先保证 TCP/HTTPS 基本链路
- IPv4/IPv6、UDP、QUIC、HTTP/3 可分阶段加入，不要一开始全部实现

## 13. 第一阶段 MVP

第一阶段只追求：

1. Android 项目成功构建
2. Compose 首页
3. 点击 Start VPN
4. `VpnService` 成功建立 TUN
5. Xray core 成功启动
6. TUN 流量进入 Xray
7. ProcessFinder 能返回真实 UID
8. UI 出现真实连接过的 App
9. 能正确显示 App 名称和图标
10. App Detail 能切换 Direct / Proxy
11. routing policy 能持久化
12. 至少一个 App 的 proxy/direct routing 实测成功

## 14. 暂时不要做

第一阶段不要加入：

- 全局代理订阅系统
- 多配置管理
- 节点测速
- 完整 Xray JSON 编辑器
- WebSocket/gRPC/Hysteria 等全部协议 UI
- 广告
- 登录系统
- 云同步
- 完整流量统计图表
- 所有 App 的静态安装包列表

先把最关键的链路跑通：

```text
VpnService
   ↓
TUN FD
   ↓
Xray
   ↓
ProcessFinder
   ↓
UID
   ↓
PackageManager
   ↓
App icon/name
   ↓
Compose
   ↓
Direct / Proxy
   ↓
Xray routing
```

## 15. 开发环境

用户指定：

- Workspace: `D:\mcp-agent-workspace\xray-routing-android-app`
- Android SDK: `D:\android-sdk`

开发时优先检查：

```text
ANDROID_HOME / ANDROID_SDK_ROOT
SDK platforms
build-tools
platform-tools
JDK
Gradle
```

如果 Android Studio/Gradle wrapper 可用，优先使用 Gradle Wrapper，不要依赖机器全局 Gradle 版本。

## 16. 源码调查要求

在真正实现 Xray integration 前，应该调查当前版本的：

- Xray-core Android release
- AndroidLibXrayLite
- v2rayNG
- `RegisterProcessFinder`
- `ProcessFinder`
- `StartLoop`
- `startLoop`
- `VpnService.establish()` / TUN FD 传递
- Android connection owner UID 查询实现
- Xray routing 的 UID 字段/规则格式

不要凭旧版本记忆写 binding API。优先以当前仓库源码和当前 release 为准。

## 17. 实现顺序

建议严格按以下顺序：

### Step 1 — 骨架

创建 Kotlin + Compose + Material 3 Android 项目，确保 `assembleDebug` 成功。

### Step 2 — VPN Service

加入 `VpnService`、manifest、foreground service 生命周期，验证可以创建 TUN。

### Step 3 — Xray Engine

集成 Xray Android binding，并封装 `XrayEngine`。

### Step 4 — ProcessFinder

把 Android connection -> UID 查询打通，并用日志验证真实 UID。

### Step 5 — AppResolver

UID -> package/application info -> app label/icon。

### Step 6 — Observed App UI

StateFlow 驱动 Compose 列表。

### Step 7 — Routing Policy

实现 UID -> DIRECT/PROXY 的持久化和 Xray routing 配置生成。

### Step 8 — Detail UI

App Detail 页面切换模式。

### Step 9 — End-to-end

真实设备测试多个 App：

```text
App A -> proxy
App B -> direct
```

验证切换后实际出口和连通性。

## 18. 验收标准

最终至少能证明：

```text
Chrome 连接
   ↓
Xray 获得 UID
   ↓
UI 显示 Chrome 图标 + Chrome
   ↓
点击 Chrome
   ↓
选择 Proxy
   ↓
Chrome 新连接进入 Xray proxy outbound

切换 Direct
   ↓
Chrome 新连接进入 direct outbound
```

并且：

- 不需要 root
- 不需要用户手动给每个 App 配代理
- VPN 运行时 Activity 可以退出/重新打开，Service 状态不丢
- Xray 崩溃能被检测并反馈给 UI
- stop VPN 后资源正常释放

## 19. 下一上下文的第一件事

进入新的上下文后，先不要直接大规模写代码。

第一步应：

1. 检查 workspace 当前内容
2. 检查 Android SDK/JDK/Gradle 环境
3. 调查当前 Xray-core Android release 与 AndroidLibXrayLite/v2rayNG 源码
4. 找到真实的 ProcessFinder / UID 查询调用链
5. 确认当前 binding API
6. 再创建/修正 Android 项目骨架
7. 最后开始实现 MVP

如果某个上游 API 与本计划中的命名不同，以实际当前源码为准，不要为了匹配本文档强行使用旧 API 名称。
