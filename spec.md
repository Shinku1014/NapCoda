# NapCoda 技术规格

## 1. 项目简介

NapCoda（`com.napcoda.app`）是一个 Android 音乐播放辅助工具。用户在网易云音乐（`com.netease.cloudmusic`）中选择结束曲并设置目标结束时间；应用向前扫描曲目时长，设置网易云音乐原生定时关闭，并调整起播位置，使结束曲尽量在目标时刻播放完毕。

## 2. 技术栈与命令行构建

项目使用 Kotlin、XML 和 ViewBinding，Gradle Wrapper 8.14、Android Gradle Plugin 8.11.1、Kotlin 2.0.0 和 JDK 17。编译 SDK 为 35，最低 SDK 为 29，目标 SDK 为 34，build tools 为 35.0.0。配置 Android SDK 和 JDK 17 后可执行：

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -s 'NapCoda:*'
```

`scripts/generate_icons.py` 使用 Python Pillow 从 `icon.jpeg` 生成各密度的启动图标；`app/src/main/res/drawable/ic_qs_tile.xml` 是快捷设置磁贴图标。

## 3. 权限与组件设计

- `SYSTEM_ALERT_WINDOW`：通过悬浮控制窗设置目标时间、查看状态和中止任务。
- 通知使用权：`NotificationListenerService` 声明 `BIND_NOTIFICATION_LISTENER_SERVICE`，使应用能够查找网易云音乐的 `MediaSession`。
- 无障碍服务：服务声明 `BIND_ACCESSIBILITY_SERVICE`，并将事件范围限定为网易云音乐；它读取窗口节点、点击控件和执行手势。
- 快捷设置磁贴 `TileService` 提供悬浮窗入口。悬浮窗由 `specialUse` 前台服务托管，声明 `FOREGROUND_SERVICE` 和 `FOREGROUND_SERVICE_SPECIAL_USE`；Android 13 及以上版本还可请求 `POST_NOTIFICATIONS`。
- 依设备系统设置，可能需要允许后台弹出界面，并将应用的电池策略设为不受限制。

## 4. 核心架构与状态机

| 包 | 职责 |
| --- | --- |
| `ui` | 主界面、权限入口与悬浮窗启动页 |
| `tile` | 快捷设置磁贴 |
| `overlay` | 前台服务、可拖动控制窗和执行日志 |
| `data` | 目标时间持久化、解析与下一次目标时刻计算 |
| `media` | 通知监听、网易云音乐 MediaSession 查找与播放控制 |
| `engine` | 会话状态、时间计算与播放流程 |
| `accessibility` | 网易云音乐窗口节点查找、手势和定时关闭操作 |
| `util` | 权限状态检查 |

流程按 `INIT → SCAN_BACKWARD → SET_SLEEP_TIMER → FINAL_SEEK_AND_PLAY` 执行：

1. `INIT` 检查权限及无障碍服务连接，绑定网易云音乐 MediaSession，读取当前结束曲时长和标题。
2. `SCAN_BACKWARD` 从结束曲开始向前切歌，累计曲目时长，直到累计值不小于目标时刻与当前时刻之差。扫描上限为 80 首；等待曲目变化有超时保护。
3. `SET_SLEEP_TIMER` 使用当前剩余毫秒数 `remainingMs` 和结束曲时长 `endDurationMs` 计算：

   ```text
   tailGuardMs = min(60000, max(0, endDurationMs / 2))
   timerMin = max(1, (remainingMs - tailGuardMs) / 60000)
   ```

   整数除法向零截断。小时和分钟分别为 `timerMin / 60` 和 `timerMin % 60`。无障碍服务打开定时关闭，调整自定义滚轮并确认。
4. `FINAL_SEEK_AND_PLAY` 在完成 UI 操作后重新读取当前时间，计算 `seekPosMs = accumulatedMs - (targetEpochMs - now)`。负数钳位为零；若偏移已超过当前曲目时长，则向后切换一首并重新计算偏移，随后播放并定位。这样可将定时设置耗时纳入最终计算。

## 5. 网易云音乐 UI 节点与滚轮参数

定时操作依次查找更多按钮（资源 ID `com.netease.cloudmusic:id/moreBtnNew1` 或内容描述 `更多菜单`）、文本 `定时关闭`、`自定义` 和 `确定`。`clickNodeOrCenter` 优先点击节点或其可点击祖先；没有可点击节点时，使用手势点击节点边界中心。确认后等待播放页，必要时最多执行两次返回操作。

参考界面中 `定时关闭` 文本的资源 ID 为 `com.netease.cloudmusic:id/bs_list_title`，其可点击父节点为 `com.netease.cloudmusic:id/bs_list_item`。`自定义`、`确定` 和 `播完整首歌再停止播放` 可通过文本识别；选项的可访问节点不提供可靠的选中状态。

自定义滚轮参数基于 **1080 × 2400** 参考布局，单位为像素：

| 列 | X 范围 | 中心 X | 选中行中心 Y | 行高 |
| --- | --- | --- | --- | --- |
| `HOURS_COL` | 116–501 | 308.5 | 1753 | 96 |
| `MINUTES_COL` | 562–947 | 754.5 | 1753 | 96 |

算法筛选列范围内的纯数字文本，取最接近选中行中心的值；每轮将目标与当前值的差限制为 ±5 格，按行高计算滑动终点并限制在 Y 轴 1480–2020 范围内。慢滑后重新读取节点，直至目标值或达到迭代上限。小时和分钟列分别最多尝试 15 次和 20 次。

## 6. 已知前提与限制

- 需在网易云音乐中预先启用列表循环；应用不检查或切换播放模式。
- `播完整首歌再停止播放` 的持久化设置由用户预先配置；应用保留现有设置，不识别图像像素，也不盲目切换。要在结束曲播完后停止，需启用该选项。
- 曲目切换以标题或艺术家变化为依据；连续曲目若两者相同，可能因无法识别切歌而超时。
- 应用不修改系统媒体音量。
- 滚轮坐标基于参考布局；屏幕尺寸、密度、网易云音乐版本和界面布局变化都可能导致自动化失败。
- 播放页返回检测依赖更多菜单节点；如果定时面板覆盖时底层节点仍可访问，可能误判已返回播放页，需在目标界面验证。
- 目标时间与歌曲结束时刻的实际误差取决于播放控制、界面响应和系统调度。2026-12-18 中午在真实歌单中实测 1 次，使用正常；更多场景仍待验证。
