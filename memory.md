# 二改功能记录

## 进入视频自动播放开关（2026-12-23）
- 功能：设置 → 播放 → 播放分组首行新增「进入视频自动播放」开关，默认开启（即原有行为）。关闭后，点进视频页（含直播间）只建队列并预加载，不起播，等用户点播放键；播完自动连播、手动切 P、手动点队列、手动点播放不受影响；返回已有视频页仍不续播。桌面端共享显示该开关但不读取，行为不变。
- 偏好：`PlaybackPrefs.autoPlay`（DataStore key `playback_auto_play`，默认 `true`）。
- 涉及文件（均带 `二改新增` 注释）：
  - `shared/src/commonMain/kotlin/dev/bilby/data/SettingsStore.kt`：`PlaybackPrefs.autoPlay`、`playbackPrefs` / `savePlaybackPrefs` 读写、`KEY_AUTO_PLAY`
  - `shared/src/commonMain/kotlin/dev/bilby/ui/settings/SettingsViewModel.kt`：`SettingsUiState.autoPlay`、收集 `playbackPrefs`、`setAutoPlay()`
  - `shared/src/commonMain/kotlin/dev/bilby/ui/settings/SettingsPages.kt`：`PlaybackSettingsPage` 新增 `onAutoPlayChange` 参数与首行 `ToggleSettingRow`（图标 `Icons.Outlined.PlayCircleOutline`）
  - `shared/src/commonMain/kotlin/dev/bilby/ui/BilbyApp.kt`：`PlaybackSettingsPage` 接线 `vm::setAutoPlay`
  - `shared/src/commonMain/composeResources/values/strings.xml`、`values-en/strings.xml`：`settings_auto_play` / `settings_auto_play_subtitle`
  - `shared/src/androidMain/kotlin/dev/bilby/player/AudioPlaybackService.kt`：`autoPlayOnOpen` 镜像；`openFrame` 的 `replaceQueue` 起播参数、带 `requestedCid` 的 `playPart` 透传；`playLive` 的 `setQueue` 起播参数；`playPart` 新增可选 `playWhenReady`

## 构建默认只出 arm64-v8a（2026-12-23）
- 机制：`app/build.gradle.kts` 读取 Gradle 属性 `bilby.abis`（默认 `arm64-v8a`，只拆出一个架构、不带 universal；`-Pbilby.abis=all` 恢复三 ABI 拆包 + universal，Debug 也恢复通用包）。debug 与 release 默认都只出 `app-arm64-v8a-<buildType>.apk`。
- 涉及文件：
  - `app/build.gradle.kts`：`bilby.abis` 解析、`splits.abi` 的 `include`/`isUniversalApk`、`enableAbiSplits` 默认值
  - `scripts/build-android.ps1`：新增 `-Abi arm64-v8a|all`（默认 arm64-v8a），追加 `-Pbilby.abis`
  - `.github/workflows/android-build.yml`：新增 `abi` 下拉输入（默认 arm64-v8a），debug/release 构建命令传 `-Pbilby.abis`，Release 说明表同步更新
- 实测：默认 `:app:assembleRelease` 仅产出 `app-arm64-v8a-release.apk`（lib 仅 arm64-v8a）；`-Pbilby.abis=all` 产出 4 个包。

## 更新检查改指向本 fork（2026-12-23）
- 问题：`GithubReleaseClient.LATEST_RELEASE_SOURCES` 硬编码上游 `NihilDigit/bilby`，fork 的 release 包（版本 `0.0.0-dev` 等）会判定上游更新并弹开屏更新弹窗。
- 修复（仅 Android 生效；桌面端仍查上游，未改 desktop 代码）：
  - `shared/src/androidMain/kotlin/dev/bilby/update/AndroidAppUpdater.kt`：新增顶层 `FORK_RELEASE_SOURCES` 指向 `https://api.github.com/repos/maochenyu-me/bilby/releases/latest` 并传给 `GithubReleaseClient`；`pickApk` 优先匹配 `bilby-fork-<版本>-<abi>.apk` / `bilby-fork-<版本>-universal.apk`，再回退上游命名。
  - `shared/src/commonMain/kotlin/dev/bilby/update/GithubReleases.kt`：tag 解析兼容 `app-v<版本>` 前缀（`removePrefix("app-v").removePrefix("v")`）；Release 查询返回 404 视为无 Release（`UpToDate`），不算检查失败。对上游 `v...` 标签的桌面端行为无影响。
  - fork 的 Android 发布工作流产出 `app-v<version>` tag + `bilby-fork-<version>-arm64-v8a.apk`，与本应用内更新匹配；仓库尚无 Release 时开屏不弹、手动检查显示已是最新。

