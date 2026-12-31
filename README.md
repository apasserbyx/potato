# Potato

**一台电脑，一部手机，同一份专注与习惯记录。** 在桌面上整理清单、计时，出门带上手机。两边都可离线使用，回到同一个网络后再合并。无需注册或架设服务器。

[在线介绍](https://apasserbyx.github.io/potato/) · [下载 1.2.0 测试版](https://apasserbyx.github.io/potato/#download) · [配对与冲突处理](docs/LOCAL_SYNC.md) · [Windows 使用说明](docs/DESKTOP_WINDOWS.md) · [离线介绍页](https://github.com/apasserbyx/potato/releases/download/v1.2.0/Potato-1.2.0-Site.zip)

<p>
  <img src="site/assets/screens/windows-focus.png" alt="Windows 版的专注计时、任务进度和今日习惯" width="73%">
  <img src="site/assets/screens/android-focus.png" alt="Android 版专注计时" width="22%">
</p>

## 下载安装

| 文件 | 用途 |
| --- | --- |
| [Android 原签名版 APK](https://apasserbyx.github.io/potato/downloads/Potato-1.2.0-Android-local.apk) | Android 8.0 及以上，包名 `com.potato.focus`。与本地版 1.1.1 同签名，更新前先在「设置 → 数据」导出完整备份 |
| [Windows 安装程序](https://github.com/apasserbyx/potato/releases/download/v1.2.0/Potato-1.2.0-Setup.exe) | Windows x64，内置 Java。可自选安装位置，支持中文路径。更新前从托盘退出旧版，选择新路径或空目录 |
| [静态介绍页 ZIP](https://github.com/apasserbyx/potato/releases/download/v1.2.0/Potato-1.2.0-Site.zip) | 完整解压，双击 `index.html`，可离线看两端截图、使用笔记和同步示例 |
| [网站安装包校验值](https://apasserbyx.github.io/potato/downloads/SHA256SUMS.txt) | 适用于上面的原签名 APK 和 Windows 安装包。[GitHub 构建校验值](https://github.com/apasserbyx/potato/releases/download/v1.2.0/SHA256SUMS.txt) 适用于原发布页的三个文件 |

GitHub Actions 生成的 APK 使用临时调试签名，可能无法覆盖本地安装包或上一次构建。**遇到签名冲突请保留原应用和数据，优先使用相同签名的更新包。** Windows 程序未做商业代码签名。以上版本供个人测试。

## 两端各做什么

- **专注**　默认 25 分钟专注、5 分钟短休，可自定节奏、切换正计时、暂停、提前结束。暂停时间不计入专注。
- **任务**　添加、编辑名称、标签和预估颗数，查看清单完成比例。误点完成可撤回，已完成的任务仍可查找。
- **习惯**　按次数或时长打卡，可选重复星期、早中晚汇总提醒或单独的提醒时间。暂时停用时归档，以后恢复仍保留打卡历史。
- **数据**　回看今天、最近 7 天和最近 30 天的用时、标签分布和专注明细。
- **手机端**　支持锁屏计时通知、通知栏打卡、稍后提醒、习惯热力图、自定义图标和提示音。适配横屏和平板，支持浅色和深色模式。
- **电脑端**　回车添加任务，在 Potato 窗口用 Ctrl + 空格暂停或继续。可在「设置 → 声音提醒」分别试听、选择专注结束、休息结束和习惯提醒音。习惯提醒需在这台电脑上单独开启。支持系统托盘时，关闭主窗口后仍可提醒。

## 把记录合到一起

1. 将手机与电脑接到可互访的 Wi-Fi 或有线局域网。用线连接时，在手机打开 **USB 网络共享**，电脑可能会使用手机流量。仅充电或传文件模式无法同步，无需 USB 调试。
2. 电脑打开「设备同步」，确认 Wi-Fi、局域网或 USB 地址，点「开启同步 → 生成一次性配对码」。
3. 手机进「设置 → 设备同步 → 配对」，选择发现的电脑或填写电脑显示的 IPv4 地址。查看并逐组核对指纹，一致后再输入六位配对码。
4. 先核对记录数量和删除标记，再点「确认双向合并」。以后手机回到前台或保持前台时可自动同步，也可手动点「立即同步」。

**举个例子**，早上两边都记着 2 杯水。之后手机打卡一次，电脑也打卡一次，同步后是 4 杯。重复同步仍是 4 杯。如果两次点击代表同一杯水，需要手动减一次。

同一个任务可以合并手机上的完成状态和电脑上改的标签。同一字段采用较晚的修改，删除标记优先。跨设备专注时段重叠至少一分钟时可保留两条、统计去重或确认删除一条。详见[合并规则与连接排查](docs/LOCAL_SYNC.md)。

## 数据与权限

- 目前一对一配对。仅在你开启同步后，手机和电脑才通过局域网 HTTPS 互传记录。初次人工核对指纹，后续固定完整证书指纹。运行中的计时、图片、提示音文件和本机授权留在原设备。
- Windows 普通模式把资料放在 `%LOCALAPPDATA%\Potato`，更换程序安装目录仍沿用旧记录。安装目录内的 `Portable.cmd` 使用独立的 `PotatoData` 目录。
- Android 可导出包含记录、习惯、设置、自定义图片和已导入提示音的 ZIP。请妥善保管。**导入是覆盖恢复**，日常双向合并请用设备同步。
- Android 使用网络权限进行局域网发现与连接，使用通知、前台服务、精确闹钟、重启广播、唤醒及振动权限维持计时与提醒。静音、免打扰和厂商后台策略可能影响提醒。
- 选择图片或音频时通过系统选择器授权单个文件，音频上限 5 MiB。仅 Android 9 及以下写入系统通知音目录时需要旧版存储写入权限。

## 从源码运行

在 Android Studio 打开项目根目录，使用 JDK 21、Android SDK 35、Build Tools 35.0.0 和项目内的 Gradle Wrapper。由 Android Studio 配置本机 SDK 路径，或设置 `ANDROID_HOME`。选 `app` 运行到 Android 8.0 以上的设备或模拟器。

| 模块 | 内容 |
| --- | --- |
| [app](app) | Android 原生 Jetpack Compose、Material 3、SQLiteOpenHelper、计时服务、备份与设备发现 |
| [desktop](desktop) | Windows Compose Desktop、SQLite JDBC、局域网服务、音效和安装器 |
| [shared](shared) | 两端共用的 Kotlin/JVM 合并逻辑、变更记录与传输协议 |
| [site](site) | [总览](https://apasserbyx.github.io/potato/)、[手机端](https://apasserbyx.github.io/potato/android.html)、[电脑端](https://apasserbyx.github.io/potato/windows.html)、[同步指南](https://apasserbyx.github.io/potato/sync.html)。也可本地打开 `site/index.html`，无需安装依赖 |

在 Windows 项目根目录用 PowerShell 运行以下命令。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :desktop:test
.\gradlew.bat :desktop:run
```

APK 在 `app/build/outputs/apk/debug/app-debug.apk`。制作安装器需要带 jlink 和 jpackage 的完整 JDK 21、Windows .NET Framework 编译器，`JAVA_HOME` 指向该 JDK。以下命令使用新输出目录，最后一步使用 Python 3.11 以上的标准库。

```powershell
.\desktop\package-windows.ps1 -Destination dist/windows-new -WithAndroid
.\desktop\setup\test-install-paths.ps1 -Destination dist/windows-new
python scripts/check_site.py --bundle dist/windows-new
```

GitHub 工作流在推送版本标签时构建安装包，只有标签与 `desktop/version.txt` 相符时才发布测试版。`main` 分支的 `site/` 更新后，独立的 [Pages 工作流](.github/workflows/pages.yml) 会将该目录发布到 [Potato 项目页](https://apasserbyx.github.io/potato/)。

[设备测试与协议](docs/LOCAL_SYNC.md#工程与验证) · [产品设计](docs/DESIGN.md) · [习惯设计](docs/HABITS.md) · [历史同步方案](docs/WINDOWS_SYNC_PLAN.md) · [架构决策](docs/adr/) · [术语表](GLOSSARY.md)

当前项目未添加开源许可证。
