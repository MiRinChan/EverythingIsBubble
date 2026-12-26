# EverythingIsBubble

在多任务（Recents / Overview）任务菜单中注入原生样式的 **Bubble（气泡小窗）** 选项，从而在任意第三方启动器（如 Niagara Launcher、Nova 等）下都能直接开启 Android 17 新版 App Bubble 小窗。

## 原理

即使默认桌面切换为第三方启动器，系统多任务界面仍由 **Pixel Launcher (`com.google.android.apps.nexuslauncher`)** 或 **Launcher3 (`com.android.launcher3`)** 负责渲染。模块 Hook 了 `com.android.quickstep.views.TaskMenuView#addMenuOptions()`：

- 复用系统自带的 `task_view_menu_option` 布局、`app_chip_menu_item_bg` 背景、`ic_bubble_button` 图标与 `bubble` 本地化文案。
- 点击后从 `TaskContainer -> Task -> TaskKey` 读取 `baseIntent`、`baseActivity` 与 `userId`，确保 `Intent.getPackage()` 非空后，调用 `SystemUiProxy.INSTANCE.get(context).showAppBubble(...)`（自动兼容 4/3/2 参数重载）。

## LSPosed 作用域

在 LSPosed 中启用本模块，并勾选：

- `Pixel Launcher` (`com.google.android.apps.nexuslauncher`)
- `Launcher3` (`com.android.launcher3`)（如设备使用 AOSP Launcher3）

启用后强行停止或重启对应启动器进程即可生效。

## 使用方法

1. 从任意启动器进入多任务（Recents）界面。
2. 点击任务卡片顶部的**应用图标/标题栏（App Chip）**打开任务菜单。
3. 点击菜单中的 **Bubble** 选项，即可将该应用以 Android 17 气泡小窗打开。

## 构建 Release

配置签名文件 `keystore.properties`（已被 `.gitignore` 忽略）：

```properties
storeFile=release.jks
storePassword=your_store_password
keyAlias=everythingisbubble
keyPassword=your_key_password
```

或通过环境变量 `KEYSTORE_FILE`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` 传入，然后执行：

```bash
./gradlew assembleRelease
```

生成的 APK 位于：`app/build/outputs/apk/release/app-release.apk`。

## 授权协议

本项目基于 [GNU General Public License v2.0 (GPLv2)](LICENSE) 开源。