## 图标渐变美化（2026-12-23）
- 正式包自适应图标背景改为对角渐变：`#33447A`（左上深靛蓝）→ `#4A5C92`（品牌蓝）→ `#7B6BD6`（右下紫蓝），叠左上径向柔光；前景白色袋狸 B 改为上白下淡蓝紫微渐变 `#FFFFFF` → `#DDE3FF`（几何不变）。
- debug 图标同步：背景浅色渐变 `#FAF8FF` → `#E6E3FA`，前景深蓝→紫渐变 `#3D4C7E` → `#6A4FA8`。
- 涉及文件：
  - 新增 `app/src/main/res/drawable/ic_launcher_background.xml`、`app/src/debug/res/drawable/ic_launcher_background.xml`
  - `app/src/main/res/mipmap-anydpi/ic_launcher.xml`：background 改指向 `@drawable/ic_launcher_background`
  - `app/src/main/res/drawable/ic_launcher_foreground.xml`、`app/src/debug/res/drawable/ic_launcher_foreground.xml`：颜色换成内联 gradient（`aapt:attr`），路径几何未变；monochrome 层未动；桌面 `app-icon.png` 未动。
- 后续调整（19:15 版渐变在桌面几乎看不出）：自适应图标只显示中心 72×72，原渐变起止点 (0,0)→(108,108) 的两端被裁掉。收进可见区并加大色差：背景 `start(22,22)→end(86,86)`，`#2E3C78 → #4A5C92(0.46) → #9B7BE8`，柔光中心 (40,34) r58；前景 `#FFFFFF → #D3DBFF`；debug 背景 `#F5F3FF → #D9CFFF`（同样 22→86）。构建 0.0.3（versionCode 3），APK 内 `res/RV.xml` 已确认新渐变值。

## 进度条增强四件套（参考 BiliPai，2026-12-26）
- 分支：`feat/progress-bar-enhancements`（从 `app` 切出），真机测试通过后已快进合入 `app`（含修复 commit `1ffb6de`），随 **0.0.5** 正式包发布并推送 `origin/app`。Android 端专属，桌面端、听视频页、直播、PiP 均不生效。
- 入口与默认值：设置 →「播放器外观与手势」（`SettingsSection.Gestures` → `PlayerCustomizationPage` → `GestureCustomizationCards` 底部「进度条」组，仅 `isAndroidUi` 显示）。`ProgressBarPrefs` 四个开关**默认全部关闭**，DataStore 键名与 BiliPai 一致：
  1. `progress_fine_scrubbing_enabled` 上滑精准时间轴（上滑 36dp 进精准，下滑 12dp 退出迟滞；1/4 速度与窗口；退出精准按相对锚点续滑不跳变；精准态满宽胶片带，有雪碧图铺缩略帧、无雪碧图降级精密刻度尺）
  2. `progress_peak_danmaku_enabled` 显示弹幕热度（全片 6 分钟分段弹幕算密度山脊，画在轨道与已播进度下层；QUIET/NORMAL/HOT 分档）
  3. `progress_snap_and_origin_cancel_enabled` 磁吸与回原点取消（普通模式吸附章节 `view_points` 与高能峰值点，精准模式不强行磁吸；拖离起点超阈值再回起点容差内松手不跳转、恢复拖动前播放态并提示「松手取消跳转」）
  4. `seek_preview_pendulum_enabled` 进度条预览惯性倾斜（显示雪碧图缩略图气泡并随横向拖动速度倾斜，最大 3.5°、精准态 1.75°，85ms 静止或松手回正，减弱动效时恒 0°）
- 隔离机制：
  - 配置与数据源经 CompositionLocal（`LocalProgressBarPrefs`、`LocalProgressEnhancementSource`）下发，在 `BilbyApp` 根部提供；桌面端 `source = null` 且不渲染开关组。
  - `rememberSeekBarEnhancements` 仅在 `enabled = isAndroidUi && !pip && gestures.seek` 且至少一个开关打开、`durationMs > 0` 时工作，否则返回 `null` 且**不发任何网络请求**；`SeekBar` 收到 `enhancements == null` 时走原 `detectHorizontalDragGestures` 与原时间气泡。
  - `SeekBar` 新增参数均有默认值（`enhancements = null`、`onSeekCancel = null`），`ListenScreen` 等现有调用方零改动。
