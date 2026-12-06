# BP PLAYER · Android TV / Android 6.0 适配说明

本分支基于 `Main8986/bp-player-android`，一次源码出两个包：

| 包名 | 用途 | 与上游的关系 |
| --- | --- | --- |
| `com.YellowGoose.BaiPiao` | 手机版 | 界面与行为保持上游原样，所有电视分支都由 `TvUi.isTv()` 挡住 |
| `com.YellowGoose.BaiPiao.tv` | 电视版 | 独立电视界面（左侧导航栏 + 焦点层），可与手机版同时安装 |

最低系统：**Android 6.0（API 23）**，编译 SDK 34。

---

## 一、构建

工具链：JDK 17 + Gradle 9.6.0（wrapper）+ AGP 9.5.3 + build-tools 36.0.0。

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
export KS=/path/to/keystore/bp.jks KS_PASS='******' KS_ALIAS=bp

./gradlew :app:assemblePhoneRelease :app:assembleTvRelease
```

产物：

- `app/build/outputs/apk/phone/release/app-phone-release.apk`
- `app/build/outputs/apk/tv/release/app-tv-release.apk`

签名从环境变量读取（`KS` / `KS_PASS` / `KS_ALIAS` / `KS_KEY_PASS`），未设置时回落到 `keystore/bp.jks`。

### GitHub Actions

`.github/workflows/android.yml` 在 push / PR / 手动触发时构建两个包并上传 artifact，打 `v*` tag 时自动挂到 Release。

需要的仓库 Secrets（不配也能出包，但会用一次性签名密钥）：

| Secret | 内容 |
| --- | --- |
| `KS_BASE64` | `base64 -w0 keystore/bp.jks` |
| `KS_PASS` | keystore 密码 |
| `KS_ALIAS` | 别名，默认 `bp` |

---

## 二、API 23 兼容

不是改个 `minSdk` 数字：Java 8+ 的库 API 通过 `coreLibraryDesugaring`（`desugar_jdk_libs 2.1.5`）落地，应用代码里 API 24+ 的调用逐处替换：

| 文件 | 原写法 | 改为 |
| --- | --- | --- |
| `StreamProxy.java` | `keySet().stream().noneMatch(...)` | 普通 for 循环 |
| `YouTubeStream.java` | `java.util.List.of()` | `Collections.emptyList()` |
| `DanmakuTimeline.java` | `List.sort(...)` | `Collections.sort(...)` |
| `DetailActivity.java` | `List.sort(...)` | `Collections.sort(...)` |
| `License.java` | `java.util.Base64`（API 26） | `android.util.Base64` |

`TvUi` 里读圆角用了 `GradientDrawable.getCornerRadius()`（API 24），在 23 上走反射兜底；通知渠道、RenderEffect/AGSL、ImageDecoder 原本就有 `SDK_INT` 判断。

**残留风险（第三方 jar，不是应用代码）**：NewPipe extractor 内部仍引用 `java.util.Base64`，只有走 YouTube 预告片解析时才会碰到，Android 6/7 上该功能可能失败；Emby 播放不受影响。

---

## 三、电视界面

不是把手机界面放大，而是重画的一套：

- **左侧 196dp 导航栏**（`TvRail`）：切换服务器 / 首页 / 观看 / 服务器 / 设置 / 搜索，选中项为强调色胶囊，遥控器上下移动，右侧内容区独立滚动。
- **切换服务器**：导航栏顶部就是服务器按钮，按下在按钮正下方弹出下拉面板（`ServerSwitcherGeometry.boundsBelow`），行样式与手机版一致，选中即切换并收起，焦点回到按钮。面板会做焦点陷阱，方向键不会漏到下面的导航项。
- **焦点层**（`TvUi`）：描边圆角跟随控件自身圆角（胶囊按钮就是胶囊描边，卡片就是卡片圆角），填充色为强调色时自动换成高对比描边；缩放 1.02（宽控件）/ 1.06（小控件），按下 0.97 回弹。
- **首页**：hero 大图 + 继续观看 / 分类行（`HomePage.linkRows`），内容宽度按电视 1100dp 排版。
- **网格**：电视 3–6 列（`LayoutConfig`），手机保持原样（最多 8 列）。
- **返回键**：首页再按一次返回退出，2 秒内有效。
- **密度**：`TvActivity` 固定 240dpi、字体缩放 ≥1.25，远坐也看得清。

播放器沿用原有遥控按键：左右 ±10 秒、上下音量、OK 呼出控制条、媒体键播放/暂停。

---

## 四、4K

`VideoCaps` 不再相信 `MediaCodecInfo` 自报的上限（很多软解会谎报 4096×4096），改为逐档 `isSizeSupported` 探测，并在电视上按面板尺寸收敛：

- **4K 面板**：上限 4096×2160，4K 片源直接原画直连播放（不转码，不降分辨率）。
- **1080p 面板**：上限 1920×1080，4K 片源先请求服务器转码（`PlaybackInfo` 的 `CodecProfiles`，失败再用“隐藏该编码”的第二次请求换 `TranscodingUrl`）。
- 服务器明确不给转码时，不再硬播一个必然黑屏的地址，而是提示「该片源分辨率超出本机解码能力，服务器未提供转码；请在详情页选择其他版本」。

实测（1920×1080 模拟器 + OkEmby 服务器）：1080p 片源正常直连播放；4K HEVC 片源被识别为超限，服务器不提供转码（该账号无 remux 权限，且服务端忽略设备 profile），提示语正确弹出。把模拟器改成 3840×2160 后，同一片源判定为不超限、走原画直连。

---

## 五、还没做的

- 搜索页软键盘/九宫格输入优化（现在能用遥控器方向键选字，但不是 TV 专用输入法）
- 播放器 OSD 大屏化（进度条、按钮仍按手机尺寸）
- 详情页排版（版本/音轨选择行、演职员表仍偏手机）
- 设置页开关、Vault 页的电视版排版
- 剧集“下一集”卡片、播放结束后的推荐
- 真机验收：手头只有模拟器，焦点顺序与 4K 解码需要在真实电视/盒子上过一遍
