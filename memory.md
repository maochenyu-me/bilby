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
