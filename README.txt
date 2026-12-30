LiteDrop Windows v0.5.0 / Android v0.5.0 (WPF + Android)
Windows 10/11, .NET Framework 4.8, PowerShell 7, JDK 17.
Place the following Android SDK directories alongside build.ps1:
  android-15/   extracted Google build-tools_r35_windows.zip (Build Tools 35)
  android-35/   extracted Google platform-35_r02.zip (android.jar)
Run .\本机编译.ps1 in PowerShell 7 to compile both clients into dist.
Signing files local.p12 and local.key must be in the 安卓签名 directory
next to the source directory. The password is protected by the current
Windows account on this computer. Neither file is included in source archives.
For a separate signing directory, set LITEDROP_SIGN_DIR and run .\build.ps1 directly.
Missing signing material stops the build. Only the original key can update the supplied APK.
Run .\test.ps1 for multi-peer Java/C#, desktop and Android protocol loopback tests using TCP/UDP 43827. Close the tray app first.
Run .\testUI.ps1 to render the WPF view using fixture data without starting a listener. Test.cs auto-approves loopback test connections only. Do not distribute Check.exe.
Tests create a fresh test-UUID folder per run with binary fixtures.
Windows settings are under %LOCALAPPDATA%\LiteDropV1. Pairing uses TLS 1.2,
a user-verified certificate/nonce code and a per-peer random token. Android direct mode uses AndroidKeyStore while the app is in the foreground.
The receiver initiates GET in the foreground. PUT uploads use separate sockets.
This prototype is for trusted LAN testing only and has not had a security audit.
See CHANGELOG.md for module responsibilities and per-file changes.
