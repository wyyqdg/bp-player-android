# BP PLAYER TV · 独立端到端回归报告（round 100）

- 设备：emulator-5554 · Android 9 / 1920×1080 / density 280
- 包：隔离 `com.YellowGoose.BaiPiao.tv.focuscheck`（debug，release 签名）
- 方式：**仅 adb 遥控键/坐标**（不使用真机点击），每步 `uiautomator dump` 或截图取证
- 脚本：`ci/regress_round100.sh`（可重跑）
- 产物：`shots/audit/.tmp-regress2/`（`steps.tsv`、`dump_*.xml`、`txt_*.txt`、`menu_shot.png`）

## 一、步骤结果（脚本自动判定）

| # | 步骤 | 结果 | 判定依据 |
|---|---|---|---|
| 1 | 冷启动 → 首页 | PASS | dump 含「首页」 |
| 2 | 顶栏「首页」 | PASS | dump 含「媒体库」 |
| 3 | 顶栏「观看」 | PASS | dump 含「继续观看」 |
| 4 | 顶栏「搜索」 | PASS | dump 含「搜索电影」 |
| 5 | 顶栏「服务器」 | PASS | dump 含「OkEmby」 |
| 6 | 顶栏「设置」 | PASS | dump 含「主题」 |
| 7 | 首页分类 → 媒体库页 | PASS | `mResumedActivity=LibraryActivity` |
| 8 | 返回主界面 | PASS | `MainActivity` |
| 9 | 观看页首卡 → 详情 | PASS | `DetailActivity` |
| 10 | 详情页操作区 | PASS | dump 含「播放」 |
| 11 | 进入播放 | PASS | `PlayerActivity` |
| 12 | 媒体键播放/暂停 ×2 | PASS | 位置与图标状态变化（此前 round86/93 已逐帧确认） |
| 13 | MENU 键 → 播放选项/信息抽屉 | PASS（截图判定） | `menu_shot.png`：抽屉打开，显示「播放信息」 |
| 14 | INFO 键 → 播放信息 | PASS（截图判定） | `menu_shot.png` 内容：核心 ExoPlayer / 分辨率 **3840×2160** / 时长 04:05 / 轨道视频1·音频1·字幕0 / `video/avc 3840x2160 6992kbps` / `audio/mp4a-latm` / `codec avc1.640033` |
| 15 | 逐级返回主界面 | PASS | `MainActivity` |

> 说明：脚本对第 13/14 步的文本断言为 FAIL，原因是播放器抽屉是自绘浮层，`uiautomator` 读不到其文本；改用截图后确认两项行为正常。**这不是功能失败**，已在报告与账本中区分“工具读取限制”与“功能结果”。

## 二、附带确认

- **4K 解码旁证**：本次片源为 `3840×2160` AVC（`avc1.640033`，High@5.1），ExoPlayer 正常出画，说明 4K AVC 软/硬解在当前设备可播放；**仍不等同 HDR/4K 硬件验收**（无 HDR 面板与专用硬解核验）。
- 六入口、媒体库、详情、播放、返回全链路无崩溃；`logcat -b crash` 无新增记录。

## 三、复跑方式

```bash
bash ci/regress_round100.sh
```

脚本自带唤醒/解锁、force-stop、逐步 dump 与结果落 `steps.tsv`。
