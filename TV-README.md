# BP PLAYER · Android TV / Android 6.0 适配说明

本分支在 `Main8986/bp-player-android` 基础上做了两件事：

1. **最低系统从 Android 8.0（API 26）下探到 Android 6.0（API 23）**
2. **增加 Android TV 入口与遥控器焦点层**（不引入 Leanback / Compose 依赖，手机行为不变）

---

## 一、API 23 兼容改动

`build.sh` 两处构建参数已改为 API 23：

- `aapt2 link --min-sdk-version 23`
- `d8 --min-api 23`

应用代码里清掉了 4 处 API 24+ 才有的调用：

| 文件 | 原写法 | 改为 |
| --- | --- | --- |
| `StreamProxy.java` | `keySet().stream().noneMatch(...)` | 普通 for 循环 |
| `YouTubeStream.java` | `java.util.List.of()` | `Collections.emptyList()` |
| `DanmakuTimeline.java` | `List.sort(...)` | `Collections.sort(...)` |
| `DetailActivity.java` | `List.sort(...)` | `Collections.sort(...)` |
| `License.java` | `java.util.Base64`（API 26） | `android.util.Base64`（含 base64url / PEM 两个小工具方法） |

通知渠道、RenderEffect/AGSL、ImageDecoder 等原本就有 `SDK_INT` 判断或独立类隔离，未改动。

**已知残留风险（来自第三方 jar，不是应用代码）**：NewPipe extractor 内部仍引用
`java.util.Base64`（API 26）。只有在走「YouTube 预告片搜索/解析」这条路径时才会碰到，
Android 6/7 上该功能可能抛 `NoClassDefFoundError`；正常 Emby 播放不受影响。

---

## 二、TV 适配内容

- `AndroidManifest.xml`
  - `LEANBACK_LAUNCHER` 入口（电视主屏可见）
  - `android:banner="@drawable/tv_banner"`（320×180）
  - `uses-feature`：`android.software.leanback` / `android.hardware.touchscreen` / `android.hardware.gamepad` 全部 `required="false"`
- `res/drawable/tv_banner.png`：电视横幅
- 新增 `TvUi.java`
  - 识别电视/盒子：`UI_MODE_TYPE_TELEVISION`、`FEATURE_LEANBACK`、或无触摸屏设备
  - 遍历视图树，把所有 `clickable` 控件设为可聚焦
  - 焦点态：1.05 倍缩放 + 2dp 强调色描边（画在 `ViewOverlay`，不破坏原有 foreground/ripple）
  - 进入页面自动把焦点放到第一个可聚焦控件
  - 电视上保持屏幕常亮
- `MainActivity` / `LibraryActivity` / `DetailActivity` / `PlayerActivity` 在 `setContentView` 后调用 `TvUi.install(this)`
- 播放器原有遥控按键继续有效：方向键左右快进/快退 10 秒、上下调音量、OK 呼出控制条、媒体键播放/暂停

参考过的开源实现（只借鉴交互，不复制代码）：
Jellyfin for Android TV（Leanback 行/网格焦点）、Wholphin（Compose TV 焦点恢复）、
Lumy Player（纯 View、无 Leanback 的 TV 兼容路线）、ChaiChaiEmbyTV / Flow（TV 端出包与扫码配置思路）。

---

## 三、构建（Windows，本机已验证）

工具链在本机 `D:\dsh\toolchain`：

- JDK 17：`D:\dsh\toolchain\jdk\jdk-17.0.21.1+2`
- SDK：`D:\dsh\toolchain\sdk`（platform-34 + build-tools 34.0.0）
- D8：`D:\dsh\toolchain\r8.jar`（build-tools 自带的 8.2.2 在 media3 的
  `BundleableByteArray$InProcessBinder` 上会内部崩溃，换成了 R8 9.5.34）

```bash
cd /d/dsh/bp-src/bp-player-android-main
export PATH=/d/dsh/toolchain/jdk/jdk-17.0.21.1+2/bin:/d/dsh/toolchain/bin:$PATH
export ANDROID_HOME="D:/dsh/toolchain/sdk"
export D8_JAR="D:/dsh/toolchain/r8.jar"
export KS="D:/dsh/bp-src/bp-player-android-main/keystore/bp.jks"
export KS_PASS='bptv2026' KS_ALIAS=bp
export VNAME="2.71.13-tv" VCODE=357
sh build.sh
```

Lite（去掉 libmpv / FFmpeg，产物约 15MB，可装 32 位老盒子）：

```bash
mv lib /tmp/lib-backup && OUT=out-lite VNAME=2.71.13-tv-lite VCODE=358 sh build.sh; mv /tmp/lib-backup lib
```

`build.sh` 另外加了三处 Windows 兼容修正：

- `wpath()`（`cygpath -w`）把传给 aapt2 / javac / d8 / apksigner 的路径转成 Windows 路径
- `javac` 的 `@sources.txt` 改为写入 Windows 路径（MSYS 不转换 `@` 参数）
- Windows 下 classpath 分隔符用 `;`
- 支持 `D:/...` 形式的绝对 keystore 路径
- 提供 `zip` 兼容脚本（本机无 `zip` 命令，用 Python zipfile 实现）

---

## 四、产物

| 文件 | 适用设备 | 说明 |
| --- | --- | --- |
| `dist/BP-PLAYER-2.71.13-tv-arm64.apk` | 64 位 ARM 电视/盒子，Android 6.0+ | 含 libmpv/FFmpeg，32MB |
| `dist/BP-PLAYER-2.71.13-tv-lite.apk` | 任意 ABI（含 32 位老盒子），Android 6.0+ | 无原生库，仅 ExoPlayer，15MB |

两者同包名 `com.YellowGoose.BaiPiao`，签名一致，可互相覆盖升级。

安装：

```bash
adb install -r dist/BP-PLAYER-2.71.13-tv-lite.apk
```

或 U 盘拷贝到电视，用文件管理器安装。

---

## 五、还没做的

- 10-foot 大字体重排（当前只是放大焦点 + 描边，字号仍按手机 dp）
- 电视端扫码配置服务器（手机版已有剪贴板识别，可后续接二维码）
- 真机验收：本机没有电视/盒子，也未跑模拟器，焦点顺序需要实机微调
