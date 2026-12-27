$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$bt="$pwd\android-15"
$jar="$pwd\android-35\android.jar"
function Check-Build { if($LASTEXITCODE -ne 0){throw "Build error $LASTEXITCODE"} }
New-Item -Force -ItemType Directory classes,dex,dist | Out-Null
& C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /optimize+ /lib:C:\Windows\Microsoft.NET\Framework64\v4.0.30319\WPF /r:PresentationCore.dll,PresentationFramework.dll,WindowsBase.dll,System.Xaml.dll /resource:src\Glass.xaml,Glass.xaml /target:winexe /win32icon:src\drop.ico /nologo /out:dist\LiteDrop.exe src\*.cs
Check-Build

