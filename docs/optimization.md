# 项目优化文档

> 基线:2026-11-04,`main` @ cdfdc45 之后的本地改动(站名溢出修复 + 删除路线规划模块和高德 Key 全链路 + 批次①②③④⑤)。
> 本文按「改了会怎样」分级:**P0 会崩 / 会错数据,P1 用户直接可见,P2 一致性与维护性**。
> 每条给出当前代码位置(行号以当前工作区为准)与建议修法。

## 0. 本次已完成(不再列入)

| 项 | 说明 |
| --- | --- |
| 长站名撑破模块框 | 4 处修复:Legacy 竖排站名列超 7 字截断(`legacy/ExpressiveRouteRail.kt:554`)、Legacy 时间轴站名行、v3 停站行、跟车行程流站名,均加 `maxLines=1 + ellipsis` |
| 路线规划模块整体删除 | `:feature:route`、`RoutePlanRepository`/`DefaultRoutePlanRepository`、`ScreenKey.RoutePlan/RouteDetail`、`trackr://route` 深链;`RouteDetailViewModel` 迁至 `:feature:favorites` |
| 高德 Key 全链路删除 | 仓库/两槽存储/DataStore 文件/SDK 注入/「更多」页区块/隐私弹窗/catalog `amap-search`/Manifest meta-data/proguard keep |
| 连带消失的旧问题 | 路线详情占位页、iOS 路线规划空壳页、`SaveFavoriteDialog` chips 溢出、`AmapKeyDialog` 32dp 按钮、`SearchConsole` 24dp 按钮、明文 Key 存储、`AmapLruCache`/`stopsCache` 之外的高德缓存 |
| 文档同步 | AGENTS.md、docs/testing.md 已随模块删除更新 |

### 批次①(2026-11-04 已完成)