- 数据与网络：
  - 雪碧图走 `/x/player/videoshot`（不签名），`SeekPreviewRepository` 内存缓存 20 条 / 5 分钟；章节看点 `view_points` 复用 `SubtitleRepository.fetchPlayerV2`（3 秒缓存 + 并发归并），新增 `SubtitleRepository.viewPoints`。
  - 弹幕热度复用 `DanmakuRepository.getSegment` 拉全片 6 分钟分段（`Semaphore(3)` 限并发，按 cid 缓存 5 分钟，取消不缓存），磁吸开启而热度曲线关闭时复用该数据计算峰值吸附点但不绘制曲线。
  - 雪碧图位图用 Coil3 `SingletonImageLoader` 原尺寸解码（`ImageResult.image` 非空），最多缓存 6 张 sheet 位图，失败记 `BiliLog.w` 并降级。
- 新增文件（均标 `// 二改新增`）：
  - `shared/src/commonMain/kotlin/dev/bilby/ui/player/progress/DanmakuHeatPolicy.kt`（纯函数热度分桶/归一化/密度映射）
  - `shared/src/commonMain/kotlin/dev/bilby/ui/player/progress/ProgressScrubPolicy.kt`（纯策略：迟滞、相对锚点、磁吸/回原点会话、峰值提取、胶片带尺寸、竖屏雪碧图去黑边）
  - `shared/src/commonMain/kotlin/dev/bilby/ui/player/progress/SeekPreviewPendulum.kt`（摆锤纯函数 + VelocityTracker/Animatable 控制器）
  - `shared/src/commonMain/kotlin/dev/bilby/ui/player/progress/ProgressEnhancements.kt`（接缝模型 + CompositionLocal + `rememberSeekBarEnhancements` 懒加载装配）
  - `shared/src/commonMain/kotlin/dev/bilby/ui/player/progress/ProgressEnhancementOverlay.kt`（山脊绘制、胶片带覆盖层、雪碧图增强气泡）
  - `shared/src/commonMain/kotlin/dev/bilby/data/SeekPreviewRepository.kt`、`DanmakuHeatRepository.kt`
  - 单测：`shared/src/commonTest/kotlin/dev/bilby/ui/player/progress/ProgressScrubPolicyTest.kt`、`shared/src/commonTest/kotlin/dev/bilby/data/SeekPreviewRepositoryTest.kt`
- 小改现有文件：`api/dto/SubtitleDto.kt`（`PlayerV2Dto.viewPoints` + `ViewPointDto`）、`data/SubtitleRepository.kt`、`data/SettingsStore.kt`（`ProgressBarPrefs` + Flow/保存方法 + 4 键）、`ui/settings/SettingsViewModel.kt`、`ui/settings/PlayerCustomizationPage.kt`、`ui/BilbyApp.kt`、`ui/player/PlayerShell.kt`（`PlayerShellActions.seekCancel` + `PlayerShellScope.onSeekCancel()`，取消时恢复 `resumeAfterDrag` 与 `dragPositionMillis`）、`ui/video/BilbyPlayer.kt`（`bvid` 参数与门控接线）、`ui/video/VideoScreen.kt`（传 `bvid`）、`ui/components/SeekBar.kt`（新 pointerInput 分支、山脊绘制、增强气泡分支）、中英 `strings.xml`（12 个新 key）。
- 验证（未跑 Gradle 构建/打包，真机测试留给克喵）：
  - 用缓存 Kotlin 2.4.21 编译器 + serialization 插件独立编译纯策略与 `VideoshotData` 并跑 JUnit 4，**12/12 通过**；进程 classpath 需带 `kotlin-reflect`，否则 Kotlin data class 默认参数生成 `ERROR_EXPR 'Default Stub'`。
  - 关键 Compose/Coil3 API（`awaitEachGesture`/`drag`/`awaitHorizontalTouchSlopOrCancellation`、`AnimationSpecKt.spring(visibilityThreshold=...)`、`Animatable(0f)` 工厂、`ImageResult.image`、`Size.ORIGINAL`）均已用 `javap` 核对；两个 `strings.xml` 通过 XML 解析与 12 key 对齐检查；临时目录已清理。
