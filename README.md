# 空间手办

在 PICO OS 6 的共享桌面摆放静态 GLB 手办。手办是独立的立体浮窗，可以与其他应用一起显示。

- 首次打开显示内置手办「春华」。下次打开会继续显示上次选中的手办。点手办可切换上一件或下一件，也可以用「导入」选取 GLB 文件。
- 首次打开会提示如何操作手办。选择栏打开后，光标停在图标或主要选项上会显示简短说明。
- 点预览手办上的「摆到桌面」可以开出独立的共享浮窗，再用系统窗口栏把它移到想放的位置。
- 也可以在 PICO 文件管理器用「打开方式 → 空间手办」打开 GLB，应用会直接打开手办浮窗。
- 点已经摆放的手办可以「收回」浮窗，也可以使用系统窗口关闭按钮。
- 默认使用小手办尺寸。在「大小」里可切换到原始尺寸，再以 10% 为一档缩小。
- 在「动作」里可选静止、旋转和浮动。摆到桌面时会继承预览的当前大小和动作，之后可单独调整。
- 按住手办左右拖动可手动旋转。自动旋转会让位给手动旋转，松手后停在当前角度。
- 覆盖安装可继续使用之前导入的 GLB。应用不会自动删除旧版导入的画和保存的房间数据。

## 构建和安装

使用 JDK 17、Android SDK 35 和 PICO Spatial SDK 6.3.4。在仓库根目录运行 `./gradlew assembleRelease`，Windows 使用 `gradlew.bat assembleRelease`。Vibe Lab 会用提交的源码构建并签名。

本地调试时可用 Android Studio 配置 SDK，或在未跟踪的 `local.properties` 中填写 `sdk.dir`。Windows 上建议使用不含非 ASCII 字符的工程路径。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
