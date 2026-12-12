# 设备侧验证脚本

这些脚本在**已连接的真机/模拟器**上跑，只使用遥控按键（D-pad / 确认 / 返回 / MENU / INFO / 媒体键）
与 `uiautomator` 读到的控件坐标，不做触摸手势。

## 依赖

- `adb` 在 PATH 中，或通过 `ADB` 指定绝对路径
- 设备已安装待测包并已登录（`regress_tv.sh`），或额外传 `--add-server`（`lines_verify.py`）
- Python 3（仅 `lines_verify.py` 需要）

## regress_tv.sh

一次跑通：冷启动 → 顶栏六入口 → 首页分类 → 媒体库 → 返回 → 观看首卡 → 详情 → 播放 →
媒体键 → MENU → 逐级返回主界面。每步写一行到 `<out>/steps.tsv`。

```bash
ADB=adb SERIAL=DEVICE_SERIAL PACKAGE=com.example.tv ./regress_tv.sh ./out
```

## lines_verify.py

线路页检查：新增备用线路 → 上移排序 → 删除 → 再新增两条 → 切换到备用 → 删除当前线路 →
确认主线路恢复。

```bash
ADB=adb SERIAL=DEVICE_SERIAL PACKAGE=com.example.tv \
BP_URL=https://server.example:8443 BP_USER=user BP_PASS=secret \
python3 lines_verify.py --out ./lines-out --add-server
```

`BP_URL / BP_USER / BP_PASS` **只从环境变量读取**，脚本不落盘、不打印。

## 说明

- 播放器 OSD 的选项抽屉与播放信息面板是自绘视图，`uiautomator` 读不到文本；
  这类步骤改为截图取证（脚本会把 `menu.png` 存到输出目录）。
- 判定结果只代表**该次设备运行**；静态合同（`ci/tests/*_host.py`）与设备实测是两回事，
  报告里要分开写。