- 已知边界：
  - 弹幕全零、分段拉取失败或接口无数据时不画热度山脊；首次开启热度需并发拉最多全片分段，约几秒后才出现山脊/峰值点。
  - 部分稿件无 `view_points`（章节）或无雪碧图（`videoshot` 为空）属正常：无章节则只吸峰值点，无雪碧图降级精密刻度尺/纯时间气泡。
  - 增强会话的 `pointerInput` 以精准/磁吸/摆锤开关为 key，拖动途中去设置里关掉开关会取消当前手势并按取消跳转处理（恢复原播放态）。

## 热搜榜单（参考 BiliPai，Android 专属，2026-12-26）
- 分支：`feat/search-hot-search`（从 `app` 切出），真机确认后已快进合入 `app`（`d54c206`），随 **0.0.6** 正式包发布并推送 `origin/app`。默认关闭，DataStore 键 `search_hot_enabled`（存于 `AppearancePrefs.searchHotEnabled`）。
- 入口与开关：设置 → 外观 →「搜索着陆页」正下方「热搜榜单」（仅 `isAndroidUi` 显示）。总开关关闭时热搜区完全消失、零热搜请求；开启后标题栏有「完整榜单 ›」、刷新、眼睛，眼睛只做会话内临时折叠（显示「已隐藏热搜」，不改持久开关）。
- 着陆页适配（仅 Android 生效；桌面端搜索框与着陆页保持上游原样）：
  - 着陆页搜索框 56dp、放大镜 24dp（`SearchField` 新增可选 `minHeight` / `iconSize` 默认原值；结果页顶栏与其他页面仍 48dp / 20dp）。框尺寸不随热搜开关变化。
  - 热搜关闭：保持原权重 2:3 布局，只换上面框体尺寸。热搜开启：品牌与搜索框上移（普通竖屏顶距 24dp、宽屏 32dp、聚焦/紧凑高度 8dp），下方与搜索框左右对齐限宽 `720.dp`。
  - 非紧凑高度：热搜（Compact <600dp 2 列，其余 3 列；前 10 条纯文字行、无序号、行尾 icon→直播标→推荐理由）在上、原最近搜索 chip 在下，同一纵向滚动列；打字有补全词时只显示补全列表。
  - 紧凑高度（`rememberIsHeightCompact()`，<480dp 手机横屏）：下方左右双栏，左栏热搜独立滚动、右栏最近搜索独立滚动，最近搜索为空时热搜单列；外层 `imePadding` 保证键盘弹出时搜索框不被挤掉。
  - 点热搜词：收键盘清焦点，复用 `SearchChatViewModel.searchFromHistory` 填词直搜并记入历史；忽略接口 `uri`/`goto`。
- 完整榜单：`PaneSheet`（`skipPartiallyExpanded = true`），标题 `bilibili 热搜`，顶栏刷新按钮 + 下拉刷新；拉前 30 条（置顶 `top_list` 红色向上箭头不占名次，普通 1~3 名主题色斜体粗体，其余次级色数字，行间缩进细分割线），不带 BiliPai 位图横幅。
- 数据与网络：
  - 主路 `GET /x/web-interface/wbi/search/square`（WBI 签名，`Referer: https://search.bilibili.com/`）解析 `data.trending.top_list/list`；失败、风控 `v_voucher` 或空列表时兜底 `https://s.search.bilibili.com/main/hotword`（根节点 `top_list/list`，走 `BiliClient.kt` 新增 `getRootJson`）。
  - `icon` 用 `JsonElement?` 兼容字符串/数字/对象并转 `https`；按 `keyword`（回退 `show_name`）合并去重、双空丢弃；`recommend_reason` 的中间点替换为双空格；`icon` 图用 `BiliAsyncImage`（自带 Referer 防盗链）。
  - 一次网络拉 30 条入内存缓存（TTL 5 分钟，`Mutex` 保护），预览/完整榜单共享；强制刷新绕过缓存，VM 新 Job 取消旧 Job 并 `ensureActive` 防迟到覆盖；开关关闭时 VM `loadSearchHot` 还有 `isAndroidUi` 双保险。
