# TV-only 适配说明（本轮重构）

面向 Android TV 的 ten-foot（三米外可读）改造与手机残留清理。目标包名 `com.YellowGoose.BaiPiao.tv`，最低 API 23，编译/目标 SDK 34。

## 一、播放器：手机触控壳 → TV OSD

`PlayerActivity` 删除的整块手机交互：

- 触控手势层 `onGestureTouch` / `PlayerGestures` / `gestureLayer`
- 左侧竖排按钮栏 `buildLeftRail`、锁定按钮 `lockChip` / `lockButton` / `setLocked`
- 双击快进/后退 `doubleTap`、长按倍速 `bumpSpeed` 与 `SPEEDS` / `updateSpeedViews`
- 亮度手势 `currentBrightness` / `setBrightness`、音量手势 `audioStreamVolume`
- 竖屏锁定 `manualPortrait` 与空实现 `rotate()`
- 手机版 `place()` 几何分支（保留 `placeTv` 十尺布局）

改为：

- `layoutReferenceChrome()` 只走 `PlayerOsdGeometry.tvScale(...)` + `placeTv(...)`，固定
  `ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE`
- OSD 焦点契约：`seek` 可聚焦并支持 `onSeekKey`（左右预览、确认提交）；首次显示聚焦 `btnPlay`
- **底部两组焦点链**（修复遥控到不了选项行）：
  `上一集 → 播放 → 下一集 → 弹幕 → 音轨 → 字幕 → 选集`，双向 `setNextFocusRightId/LeftId`，
  另加 `seek ⇅ 播放`
- **遥控新增键位**：`MENU` → 播放选项抽屉，`INFO` → 播放信息，`CH+ / CH-` → 下一集 / 上一集
- 媒体键忽略自动重复（PLAY_PAUSE / NEXT / PREVIOUS / CH±），FF/REW 保留连续步进
- `showMenu()` 收敛为 7 项，速度入口改为 `pickSpeed()`

## 二、服务器页

- 删除剪贴板导入：`ServerClip.java` 整类移除，`ServersPage` 去掉粘贴按钮、`extraLines`、
  `revealRef` / `applyExtraLines` 与粘贴图标
- **保留** TV 配套的手机扫码能力：`LanConfigPairingActivity`（局域网扫码配置、配对地址、
  复制配对地址）与 QR 配对入口；WebDAV / 弹幕源 / 线路页的手机配置入口同样保留

## 三、其它 TV 适配

| 位置 | 改动 |
|---|---|
| `SettingsPage.text()` | 沙发字号钳制改为 `size>=32?size:size>=24?28:…`，40sp Trakt 设备码不再被压成 28sp |
| `WatchViews.card()` | 卡片元数据 TV 字级 `19 / 15 / 14sp` |
| `ServerIconsActivity` | 6 列网格、96dp 瓦片、TV 字号、分组弹层 `TvUi.decorate` + 分组行可聚焦 |
| `DetailActivity` | 艺术图翻页可聚焦 + 焦点环 + 弹层 decorate；资源草层 decorate + 重建回焦；四个图标胶囊补 `contentDescription`；`linkTvDetailFocus()` 在 `buildPlayback()` 统一调用（修复剧集页胶囊行不可达） |
| `WatchPage` | 删除手机 `WatchResume` 死分支，仅 TV `TvWatchResume` |

## 四、删除的死代码

| 文件 | 行数 | 原因 |
|---|---|---|
| `DownloadEngine.java` | 593 | 预加载/缓存已由 `PreloadNext` + `StreamProxy` + Exo `SimpleCache` 覆盖 |
| `MatchEngine.java` | 271 | 同上 |
| `ServerClip.java` | 304 | TV 无剪贴板，唯一消费者是 `ServersPage` |
| `HistoryPage.java` | 548 | 全仓无引用（手机时代旧页） |
| `WatchResume.java` | 46 | 仅 `WatchPage` 的 `tvResume==null` 死分支引用 |

## 五、验证约定

- 设备验证只用 **D-pad / 确认 / 返回 / MENU / INFO / 媒体键**，不使用点击与触摸手势
- 证据分三层标注：**设备实测** / **静态合同** / **未覆盖**
- host 合同位于 `ci/tests/*_host.py`，需要 JDK 的脚本加 `--jdk <path>`
- 端到端回归脚本：`ci/device/regress_tv.sh`；线路检查：`ci/device/lines_verify.py`（用法见 `ci/device/README.md`）

详见 `docs/verification-map.md`。
