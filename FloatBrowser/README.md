# 悬浮小窗浏览器（Android 原生 Java）

一个能浮在微信、视频、其他 App 之上的小窗网页浏览器：可拖动、可缩放、可全屏。

## 一、用 Android Studio 构建 APK

1. 打开 Android Studio → `File` → `Open` → 选中本目录（`FloatBrowser`）
2. 等 Gradle 同步完成（首次会下载依赖，几分钟）
3. 顶部菜单 `Build` → `Build Bundle(s) / APK(s)` → `Build APK(s)`
4. 完成后点提示里的 `locate`，拿到 `app/build/outputs/apk/debug/app-debug.apk`
5. 传到手机点开安装（需允许「安装未知来源应用」）

命令行方式（已装 SDK 并设好 `ANDROID_HOME`）：

```bash
gradlew :app:assembleDebug
```

## 二、首次使用必须开两个权限

| 权限 | 为什么需要 | 在哪开 |
|---|---|---|
| 显示在其他应用上层 | 没有它窗口根本加不上去 | App 内点「开启悬浮小窗」会自动跳过去 |
| 后台运行 / 自启动 | 防止厂商省电策略杀掉 Service 导致小窗消失 | 系统设置 → 应用 → 悬浮小窗浏览器 → 电池 / 自启动 |

> 安卓 12 及以上：小窗开启后**允许通知**，否则前台服务通知会被折叠，不好找回关闭入口。

## 三、操作方式

- 拖顶部灰色横条 → 移动小窗
- 拖右下角斜纹 → 缩放（最小 200dp × 160dp）
- 地址栏输入网址 → 点 `Go`（没写 `https://` 会自动补）
- `‹` `›` 前进后退，`⟳` 刷新，`▢` 全屏 / 还原，`✕` 关闭
- 也可以下拉通知栏点「关闭小窗」

## 四、关键实现点（改代码前先读）

1. **窗口类型**：`TYPE_APPLICATION_OVERLAY`（API 26+），低版本用 `TYPE_PHONE`。
   从 Service 里加窗口必须用它，写成 `TYPE_APPLICATION` 会直接抛 `BadTokenException`。
2. **不加 `FLAG_NOT_FOCUSABLE`**：加了之后 WebView 里的输入框弹不出软键盘。
   替代方案是加 `FLAG_NOT_TOUCH_MODAL`，保证小窗之外的区域照样能点到底下的 App。
3. **权限返回不等于授权**：从设置页回来必须重新调 `Settings.canDrawOverlays()`
   复检，部分 ROM 不回传 `onActivityResult`。
4. **拖动与点击共存**：靠 6dp 阈值区分拖动和点击，避免拖一下误触按钮。
5. **clampToScreen()**：窗口至少留 60dp 在屏幕内，防止拖出去找不回来。
6. **Android 15 / targetSdk 35**：`adjustResize` 行为有变化，这里给小窗自己设
   `SOFT_INPUT_ADJUST_PAN` 规避，不依赖 Activity 的 windowSoftInputMode。

## 五、已知边界

- 国产 ROM（MIUI / ColorOS / OriginOS 等）管控更严，可能还要在「悬浮窗管理」里
  额外打开「显示悬浮窗」和「允许后台弹出界面」。
- 银行、支付、密码管理类 App 会主动屏蔽悬浮窗（系统的 `FLAG_SECURE`），
  小窗在这些界面自动隐藏，是系统安全策略，不是 Bug。
- 视频站多为移动端页面，页内全屏不等于系统横屏。

## 六、可以接着加的功能

- 小窗收起成悬浮球，点开再展开
- 多小窗 + 窗口列表切换
- 广告过滤（在 WebView 里拦请求域名）
- 记住上次网址和窗口位置（SharedPreferences）
- 双指捏合缩放整个窗口
