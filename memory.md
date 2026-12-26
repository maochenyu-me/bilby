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
