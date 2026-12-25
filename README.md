<div align="center">

<img src="androidApp/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="76" height="76" alt="NextStop Logo" />

# NextStop

<p align="center">
  <strong>Android 现代实时公交到站追踪应用</strong>
</p>

<p align="center">
  <a href="https://github.com/homcargo/NextStop/releases">
    <img src="https://img.shields.io/badge/Release-v1.0.3-006874?style=flat&logo=github" alt="Release" />
  </a>
  <a href="https://developer.android.com">
    <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=flat&logo=android&logoColor=white" alt="Android" />
  </a>
  <a href="https://kotlinlang.org">
    <img src="https://img.shields.io/badge/Kotlin-2.4%2B-7F52FF?style=flat&logo=kotlin&logoColor=white" alt="Kotlin" />
  </a>
  <a href="https://developer.android.com/jetpack/compose">
    <img src="https://img.shields.io/badge/Jetpack%20Compose-M3-4285F4?style=flat&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-E91E63?style=flat" alt="License" />
  </a>
  <img src="https://img.shields.io/badge/PRs-Welcome-brightgreen?style=flat" alt="PRs Welcome" />
</p>

</div>

---

## 📖 项目简介

**NextStop**（原 Trackr）是一款专为通勤族打造的 Android 实时公交追踪应用。基于 **Material Design 3 Expressive** 设计规范与现代 Kotlin Multiplatform / Compose Multiplatform 分层架构构建，直连多数据源实时公交接口，提供清晰的车辆站序、到站倒计时、实时车速与候车/下车提醒体验。

---

## ✨ 功能特性

- **🚌 多数据源实时公交**：支持在 **车来了**、**掌上公交**、**公交e出行** 三大公开数据源之间切换，覆盖一二线城市及大量县级市/城乡公交。
- **⏱️ 候车与下车双阶段提醒**：支持「预约等车」「我已上车」「下车提醒」完整通勤流，可按分钟或站数触发震动与通知提醒。
- **🗺️ 多视图线路详情**：
  - **沿途站点**：支持横向实体站牌与纵向列表无缝切换，实时展示在途车辆位置与站距。
  - **车辆列表**：按距候车站由近到远排序，直观查看车牌/自编号、实时车速、航向角与预计到站时间。
  - **线路地图**：自绘矢量轨迹与站点/车辆图层（无高德 3D SDK 冗余 `.so`），包体更轻。
- **🚏 站点详情与「一起等」**：支持多物理站台切换、站内线路筛选，并可将多条线路勾选为「一起等」实时对比先到车辆。
- **🔍 极速搜索与通勤收藏**：支持线路/站点模糊搜索、收藏分组管理与桌面小组件、乘车码快捷入口。
- **🔔 系统级实时通知**：支持 Android 实时活动、小米焦点通知与 OPPO 流体云等状态栏进度展示。
- **🔄 应用内更新**：支持从 GitHub / jsDelivr 检查新版本，应用内下载校验并拉起系统安装器。

---

## 🛠️ 技术栈

| 模块 | 方案 |
| :--- | :--- |
| 编程语言 | Kotlin（Coroutines & Flow） |
| 架构模式 | KMP 多模块分层架构（UI / Domain / Data / Network）+ UDF |
| UI 框架 | Compose Multiplatform + Jetpack Compose + Material 3 Expressive |
| 导航组件 | AndroidX / CMP Navigation 3 |
| 依赖注入 | Koin |
| 网络层 | Ktor Client（Android OkHttp 引擎）+ Kotlinx Serialization |
| 本地存储 | Room KMP + DataStore Preferences / JSON |
| 构建系统 | Gradle Kotlin DSL + Convention Plugins + Version Catalogs |

---

## 🚀 构建与运行

### 环境要求

- Android Studio Ladybug 或更高版本
- JDK 21
- Android 8.0（API 26）及以上设备或模拟器

### 编译步骤

1. **克隆仓库**
   ```bash
   git clone git@github.com:homcargo/NextStop.git
   cd NextStop
   ```

2. **构建 Debug / Release APK**
   ```bash
   ./gradlew :androidApp:assembleDebug
   ./gradlew :androidApp:assembleRelease
   ```
   Release 包产物路径：`androidApp/build/outputs/apk/release/androidApp-release.apk`

3. **运行测试**
   ```bash
   ./gradlew test
   ```

---

## 🤝 致谢

本项目在数据协议与接口分析中参考了以下开源项目：
- [yulin-bus-activity](https://github.com/misakano7545/yulin-bus-activity)：双平台 API 参考
- [chelaile-mcp](https://github.com/PeanutSplash/chelaile-mcp)：车来了数据协议与参数参考
- [BusFleetTracker-GuiYang-Public-Transit](https://github.com/mage802/BusFleetTracker-GuiYang-Public-Transit)：贵阳公交数据分析与追踪实现参考

---

## 📄 许可证

本项目采用 [MIT License](LICENSE)。
