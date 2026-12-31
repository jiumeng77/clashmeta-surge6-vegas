# ClashMetaForAndroid · Surge 6 一体毛玻璃 + Vegas 隧道首页套件

本套件基于原生 **MetaCubeX/ClashMetaForAndroid**（Kotlin + Android Views + 硬件加速 `Canvas`，无 Jetpack Compose 新依赖风险，已核验仓库版本 `v2.11.39`）构建，完整还原最新定稿的 **「Clash 安卓 · Surge 6 风格首页原型」**。

## 目录结构

```
clashmeta-surge6-vegas-kit/
├── design/src/main/java/com/github/kr328/clash/design/surge6/
│   ├── ClashMetaBridge.kt            # 适配器接口 + 内置 MockClashMetaBridge（无后端即可运行）
│   ├── VegasKlineView.kt             # 硬件加速 Canvas K 线图（240 根预热 EMA，红绿黄 Vegas 隧道）
│   ├── AuroraGlassBackgroundView.kt  # 柔和极光背景 + 一体毛玻璃遮罩（兼容 Android 5.0+）
│   └── Surge6HomeController.kt       # 首页控制器（浅/深色切换、VPN 开关、模式分段、策略组速切弹窗）
├── design/src/main/res/layout/
│   └── design_surge6_main.xml        # 一体毛玻璃单层 XML 布局（无 2×2 模块卡片、无顶部红绿数字）
├── .github/workflows/
│   └── build-cmfa-apk.yml            # GitHub Actions 云端打包 APK 工作流
└── README.md
```

## 已核验的 MetaCubeX/ClashMetaForAndroid 结构（`v2.11.39`）

- 模块布局：`app`、`design`、`core`、`service`、`common`
- 首页核心入口：
  - `design/src/main/java/com/github/kr328/clash/design/MainDesign.kt`
  - `design/src/main/res/layout/design_main.xml`
- 外部控制广播/Intent（位于 `app/src/main/java/com/github/kr328/clash/ExternalControlActivity.kt`）：
  - `com.github.metacubex.clash.meta.action.START_CLASH`
  - `com.github.metacubex.clash.meta.action.STOP_CLASH`
  - `com.github.metacubex.clash.meta.action.TOGGLE_CLASH`
- 打包架构与命令：
  - 支持 `arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64` 与 universal APK
  - 无签名测试包：`./gradlew app:assembleMetaDebug`
  - 签名正式包（需配置 `signing.properties`）：`./gradlew app:assembleAlphaRelease` 或 `assembleMetaRelease`

## 视觉与功能细节

- **一体透明毛玻璃**：移除所有 2×2 分散模块卡片，使用 `AuroraGlassBackgroundView`（柔和极光光晕 + 半透明毛玻璃层）与极细分割线统一整页。
- **顶部极简无红绿数字**：K 线图顶部仅保留 `● EMA 12`、`●● Vegas 144–169` 图例胶囊与活跃连接数。
- **红绿黄 Vegas 隧道均线**：
  - `EMA 12`：**黄色**（浅色 `#EAB308` / 深色 `#FACC15`）
  - `EMA 144`：**绿色**（浅色 `#16A34A` / 深色 `#4ADE80`）
  - `EMA 169`：**红色**（浅色 `#DC2626` / 深色 `#F87171`）
  - 隧道带在 `EMA 144 >= EMA 169` 时呈淡绿填充，反之呈淡红填充；预置 **240 根预热 K 线**，首屏即呈现平滑完整的隧道曲线。
- **交互**：手指按住/拖动 K 线显示十字准星与 `OHLC`、`EMA 12 / 144 / 169` 数值；点击顶部配置胶囊、当前节点行或底部 3 个策略组胶囊弹出原生选择对话框。

## 集成与云端打包步骤

### 1. Fork 并放入文件
1. 在 GitHub Fork `MetaCubeX/ClashMetaForAndroid` 到你的账号。
2. 将本套件的 `design/` 目录内容合并到仓库的 `design/` 目录中。
3. 将 `.github/workflows/build-cmfa-apk.yml` 放到仓库的 `.github/workflows/` 下。

### 2. 在 `MainDesign.kt` 中挂载（2 行）
打开 `design/src/main/java/com/github/kr328/clash/design/MainDesign.kt`：

```kotlin
import com.github.kr328.clash.design.surge6.Surge6HomeController

// 在初始化处替换为一体毛玻璃首页（默认使用 Mock 演示数据即可编译预览）：
val surge6Controller = Surge6HomeController(context)
// 将 surge6Controller.root 设为内容视图，并在生命周期内调用 start() / stop() / destroy()
```

### 3. 对接真实内核（可选后续）
实现 `ClashMetaBridge` 接口并传入 `Surge6HomeController(context, realBridge)`，在 `app` 模块中通过 `withClash { ... }` 将：
- `queryTrafficNow()`（bytes/s ÷ 1,048,576）推送至 `TrafficSample`
- `queryTunnelState()` 映射到 `SurgeOutboundMode`
- `queryProxyGroups()` / `patchSelector()` / `healthCheck()` 映射到节点列表与延迟测速
- `START_CLASH` / `STOP_CLASH` / `TOGGLE_CLASH` 映射到 `toggleRunning()`

### 4. GitHub Actions 自动构建 APK
1. 打开你的 GitHub 仓库 → **Actions** → 选择 **Build ClashMetaForAndroid APK (Surge 6 Vegas UI)**。
2. 点击 **Run workflow**，默认 `build_variant` 为 `assembleMetaDebug`（无需自备 keystore）。
3. 构建完成后，在 **Artifacts** 下载 `ClashMeta-Surge6-Vegas-APK`，解压后选择 `arm64-v8a` APK 安装到手机即可。

## 安全说明

本套件不包含任何真实订阅链接、服务器 IP、keystore 密钥或个人账号信息，所有内置节点均为通用占位名（`香港 01`、`新加坡 01`、`美国 01` 等）。