- 改动/新增文件：
  - 新增 `shared/src/commonMain/kotlin/dev/bilby/ui/search/SearchHotContent.kt`、`SearchHotPolicy.kt`
  - 新增 `shared/src/commonTest/kotlin/dev/bilby/data/SearchHotRepositoryTest.kt`
  - 小改 `api/BiliClient.kt`（`getRootJson`）、`api/dto/SearchDto.kt`（热搜 DTO）、`data/SearchRepository.kt`（`hotSearch`、5 分钟缓存与纯清洗）、`data/SettingsStore.kt`（偏好）、`ui/components/SearchField.kt`（可选尺寸参数）、`ui/search/SearchChatViewModel.kt`、`SearchChatScreen.kt`、`ui/settings/SettingsViewModel.kt`、`SettingsPages.kt`、`ui/BilbyApp.kt`、中英 `strings.xml`（各新增 12 个 key）；本地 `notes/search-hot.md`（gitignored）记录接口实测。
- 验证（2026-12-26）：
  - `./gradlew :shared:testAndroidHostTest --tests "dev.bilby.data.SearchHotRepositoryTest" :shared:compileKotlinDesktop :app:assembleDebug -Pbilby.abis=arm64-v8a` → **BUILD SUCCESSFUL**；新增单测 **6/6 通过**（0 failures / 0 errors），桌面端 `compileKotlinDesktop` 通过，新增代码无编译警告，未引入 Kover/Detekt 等工具。
  - 真机验证已由克喵确认通过，合回 `app` 并推送。
  - debug 产物：`app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`（包名 `dev.bilby.debug`，仅 `arm64-v8a`，未压缩 dex 故体积约 108 MiB，SHA256 `da7d94283205b62a5a7f96b35651b07d890c9c4e92d8fbb80949f89a22ba5fba`）。
  - 0.0.6 正式产物（2026-12-26）：`./gradlew :app:assembleRelease -PbilbyVersion=0.0.6 -Pbilby.abis=arm64-v8a` BUILD SUCCESSFUL；`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（11.3 MB，`dev.bilby.fork`，versionCode 6 / versionName 0.0.6，`arm64-v8a`，正式签名 `CN=BBSpace Fork`，SHA256 `09c85219128fefe47ac637eeefaeb8afb355d91715940ba7b2349464c2a347a7`）。
  - 0.0.7 正式产物（2026-12-27）：合并上游 `0667229`（`d9a2d33`，含收藏的合集/赛季、夜间白名单、画面比例、弹幕 UX）后构建；`./gradlew :app:assembleRelease -PbilbyVersion=0.0.7 -Pbilby.abis=arm64-v8a` BUILD SUCCESSFUL；`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（11.4 MB，`dev.bilby.fork`，versionCode 7 / versionName 0.0.7，`arm64-v8a`，正式签名 `CN=BBSpace Fork`，SHA256 `5439cdc8e0d7affbcaeacf38c2eb0d84d36993ceabae3477745b72cf41eb11f2`）。
  - 0.0.8 正式产物（2026-12-27）：合入 `feat/player-topbar-overflow`（`20ed28d`，全屏顶栏按实测宽度排布 + 溢出自动收入 `⋮` 菜单 + 选集/小窗纳入顶栏自定义、布局配置 v2 迁移）后构建；`./gradlew :app:assembleRelease -PbilbyVersion=0.0.8 -Pbilby.abis=arm64-v8a` BUILD SUCCESSFUL；`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（11.4 MB / 11,963,392 B，`dev.bilby.fork`，versionCode 8 / versionName 0.0.8，`arm64-v8a`，正式签名 `CN=BBSpace Fork`，SHA256 `16353a55e0726e2011b93e48567a06f5510f9db3e934bd5f215d1d90e9547e9e`）。

## 听视频本地 LRC 歌词（2026-12-27）
- 分支：`feat/listen-local-lrc`（从 `app` 切出），真机测试通过后合入 `app`（功能提交 `8e929e7`，合并提交 `173b664`），随 **0.0.9** 正式包发布并推送 `origin/app`。
- 功能与交互：
  - 听视频页字幕/歌词菜单新增「选择本地 LRC 文件」与「移除本地 LRC」：按 `bvid + cid` 持久化（与 B 站字幕状态独立，不覆盖字幕数据），支持 SAF 文件选择器；读取支持 UTF-8（含 BOM）、UTF-16、GB18030（`LrcDecoder`），解析支持多时间标签、`offset`、增强 LRC 标签与空正文/无时间标签/过大/乱码明确报错（`LrcParser`）。
  - 有本地 LRC 的分 P 进入听视频默认显示**封面模式**（会话内状态 `localLyricsVisible` 初值 false，不持久化模式选择），字幕菜单中提供「显示歌词 / 显示封面」切换项并显示文件名与移除入口；无本地 LRC 的分 P 维持原 B 站字幕歌词逻辑。
  - 横竖屏适配沿用 `ListenScreen` 原有歌词列表与横屏双栏布局，不遮挡控制区；歌词点击/seek 复用原字幕跳转。
- 修复与边界经验：
  - 同时间戳多行（如 `[03:52.316]` 同时写“监制”“企宣”）若各自生成同 `fromMillis` 的 `SubtitleCue`，会在手动滚动 `LazyColumn` 预组合时报 `IllegalArgumentException: Key "<millis>" was already used` 崩溃。现 `mergeSameTimeCues` 将相同时间戳行用换行合并成一句（`fromMillis` 严格递增），`LocalLrcStore` 磁盘读取时也自动合并旧版本已保存的未合并数据；列表 item key 额外拼接下标兜底。
  - 歌词列表手动拖动与松手后 3 秒（`LyricsUserScrollIdleMillis`）内暂停自动拉回当前句，避免抢滚动。
  - 字幕菜单中本地 LRC 的选中态与可见态须分开判断（`localLrcSelected = hasLocalLyrics`，`localLrcVisible = isLocalLyricsShown`），否则封面模式下菜单找不到切回歌词的入口。
- 新增文件：
  - `shared/src/commonMain/kotlin/dev/bilby/data/LrcParser.kt`、`LrcDecoder.kt`、`LocalLrcStore.kt`
  - `shared/src/commonMain/kotlin/dev/bilby/ui/LocalLrcPicker.kt`（expect）、`shared/src/androidMain/kotlin/dev/bilby/ui/LocalLrcPicker.android.kt`（SAF）、`shared/src/desktopMain/kotlin/dev/bilby/ui/LocalLrcPicker.desktop.kt`（桌面占位）
  - `shared/src/commonMain/kotlin/dev/bilby/ui/listen/LocalLrcDialogs.kt`
  - 单测：`shared/src/commonTest/kotlin/dev/bilby/data/LocalLrcTest.kt`（`./gradlew :shared:testAndroidHostTest --tests dev.bilby.data.LocalLrcTest` 全部通过）
- 0.0.9 正式产物（2026-12-27）：`./gradlew :app:assembleRelease "-PbilbyVersion=0.0.9" "-Pbilby.abis=arm64-v8a"` BUILD SUCCESSFUL（PowerShell 下 `-P` 参数需加引号，否则 `-PbilbyVersion` 会被拆断导致 desktop MSI 版本号报错）；`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（11.4 MB / 11,996,780 B，`dev.bilby.fork`，versionCode 9 / versionName 0.0.9，`arm64-v8a`，正式签名 `CN=BBSpace Fork`，SHA256 `b92b1c5ef9614f963437a7b165b226c1e5a60fc16d50778ff67c5b847aa9b46d`）。

