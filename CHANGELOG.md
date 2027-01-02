# 轻传更新日志

## 开发中 · 手动检查更新

### 新增功能

Windows 和安卓可手动查询 GitHub 上的最新正式版本，并在发现新版时选择打开发布页。

### 使用优化

后台查询期间可继续操作。重复点击不会并发请求，遇到 403 或 429 时尝试查询官方发布页。

### 文件改动

- `src/Panels.cs`：Windows 设置菜单新增检查入口，比较文件版本并提示更新。
- `src/Main.java`：安卓设备菜单提供检查入口，按数字比较版本，避免覆盖配对弹窗。
- `testUI.ps1`：Windows 界面测试同步菜单项数量。
- `robo/LayoutTest.java`：安卓测试覆盖跨位数升级、同版、旧版和预发布标签。
- `README.md`：说明入口、联网范围与下载方式。
- `CHANGELOG.md`：记录本次开发分支的改动。

## v0.5.0

[下载本版](https://github.com/zzwang796-ctrl/LiteDrop/releases/tag/v0.5.0) · [对比 v0.4.2](https://github.com/zzwang796-ctrl/LiteDrop/compare/v0.4.2...v0.5.0)

### 新增功能

- 手机和平板可以直接互传，电脑关机也能用。两台 Windows 电脑之间也可以直接收发文件。
- 轻传可以记住多台设备。点上方设备名切换发送对象，每次发给一台。
- 安卓端可以发送剪贴板里的文字和链接。电脑端可以自选接收文件夹，也可以设置开机后静默启动。

### 使用优化

- 电脑给手机和平板分别排队。手机离线时，发给平板的文件照常传，手机重新连上后再接收自己的文件。
- 安卓端轻点加号就能选图。切换设备时会保留待发内容，取消自动发送，等你确认后再发。
- 电脑端的设备菜单过长时可以滚动。预览图片时按 Ctrl+C 就能复制。
- 升级时会保留旧版的配对记录。可以单独解除一台设备的配对，其他设备继续使用。

### 升级和验证

电脑端请等队列传完再退出并替换 EXE，退出会清空待发文件。安卓端可覆盖安装，传输时请保持轻传在前台。

已在本机验证多设备队列、双向传输、配对迁移和界面。安卓手机与平板之间的真实 Wi-Fi 互传仍待实机验证。

### 文件改动

以下列出两个版本标签之间变动的 19 个文件，包含发布后补充的文档说明。文件链接指向本版发布时的代码，README 和仓库规则链接指向补充后的版本。

| 文件 | 负责模块 | 本版改动 |
| --- | --- | --- |
| [`src/AndroidManifest.xml`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/AndroidManifest.xml) | 安卓应用清单 | 版本升至 0.5.0，版本号为 6 |
| [`src/Glass.xaml`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Glass.xaml) | Windows 界面布局 | 限制菜单高度，设备多时可上下滚动 |
| [`src/Link.java`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Link.java) | 安卓连接协议 | 识别附近的安卓设备，支持双向配对握手 |
| [`src/Mobile.java`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Mobile.java) | 安卓前台接收服务 | 响应设备发现和配对请求，接收文件并去重 |
| [`src/Main.java`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Main.java) | 安卓主界面 | 切换已配对设备，支持一键选图和发送剪贴板内容 |
| [`src/Panels.cs`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Panels.cs) | Windows 菜单与设置 | 添加电脑、选择接收文件夹和设置开机静默启动 |
| [`src/Windows.cs`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Windows.cs) | Windows 主窗口 | 接收文字后可查看复制，看图时可用 Ctrl+C 复制 |
| [`src/Server.cs`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/src/Server.cs) | Windows 传输服务 | 按设备分开发送队列，支持两台电脑直传 |
| [`DesktopTest.cs`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/DesktopTest.cs) | Windows 直传测试 | 验证旧配对迁移和两台电脑双向收发 |
| [`DirectTest.java`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/DirectTest.java) | 安卓直传协议测试 | 验证配对、心跳、双向收发、去重和解除配对 |
| [`Test.cs`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/Test.cs) | 跨端测试服务端 | 提供设备切换和重新加载配对记录的测试指令 |
| [`Test.java`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/Test.java) | 跨端测试客户端 | 模拟手机和平板，验证队列隔离和单独解除配对 |
| [`robo/LayoutTest.java`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/robo/LayoutTest.java) | 安卓界面测试 | 检查旧配对迁移、设备选择和文字分享 |
| [`test.ps1`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/test.ps1) | 协议测试入口 | 加入电脑互传和安卓直传测试，失败时停止 |
| [`testUI.ps1`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/testUI.ps1) | Windows 界面测试 | 生成设备菜单截图，核对主窗口和托盘菜单项数量 |
| [`build.ps1`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/build.ps1) | 双端构建 | 将安卓直传服务 Mobile.java 加入编译 |
| [`README.txt`](https://github.com/zzwang796-ctrl/LiteDrop/blob/v0.5.0/README.txt) | 本机编译指南 | 补充多设备测试命令和安卓前台直传说明 |
| [`.gitignore`](.gitignore) | 仓库文件筛选 | 纳入双端直传测试源码，允许跟踪更新日志与发布约定 |
| [`README.md`](README.md) | 安装与使用指南 | 保留作者改写的开头，发布后补齐新版下载和配对说明 |

发布后新增 [AGENTS.md](AGENTS.md) 记录提交与发布约定，并建立这份更新日志。安装包未变。
