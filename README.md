<div align="center">

<img src="androidApp/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="88" height="88" alt="NextStop Logo" />

# NextStop

<p align="center">
  <strong>轻量、直观的 Android 实时公交追踪与通勤提醒应用</strong>
</p>

<p align="center">
  <a href="https://github.com/homcargo/NextStop/releases">
    <img src="https://img.shields.io/badge/Release-v1.0.3-1664D8?style=flat&logo=github" alt="Release" />
  </a>
  <a href="https://developer.android.com">
    <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-129A63?style=flat&logo=android&logoColor=white" alt="Android" />
  </a>
  <a href="https://kotlinlang.org">
    <img src="https://img.shields.io/badge/Kotlin-2.4%2B-7F52FF?style=flat&logo=kotlin&logoColor=white" alt="Kotlin" />
  </a>
  <a href="https://developer.android.com/jetpack/compose">
    <img src="https://img.shields.io/badge/Compose-Material%203-1664D8?style=flat&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-E91E63?style=flat" alt="License" />
  </a>
</p>

</div>

---

## 📖 项目简介

**NextStop** 是一款面向日常通勤的 Android 实时公交应用，采用蓝白极简设计语言与现代 **Kotlin Multiplatform / Compose Multiplatform** 分层架构。应用直连三大公开实时公交数据源，无需重型地图 SDK（Release APK 体积约 3.7 MB），专注于「一眼看清来车、上车后安心到站提醒」的纯净候车与乘车体验。

---

## ✨ 核心特性

- **🚌 三数据源自由切换**
  - 内置 **车来了**、**掌上公交**、**公交e出行** 三套直连数据源，支持城市自动匹配与一键切换。
  - 既覆盖一二线城市核心线路，也通过公交e出行覆盖大量县级市及城乡公交。
- **⏱️ 候车 → 乘车完整通勤流**
  - 支持「预约等车 → 我已上车 → 下车提醒」两阶段实时追踪，按 **提前 1/2 分钟** 或 **提前 1/2 站** 触发震动与强提醒。
  - 上车后自动锁车，沿途随时点选修改下车站，不再担心坐过站。
- **🗺️ 线路详情三视图**
  - **沿途站点**：支持 **横向实体站牌** 与 **竖向列表** 一键切换；顶栏集成 **定位最近车辆 / 回本站**、**切横竖向**、**一键换向** 三枚纯图标快捷按钮。
  - **全线车辆**：按距候车站由近到远展示所有在途车，点击任意车辆弹出遥测详情（车牌/自编号、实时车速、航向角、空调车标识、拥挤度、距目标站距离）。
  - **线路地图**：Compose 自绘矢量线路轨迹与栅格底图，语义色清晰区分 **蓝色线路**、**橙色在途车**、**红色已到站** 与 **绿色候车站**，无高德 3D SDK 冗余 `.so`。
- **🚏 站点枢纽与「一起等」**
  - 站点详情支持多物理站台切换与站内线路快速筛选。
  - 支持勾选多条同站线路 **一起等**，实时对比哪路车最先到站，并支持「上了哪辆？」快速切入乘车追踪。
- **⭐ 通勤收藏、小组件与乘车码**
  - 支持常用候车站收藏与自定义分组标签，首页直出到站倒计时与周边站点。
  - 右下角悬浮乘车码快捷入口（支持支付宝 / 云闪付乘车码），提供桌面实时候车小组件。
- **🔔 系统级实时通知进度**
  - 适配 **Android 实时活动（Live Updates）**、**小米焦点通知** 与 **OPPO 流体云**，锁屏与状态栏实时展示车辆进度。
- **🔄 应用内更新**
  - 内置 GitHub / jsDelivr 多源更新检查，支持应用内下载、SHA-256 校验并拉起系统安装器。

---

## 🛠️ 技术架构

项目遵循 Google 官方 **MAD（Modern Android Development）** 与单向数据流（UDF）规范，按 KMP 多模块解耦：

| 模块 | 职责 |
| :--- | :--- |
| `:androidApp` | Android 入口（`MainActivity`、Koin 装配、前台追踪服务、厂商实时通知、桌面小组件、应用内更新） |
| `:composeApp` | 根 Composable（`TrackrRoot`、底栏导航、Navigation 3 `NavDisplay` 组装） |
| `:feature:bus` / `search` / `stop` / `line` / `favorites` / `me` | 独立业务功能模块（首页、搜索、站点详情与一起等、线路详情、收藏管理、设置与关于） |
| `:core:model` / `domain` / `data` / `network` | 领域模型、追踪状态机与投影计算、仓库层、Ktor 多源直连客户端 |
| `:core:database` / `datastore` | Room KMP 本地库（`trackr.db`）与 DataStore Preferences / 追踪会话持久化 |
| `:core:designsystem` / `ui` / `navigation` / `testing` | 蓝白主题与 Design Tokens、共享组件与矢量地图、Navigation 3 路由封装、测试 Fake |

### 主要技术栈

- **语言与并发**：Kotlin 2.4+、Coroutines & Flow
- **UI 与导航**：Jetpack Compose / Compose Multiplatform、Material 3 Expressive、Navigation 3
- **依赖注入与网络**：Koin 4、Ktor Client 3（OkHttp 5 引擎）、Kotlinx Serialization
- **本地持久化**：Room KMP、DataStore 1.2
- **测试体系**：JUnit / `kotlin.test`、Robolectric 4.17、Compose UI Test、Ktor `MockEngine`、Koin 图静态与运行时校验

---

## 🚀 构建与测试

### 环境要求

- Android Studio Ladybug（2024.2）或更高版本
- JDK 21
- Android 8.0（API 26）及以上设备或模拟器

### 常用命令

1. **克隆仓库**
   ```bash
   git clone git@github.com:homcargo/NextStop.git
   cd NextStop
   ```

2. **运行全量测试**
   ```bash
   ./gradlew test
   ```

3. **构建 Debug / Release APK**
   ```bash
   ./gradlew :androidApp:assembleDebug
   ./gradlew :androidApp:assembleRelease
   ```
   Release 产物路径：`androidApp/build/outputs/apk/release/androidApp-release.apk`（需在 `local.properties` 配置签名信息，未配置时使用 Debug 包安装调试）。

4. **安装到已连接设备**
   ```bash
   adb install -r androidApp/build/outputs/apk/release/androidApp-release.apk
   ```

---

## 🤝 致谢

本项目在数据协议与接口分析中参考了以下开源项目：
- [yulin-bus-activity](https://github.com/misakano7545/yulin-bus-activity)：双平台 API 参考
- [chelaile-mcp](https://github.com/PeanutSplash/chelaile-mcp)：车来了数据协议与参数参考
- [BusFleetTracker-GuiYang-Public-Transit](https://github.com/mage802/BusFleetTracker-GuiYang-Public-Transit)：贵阳公交数据分析与追踪实现参考

---

## 📄 开源协议

本项目基于 [MIT License](LICENSE) 开源。公交实时数据来源于公开网络接口，仅供日常出行参考。