- 0.0.10 正式产物（2026-12-27）：合并上游 `af18d4c`（白名单搜索、自适应夜间导航、多时段规则、双列卡片、评论回显，合并提交 `ab70362`）后构建；`./gradlew :app:assembleRelease "-PbilbyVersion=0.0.10" "-Pbilby.abis=arm64-v8a"` BUILD SUCCESSFUL；`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（12,046,292 B，`dev.bilby.fork`，versionCode 10 / versionName 0.0.10，`arm64-v8a`，正式签名 `CN=BBSpace Fork`，SHA256 `6b3fc7255d6ed49b2e6468eaaa347f193352e44f5098eab543435a3e178e2bc0`）。

- 0.0.11 正式产物（2026-12-29）：合并上游 `bfdd61f`（`0111f63` 夜间多时段命中时段显示与折叠分组紧凑快捷键、`bfdd61f` release.json 说明同步 workflow，零冲突，合并提交 `b3f6f52`）后构建；`:shared:compileAndroidMain` 与 `NightModeTest` 通过；`./gradlew :app:assembleRelease "-PbilbyVersion=0.0.11" "-Pbilby.abis=arm64-v8a"` BUILD SUCCESSFUL；`app/build/outputs/apk/release/app-arm64-v8a-release.apk`（12,046,300 B，`dev.bilby.fork`，versionCode 11 / versionName 0.0.11，`arm64-v8a`，正式签名 `CN=BBSpace Fork`，SHA256 `db229431f9842cc641755ecebb3fac5ca70e58875b51fb369a234232aabd75be`）。