| 项 | 修法 |
| --- | --- |
| §1.1 轮询循环兜底 | `startPolling` 的两处 `pollOnce` 走 `pollOnceGuarded`(挡成功路径副作用的意外异常,计入 `consecutiveFailures` 走退避,取消原样抛);过期通知 `runCatching`;`updateLocationCadence` 的 `collect` 加 try/finally,异常时复位 `activeTier` |
| §1.2 提醒写盘无 catch | `persistReminders` 对齐 `DefaultFavoritesRepository.commit` 模式:写失败记日志不崩,内存保持新值 |
| §1.4 兜底城市表 | **比预想严重:39/43 个 cityId 都是错的**(旧表来自另一套编号,如天津 011→006、青岛 017→009、太原误用厦门的 036)。已按线上 `ncitylist` 接口当日返回整表重生成,并与独立信源(GitHub 车来了 PHP 封装)交叉验证。车来了的 id 会随时间漂移,兜底表只求大致对 |
| §1.6 权限与明文 | 删 `ACCESS_NETWORK_STATE`/`ACCESS_WIFI_STATE`(全仓零使用);`usesCleartextTraffic` 移入 `res/xml/network_security_config.xml` 并文档化——**无法完全收紧**:公交e出行的数据服务器 IP:端口是 bootstrap 运行时按城市返回的,NSC 不支持 IP 段/通配,只能全局放行(风险敞口仅该数据源明文链路) |
| §4.1 构建内存 | daemon `1536m → 4g/3g`(32G 机器;1536m 有 hs_err 崩溃实录),崩溃与 replay 日志已清 |
| §4.3 proguard 陈旧 keep | 删 `com.trackr.ui.navigation.**`(该包只剩 CompositionLocal/工具函数,无序列化需求) |
| (顺带)存量测试 ×2 | ① `FavoritesShortcutWidgetSyncTest` 偶发失败根因:两个 receiver 测试经 TrackrApp 打开 Room 却从不关,invalidation tracker 在 Robolectric 清理后把 "Illegal connection pointer" 泄漏到共享 Dispatchers 线程,污染后续 `runTest`;已给 `BootCompletedReceiverTest`/`ScheduledReminderReceiverTest` 加 `@After` 关闭 StorageBackend。② `TrackrDataStoresTest` 损坏文件测试:根因是 **DataStore 1.1+ 的 `ReplaceFileCorruptionHandler` 对 Preferences 损坏文件不生效**(Google [#346197747](https://issuetracker.google.com/issues/346197747),诊断实验证实官方工厂同样失效、文件不被替换)——生产影响为设置文件损坏会把用户永久卡在旧存储;已在 `StorageBackend.openNew` 按官方推荐 workaround 自愈(删文件重建 + `LegacySettingsMigration` 重导,设置无损),库行为用 `settings_corruptFile_firstReadThrows` 钉住(库修复后该测试会失败提醒摘除自愈) |

### 批次②(2026-11-04 已完成)

| 项 | 修法 |
| --- | --- |
| §1.3 返程假站序 | `buildReverseTransitGroup` 匹配失败时构造「站序 0 待对齐」候选(被 `isSyntheticLine` 判定命中,启动追踪处拦截并提示),不再编造 `1→N`;与正向路径同一原则 |
| §1.5 Mygolbs 冒号解析 | `getLineDetail` 改为「前 2 段固定、最后 1 段是方向、中间全部 join 成线路名」,城市/线路名含 `:` 不再错位;现有无冒号 id 行为不变(stopId 解析本就 `lastOrNull`,安全) |
| §2.1 错误信息归一 | 6 处去掉 `ex.message`/`localizedMessage` 插值,固定友好文案;InAppUpdate 补 `Log.w`、GithubUpdateChecker 保留 `cause`——技术细节进日志/cause 不上屏 |
| §2.3 收藏区 loading 态 | `BusHomeUiState.isFavoritesLoaded`(合一列表首份数据到位置位),空态三态:加载中 / 真·空(点 ☆ 引导)/ 分组为空 |
| §2.4 搜索空态 | 历史为空时显示图标 + 「输入线路号或站点名,查询实时到站」,不再整页空白 |
| §2.6 小点击目标 | 9 处 `IconButton .size(24/28/32)` → 48dp(Material 默认,图标视觉不变):错误条重试、返回 ×2、分组管理 ×4、清空历史、收藏心形。**有意跳过**:走向条 StationNode(56×28dp 高密度格子,48dp 点击区会重叠) |

### 批次③(2026-11-04 已完成)

| 项 | 修法 |
| --- | --- |
| §2.5 布局魔法数 | ① 底栏:新增 `core/ui` 的 `LocalBottomBarHeight`(TrackrRoot 用 `onSizeChanged` 实测 NavigationBar 高度并提供,首帧回退 80dp),BusHomeScreen(v3)与 Legacy 首页/更多/旧收藏页 4 处 `80.dp` 全部换掉——字体放大 / 长辈模式下不再遮列表末尾;② 城市选择器两处 `height(420.dp)` → `heightIn(max = 420.dp)`,小屏自适应;③ 跟车行程流 `*110` 滚动定位改 `LazyColumn + animateScrollToItem`(按 item 定位),固定 `height(240.dp)` → `heightIn(max = 240.dp)`;顺带该文件返回按钮 32→48dp |
| §2.7 颜色 Token | ① 数据源徽章色:3 处逐字复制(`sourceContainerColor/ContentColor` ×2 + 行内 when)全部换成 designsystem 既有 Token(`DataSource*Container/Content`,共 12+ 处 hex 归一);② 支付宝蓝 `0xFF1677FF` / 云闪付红 `0xFFE60012` 6 处 → 新 Token `AlipayBrandBlue/UnionPayBrandRed`;③ 收藏心形 2 处 → `FavoriteHeartPink` |
| §3 并发与缓存 | ① `refreshFavoritesRealtime` 加 `Semaphore(4)`(对齐 WatchTogetherPoller);② `TransitProviderCoordinator.cachedCities` 补 `@kotlin.concurrent.Volatile`;③ 三个只增不减缓存加治理:`stopsCache` 超限(256)清空、`emptyMainQueryAt` 超限(512)清空、`syntheticAlignmentCache` 写入时清过期(上限 128)——三者都有磁盘/重查兜底,清空代价可控 |
| §3c 热路径 IPC | `ensureNotificationChannel` 建过后进程内记住(原来每 10 秒 build 通知都 getNotificationChannel 一次 binder IPC);「每次询问」档位的 `isAlipayInstalled` 缓存(装没装在追踪期间不变);widget 4 处 `printStackTrace` → `Log.w` |
| §4 死配置 | catalog 删 `hilt`/`hiltNavigationCompose`/`jacoco` 三个无引用条目 |

### 批次④(2026-11-04 已完成)

| 项 | 修法 |
| --- | --- |
| §4.7 CI 流水线 | 新增 `.github/workflows/test.yml`:push main / PR 触发 `./gradlew test --continue`(JDK 21,CI 内存压回 2g),失败传测试报告;AGENTS.md 的「提交前过测试」从此有机器把关 |
| §2.8 提示统一 | 旧收藏页 `trackingMessage` 的 Toast → Snackbar(页面本就有 SnackbarHost;v3 页面同一条消息早已是 Snackbar);平台层 `TransitCodeHelper` 的 4 处 Toast 保留(平台动作) |
| §4.5 依赖治理 | Robolectric 4.14.1 → 4.16.1(sdk 暂留 34,升到 37 涉及 android-all 新增下载与 Shadow 行为回归,挂决策项);material-icons-extended 评估结论:40 种图标近半不在 core 基础集,逐个替换要动 30+ 文件且大头在待退役的 Legacy 页——**随 §5.1 双轨 UI 决策一起做**,不单独投入。**批次⑤已完成**:Robolectric 4.17 + sdk=37;material-icons 全部替换为 `TrackrIcons`,依赖已移除;Espresso 3.8.0-alpha03 适配 SDK 37 |
| §4.6 测试补齐 | `core:model` 补 `ProvinceCityCatalogTest`(唯一带逻辑的领域模型:清洗/推断/坐标/大圆距离 8 个用例),模块首次有测试目录;InAppUpdate / AndroidLocationSource / Widget 的测试仍缺,随 §5.1(页面形态定下后好测) |
| §2.9 术语 | 「可在『我的』里改」等 5 处「我的」→「更多」(页签实际名称);`"正在检查..."` → `"正在检查…"`;版权行 busonroad/JIUSUIAN/追客 三种称呼属产品命名决策,未动 |

### 批次⑤(2026-11-04 已完成,§8 决策项)

| # | 决策 | 最终结果 |
| --- | --- | --- |
| 1 | 双轨 UI | **选 A**:Android 四大主页切回 v3;删除 Legacy 逆向版页面(首页 1804、搜索 844、站点 538、线路 1741、走向条 957,共约 5900 行);`Platform*Screen.android.kt` 现在和 iOS 一样直接渲染 commonMain 的 v3 页面;顺带删除无引用的旧组件包装 `DataSourceBadge`;测试对象与 Android 线上页面一致 |
| 2 | iOS 阶段 G | **冻结**:不排期、不作为发布目标;iOS 保留编译目标与空壳 actual(保证 commonMain 不写平台 API);从 `trackrModules` 删除 `platformFeatureModules` 空分支,避免半可用状态的误导 |
| 3 | 文案资源化 | **降级**:多语言不是近期目标,不单独排期;现行策略是「新改动页面顺手资源化」,存量中文硬编码保持 |
| 4 | Robolectric sdk | 4.16.1 → **4.17**;14 个 `robolectric.properties` 与 6 处显式 `@Config` 升到 `sdk=37`;`android-all` 统一为 `17-robolectric-15733970`(4.16.1 实际最高支持 SDK 36,4.17 才支持 37)。SDK 37 兼容补丁:测试任务加 `--add-exports java.base/jdk.internal.access=ALL-UNNAMED` / `--add-opens java.base/java.io=ALL-UNNAMED`;Espresso 强制 **3.8.0-alpha03**(旧版反射的 `InputManager.getInstance()` 在 SDK 37 已移除);单测开 `isReturnDefaultValues`,避免 commonTest 先初始化 android.jar 的 `Build` 桩类后污染同 JVM 的 Robolectric 用例 |
| 5 | 产品命名 | 正式名称统一为 **Trackr**:`app_name`、关于页版权行、锁屏通知标题、LICENSE、README 全部改掉;仓库地址继续用 `JIUSUIAN/Trackr` |
| 6 | 主线程阻塞 IO | **启动异步化**:新增 `TrackrStartup`,在 IO 线程打开 `StorageBackend`、导入旧数据、构建仓库并启动收藏同步;`MainActivity` 就绪前显示启动占位;小组件与 `BootCompleted` / `ScheduledReminder` / `TrackingAction` 接收器改为 `goAsync()` 后 await 再访问数据层;前台追踪服务的注入仍在其启动时同步完成(由 UI/通知在就绪后拉起) |
| 7 | 深链 `trackr://stop` | **删除**:解析、构造和测试一并移除(生产代码无发出方);保留 `trackr://line`、`trackr://tracking/board`、`trackr://transit-code` |

**已知存量测试问题**:无。

---

## 1. P0:会崩 / 会错数据(建议立即修)

(批次①②后无剩余;以下 §2、§3 继续按原编号)

---

## 2. P1:用户直接可见的 UI 问题

### 2.2 全部 UI 文案硬编码中文(0 处 `stringResource`)

- 现状:feature/composeApp 全部页面中文写死;而 androidApp 却备了完整 values-en(widget、快捷方式)——英文系统下系统组件英文 + 应用内中文混杂。重构计划"第 28 步进 composeResources"未做。
- 修法(渐进):新改动页面顺手资源化;优先级排在错误信息归一之后。多语言不是当前发布目标的话可降级为 P2。
- **2026-11-04 决策:降级**——不单独排期,按「新改动页面顺手资源化」执行;存量硬编码保持。

### 2.5 字号魔法数(批次③后仍剩)

- 约 20 个文件裸 `fontSize = N.sp` 绕过 typography(最大 40sp),字号体系靠魔法数——影响一致性和字体缩放,量大留作渐进。

### 2.7 暗色模式与颜色 Token(批次③后仍剩)

- "彩色胶囊上用 `colorScheme.surface` 当白字"反模式(`TransitGroupCard`、`LegTimelineItem`)暗色对比度靠巧合;Legacy 徽章固定浅色仍不随暗色模式变化(Token 化只是归一了定义,亮暗适配待 Legacy 页退役或加 Token 双份)

### 2.8 提示方式三种并存

- v3 页面 Snackbar、旧收藏页 Toast(`FavoritesGroupScreen.kt:110`,同一条 `trackingMessage` 两处呈现)、平台层 4 处 Toast(`TransitCodeHelper`)。
- 修法:统一 Snackbar;平台层保留 Toast 可接受。

### 2.9 术语与文案不一致

- `core/ui/.../TransitCodeChooserSheet.kt:82`「可在「我的」里改」→ 页签实际叫「更多」(高德 Key 删除后这句指向的设置项也变了,需一并核对)
- `AboutScreen` 里 busonroad / JIUSUIAN / 追客三种称呼并存;"..."与"…"混用。**批次⑤已定名 Trackr**,版权行和应用名已统一;`JIUSUIAN/Trackr` 只作为仓库地址保留。

---

## 3. P1/P2:数据层与平台层健壮性

| 级别 | 项 | 位置 | 说明 |
| --- | --- | --- | --- |
| P1 | 主线程阻塞 IO(ANR 面) | `StorageBackend.openNew` 的 `runBlocking`(开 Room + DataStore + 全量旧数据导入)原先在 `TrackrApp.onCreate` 串行执行;小组件冷进程在 10 秒广播窗内完成整个 Koin 图构建 | **批次⑤已修**:`TrackrStartup` 在 IO 线程预热数据层;`MainActivity` 就绪前显示占位;小组件 / 开机 / 定时提醒 / 追踪动作接收器都改为 `goAsync()` 后 await 再访问数据层 |
| P2 | 旧存储写失败静默 | `androidApp/.../SharedPrefsStores.kt`(三处 `catch (_: Exception) {}`)、`MygolbsApiClient`/`SmartBusApiClient` 多处 catch 后零日志 | 至少 debug 级记录,排障才有迹可循 |
| P2 | `XiaomiFocusAdapter.canShowFocus` 主线程同步 IPC | 到站提醒路径触发 | 缓存结果 |
| P2 | 每轮轮询全量落盘会话 | `core/data/.../TrackingRepository.kt:355` | DataStore 原子重写 + fsync;设计上有意为之,可评估"阶段变化/每 N 分钟才落盘" |
| P2 | 一起等轮转游标跨计划共用 | `core/data/.../WatchTogetherPoller.kt`(`cursorOffset` 在 Stop/Lines 计划间共用) | 列表长度变化时轮转起点语义漂移,危害小 |
| P2 | 开机接收器主线程盘 IO | `androidApp/.../BootCompletedReceiver.kt` | **批次⑤已修**:整段重排逻辑移到 `goAsync()` 后的 IO 协程,并先等 `TrackrStartup` |
| P2 | 追踪依赖纯 `delay()` | `BusTrackingService.kt:309` | 深 Doze 下轮询停滞无感知;3 小时上限兜住了无限轮询,但兜里跟车场景可评估 alarm 补偿 |

---

## 4. P2:工程与构建

1. **构建内存偏低且有实证崩溃**:`gradle.properties` daemon 各 `-Xmx1536m`,仓库根目录躺着两份 JVM 崩溃日志(`hs_err_pid22228.log`/`hs_err_pid24624.log`,头部写明 "insufficient memory…malloc failed")。建议 3-4G,清理崩溃日志,评估开 configuration-cache / build-cache。
2. **死配置**:catalog `hilt`/`hiltNavigationCompose`/`jacoco` 版本号无引用(工程用 Koin;jacoco 用内置版本);`jacocoTestReport` 只覆盖 androidApp,与 AGENTS.md 承诺不符——要么扩展到 KMP 模块,要么改文档。
3. **proguard 陈旧 keep**:`proguard-rules.pro:33` keep 的 `com.trackr.ui.navigation.**` 已搬去 `core.navigation`(34-36 行就是新规则),白白放弃混淆。
4. **material-icons-core/extended 已被 Google 冻结**:**批次⑤已完成**——剩余引用全部换成 `:core:ui` 的 `TrackrIcons`(补齐 Material 路径),并从约定插件、`:core:ui`、`:composeApp`、`:androidApp` 和版本目录删除依赖。
5. **Robolectric 版本落后**:**批次⑤已完成**——4.17(4.16.1 实际最高只支持 SDK 36),`robolectric.properties` 与显式 `@Config` 全部升到 `sdk=37`,`android-all` 改为 `17-robolectric-15733970`。配置仍在 14 个模块重复,后续可下沉到约定插件。
6. **测试盲区**:
   - **Android 实际渲染的 Legacy 页面零 UI 测试**——androidHostTest 的 `*ScreenTest` 直测 commonMain 新页面,而 Android 运行时经 `Platform*Screen.android.kt` 走 Legacy(被测页面只有 iOS 在渲染且 iOS 不可运行);
   - `feature:me` 的 `InAppUpdate.kt`(APK 下载 + 拉起安装器)无任何测试;
   - `androidApp` 的 `AndroidLocationSource`、`TransitRepository`(USE_NEW_STORE=false 仍是线上路径)、`BusStopWidgetProvider` 无测试;
   - `core/model` 无测试目录。
7. **无 CI 测试流水线**:`.github/workflows` 只有发布同步;AGENTS.md 要求"提交前过测试"全靠自觉。最低成本的 PR 触发 `./gradlew test` 即可。
8. **compose_stability.conf 陈旧条目**:`TransitCity`/`LiveBus`/`BusLineDirection`/`CandidateLine*` 已不再直接作 Composable 参数(无害,可清理);`BusStop` 含 `metroTransfers: List<String>` 却是唯一直接作参数的模型,整行重组,可把列表拆出。

---

## 5. P2:结构性技术债(需要决策,不是 bug)

### 5.1 双轨 UI(已解决,选 A)

- Android 四大主页已切回 commonMain 的 v3 页面,Legacy 逆向版页面(约 5900 行)已删除;`Platform*Screen.android.kt` 只做直通。
- v3 页面、全套 UI 测试现在就是 Android 线上渲染的页面;走向条/乘车码弹层/到站组件只剩一套。
- 连带完成 material-icons 替换(Robolectric 升级见 §8)。

### 5.2 iOS 阶段 G(已冻结)

- 无 Xcode 工程、无 `startKoin`、平台绑定只有 Android;底栏「更多」、深链入口等仍是空壳。
- **决策:冻结,不排期、不作为发布目标**。iOS 保留 KMP 编译目标和空壳 actual(保证 commonMain 不写平台 API),`trackrModules` 已删掉只对 iOS 生效的空模块分支。恢复排期时再补 Koin 平台模块和入口。

### 5.3 AGENTS.md 与代码的历史漂移(已同步)

- 双轨 UI 决策后已把第 19-21/23 步的描述、iOS 冻结、`TrackrStartup` 启动异步化、Robolectric sdk=37、material-icons 移除写回 AGENTS.md 和 docs/testing.md。

---

## 6. 建议实施路线

| 批次 | 内容 | 预估 |
| --- | --- | --- |
| ~~① 立即(半天)~~ | ~~1.1 轮询兜底、1.2 提醒写盘 catch、1.4 cityId 修正、1.6 权限+cleartext、§4.1 内存+清日志、§4.3 proguard~~ | ✅ 已完成(2026-11-04,见 §0) |
| ~~② 本周(1-2 天)~~ | ~~1.3 返程假站序拦截、1.5 Mygolbs 解析、2.1 错误信息归一、2.3 收藏 loading、2.4 搜索空态、2.6 小点击目标~~ | ✅ 已完成(2026-11-04,见 §0) |
| ~~③ 下周(2-3 天)~~ | ~~2.5 布局魔法数(底栏/420dp/110px/240dp)、2.7 颜色 Token 收敛、§3 并发上限与缓存治理、热路径 IPC、§4 死配置~~ | ✅ 已完成(2026-11-04) |
| ~~④ 机制补齐~~ | ~~4.7 CI 流水线、4.5 Robolectric 升级、4.6 core:model 测试、2.8 提示统一、2.9 术语~~ | ✅ 已完成(2026-11-04,见上方批次④) |
| ~~⑤ 决策项~~ | ~~§8 七项决策~~ | ✅ 已完成(2026-11-04,见 §0 批次⑤) |

## 7. 验证命令

```bash
export JAVA_HOME="/c/Users/Wlos/.workbuddy-ai/binaries/java/jdk-21.0.13+9"   # 本机未设 JAVA_HOME
./gradlew test --continue                        # 全量测试(批次①后应全绿)
./gradlew :androidApp:assembleRelease            # release 包
./gradlew :feature:bus:compileKotlinIosSimulatorArm64   # iOS 编译(其余模块同理)
```

---

## 8. 决策项汇总(已拍板并完成,详见 §0 批次⑤)

| # | 决策 | 结论 |
| --- | --- | --- |
| 1 | **双轨 UI(§5.1)** | **A**:Android 切回 v3,删除 Legacy 四大页;测试对象与线上页面一致 |
| 2 | **iOS 阶段 G(§5.2)** | **冻结**,不作为发布目标;删除 `platformFeatureModules` 空分支 |
| 3 | **文案资源化(§2.2)** | **降级**:不单独排期,新改动页面顺手资源化 |
| 4 | **Robolectric sdk 34 → 37** | **已完成**:Robolectric 4.17,sdk=37,`android-all:17-robolectric-15733970` |
| 5 | **产品命名** | 正式名称 **Trackr**;应用名、版权、通知、LICENSE、README 已统一 |
| 6 | **主线程阻塞 IO(§3 遗留)** | **已完成启动异步化**:`TrackrStartup` + UI/接收器/小组件门控 |
| 7 | **深链 `trackr://stop`** | **删除**(生产无发出方) |
